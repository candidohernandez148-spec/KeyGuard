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
        val manifest=json("parts" to ids,"uid" to uid,"size" to tmp.length(),"covers" to portableCovers())
        val id=push(manifest.toString().toByteArray(),SNAP)
        val secret=requireNotNull(store.read("key")).bytes()
        val copy=Engine.transform(secret,td.read(td.message(id),SNAP),SNAP.toByteArray(),true)
        check(JSONObject(copy.decodeToString()).getString("uid")==uid)
        val digest=MessageDigest.getInstance("SHA-256")
        for(i in 0 until ids.length()) {
            val tag="$SNAP/$uid/$i"
            digest.update(Engine.transform(secret,td.read(td.message(ids.getLong(i)),tag),tag.toByteArray(),true))
        }
        check(digest.digest().b64()==ctx.hashLocal(Uri.fromFile(tmp)))
        store.put(scopeName("snapshot-at"),System.currentTimeMillis().toString())
        store.remove(scopeName("dirty"))
        report.value="Índice guardado en Telegram · ${rows.size} registros"
    } finally { tmp.delete() }
}
suspend fun Vault.fromSnapshot() {
    td.verifyDestination()
    var cursor=0L
    val secret=requireNotNull(store.read("key")).bytes()
    while(true) {
        val page=td.call(obj("getChatHistory","chat_id" to td.owner,"from_message_id" to cursor,"offset" to 0,"limit" to 100,"only_local" to false)).getJSONArray("messages")
        check(page.length()>0) { "No se encontró una copia del índice." }
        for(n in 0 until page.length()) {
            val msg=page.getJSONObject(n)
            if(msg.optJSONObject("content")?.optJSONObject("caption")?.optString("text")!=SNAP) continue
            val meta=JSONObject(Engine.transform(secret,td.read(msg,SNAP),SNAP.toByteArray(),true).decodeToString())
            val ids=meta.getJSONArray("parts")
            require(ids.length() in 1..1024)
            val tmp=File.createTempFile("recover-",".nxi",ctx.cacheDir)
            try {
                tmp.outputStream().use { dst->
                    for(i in 0 until ids.length()) {
                        val tag="$SNAP/${meta.getString("uid")}/$i"
                        dst.write(Engine.transform(secret,td.read(td.message(ids.getLong(i)),tag),tag.toByteArray(),true))
                    }
                }
                check(tmp.length()==meta.getLong("size"))
                val rows=database.restore(Uri.fromFile(tmp),td.saved,td.owner,secret)
                val known=entries.value.map { it.id }.toHashSet()
                val recovered=mutableListOf<Entry>()
                for(row in rows) if(row.id !in known) {
                    try {
                        val raw=td.read(td.message(row.id),"NX1/index")
                        val verified=Entry(row.id,JSONObject(Engine.transform(secret,raw,"NX1/index".toByteArray(),true).decodeToString()))
                        if(verified.uid==row.uid) recovered.add(verified)
                    } catch(_:MessageMissing) { continue }
                }
                save((entries.value+recovered).sortedByDescending { it.id })
                restoreCovers(meta.optJSONObject("covers"))
                report.value="Índice recuperado · ${recovered.size} entradas comprobadas"
                return
            } finally {tmp.delete()}
        }
        val next=page.getJSONObject(page.length()-1).getLong("id")
        check(next>0 && (cursor==0L || next<cursor)) { "Historial incompleto" }
        cursor=next
    }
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
