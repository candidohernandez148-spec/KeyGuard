package mx.nexa

import android.net.Uri
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.time.LocalDate
import java.security.MessageDigest

fun Vault.recordUsage(list:List<Entry>) {
    val key=scopeName("usage")
    runCatching {
        val rows=JSONObject(store.read(key) ?: "{}")
        val today=LocalDate.now().toString()
        val total=list.sumOf { it.size }
        if(rows.optLong(today,-1)!=total) {
            rows.put(today,total)
            rows.keys().asSequence().toList().sortedDescending().drop(90).forEach { rows.remove(it) }
            store.put(key,rows.toString())
        }
    }
}

private const val SNAP="NX1/backup2"
suspend fun Vault.snapshot() {
    td.verifyDestination()
    val rows=entries.value
    check(rows.isNotEmpty()) { "La biblioteca está vacía." }
    val tmp=File.createTempFile("snapshot-",".nxi",ctx.cacheDir)
    try {
        export(Uri.fromFile(tmp))
        val ids=JSONArray()
        val uid=java.util.UUID.randomUUID().toString()
        tmp.inputStream().buffered().use { src->
            val buf=ByteArray(4194304)
            while(true) {
                currentCoroutineContext().ensureActive()
                val n=src.read(buf)
                if(n<=0) break
                progress.value="Guardando índice · Parte ${ids.length()+1}"
                ids.put(push(buf.copyOf(n),"$SNAP/$uid/${ids.length()}"))
            }
        }
        val manifest=json("account" to td.saved,"chat" to td.owner,"sha" to ctx.hashLocal(Uri.fromFile(tmp)),"parts" to ids,"uid" to uid,"size" to tmp.length(),"covers" to portableCovers())
        val id=push(manifest.toString().toByteArray(),SNAP)
        val secret=requireNotNull(store.read("key")).bytes()
        val copy=Engine.transform(secret,td.read(td.message(id),SNAP),SNAP.toByteArray(),true)
        check(JSONObject(copy.decodeToString()).getString("uid")==uid)
        val digest=MessageDigest.getInstance("SHA-256")
        for(i in 0 until ids.length()) {
            val tag="$SNAP/$uid/$i"
            digest.update(Engine.transform(secret,td.read(td.message(ids.getLong(i)),tag),tag.toByteArray(),true))
        }
        check(digest.digest().b64()==manifest.getString("sha"))
        store.put(scopeName("snapshot-at"),System.currentTimeMillis().toString())
        store.remove(scopeName("dirty"))
        report.value="Índice guardado en Telegram · ${rows.size} registros"
    } finally { tmp.delete() }
}
private data class SnapshotIndex(val files:List<Entry>,val covers:JSONObject?,val discarded:Int)

// A snapshot is only a list of candidates, never authority to revive a removed file.
private suspend fun Vault.validSnapshot(account:Long,chat:Long,secret:ByteArray,selected:Long?):SnapshotIndex {
    var cursor=0L
    var discarded=0
    val seen=hashSetOf<Long>()
    fun guard() { check(td.saved==account && td.owner==chat) { "El destino cambió." } }
    suspend fun page():JSONArray=Reliability.read {
        guard()
        if(selected!=null) return@read JSONArray().put(td.message(selected))
        td.call(obj("getChatHistory","chat_id" to chat,"from_message_id" to cursor,
            "offset" to 0,"limit" to 100,"only_local" to false)).getJSONArray("messages")
    }
    while(true) {
        var rows=page()
        if(rows.length()==0) { delay(600);rows=page() }
        check(rows.length()>0) {
            if(discarded>0) "No se encontró una copia válida para esta cuenta, destino y clave. Se conserva el índice local."
            else "No hay copias del índice disponibles. Prueba Recuperar todos los índices."
        }
        for(n in 0 until rows.length()) {
            currentCoroutineContext().ensureActive()
            guard()
            val msg=rows.getJSONObject(n)
            val kind=msg.optJSONObject("content")?.optJSONObject("caption")?.optString("text").orEmpty()
            if(kind !in listOf(SNAP,DELTA) ||
                msg.optLong("chat_id",chat)!=chat || !msg.isNull("sending_state") || !seen.add(msg.getLong("id"))) continue
            val tmp=File.createTempFile("recover-",".nxi",ctx.cacheDir)
            try {
                val raw=Reliability.read { td.read(msg,kind) }
                val meta=JSONObject(Engine.transform(secret,raw,kind.toByteArray(),true).decodeToString())
                if(kind==DELTA) return SnapshotIndex(readVersion(meta,secret,account,chat),meta.optJSONObject("covers"),discarded)
                require(meta.optLong("account",account)==account && meta.optLong("chat",chat)==chat)
                val ids=meta.getJSONArray("parts")
                val size=meta.getLong("size")
                require(ids.length() in 1..1024 && size in 1L..ids.length()*4194304L)
                val digest=MessageDigest.getInstance("SHA-256")
                var total=0L
                tmp.outputStream().use { dst->
                    for(i in 0 until ids.length()) {
                        guard()
                        progress.value="Leyendo copia · Parte ${i+1} de ${ids.length()}"
                        val tag="$SNAP/${meta.getString("uid")}/$i"
                        val bytes=Reliability.read { guard();td.read(td.message(ids.getLong(i)),tag) }
                        val part=Engine.transform(secret,bytes,tag.toByteArray(),true)
                        total+=part.size
                        require(total<=size)
                        digest.update(part)
                        dst.write(part)
                    }
                }
                require(total==size && (!meta.has("sha") || digest.digest().b64()==meta.getString("sha")))
                val files=database.restore(Uri.fromFile(tmp),account,chat,secret)
                require(files.isNotEmpty() && files.all { it.id>0 } && files.distinctBy { it.id }.size==files.size)
                return SnapshotIndex(files,meta.optJSONObject("covers"),discarded)
            } catch(e:Exception) {
                guard()
                when(e) {
                    is CancellationException,is TelegramFailure -> throw e
                    is SecurityException,is JSONException,is IllegalArgumentException,is MessageMissing,
                    is java.io.EOFException,is java.io.UTFDataFormatException -> discarded++
                    else -> throw e
                }
            } finally { tmp.delete() }
        }
        check(selected==null) { "No se pudo validar esta versión. Prueba otra fecha." }
        val next=rows.getJSONObject(rows.length()-1).getLong("id")
        check(next>0 && (cursor==0L || next<cursor)) { "Historial incompleto. Reintenta al recuperar la conexión." }
        cursor=next
    }
}

