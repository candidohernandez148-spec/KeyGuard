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
    val mime=meta.optString("mime","application/octet-stream")
    val date=meta.optLong("date")
    val source=meta.optString("source")
    val privateItem=meta.optBoolean("private")
    val trashed=meta.optLong("trash")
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
    private fun thumbFile(uid:String)=File(ctx.noBackupFilesDir,"thumb-"+MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()).b64().replace('/','_'))
    private fun unpack(id:Long,meta:JSONObject):Entry {
        val thumbnail=meta.remove("thumb") as? String
        val e=Entry(id,meta)
        if(!thumbnail.isNullOrEmpty()) runCatching {
            thumbFile(e.uid).writeBytes(Engine.transform(key,thumbnail.bytes(),("preview/"+e.uid).toByteArray(),false))
        }
        return e
    }
    fun thumbnail(e:Entry):ByteArray?=runCatching {
        Engine.transform(key,thumbFile(e.uid).readBytes(),("preview/"+e.uid).toByteArray(),true)
    }.getOrNull()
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
            val version=msg.optLong("edit_date")
            val fileKey=c.optJSONObject("document")?.optJSONObject("document")?.optJSONObject("remote")?.optString("unique_id").orEmpty()
            if(local!=null && local.meta.optLong("_edit",-1)==version && fileKey.isNotEmpty() &&
                local.meta.optString("_remote")==fileKey) { recovered[id]=local; return@visit }
            checkpoint()
            try {
                val raw=td.read(msg,INDEX)
                val plain=Engine.transform(secret,raw,INDEX.toByteArray(),true)
                val meta=JSONObject(plain.decodeToString()).put("_edit",version).put("_remote",fileKey)
                if(!meta.has("date")) meta.put("date",msg.optLong("date")*1000L)
                recovered[id]=unpack(id,meta)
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
        for(item in recovered.values) {
            val prior=known[item.id]
            if(item.trashed>0 && (prior==null || prior.trashed!=item.trashed)) rememberRemoval(item,item.trashed)
            else if(item.trashed==0L && prior!=null && prior.trashed>0) allowAgain(item.hash,item.size)
        }
        save(merged.values.toList())
        if(complete && skipped==0) {
            val now=System.currentTimeMillis()
            for(item in recovered.values.filter { GalleryRules.expired(it.trashed,now) }) {
                checkpoint()
                delete(item)
            }
        }
    }
    private suspend fun push(bytes:ByteArray,tag:String,replace:Long?=null):Long {
        val file=File.createTempFile("nx-", ".bin",ctx.cacheDir)
        try {
            file.writeBytes(Engine.transform(key,bytes,tag.toByteArray(),false))
            return td.send(file,tag,replace)
        } finally { file.delete() }
    }
    private suspend fun commit(meta:JSONObject) {
        val id=push(meta.toString().toByteArray(),INDEX)
        save(listOf(unpack(id,meta))+entries.value)
    }
    // This encrypted, per-destination ledger outlives the 30-day cloud trash.
    private val exclusionsKey get()=CloudRemoval.exclusionKey(td.saved,td.owner)
    private fun exclusions()=JSONObject(store.read(exclusionsKey) ?: "{}")
    private fun rememberRemoval(e:Entry,at:Long) {
        val records=exclusions()
        val group=records.optJSONObject(e.size.toString()) ?: JSONObject()
        group.put(e.hash,maxOf(at,group.optLong(e.hash)))
        records.put(e.size.toString(),group)
        store.put(exclusionsKey,records.toString())
    }
    private fun allowAgain(hash:String,size:Long) {
        val records=exclusions()
        val group=records.optJSONObject(size.toString()) ?: return
        if(!group.has(hash)) return
        group.remove(hash)
        if(group.length()==0) records.remove(size.toString())
        store.put(exclusionsKey,records.toString())
    }
    suspend fun upload(uri:Uri,folder:String,source:String="",date:Long=0L,manualAt:Long=0L) {
        val cr=ctx.contentResolver
        val details=cr.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0) to (if(it.isNull(1)) -1L else it.getLong(1)) else null
        }
        val name=details?.first ?: "Archivo"
        val length=details?.second ?: -1L
        val trash=entries.value.filter { it.trashed>0 && (length<0 || length==it.size) }
        val records=exclusions()
        val group=records.optJSONObject(length.toString())
        if(trash.isNotEmpty() || group!=null || (length<0 && records.length()>0)) {
            val fingerprint=ctx.hashLocal(uri)
            if(trash.any { it.hash==fingerprint }) {
                if(manualAt>0) error("Ya está en la papelera. Usa Restaurar antes de respaldar.")
                return
            }
            val whenRemoved=if(length>=0) group?.optLong(fingerprint) ?: 0L else
                records.keys().asSequence().map { records.getJSONObject(it).optLong(fingerprint) }.maxOrNull() ?: 0L
            if(CloudRemoval.blocked(whenRemoved,manualAt)) return
        }
        if(source.isNotBlank() && entries.value.any { it.source==source && it.trashed==0L }) return
        td.verifyDestination()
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
        val mime=cr.getType(uri) ?: "application/octet-stream"
        val meta=json("name" to name,"folder" to folder,"size" to size,"uid" to token,"parts" to parts,
            "sha" to hash,"mime" to mime,"source" to source,"date" to (date.takeIf { it>0 } ?: System.currentTimeMillis()))
        if(GalleryRules.media(mime)) ctx.thumbnail(uri)?.let { meta.put("thumb",it) }
        commit(meta)
        if(manualAt>0) allowAgain(hash,size)
        store.remove(stamp)
    }
    private suspend fun current(e:Entry):JSONObject {
        check(entries.value.any { it.id==e.id && it.uid==e.uid }) { "Selecciona el destino original." }
        td.verifyDestination()
        val raw=td.read(td.message(e.id),INDEX)
        val fresh=JSONObject(Engine.transform(key,raw,INDEX.toByteArray(),true).decodeToString())
        check(fresh.getString("uid")==e.uid && fresh.getString("sha")==e.hash &&
            fresh.getJSONArray("parts").toString()==e.parts.toString() &&
            fresh.optString("rev")==e.meta.optString("rev")) { "El archivo cambió. Sincroniza primero." }
        return fresh
    }
    suspend fun edit(e:Entry,name:String=e.name,folder:String=e.folder,hidden:Boolean=e.privateItem,trash:Long=e.trashed) {
        val meta=current(e)
        meta.put("name",Rules.safeName(name)).put("folder",folder.trim().take(100)).put("private",hidden)
            .put("trash",trash).put("rev",UUID.randomUUID().toString()).put("date",e.date)
        push(meta.toString().toByteArray(),INDEX,e.id)
        if(trash>0) rememberRemoval(e,trash)
        else if(e.trashed>0) allowAgain(e.hash,e.size)
        val updated=unpack(e.id,meta)
        save(entries.value.map { if(it.id==e.id) updated else it })
    }
    private suspend fun stream(e:Entry,output:java.io.OutputStream?):String {
        val digest=MessageDigest.getInstance("SHA-256")
        var size=0L
        val secret=key
        for(i in 0 until e.parts.length()) {
            checkpoint()
            progress.value="Verificando · ${i+1} de ${e.parts.length()}"
            val tag=Rules.part(e.uid,i)
            val encrypted=td.read(td.message(e.parts.getLong(i)),tag)
            val block=Engine.transform(secret,encrypted,tag.toByteArray(),true)
            digest.update(block)
            output?.write(block)
            size+=block.size
        }
        val hash=digest.digest().b64()
        check(size==e.size && hash==e.hash) { "Fallo de integridad SHA-256" }
        return hash
    }
    suspend fun confirmLocal(e:Entry,item:LocalMedia) {
        require(e.source==item.stamp && e.size==item.size)
        val meta=current(e)
        val remote=stream(e,null)
        check(GalleryRules.mayRemove(ctx.hashLocal(item.uri),remote,meta.getString("sha"),meta.optLong("trash")!=0L)) {
            "La copia no coincide. Se conserva el original."
        }
    }
    suspend fun preview(e:Entry,file:File) {
        current(e)
        file.outputStream().use { stream(e,it) }
    }
    suspend fun download(e:Entry,uri:Uri) {
        current(e)
        val cr=ctx.contentResolver
        val out=requireNotNull(cr.openOutputStream(uri,"wt"))
        try { out.use { stream(e,it) } }
        catch(t:Throwable) {
            runCatching { cr.openOutputStream(uri,"wt")?.close() }
            throw t
        }
    }
    suspend fun delete(e:Entry) {
        val verified=current(e)
        check(e.trashed>0 && verified.optLong("trash")==e.trashed) { "Primero mueve el archivo a la papelera." }
        rememberRemoval(e,e.trashed)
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
        save(entries.value.filterNot { it.id==e.id })
        thumbFile(e.uid).delete()
    }
}
