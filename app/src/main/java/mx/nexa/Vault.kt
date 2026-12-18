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
private const val REMOVED="NX1/excluded"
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
    val archived=meta.optBoolean("archived")
    val privateItem=meta.optBoolean("private")
    val trashDays=GalleryRules.days(meta.optInt("trashDays",30))
    val trashed=meta.optLong("trash")
    val chunk=meta.optInt("chunk",CHUNK).also {require(it==CHUNK || it==CHUNK/2)}
    val parts=meta.getJSONArray("parts")
}
class Vault(val ctx:Context,val td:Telegram,val store:Secure,val database:EncryptedIndex=EncryptedIndex(ctx,store)) {
    val entries=MutableStateFlow<List<Entry>>(emptyList())
    val progress=MutableStateFlow("Sin transferencias")
    val paused=MutableStateFlow(false)
    val busy=MutableStateFlow(false)
    val stars=MutableStateFlow<Set<String>>(emptySet())
    private val mutex=Mutex()
    private val key get()=requireNotNull(store.read("key")).bytes()
    val blocks=Blocks(ctx,store)
    val meter=MutableStateFlow<TransferMeter?>(null)
    val batch=MutableStateFlow<BackupBatch?>(null)
    val verified=MutableStateFlow<Set<String>>(emptySet())
    val report=MutableStateFlow("")
    private fun tick(name:String,done:Long,total:Long,start:Long) {
        val speed=TransferTools.rate(done,android.os.SystemClock.elapsedRealtime()-start)
        meter.value=TransferMeter(name,done,total,speed,TransferTools.eta(total,done,speed))
    }
    fun export(uri:Uri)=database.export(uri,td.saved,td.owner,key,entries.value)
    fun restore(uri:Uri) {
        val cached=database.restore(uri,td.saved,td.owner,key)
        val result=(entries.value+cached).distinctBy { it.id }.sortedByDescending { it.id }
        save(result)
        store.remove(scopeName("watermark"))
        report.value="Índice recuperado. Sincroniza para comprobar los mensajes."
    }
    fun verifyKey(text:String):Boolean=runCatching {
        java.security.MessageDigest.isEqual(key,text.trim().bytes())
    }.getOrDefault(false)
    private fun thumbFile(uid:String)=File(ctx.noBackupFilesDir,"thumb-"+MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()).b64().replace('/','_'))
    internal fun unpack(id:Long,meta:JSONObject):Entry {
        val thumbnail=meta.remove("thumb") as? String
        val e=Entry(id,meta)
        if(!thumbnail.isNullOrEmpty()) runCatching {
            thumbFile(e.uid).writeBytes(Engine.transform(key,thumbnail.bytes(),("preview/"+e.uid).toByteArray(),false))
        }
        return e
    }
    // Only ciphertext is retained here. Bind each entry to its account, destination and revision.
    private val previews=object:android.util.LruCache<String,ByteArray>(2*1024*1024) {
        override fun sizeOf(key:String,value:ByteArray)=value.size
    }
    fun clearPreviews()=previews.evictAll()
    fun thumbnail(e:Entry):ByteArray?=runCatching {
        val id="${td.saved}/${td.owner}/${e.uid}/${e.meta.optString("rev")}"
        val bytes=previews.get(id) ?: thumbFile(e.uid).readBytes().also {previews.put(id,it)}
        Engine.transform(key,bytes,("preview/"+e.uid).toByteArray(),true)
    }.getOrNull()
    internal fun save(list:List<Entry>) {
        database.persist(td.saved,td.owner,key,entries.value,list)
        if(list.size!=entries.value.size || list.indices.any { entries.value[it]!==list[it] })
            store.put(scopeName("dirty"),System.currentTimeMillis().toString())
        entries.value=list
        val legacy=stars.value
        stars.value=list.filter { it.meta.optBoolean("star",it.uid in legacy) }.map { it.uid }.toSet()
        recordUsage(list)
    }
    data class Cache(val files:List<Entry>,val favorites:Set<String>)
    fun readLocal(chatId:Long):Cache {
        val files=database.read(td.saved,chatId,key)
        return Cache(files,store.read("stars")?.split(',')?.toSet() ?: emptySet())
    }
    fun applyLocal(cache:Cache) {
        verified.value=emptySet()
        entries.value=cache.files
        stars.value=cache.files.filter { it.meta.optBoolean("star",it.uid in cache.favorites) }.map {it.uid}.toSet()
    }
    fun local()=applyLocal(readLocal(td.owner))
    suspend fun star(e:Entry) {
        edit(e,favorite=e.uid !in stars.value)
    }
    suspend fun runTask(label:String,block:suspend ()->Unit) = mutex.withLock {
        meter.value=null
        busy.value=true
        progress.value=label
        try {
            block()
            progress.value="$label · Completado"
        } catch(e:TransferPaused) {
            progress.value="Transferencia en pausa"
            throw e
        } catch(e:Throwable) {
            progress.value="$label · Interrumpido"
            if(e !is CancellationException) runCatching {
                val k=scopeName("incidents")
                val rows=JSONArray(store.read(k) ?: "[]")
                rows.put("${java.util.Date()} · $label · ${e.javaClass.simpleName}")
                while(rows.length()>20) rows.remove(0)
                store.put(k,rows.toString())
            }
            throw e
        } finally { individualPause=null;paused.value=false;busy.value=false;meter.value=null }
    }
    internal var individualPause:(()->Boolean)?=null
    internal suspend fun checkpoint() {
        currentCoroutineContext().ensureActive()
        paused.first { !it }
        if(individualPause?.invoke()==true) throw TransferPaused()
    }
    suspend fun sync(force:Boolean=false,auto:Boolean=false):Boolean {
        val account=td.saved
        val chat=td.owner
        val secret=key
        fun guard() {
            check(account!=0L && chat!=0L && account==td.saved && chat==td.owner && secret.contentEquals(key)) {
                "La cuenta o el destino cambió durante la recuperación."
            }
        }
        guard()
        val rebuild="rebuild-$account-$chat"
        val watermark=store.read(scopeName("watermark"))?.toLongOrNull() ?: 0L
        val full=force || watermark==0L || entries.value.isEmpty() || store.read(rebuild)=="yes" ||
            System.currentTimeMillis()-(store.read(scopeName("full"))?.toLongOrNull() ?: 0L)>86400000L
        if(full) store.put(rebuild,"yes")
        Reliability.read { td.verifyDestination() }
        guard()
        val staged=if(full) database.staged(account,chat,secret) else emptyMap()
        val fresh=mutableListOf<Entry>()
        fun flush() {
            if(fresh.isEmpty()) return
            guard()
            database.checkpoint(account,chat,secret,fresh)
            fresh.clear()
        }
        var high=if(full) 0L else watermark
        var stopped=false
        val known=entries.value.associateBy { it.id }
        val recovered=linkedMapOf<Long,Entry>()
        val cursorRemoved=store.read(scopeName("exclusion-cursor"))?.toLongOrNull() ?: 0L
        val removed=exclusions()
        var ledgerChanged=false
        var foundSnapshot=false
        var covers:JSONObject?=null
        var skipped=0
        val complete=Reliability.scan<JSONObject>(fetch={ cursor ->
            checkpoint()
            guard()
            flush()
            if(stopped) return@scan emptyList<JSONObject>()
            val rows=td.call(obj("getChatHistory","chat_id" to chat,"from_message_id" to cursor,
                "offset" to 0,"limit" to 100,"only_local" to false)).getJSONArray("messages")
            val page=List(rows.length()){ rows.getJSONObject(it) }
            if(page.isNotEmpty()) {
                high=maxOf(high,page.first().getLong("id"))
                stopped=TransferTools.canSkip(watermark,page.last().getLong("id"),full)
            }
            page
        },id={it.getLong("id")}) visit@{ msg ->
            val id=msg.getLong("id")
            check(msg.optLong("chat_id",chat)==chat)
            val c=msg.optJSONObject("content") ?: run { skipped++;return@visit }
            val caption=c.optJSONObject("caption")?.optString("text").orEmpty()
            if(!foundSnapshot && full && (caption=="NX1/backup2" || caption==DELTA)) {
                foundSnapshot=true
                try {
                    val tag=caption
                    val bytes=Reliability.read { td.read(msg,tag) }
                    covers=JSONObject(Engine.transform(secret,bytes,tag.toByteArray(),true).decodeToString()).optJSONObject("covers")
                } catch(cancel:CancellationException) {throw cancel}
                  catch(e:TelegramFailure) {if(e.code==429) throw e;foundSnapshot=false}
                  catch(_:Exception) {foundSnapshot=false}
                return@visit
            }
            if(c.optJSONObject("caption")?.optString("text")==REMOVED && msg.isNull("sending_state")) {
                if(id>cursorRemoved) {
                    try {
                        val bytes=Reliability.read { td.read(msg,REMOVED) }
                        val row=JSONObject(Engine.transform(secret,bytes,REMOVED.toByteArray(),true).decodeToString())
                        if(row.getLong("chat")==chat && row.getLong("account")==td.saved) {
                            val size=row.getLong("size").toString()
                            val hash=row.getString("sha")
                            val group=removed.optJSONObject(size) ?: JSONObject()
                            group.put(hash,maxOf(group.optLong(hash),row.getLong("at")))
                            removed.put(size,group)
                            ledgerChanged=true
                        }
                    } catch(e:CancellationException){throw e}
                      catch(e:TelegramFailure){if(e.code==429) throw e;skipped++}
                      catch(_:Exception){skipped++}
                }
                return@visit
            }
            if(c.optString("@type")!="messageDocument" || c.optJSONObject("caption")?.optString("text")!=INDEX ||
                !msg.isNull("sending_state")) return@visit
            val local=staged[id] ?: known[id]
            val version=msg.optLong("edit_date")
            val fileKey=c.optJSONObject("document")?.optJSONObject("document")?.optJSONObject("remote")?.optString("unique_id").orEmpty()
            if(local!=null && local.meta.optLong("_edit",-1)==version && fileKey.isNotEmpty() &&
                local.meta.optString("_remote")==fileKey) { recovered[id]=local; return@visit }
            checkpoint()
            try {
                val raw=Reliability.read { td.read(msg,INDEX) }
                val plain=Engine.transform(secret,raw,INDEX.toByteArray(),true)
                val meta=JSONObject(plain.decodeToString()).put("_edit",version).put("_remote",fileKey)
                if(!meta.has("date")) meta.put("date",msg.optLong("date")*1000L)
                val entry=unpack(id,meta)
                recovered[id]=entry
                if(full) {
                    fresh.add(entry)
                    if(fresh.size>=32) flush()
                }
                progress.value="Recuperados · ${recovered.size}"
            } catch(_:SecurityException) { skipped++ }
              catch(_:JSONException) { skipped++ }
              catch(_:IllegalArgumentException) { skipped++ }
              catch(_:MessageMissing) { skipped++ }
        }
        flush()
        guard()
        if(full && foundSnapshot && recovered.isEmpty() && known.isEmpty()) {
            // An accessible backup with no visible manifests can mean a truncated history.
            // Revalidate each candidate directly and leave the scan pending if it fills a gap.
            fromSnapshot()
            if(entries.value.isNotEmpty()) {
                td.error.value="Se recuperaron referencias desde una copia. Reintenta para confirmar el historial."
                return false
            }
        }
        val merged=Reliability.merge(known,recovered,full && complete && skipped==0) { id ->
            try { Reliability.read { td.message(id) }; false } catch(_:MessageMissing) { true }
        }
        currentCoroutineContext().ensureActive()
        guard()
        val unresolved=full && known.keys.any { it !in recovered && it in merged }
        val emptyDestination=high==0L && known.isEmpty() && recovered.isEmpty() && staged.isEmpty() && watermark==0L
        val ok=skipped==0 && !unresolved && (complete || emptyDestination)
        if(skipped>0) td.error.value="$skipped índices sin abrir. Verifica la clave. Se conservó el índice anterior."
        else if(!ok)
            td.error.value="Historial incompleto. Se conservaron los archivos locales sin confirmar."
        if(ledgerChanged) store.put(exclusionsKey,removed.toString())
        for(item in recovered.values) {
            val prior=known[item.id]
            if(item.trashed>0 && (prior==null || prior.trashed!=item.trashed)) rememberRemoval(item,item.trashed)
            else if(item.trashed==0L && prior!=null && prior.trashed>0) allowAgain(item.hash,item.size)
        }
        save(merged.values.toList())
        restoreCovers(covers)
        if(!ok) store.put(rebuild,"yes")
        if(ok) store.put(scopeName("sync-at"),System.currentTimeMillis().toString())
        if(ok && full) database.finishScan(account,chat,secret)
        if(ok && (complete || full)) {
            val now=System.currentTimeMillis()
            if(full || stopped) {
                store.put(scopeName("watermark"),high.toString())
                store.put(scopeName("exclusion-cursor"),high.toString())
            }
            if(full) {
                store.put(scopeName("full"),now.toString())
                store.remove(rebuild)
            }
            if(!full || auto) return ok
            for(item in recovered.values.filter { GalleryRules.expired(it.trashed,now,it.trashDays) }) {
                checkpoint()
                delete(item)
            }
        }
        return ok
    }
    internal suspend fun push(bytes:ByteArray,tag:String,replace:Long?=null):Long {
        val file=File.createTempFile("nx-", ".bin",ctx.cacheDir)
        try {
            file.writeBytes(Engine.transform(key,bytes,tag.toByteArray(),false))
            return td.send(file,tag,replace)
        } finally { file.delete() }
    }
    private suspend fun commit(meta:JSONObject) {
        val id=push(meta.toString().toByteArray(),INDEX)
        if(store.read("verify-upload")=="yes") {
            val remote=Reliability.read {td.read(td.message(id),INDEX)}
            val confirmed=JSONObject(Engine.transform(key,remote,INDEX.toByteArray(),true).decodeToString())
            check(confirmed.getString("sha")==meta.getString("sha") && confirmed.getJSONArray("parts").toString()==meta.getJSONArray("parts").toString())
        }
        val added=unpack(id,meta)
        save(listOf(added)+entries.value)
        history("Subida",added)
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
    suspend fun upload(uri:Uri,folder:String,source:String="",date:Long=0L,manualAt:Long=0L,derivative:LocalMedia?=null) {
        val cr=ctx.contentResolver
        val details=cr.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0) to (if(it.isNull(1)) -1L else it.getLong(1)) else null
        }
        // A file URI has no ContentProvider cursor. Resolve its size before selecting
        // the block format and comparing exclusions, just like a MediaStore URI.
        val local=if(uri.scheme=="file") uri.path?.let { File(it) }?.takeIf { it.isFile } else null
        val name=derivative?.name ?: details?.first ?: local?.name ?: "Archivo"
        val length=details?.second?.takeIf { it>=0 } ?: local?.length() ?: -1L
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
        val prefix=if(length>=1048576L) ctx.quickPrefix(uri) else null
        if(store.read("dedup")!="off") {
            val candidates=entries.value.filter { it.trashed==0L && (manualAt==0L || !it.privateItem) && (length<0L || SyncPolicy.quickMatch(length,it.size,prefix,it.meta.optString("prefix"))) }
            if(candidates.isNotEmpty()) {
                progress.value="Buscando duplicados"
                val fingerprint=ctx.hashLocal(uri)
                val existing=candidates.firstOrNull { it.hash==fingerprint }
                if(existing!=null) {
                    current(existing)
                    report.value="Copia idéntica ya guardada. Se omitió una subida."
                    return
                }
            }
        }
        val uid=UUID.randomUUID().toString()
        val parts=JSONArray()
        val digest=MessageDigest.getInstance("SHA-256")
        var size=0L
        val stamp=MessageDigest.getInstance("SHA-256").digest("partial-${td.owner}-${if(derivative!=null) "compact-"+derivative.stamp else uri.toString()}-$folder".toByteArray()).b64()
        val previous=store.read(stamp)?.takeUnless { it=="{}" }?.let { JSONObject(it) }
        val chunk=previous?.optInt("chunk",CHUNK) ?: if(length>2L*CHUNK && blocks.lanes==1) CHUNK/2 else CHUNK
        require(chunk==CHUNK || chunk==CHUNK/2)
        val resume=previous?.optJSONArray("checks")
        val checks=JSONArray()
        val token=previous?.getString("uid") ?: uid
        if(entries.value.any { it.uid==token }) {
            store.remove(stamp)
            return
        }
        val started=android.os.SystemClock.elapsedRealtime()
        requireNotNull(cr.openInputStream(uri)).use { input ->
            var ended=false
            while(!ended) {
                checkpoint()
                val window=blocks.lanes
                val batchStart=android.os.SystemClock.elapsedRealtime()
                var sentBytes=0L
                coroutineScope {
                    val jobs=mutableListOf<Deferred<Triple<Long,String,Int>>>()
                    for(slot in 0 until window) {
                        val buf=ByteArray(chunk)
                        var n=0
                        while(n<buf.size) {
                            val count=input.read(buf,n,buf.size-n)
                            if(count<=0) { ended=true;break }
                            n+=count
                        }
                        if(n==0) break
                        digest.update(buf,0,n)
                        val bytes=if(n==buf.size) buf else buf.copyOf(n)
                        val hash=MessageDigest.getInstance("SHA-256").digest(bytes).b64()
                        val i=parts.length()+slot
                        val tag=Rules.part(token,i)
                        val reuse=if(resume?.optString(i)==hash) previous?.optJSONArray("parts")?.optLong(i) else null
                        if(reuse==null) sentBytes+=n
                        jobs.add(async {
                            val existing=if(reuse!=null && reuse>0) try {
                                reuse.takeIf { td.message(it).optJSONObject("content")?.optJSONObject("caption")?.optString("text")==tag }
                            } catch(_:MessageMissing) { null } else null
                            val message=existing ?: push(bytes,tag)
                            if(existing!=null || store.read("verify-upload")=="yes") {
                                val remote=Reliability.read {td.read(td.message(message),tag)}
                                Integrity.verifyBlock(hash.bytes(),Engine.transform(key,remote,tag.toByteArray(),true))
                            }
                            Triple(message,hash,bytes.size)
                        })
                    }
                    for(job in jobs) {
                        progress.value="Subiendo · bloque ${parts.length()+1}"
                        val (id,hash,n)=job.await()
                        parts.put(id)
                        checks.put(hash)
                        size+=n
                        tick(name,size,length,started)
                        store.put(stamp,json("chunk" to chunk,"checks" to checks,"uid" to token,"parts" to parts).toString())
                    }
                }
                blocks.throttle(sentBytes,batchStart)
            }
        }
        check(length<0 || size==length) { "El archivo cambió durante la subida" }
        val hash=digest.digest().b64()
        val mime=derivative?.mime ?: cr.getType(uri) ?: "application/octet-stream"
        val meta=json("chunk" to chunk,"name" to name,"folder" to folder,"size" to size,"uid" to token,"parts" to parts,
            "sha" to hash,"mime" to mime,"source" to source,"date" to (date.takeIf { it>0 } ?: System.currentTimeMillis()))
        if(mime.startsWith("video/")) runCatching {
            ctx.contentResolver.query(uri,arrayOf("duration"),null,null,null)?.use {
                if(it.moveToFirst() && it.getLong(0)>0L) meta.put("duration",it.getLong(0))
            }
        }
        if(derivative!=null) meta.put("compact",true)
        if(GalleryRules.media(mime)) ctx.thumbnail(derivative?.uri ?: uri)?.let { meta.put("thumb",it) }
        prefix?.let {meta.put("prefix",it)}
        commit(meta)
        if(manualAt>0) allowAgain(hash,size)
        store.remove(stamp)
    }
    internal suspend fun current(e:Entry):JSONObject {
        check(entries.value.any { it.id==e.id && it.uid==e.uid }) { "Selecciona el destino original." }
        td.verifyDestination()
        val raw=td.read(td.message(e.id),INDEX)
        val fresh=JSONObject(Engine.transform(key,raw,INDEX.toByteArray(),true).decodeToString())
        check(fresh.getString("uid")==e.uid && fresh.getString("sha")==e.hash &&
            fresh.getJSONArray("parts").toString()==e.parts.toString() &&
            fresh.optString("rev")==e.meta.optString("rev")) { "El archivo cambió. Sincroniza primero." }
        return fresh
    }
    fun retentionDays()=GalleryRules.days(store.read("trash-days")?.toIntOrNull() ?: 30)
    suspend fun edit(e:Entry,name:String=e.name,folder:String=e.folder,hidden:Boolean=e.privateItem,trash:Long=e.trashed,favorite:Boolean=e.uid in stars.value,archived:Boolean=e.archived) {
        val meta=current(e)
        if(trash>0 && e.trashed==0L) meta.put("trashDays",retentionDays())
        meta.put("archived",archived).put("star",favorite).put("name",Rules.safeName(name)).put("folder",folder.trim().take(100)).put("private",hidden)
            .put("trash",trash).put("rev",UUID.randomUUID().toString()).put("date",e.date)
        push(meta.toString().toByteArray(),INDEX,e.id)
        if(trash>0) rememberRemoval(e,trash)
        else if(e.trashed>0) allowAgain(e.hash,e.size)
        val updated=unpack(e.id,meta)
        save(entries.value.map { if(it.id==e.id) updated else it })
    }
    suspend fun validate(e:Entry) { current(e) }
    suspend fun block(e:Entry,i:Int,requireRemote:Boolean):ByteArray {
        val tag=Rules.part(e.uid,i)
        val id=e.parts.getLong(i)
        val file=blocks.file(td.owner,id,tag)
        if(!requireRemote && file.exists()) {
            val cached=runCatching { Engine.transform(key,file.readBytes(),tag.toByteArray(),true) }.getOrNull()
            if(cached!=null) { file.setLastModified(System.currentTimeMillis());return cached }
        }
        val t=android.os.SystemClock.elapsedRealtime()
        val encrypted=td.read(td.message(id),tag)
        val data=Engine.transform(key,encrypted,tag.toByteArray(),true)
        if(!requireRemote) runCatching { blocks.remember(file,encrypted) }
        blocks.throttle(encrypted.size.toLong(),t)
        return data
    }
    private suspend fun stream(e:Entry,output:java.io.OutputStream?,viewGuard:(()->Unit)?=null):String {
        val digest=MessageDigest.getInstance("SHA-256")
        val start=android.os.SystemClock.elapsedRealtime()
        var size=0L
        var first=0
        while(first<e.parts.length()) {
            currentCoroutineContext().ensureActive()
            if(viewGuard==null) checkpoint() else viewGuard()
            val lanes=if(viewGuard==null) blocks.lanes else 1
            val end=minOf(first+lanes,e.parts.length())
            coroutineScope {
                val jobs=(first until end).map { i->async { block(e,i,output==null) } }
                for(job in jobs) {
                    if(viewGuard==null) progress.value="Verificando · ${first+1} de ${e.parts.length()}"
                    val bytes=job.await()
                    digest.update(bytes)
                    output?.write(bytes)
                    size+=bytes.size
                    first++
                    if(viewGuard==null) tick(e.name,size,e.size,start)
                }
            }
        }
        val hash=digest.digest().b64()
        check(size==e.size && hash==e.hash) { "Fallo de integridad SHA-256" }
        return hash
    }
    suspend fun audit() {
        val passed=mutableSetOf<String>()
        verified.value=emptySet()
        val account=td.saved
        val chat=td.owner
        val autoKey=scopeName("repair-authorized")
        val originals by lazy {ctx.listDeviceMedia().associateBy {it.stamp}}
        var faults=0
        var repaired=0
        val list=entries.value.filter {it.trashed==0L}
        fun guard()=check(account>0 && chat!=0L && account==td.saved && chat==td.owner)
        suspend fun validateBlocks(e:Entry):Boolean {
            guard()
            return try { current(e);stream(e,null);true }
            catch(_:MessageMissing) {false}
            catch(_:SecurityException) {false}
            catch(_:IllegalArgumentException) {false}
            catch(c:CancellationException) {throw c}
            catch(t:TelegramFailure) {throw t}
            catch(_:IllegalStateException) {false}
        }
        for(e in list) {
            checkpoint()
            guard()
            var valid=validateBlocks(e)
            if(!valid && !e.privateItem && e.source.isNotBlank() && !e.meta.optBoolean("compact") &&
                store.read(autoKey)=="yes" && ctx.canReadGallery()) {
                val original=originals[e.source]
                if(original!=null && original.size==e.size) {
                    try {
                        guard()
                        check(store.read(autoKey)=="yes")
                        repair(e,original.uri)
                        val next=entries.value.single { it.id==e.id && it.uid==e.uid }
                        valid=validateBlocks(next)
                        if(valid) repaired++
                    } catch(c:CancellationException) {throw c}
                      catch(t:TelegramFailure) {throw t}
                      catch(_:Exception) {valid=false}
                }
            }
            if(valid) passed.add(e.uid) else faults++
            report.value="Verificados ${passed.size} de ${list.size} · Incidencias $faults · Reparados $repaired"
        }
        guard()
        verified.value=passed.toSet()
        if(list.isEmpty()) report.value="La bóveda no tiene archivos activos."
        store.put("audit-${td.owner}",report.value)
        store.put(scopeName("audit-status"),report.value)
        store.put(scopeName("audit-at"),System.currentTimeMillis().toString())
        store.put(scopeName("audit-faults"),faults.toString())
    }
    // A read-only viewer must not take the transfer mutex or change its pause/progress state.
    internal suspend fun photoPreview(e:Entry,file:File,chat:Long) {
        val account=td.saved
        fun guard() {
            check(account!=0L && account==td.saved && chat!=0L && td.owner==chat)
            check(entries.value.any { it.id==e.id && it.uid==e.uid && it.hash==e.hash &&
                it.privateItem==e.privateItem && it.trashed==e.trashed })
        }
        guard()
        current(e)
        file.outputStream().use { stream(e,it,::guard) }
        currentCoroutineContext().ensureActive()
        guard()
    }
    suspend fun preview(e:Entry,file:File) {
        current(e)
        file.outputStream().use { stream(e,it) }
    }
    suspend fun download(e:Entry,uri:Uri,token:String) {
        require(token.matches(Regex("work-[a-f0-9-]{36}")))
        current(e)
        val folder=File(ctx.cacheDir,token).apply { check(isDirectory || mkdirs()) }
        val secret=key
        val digest=MessageDigest.getInstance("SHA-256")
        val start=android.os.SystemClock.elapsedRealtime()
        var count=0L
        // Each completed part is a standalone authenticated checkpoint, not a plaintext export.
        var first=0
        while(first<e.parts.length()) {
            checkpoint()
            val end=minOf(first+blocks.lanes,e.parts.length())
            coroutineScope {
                val jobs=(first until end).map { i-> async { runCatching {
                    val part=File(folder,i.toString())
                    val aad=Rules.part(e.uid,i).toByteArray()
                    val existing=if(part.exists()) runCatching {Engine.transform(secret,part.readBytes(),aad,true)}.getOrNull() else null
                    val bytes=existing ?: block(e,i,false)
                    if(existing==null) {
                        val tmp=File(folder,"pending-$i")
                        tmp.writeBytes(Engine.transform(secret,bytes,aad,false))
                        check(tmp.renameTo(part)) { "No se pudo guardar el bloque temporal" }
                    }
                    bytes
                } } }
                for(job in jobs) {
                    val bytes=job.await().getOrThrow()
                    digest.update(bytes)
                    count+=bytes.size
                    tick(e.name,count,e.size,start)
                    first++
                    progress.value="Descarga · $first de ${e.parts.length()}"
                }
            }
        }
        check(count==e.size && digest.digest().b64()==e.hash) { "Fallo de integridad SHA-256" }
        checkpoint()
        current(e)
        val cr=ctx.contentResolver
        val out=requireNotNull(cr.openOutputStream(uri,"wt"))
        try {
            out.use { output ->
                for(i in 0 until e.parts.length()) {
                    currentCoroutineContext().ensureActive()
                    val bytes=Engine.transform(secret,File(folder,i.toString()).readBytes(),Rules.part(e.uid,i).toByteArray(),true)
                    output.write(bytes)
                    digest.update(bytes)
                }
            }
            check(digest.digest().b64()==e.hash)
            history("Descarga",e)
        } catch(t:Throwable) {
            runCatching { cr.openOutputStream(uri,"wt")?.close() }
            throw t
        }
    }
    suspend fun delete(e:Entry) {
        val batch=MutableStateFlow<BackupBatch?>(null)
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
        // Persist an encrypted exclusion before removing the last retrievable reference.
        push(json("chat" to td.owner,"account" to td.saved,"sha" to e.hash,"size" to e.size,"at" to e.trashed)
            .toString().toByteArray(),REMOVED)
        ids.add(e.id)
        ids.chunked(100).forEach {
            td.call(obj("deleteMessages","chat_id" to td.owner,"message_ids" to JSONArray(it),"revoke" to true))
        }
        save(entries.value.filterNot { it.id==e.id })
        thumbFile(e.uid).delete()
    }
}
