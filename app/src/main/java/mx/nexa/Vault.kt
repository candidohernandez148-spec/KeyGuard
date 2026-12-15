package mx.nexa

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import org.json.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID

private const val CHUNK=8*1024*1024
private const val INDEX="NX1/index"

data class Entry(val id:Long,val meta:JSONObject) {
    val name=Rules.safeName(meta.getString("name"))
    val folder=meta.getString("folder")
    val size=meta.getLong("size")
    val uid=meta.getString("uid")
    val hash=meta.getString("sha")
    val parts=meta.getJSONArray("parts")
}
class Vault(val ctx:Context,val td:Telegram,val store:Secure) {
    val entries=MutableStateFlow<List<Entry>>(emptyList())
    val progress=MutableStateFlow("Sin transferencias")
    val paused=MutableStateFlow(false)
    val busy=MutableStateFlow(false)
    val stars=MutableStateFlow<Set<String>>(emptySet())
    private val mutex=Mutex()
    private val key get()=requireNotNull(store.read("key")).bytes()
    private val index get()="index-${td.owner}"
    private fun save(list:List<Entry>) {
        val cache=JSONObject()
        list.forEach { cache.put(it.id.toString(),it.meta) }
        store.put(index,cache.toString())
        entries.value=list
    }
    data class Cache(val files:List<Entry>,val favorites:Set<String>)
    fun readLocal(chatId:Long):Cache {
        val map=JSONObject(store.read("index-$chatId") ?: "{}")
        val files=map.keys().asSequence().map { Entry(it.toLong(),map.getJSONObject(it)) }.sortedByDescending { it.id }.toList()
        return Cache(files,store.read("stars")?.split(',')?.toSet() ?: emptySet())
    }
    fun applyLocal(cache:Cache) {
        entries.value=cache.files
        stars.value=cache.favorites
    }
    fun local()=applyLocal(readLocal(td.owner))
    fun star(e:Entry) {
        val old=stars.value
        stars.value=if(e.uid in old) old-e.uid else old+e.uid
        store.put("stars",stars.value.joinToString(","))
    }
    suspend fun runTask(label:String,block:suspend ()->Unit) = mutex.withLock {
        busy.value=true
        progress.value=label
        try {
            block()
            progress.value="$label · Completado"
        } catch(e:Throwable) {
            progress.value="$label · Interrumpido"
            throw e
        } finally { paused.value=false;busy.value=false }
    }
    private suspend fun checkpoint() {
        currentCoroutineContext().ensureActive()
        paused.first { !it }
    }
    suspend fun sync() {
        td.verifyDestination()
        val chat=td.owner
        val known=entries.value.associateBy { it.id }
        val recovered=linkedMapOf<Long,Entry>()
        val secret=key
        var skipped=0
        val complete=Reliability.scan<JSONObject>(fetch={ cursor ->
            checkpoint()
            check(chat==td.owner)
            val rows=td.call(obj("getChatHistory","chat_id" to chat,"from_message_id" to cursor,
                "offset" to 0,"limit" to 100,"only_local" to false)).getJSONArray("messages")
            List(rows.length()){ rows.getJSONObject(it) }
        },id={it.getLong("id")}) visit@{ msg ->
            val id=msg.getLong("id")
            val c=msg.optJSONObject("content") ?: return@visit
            if(c.optString("@type")!="messageDocument" || c.optJSONObject("caption")?.optString("text")!=INDEX ||
                !msg.isNull("sending_state")) return@visit
            val local=known[id]
            if(local!=null) { recovered[id]=local; return@visit }
            checkpoint()
            try {
                val raw=td.read(msg,INDEX)
                val plain=Engine.transform(secret,raw,INDEX.toByteArray(),true)
                recovered[id]=Entry(id,JSONObject(plain.decodeToString()))
                progress.value="Recuperados · ${recovered.size}"
            } catch(_:SecurityException) { skipped++ }
              catch(_:JSONException) { skipped++ }
              catch(_:IllegalArgumentException) { skipped++ }
              catch(_:MessageMissing) { skipped++ }
        }
        val merged=Reliability.merge(known,recovered,complete && skipped==0) { id ->
            try { td.message(id); false } catch(_:MessageMissing) { true }
        }
        check(chat==td.owner)
        if(skipped>0) td.error.value="$skipped índices sin abrir. Verifica la clave. Se conservó el índice anterior."
        else if(known.keys.any { it !in recovered && it in merged })
            td.error.value="Historial incompleto. Se conservaron los archivos locales sin confirmar."
        save(merged.values.toList())
    }
    private suspend fun push(bytes:ByteArray,tag:String):Long {
        val file=File.createTempFile("nx-", ".bin",ctx.cacheDir)
        try {
            file.writeBytes(Engine.transform(key,bytes,tag.toByteArray(),false))
            return td.send(file,tag)
        } finally { file.delete() }
    }
    private suspend fun commit(meta:JSONObject) {
        val id=push(meta.toString().toByteArray(),INDEX)
        save(listOf(Entry(id,meta))+entries.value)
    }
    suspend fun upload(uri:Uri,folder:String) {
        td.verifyDestination()
        val cr=ctx.contentResolver
        val name=cr.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0) else null
        } ?: "Archivo"
        val uid=UUID.randomUUID().toString()
        val parts=JSONArray()
        val digest=MessageDigest.getInstance("SHA-256")
        var size=0L
        val stamp=MessageDigest.getInstance("SHA-256").digest("partial-${td.owner}-$uri-$folder".toByteArray()).b64()
        val previous=store.read(stamp)?.takeUnless { it=="{}" }?.let { JSONObject(it) }
        val resume=previous?.optJSONArray("checks")
        val checks=JSONArray()
        val token=previous?.getString("uid") ?: uid
        if(entries.value.any { it.uid==token }) {
            store.remove(stamp)
            return
        }
        requireNotNull(cr.openInputStream(uri)).use { input ->
            val buf=ByteArray(CHUNK)
            while(true) {
                checkpoint()
                var n=0
                while(n<buf.size) {
                    val count=input.read(buf,n,buf.size-n)
                    if(count<=0) break
                    n+=count
                }
                if(n==0) break
                digest.update(buf,0,n)
                val block=if(n==buf.size) buf else buf.copyOf(n)
                val hash=MessageDigest.getInstance("SHA-256").digest(block).b64()
                val i=parts.length()
                progress.value="Subiendo · bloque ${i+1}"
                val id=if(resume?.optString(i)==hash) previous!!.getJSONArray("parts").getLong(i)
                    else push(block,Rules.part(token,i))
                parts.put(id)
                checks.put(hash)
                size+=n
                store.put(stamp,json("checks" to checks,"uid" to token,"parts" to parts).toString())
            }
        }
        val hash=digest.digest().b64()
        commit(json("name" to name,"folder" to folder,"size" to size,"uid" to token,"parts" to parts,
            "sha" to hash,"mime" to (cr.getType(uri) ?: "application/octet-stream")))
        store.remove(stamp)
    }
    suspend fun download(e:Entry,uri:Uri) {
        check(entries.value.any { it.id==e.id && it.uid==e.uid }) { "Selecciona el destino original." }
        td.verifyDestination()
        val digest=MessageDigest.getInstance("SHA-256")
        val cr=ctx.contentResolver
        var size=0L
        try {
            requireNotNull(cr.openOutputStream(uri,"wt")).use { output ->
                for(i in 0 until e.parts.length()) {
                    checkpoint()
                    progress.value="Descargando · ${i+1} de ${e.parts.length()}"
                    val tag=Rules.part(e.uid,i)
                    val encrypted=td.read(td.message(e.parts.getLong(i)),tag)
                    val block=Engine.transform(key,encrypted,tag.toByteArray(),true)
                    digest.update(block)
                    output.write(block)
                    size+=block.size
                }
            }
            check(size==e.size && digest.digest().b64()==e.hash) { "Fallo de integridad SHA-256" }
        } catch(t:Throwable) {
            runCatching { cr.openOutputStream(uri,"wt")?.close() }
            throw t
        }
    }
    suspend fun delete(e:Entry) {
        td.verifyDestination()
        check(entries.value.any { it.id==e.id && it.uid==e.uid })
        val actual=td.read(td.message(e.id),INDEX)
        val verified=JSONObject(Engine.transform(key,actual,INDEX.toByteArray(),true).decodeToString())
        check(verified.getString("uid")==e.uid && verified.getJSONArray("parts").toString()==e.parts.toString())
        val ids=mutableListOf<Long>()
        for(i in 0 until e.parts.length()) {
            val id=e.parts.getLong(i)
            val c=try { td.message(id).getJSONObject("content") } catch(_:MessageMissing) { continue }
            require(c.optJSONObject("caption")?.optString("text")==Rules.part(e.uid,i))
            ids.add(id)
        }
        ids.add(e.id)
        ids.chunked(100).forEach {
            td.call(obj("deleteMessages","chat_id" to td.owner,"message_ids" to JSONArray(it),"revoke" to true))
        }
        save(entries.value-e)
    }
}
