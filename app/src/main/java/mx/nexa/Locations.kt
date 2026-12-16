package mx.nexa

import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.work.*
import android.content.Context
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.security.MessageDigest



suspend fun Telegram.channel(id:Long,knownGroup:Long?=null):Destination {
    val chat=try { call(obj("getChat","chat_id" to id)) }
    catch(e:TelegramFailure) {
        if(knownGroup==null || e.code !in listOf(400,404)) throw e
        call(obj("createSupergroupChat","supergroup_id" to knownGroup,"force" to true))
    }
    require(chat.getLong("id")==id) { "El canal recuperado no coincide." }
    val type=chat.getJSONObject("type")
    require(type.optString("@type")=="chatTypeSupergroup" && type.optBoolean("is_channel")) { "Elige un canal" }
    val group=call(obj("getSupergroup","supergroup_id" to type.getLong("supergroup_id")))
    require(group.getJSONObject("status").getString("@type")=="chatMemberStatusCreator") { "Solo canales propios" }
    require((group.optJSONObject("usernames")?.optJSONArray("active_usernames")?.length() ?: 0)==0 &&
        !group.optBoolean("has_location") && !group.optBoolean("has_linked_chat")) { "Se requiere un canal privado sin grupo vinculado" }
    require(chat.optInt("message_auto_delete_time")==0) { "Desactiva el borrado automático del canal" }
    return Destination(id,chat.getString("title").take(120),type.getLong("supergroup_id"))
}

suspend fun Telegram.fromInvite(raw:String):Destination {
    val info=call(obj("checkChatInviteLink","invite_link" to Invite.normalize(raw)))
    val id=Invite.channelId(info.optLong("chat_id"),info.optJSONObject("type")?.optString("@type").orEmpty(),
        info.optBoolean("is_public"))
    return channel(id)
}

suspend fun Telegram.channels(query:String):List<Destination> {
    // A fresh TDLib session may have no chats in its local index yet.
    for(list in listOf("chatListMain","chatListArchive")) {
        withTimeoutOrNull(3500) {
            try { call(obj("loadChats","chat_list" to obj(list),"limit" to 80)) }
            catch(cancel:CancellationException) { throw cancel }
            catch(_:IllegalStateException) { /* Continue with the available index. */ }
        }
    }
    return ChannelSearch.find(query, { term,server ->
        val chats=call(obj(if(server) "searchChatsOnServer" else "searchChats",
            "query" to term, "type_filter" to obj("searchChatTypeFilterChannel"),
            "limit" to ChannelSearch.LIMIT)).getJSONArray("chat_ids")
        List(chats.length()) { chats.optLong(it) }
    }, { id -> channel(id) })
}

fun Drive.roots():List<String> {
    val raw=secrets.read("directory").orEmpty()
    if(raw.isBlank()) return emptyList()
    if(!raw.startsWith("[")) return listOf(raw)
    val arr=org.json.JSONArray(raw)
    return (0 until arr.length()).map { arr.getString(it) }
}
fun Drive.backups(uri:Uri?,remove:Boolean=false) {
    val wm=WorkManager.getInstance(this)
    val previous=roots()
    val dirs=when {
        uri==null -> emptyList()
        remove -> previous-uri.toString()
        else -> (previous+uri.toString()).distinct()
    }
    secrets.put("directory",if(dirs.isEmpty()) "" else org.json.JSONArray(dirs).toString())
    wm.cancelUniqueWork("backup")
    for(dir in previous-dirs.toSet()) {
        wm.cancelUniqueWork(rootToken(dir))
        secrets.remove(rootToken(dir))
    }
    for(dir in dirs) {
        val token=rootToken(dir)
        secrets.put(token,dir)
        val work=PeriodicWorkRequestBuilder<Backup>(interval().toLong(),TimeUnit.HOURS)
            .setInitialDelay(backupDelay(),TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).setRequiresCharging(secrets.read("charging")=="yes").build())
            .setInputData(workDataOf("owner" to td.owner,"root" to token)).addTag("files").build()
        wm.enqueueUniquePeriodicWork(token,ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,work)
    }
}
private fun rootToken(dir:String)="root-"+MessageDigest.getInstance("SHA-256").digest(dir.toByteArray()).b64()

class Backup(context:Context, params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val app=applicationContext as Drive
        val cr=app.contentResolver
        val token=inputData.getString("root")
        val dir=(if(token==null) app.roots().singleOrNull() else app.secrets.read(token))
            ?: return@withContext Result.success()
        val root=Uri.parse(dir)
        try {
            withTimeout(60000) { app.ready.first { it } }
            val owner=inputData.getLong("owner",0)
            if(app.td.owner!=owner) return@withContext Result.failure()
            app.vault.runTask("Verificar exclusiones") {
                check(owner==app.td.owner && app.vault.sync(force=true,auto=true))
            }
            val children=DocumentsContract.buildChildDocumentsUriUsingTree(root,DocumentsContract.getTreeDocumentId(root))
            val columns=arrayOf(Document.COLUMN_DOCUMENT_ID,Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED)
            requireNotNull(cr.query(children,columns,null,null,null)).use { cursor ->
                while(cursor.moveToNext()) {
                    ensureActive()
                    if(cursor.getString(1)==Document.MIME_TYPE_DIR) continue
                    val uri=DocumentsContract.buildDocumentUriUsingTree(root,cursor.getString(0))
                    val label=MessageDigest.getInstance("SHA-256").digest("backup:$owner:$uri".toByteArray()).b64()
                    val mark="${cursor.getLong(2)}-${cursor.getLong(3)}"
                    if(app.secrets.read(label)==mark) continue
                    app.vault.runTask("Respaldo") {
                        check(app.td.owner==owner && dir in app.roots())
                        val folder=DocumentsContract.getTreeDocumentId(root).substringAfterLast('/').substringAfterLast(':').ifBlank { "Respaldos" }
                        app.vault.upload(uri,folder)
                        app.secrets.put(label,mark)
                    }
                }
            }
            Result.success()
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            app.td.error.value="Respaldo pendiente. Comprueba los permisos de la carpeta y la conexión."
            if(Reliability.canRetry(runAttemptCount,e)) Result.retry() else Result.failure()
        }
    }
}
