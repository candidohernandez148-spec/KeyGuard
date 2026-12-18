package mx.nexa

import android.app.*
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

internal data class Change(val account:Long,val chat:Long,val family:Boolean,val full:Boolean)

internal fun parseChange(account:Long,row:JSONObject):Change? {
    if(account<=0L) return null
    val kind=row.optString("@type")
    val msg=row.optJSONObject("message")
    val chat=msg?.optLong("chat_id") ?: row.optLong("chat_id")
    if(chat>=0L && chat!=account) return null
    if(kind=="updateDeleteMessages") {
        if(row.optBoolean("from_cache") || !row.optBoolean("is_permanent")) return null
        return Change(account,chat,false,true)
    }
    if(msg!=null && (!msg.isNull("sending_state") || msg.optBoolean("is_outgoing"))) return null
    val content=msg?.optJSONObject("content") ?: row.optJSONObject("new_content") ?: return null
    val tag=content.optJSONObject("caption")?.optString("text") ?: return null
    if(!SyncPolicy.relevant(tag)) return null
    return Change(account,chat,tag.startsWith("NF1/"),kind!="updateNewMessage")
}

internal fun Drive.listenChanges() {
    val waiting=mutableMapOf<Pair<Long,Boolean>,Change>()
    scope.launch {
        td.changes.collect { change->
            if(ready.value && change.account==td.saved) synchronized(waiting) {
                val key=change.chat to change.family
                waiting[key]=change.copy(full=change.full || waiting[key]?.full==true)
            }
        }
    }
    scope.launch {
        while(isActive) {
            delay(SyncPolicy.burstMs)
            val batch=synchronized(waiting) { waiting.values.toList().also { waiting.clear() } }
            for(change in batch) {
                if(!ready.value || td.saved!=change.account) continue
                if(secrets.read("save-data")=="yes" && vault.blocks.metered) continue
                try {
                    if(change.family && family.activeChannel()==change.chat) {
                        family.run {
                            if(account==change.account && activeChannel()==change.chat) sync()
                        }
                    } else if(!change.family && change.chat==td.owner && secrets.read("device-sync")=="yes" && !vault.blocks.metered) {
                        vault.runTask("Sincronizar cambios") {
                            if(ready.value && td.saved==change.account && change.chat==td.owner) vault.sync(force=change.full,auto=true)
                        }
                    }
                } catch(e:CancellationException) {currentCoroutineContext().ensureActive()}
                catch(_:Exception) { /* Scheduled reconciliation handles interrupted events. */ }
            }
        }
    }
}

internal fun Drive.familyNotice(count:Int,devices:Boolean) {
    if(count<=0 || secrets.read("family-alerts-"+td.saved)!="yes") return
    val manager=getSystemService(NotificationManager::class.java)
    if(!manager.areNotificationsEnabled()) return
    val id=if(devices) 612 else 611
    manager.createNotificationChannel(NotificationChannel("family","Biblioteca compartida",NotificationManager.IMPORTANCE_DEFAULT))
    val open=PendingIntent.getActivity(this,id,Intent(this,Main::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra("familyReview",devices),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    manager.notify(id,Notification.Builder(this,"family").setSmallIcon(android.R.drawable.stat_notify_more)
        .setVisibility(Notification.VISIBILITY_PRIVATE).setContentTitle("NexaDrive")
        .setContentText(if(devices) "Dispositivos nuevos · $count" else "Nuevas fotos o videos compartidos · $count")
        .setContentIntent(open).setAutoCancel(true).build())
}