suspend fun Vault.fromSnapshot(selected:Long?=null) {
    val account=td.saved
    val chat=td.owner
    val secret=requireNotNull(store.read("key")).bytes()
    fun guard() { check(account>0 && account==td.saved && chat!=0L && chat==td.owner) }
    guard()
    Reliability.read { td.verifyDestination() }
    val backup=validSnapshot(account,chat,secret,selected)
    val known=entries.value.map { it.id }.toHashSet()
    val recovered=mutableListOf<Entry>()
    var missing=0
    var invalid=0
    for((i,row) in backup.files.withIndex()) {
        if(row.id in known) continue
        currentCoroutineContext().ensureActive()
        guard()
        progress.value="Comprobando mensajes · ${i+1} de ${backup.files.size}"
        try {
            val msg=Reliability.read { guard();td.message(row.id) }
            require(msg.getLong("id")==row.id && msg.optLong("chat_id",chat)==chat && msg.isNull("sending_state"))
            val raw=Reliability.read { td.read(msg,"NX1/index") }
            val meta=JSONObject(Engine.transform(secret,raw,"NX1/index".toByteArray(),true).decodeToString())
            require(meta.getString("uid")==row.uid && meta.getString("sha")==row.hash)
            if(!meta.has("date")) meta.put("date",msg.optLong("date")*1000L)
            recovered.add(unpack(row.id,meta))
        } catch(_:MessageMissing) { missing++ }
          catch(_:SecurityException) { invalid++ }
          catch(_:JSONException) { invalid++ }
          catch(_:IllegalArgumentException) { invalid++ }
    }
    currentCoroutineContext().ensureActive()
    guard()
    check(secret.contentEquals(store.read("key")?.bytes()))
    store.put("rebuild-$account-$chat","yes")
    if(recovered.isNotEmpty()) save((entries.value+recovered).sortedByDescending { it.id })
    restoreCovers(backup.covers)
    report.value="Índice · ${recovered.size} incorporadas · $missing ausentes · $invalid sin validar"+
        if(backup.discarded>0) " · Se usó una copia anterior" else ""
}

suspend fun Vault.repair(e:Entry,uri:Uri) {
    require(!e.privateItem && e.trashed==0L)
    check(ctx.hashLocal(uri)==e.hash) { "El original no coincide con la copia." }
    val meta=current(e)
    val parts=JSONArray(e.parts.toString())
    val digest=MessageDigest.getInstance("SHA-256")
    var changed=0
    requireNotNull(ctx.contentResolver.openInputStream(uri)).use { input->
        for(i in 0 until parts.length()) {
            currentCoroutineContext().ensureActive()
            val bytes=ByteArray(minOf(e.chunk.toLong(),e.size-i*e.chunk.toLong()).toInt())
            java.io.DataInputStream(input).readFully(bytes)
            digest.update(bytes)
            val same=try { block(e,i,true).contentEquals(bytes) }
                catch(_:MessageMissing) {false} catch(_:SecurityException) {false} catch(_:IllegalArgumentException) {false}
            if(!same) { parts.put(i,push(bytes,Rules.part(e.uid,i)));changed++ }
        }
        check(input.read()==-1 && digest.digest().b64()==e.hash)
    }
    if(changed>0) {
        current(e)
        meta.put("parts",parts).put("rev",java.util.UUID.randomUUID().toString())
        push(meta.toString().toByteArray(),"NX1/index",e.id)
        save(entries.value.map { if(it.id==e.id) Entry(e.id,meta) else it })
    }
    report.value="Bloques reparados · $changed"
}
