package mx.nexa

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

internal object BackupPolicy {
    // Keep older folders moving even when recent large movies are pending.
    fun order(rows:List<LocalMedia>,now:Long=System.currentTimeMillis()):List<LocalMedia> =
        rows.sortedWith(compareBy<LocalMedia> { (now-it.date).coerceAtLeast(0L)/604800000L }
            .thenBy { if(it.size<=8L*1024*1024) 0 else 1 }.thenByDescending { it.date }.thenBy { it.size })
    fun remaining(done:Long,total:Long,rate:Long):String {
        if(total<=0L || rate<=0L) return "Calculando…"
        if(done>=total) return "Finalizando"
        val seconds=TransferTools.eta(total,done,rate)
        return when {
            seconds<60->"≈ $seconds s"
            seconds<3600->"≈ ${(seconds+59)/60} min"
            else->"≈ ${seconds/3600} h ${seconds/60%60} min"
        }
    }
}

internal fun FamilyLibrary.maintenanceKey(chat:Long)="family-care-$account-$chat"
internal fun FamilyLibrary.maintenance(enabled:Boolean) {
    val v=view.value
    require(v.ready && v.account==account)
    val key=maintenanceKey(v.chat)
    val wm=WorkManager.getInstance(app)
    if(!enabled) {
        store.remove(key)
        wm.cancelUniqueWork(key)
        return
    }
    val generation=java.util.UUID.randomUUID().toString()
    store.put(key,generation)
    val task=PeriodicWorkRequestBuilder<FamilyMaintenance>(if(v.owner) 24L else 1L,TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiredNetworkType(NetworkType.UNMETERED).build())
        .setInputData(workDataOf("user" to v.account,"channel" to v.chat,"config" to generation,"owner" to v.owner)).build()
    wm.enqueueUniquePeriodicWork(key,ExistingPeriodicWorkPolicy.UPDATE,task)
}

class FamilyMaintenance(ctx:Context,p:WorkerParameters):CoroutineWorker(ctx,p) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val app=applicationContext as Drive
        val family=app.family
        val user=inputData.getLong("user",0)
        val chat=inputData.getLong("channel",0)
        val key="family-care-$user-$chat"
        val nonce=inputData.getString("config") ?: return@withContext Result.failure()
        if(app.secrets.read(key)!=nonce) return@withContext Result.success()
        try {
            if(withTimeoutOrNull(60000){app.ready.first {it}}!=true) return@withContext Result.retry()
            if(user!=app.td.saved || family.activeChannel()!=chat) return@withContext Result.success()
            family.run {
                if(user==account && activeChannel()==chat && store.read(key)==nonce) {
                    if(inputData.getBoolean("owner",false)) snapshot(automatic=true) else sync()
                    store.put("$key-last",System.currentTimeMillis().toString())
                }
            }
            Result.success()
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { if(runAttemptCount<3) Result.retry() else Result.failure() }
    }
}

internal suspend fun Vault.reconcileAtLogin():Boolean {
    val account=td.saved
    val chat=td.owner
    val rebuild=store.read("rebuild-$account-$chat")=="yes"
    val ok=sync(force=rebuild,auto=true)
    if(ok || !rebuild || entries.value.isEmpty()) return ok
    // The snapshot reader checks account, channel, revision and each live message.
    try {
        fromSnapshot()
    } catch(e:CancellationException) {throw e}
    catch(e:TelegramFailure) {throw e}
    catch(_:Exception) {return false}
    check(account==td.saved && chat==td.owner)
    return sync(force=true,auto=true)
}
