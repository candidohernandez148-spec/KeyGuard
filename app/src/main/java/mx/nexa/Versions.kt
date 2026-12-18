package mx.nexa

import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.*

internal const val DELTA="NX1/backup3"
internal data class IndexVersion(val id:Long,val time:Long,val incremental:Boolean,val chat:Long,val account:Long)
private fun checksum(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).b64()

internal suspend fun Vault.versions():List<IndexVersion> {
    val account=td.saved
    val chat=td.owner
    td.verifyDestination()
    val found=linkedMapOf<Long,IndexVersion>()
    Reliability.scan<JSONObject>(fetch={cursor->
        check(account==td.saved && chat==td.owner)
        checkpoint()
        val page=td.call(obj("getChatHistory","chat_id" to chat,"from_message_id" to cursor,"limit" to 100,"offset" to 0,"only_local" to false)).getJSONArray("messages")
        List(page.length()){page.getJSONObject(it)}
    },id={it.getLong("id")}) { msg->
        val tag=msg.optJSONObject("content")?.optJSONObject("caption")?.optString("text")
        if((tag==DELTA || tag=="NX1/backup2") && msg.isNull("sending_state") && msg.optLong("chat_id",chat)==chat) {
            val id=msg.getLong("id")
            found[id]=IndexVersion(id,msg.optLong("date")*1000,tag==DELTA,chat,account)
            progress.value="Versiones encontradas · ${found.size}"
        }
    }
    return found.values.toList()
}

private suspend fun Vault.readSegment(part:JSONObject,secret:ByteArray):ByteArray {
    val tag=part.getString("tag")
    require(tag.startsWith("$DELTA/"))
    val bytes=Reliability.read { td.read(td.message(part.getLong("id")),tag) }
    val plain=Engine.transform(secret,bytes,tag.toByteArray(),true)
    require(checksum(plain)==part.getString("sha"))
    return plain
}

// Each manifest references all required blocks directly, without a chain of parent versions.
suspend fun Vault.incrementalSnapshot() {
    val account=td.saved
    val chat=td.owner
    td.verifyDestination()
    val secret=requireNotNull(store.read("key")).bytes()
    val rows=entries.value
    require(rows.isNotEmpty()) { "La biblioteca está vacía." }
    val cacheKey=scopeName("segment-index")
    val previous=JSONObject(store.read(cacheKey) ?: "{}")
    val fresh=JSONObject()
    val segments=JSONArray()
    var reused=0
    val uid=UUID.randomUUID().toString()
    val groups=rows.groupBy { it.id ushr 29 }.toSortedMap()
    suspend fun send(page:List<Entry>) {
        checkpoint()
        check(account==td.saved && chat==td.owner)
        val bytes=JSONArray(page.map {json("id" to it.id,"entry" to it.meta)}).toString().toByteArray()
        if(bytes.size>4194304 && page.size>1) {
            send(page.take(page.size/2));send(page.drop(page.size/2))
            return
        }
        val hash=checksum(bytes)
        val old=previous.optJSONObject(hash)
        val valid=if(old==null) false else try { readSegment(old,secret).contentEquals(bytes) }
            catch(_:MessageMissing) { false } catch(_:SecurityException) { false } catch(_:IllegalArgumentException) { false }
        val part=if(valid) { reused++;requireNotNull(old) } else {
            val tag="$DELTA/$uid/${segments.length()}"
            val row=json("tag" to tag,"sha" to hash,"id" to push(bytes,tag))
            check(readSegment(row,secret).contentEquals(bytes))
            row
        }
        fresh.put(hash,part)
        segments.put(part)
        progress.value="Índice · ${segments.length()} bloques · $reused reutilizados"
    }
    for(group in groups.values) for(page in group.sortedBy {it.id}.chunked(256)) send(page)
    check(account==td.saved && chat==td.owner)
    val manifest=json("account" to account,"chat" to chat,"uid" to uid,"count" to rows.size,"segments" to segments,"covers" to portableCovers())
    val plain=manifest.toString().toByteArray()
    val id=push(plain,DELTA)
    val copy=td.read(td.message(id),DELTA)
    check(Engine.transform(secret,copy,DELTA.toByteArray(),true).contentEquals(plain))
    check(account==td.saved && chat==td.owner)
    store.put(cacheKey,fresh.toString())
    store.put(scopeName("snapshot-at"),System.currentTimeMillis().toString())
    store.remove(scopeName("dirty"))
    report.value="Índice verificado · ${rows.size} registros · $reused bloques reutilizados"
}

internal suspend fun Vault.readVersion(meta:JSONObject,secret:ByteArray,account:Long,chat:Long):List<Entry> {
    require(meta.getLong("account")==account && meta.getLong("chat")==chat)
    val parts=meta.getJSONArray("segments")
    val count=meta.getInt("count")
    require(count in 1..500000 && parts.length() in 1..count)
    val rows=linkedMapOf<Long,Entry>()
    for(i in 0 until parts.length()) {
        checkpoint()
        check(account==td.saved && chat==td.owner)
        val page=JSONArray(readSegment(parts.getJSONObject(i),secret).decodeToString())
        require(page.length() in 1..256)
        for(n in 0 until page.length()) {
            val row=page.getJSONObject(n)
            val id=row.getLong("id")
            require(id>0 && id !in rows && rows.size<count)
            rows[id]=Entry(id,row.getJSONObject("entry"))
        }
    }
    require(rows.size==count)
    return rows.values.toList()
}
