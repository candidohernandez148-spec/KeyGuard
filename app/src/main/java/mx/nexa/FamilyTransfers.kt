package mx.nexa

import android.content.Context
import android.net.Uri
import androidx.work.*
import java.util.UUID
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.*

internal fun FamilyLibrary.foldersKey()="family-folders-$account-"+view.value.chat
internal fun FamilyLibrary.folders()=JSONObject(store.read(foldersKey()) ?: "{}")
internal fun FamilyLibrary.schedule(ids:Set<String>,recent:Boolean,wifi:Boolean) {
    val v=view.value
    require(v.account==account && v.ready)
    val wm=WorkManager.getInstance(app)
    val key=foldersKey()
    val setting=json("ids" to JSONArray(ids.toList()),"after" to if(recent) System.currentTimeMillis() else 0L,
        "wifi" to wifi,"nonce" to UUID.randomUUID().toString())
    store.put(key,setting.toString())
    wm.cancelUniqueWork(key)
    if(ids.isEmpty()) return
    val request=PeriodicWorkRequestBuilder<FamilyWorker>(6,TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(if(wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
        .setInputData(workDataOf("account" to account,"chat" to v.chat,"stamp" to setting.getString("nonce"))).build()
    wm.enqueueUniquePeriodicWork(key,ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,request)
}

class FamilyWorker(ctx:Context,p:WorkerParameters):CoroutineWorker(ctx,p) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val app=applicationContext as Drive
        val user=inputData.getLong("account",0L)
        val chat=inputData.getLong("chat",0L)
        val stamp=inputData.getString("stamp")
        try {
            if(withTimeoutOrNull(60000) { app.ready.first { it } }!=true) return@withContext Result.retry()
            if(user!=app.td.saved || !app.family.exists()) return@withContext Result.success()
            app.family.run {
                val (channel,_)=sync()
                if(channel.chat!=chat || channel.account!=user) return@run
                val config=folders()
                if(stamp!=config.optString("nonce")) return@run
                require(app.canReadGallery()) { "Permite acceso a las carpetas compartidas" }
                val a=config.getJSONArray("ids")
                val selected=List(a.length()){a.getString(it)}.toSet()
                val pending=BackupPolicy.order(app.listDeviceMedia().filter { it.folderId in selected && it.date>=config.getLong("after") })
                for(row in pending) {
                    val seen=foldersKey()+"/"+row.stamp
                    if(store.read(seen)!=null) continue
                    ensureActive()
                    val guard={check(folders().optString("nonce")==stamp && app.canReadGallery() &&
                        (!config.optBoolean("wifi") || !app.vault.blocks.metered)) { "Respaldo pausado" }}
                    guard()
                    publish(row.uri,row.name,row.mime,row.album,row.date,row.size,guard=guard)
                    store.put(seen,"ok")
                }
            }
            Result.success()
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { if(runAttemptCount<3) Result.retry() else Result.failure() }
    }
}

internal const val PIECE=4*1024*1024
internal fun part(uid:String,i:Int)="NF1/file/$uid/$i"

internal suspend fun FamilyLibrary.publish(uri:Uri,title:String,mime:String,folder:String,date:Long,size:Long,
    expected:String?=null,thumb:String?=null,guard:()->Unit={}) {
    require(GalleryRules.media(mime))
    val (channel,ledger)=sync()
    require(view.value.write) { "El propietario debe darte permiso de publicación en Telegram" }
    guard()
    val digest=app.hashLocal(uri)
    check(expected==null || expected==digest)
    if(ledger.files.values.any { it.hash==digest }) {status.value="Ya se encuentra en la biblioteca o en la papelera";return}
    val stamp="family-partial-$account-"+ledger.scope+"-"+digest
    val resume=store.read(stamp)?.let {JSONObject(it)}?.takeIf {it.getLong("version")==ledger.version}
        ?: json("version" to ledger.version,"uid" to UUID.randomUUID().toString(),"key" to randomKey().b64(),"parts" to JSONArray())
    val uid=resume.getString("uid")
    val key=resume.getString("key").bytes()
    val parts=resume.getJSONArray("parts")
    val checkHash=MessageDigest.getInstance("SHA-256")
    val began=android.os.SystemClock.elapsedRealtime()
    var length=0L
    var index=0
    requireNotNull(app.contentResolver.openInputStream(uri)).use {input->
        val buffer=ByteArray(PIECE)
        while(true) {
            currentCoroutineContext().ensureActive()
            guard()
            var n=0
            while(n<PIECE) {
                val count=input.read(buffer,n,PIECE-n)
                if(count<0) break
                n+=count
            }
            if(n==0) break
            val tag=part(uid,index)
            val data=buffer.copyOf(n)
            checkHash.update(data)
            length+=n
            val rate=TransferTools.rate(length-n,android.os.SystemClock.elapsedRealtime()-began)
            status.value="Subiendo · bloque "+(index+1)+" · "+BackupPolicy.remaining(length-n,size,rate)
            val existing=parts.optLong(index)
            val started=android.os.SystemClock.elapsedRealtime()
            val id=if(existing!=0L) existing else {
                val id=channel.post(tag,FamilyKeys.cipher(key,data,ledger.scope+tag))
                parts.put(id)
                store.put(stamp,resume.toString())
                id
            }
            if(existing!=0L || expected!=null || store.read("verify-upload")=="yes") {
                val recovered=FamilyKeys.cipher(key,channel.read(id,tag),ledger.scope+tag,true)
                check(recovered.contentEquals(data)) { "Bloque incompleto. Se conserva el original." }
            }
            app.vault.blocks.throttle(n.toLong(),started)
            index++
        }
    }
    check(length>0 && (size<=0 || length==size) && index==parts.length() && checkHash.digest().b64()==digest)
    val body=json("op" to "add","uid" to uid,"title" to Rules.safeName(title),"mime" to mime,
        "folder" to folder.take(100),"date" to date,"size" to length,"hash" to digest,"parts" to parts,"key" to key.b64())
    if(mime.startsWith("video/")) runCatching {
        app.contentResolver.query(uri,arrayOf("duration"),null,null,null)?.use {
            if(it.moveToFirst()) body.put("duration",it.getLong(0))
        }
    }
    (thumb ?: app.thumbnail(uri))?.let {body.put("thumb",it)}
    val (_,latest)=sync()
    guard()
    check(latest.version==ledger.version && latest.scope==ledger.scope && view.value.write) { "Acceso modificado. Reintenta." }
    if(latest.files.values.none {it.hash==digest}) channel.post(EVENT,latest.event(body))
    val (_,verified)=sync()
    check(verified.files.values.any { it.hash==digest }) { "Pendiente de confirmar en Telegram" }
    store.remove(stamp)
    status.value="Respaldo verificado"
}

internal suspend fun FamilyLibrary.fetch(item:SharedItem,file:File) {
    val (channel,ledger)=sync()
    val actual=requireNotNull(ledger.files[item.uid])
    require(actual.hash==item.hash && actual.trash==0L)
    val key=actual.meta.getString("key").bytes()
    val ids=actual.meta.getJSONArray("parts")
    val digest=MessageDigest.getInstance("SHA-256")
    file.outputStream().use { out->
        for(i in 0 until ids.length()) {
            val tag=part(item.uid,i)
            val started=android.os.SystemClock.elapsedRealtime()
            val data=FamilyKeys.cipher(key,channel.read(ids.getLong(i),tag),ledger.scope+tag,true)
            app.vault.blocks.throttle(data.size.toLong(),started)
            digest.update(data)
            out.write(data)
        }
    }
    check(file.length()==actual.meta.getLong("size") && digest.digest().b64()==actual.hash) { "Fallo de integridad" }
}
internal suspend fun FamilyLibrary.trash(selection:List<SharedItem>,restore:Boolean) {
    val (channel,ledger)=sync()
    require(view.value.write)
    val targets=selection.map { row->
        val actual=requireNotNull(ledger.files[row.uid])
        require(row.revision==actual.revision && (actual.trash>0)==restore && FamilyPolicy.mayRemove(ledger.owner,ledger.writable,actual.author==account,ledger.noRemoval))
        actual
    }
    for(row in targets) {
        val time=if(restore) 0L else System.currentTimeMillis()
        channel.post(EVENT,ledger.event(json("op" to "trash","uid" to row.uid,"prev" to row.revision,"trash" to time)))
    }
    val (_,latest)=sync()
    check(targets.all { (latest.files[it.uid]!!.trash==0L)==restore }) { "Hay cambios simultáneos. Revisa la papelera." }
}
internal suspend fun FamilyLibrary.migrate(rows:List<Entry>) {
    val (channel,ledger)=sync()
    require(ledger.owner && app.td.owner==channel.chat)
    app.vault.runTask("Copiar a biblioteca compartida") {
        for(e in rows) {
            channel.guard()
            check(app.td.owner==channel.chat && !e.privateItem && e.trashed==0L && GalleryRules.media(e.mime))
            if(view.value.items.any { it.hash==e.hash }) continue
            val file=File.createTempFile("import-",".bin",File(app.cacheDir,"view").apply {mkdirs()})
            try {
                app.vault.photoPreview(e,file,channel.chat)
                publish(Uri.fromFile(file),e.name,e.mime,e.folder,e.date,e.size,e.hash,app.vault.thumbnail(e)?.b64()) {
                    check(app.td.owner==channel.chat)
                }
            } finally { file.delete() }
        }
    }
    status.value="Importación terminada. Los originales siguen en tu biblioteca personal."
}

// Mark first, then remove only verified NF1 blocks. A failed purge can resume.
internal suspend fun FamilyLibrary.purge(selection:List<SharedItem>) {
    val (channel,ledger)=sync(true)
    require(ledger.owner)
    for(selected in selection) {
        val row=requireNotNull(ledger.files[selected.uid])
        require(row.revision==selected.revision && row.trash>0 && !row.purged)
        channel.post(EVENT,ledger.event(json("op" to "purge","uid" to row.uid,"prev" to row.revision)))
    }
    val (_,confirmed)=sync()
    require(selection.all { confirmed.files[it.uid]?.purged==true })
    val live=mutableSetOf<Long>()
    for(row in confirmed.files.values.filterNot {it.purged}) {
        val a=row.meta.getJSONArray("parts")
        for(i in 0 until a.length()) live.add(a.getLong(i))
    }
    for(row in confirmed.files.values.filter { it.purged }) {
        val done="family-purge-"+confirmed.scope+"-"+row.id
        if(store.read(done)!=null) continue
        val a=row.meta.getJSONArray("parts")
        val pending=mutableListOf<Long>()
        for(i in 0 until a.length()) {
            val id=a.getLong(i)
            if(id in live) continue
            channel.guard()
            val msg=try {channel.td.call(obj("getMessage","chat_id" to channel.chat,"message_id" to id))}
                catch(_:MessageMissing) { continue }
            require(msg.getLong("chat_id")==channel.chat && msg.getLong("id")==id &&
                msg.getJSONObject("content").getJSONObject("caption").getString("text")==part(row.uid,i))
            pending.add(id)
        }
        pending.chunked(50).forEach {
            require(channel.rights().first)
            channel.td.call(obj("deleteMessages","chat_id" to channel.chat,"message_ids" to JSONArray(it),"revoke" to true))
        }
        store.put(done,"1")
    }
    status.value="Limpieza terminada"
}
