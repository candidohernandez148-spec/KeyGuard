package mx.nexa

import android.net.*
import android.content.Context
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.concurrent.TimeUnit

class Network(private val app:Drive) {
    val state=MutableStateFlow("Consultando red")
    private val cm=app.getSystemService(ConnectivityManager::class.java)
    private val net=MutableStateFlow("networkTypeNone")
    private fun update(c:NetworkCapabilities?) {
        net.value=when {
            c==null || !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "networkTypeNone"
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "networkTypeWiFi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "networkTypeMobile"
            else -> "networkTypeOther"
        }
    }
    fun start() {
        cm.registerDefaultNetworkCallback(object:ConnectivityManager.NetworkCallback(){
            override fun onCapabilitiesChanged(n:android.net.Network,c:NetworkCapabilities) { if(n==cm.activeNetwork) update(c) }
            override fun onLost(n:android.net.Network) { update(cm.getNetworkCapabilities(cm.activeNetwork)) }
        })
        update(cm.getNetworkCapabilities(cm.activeNetwork))
        app.scope.launch {
            combine(net,app.ready){ n,ready->n to ready }.collectLatest { (n,ready) ->
                if(ready) runCatching { app.td.call(obj("setNetworkType","type" to obj(n))) }
            }
        }
        app.scope.launch {
            var disconnected=false
            combine(net,app.td.connection,app.ready){ n,status,ready->Triple(n,status,ready) }
                .collectLatest { (n,status,ready) ->
                    if(!ready) { disconnected=false;return@collectLatest }
                    val online=n!="networkTypeNone" && status=="connectionStateReady"
                    state.value=when {
                        n=="networkTypeNone"->"Sin conexión"
                        !online ->"Conectando con Telegram"
                        n=="networkTypeWiFi" ->"En línea · Wi-Fi"
                        n=="networkTypeMobile" ->"En línea · Datos móviles"
                        else ->"En línea"
                    }
                    if(!online) disconnected=true
                    else if(disconnected) {
                        delay(3500)
                        disconnected=false
                        if(!cm.isActiveNetworkMetered && app.secrets.read("reconnect")!="off") {
                            app.act { if(app.ready.value) app.vault.runTask("Reconexión") { app.vault.sync(auto=true) } }
                        }
                    }
                }
        }
    }
}

fun Drive.scheduleReview(on:Boolean) {
    val wm=WorkManager.getInstance(this)
    secrets.put("review",if(on) "yes" else "no")
    if(!on) { wm.cancelUniqueWork("review"); return }
    val req=PeriodicWorkRequestBuilder<ReviewWorker>(7,TimeUnit.DAYS)
        .setInitialDelay(7,TimeUnit.DAYS)
        .setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiredNetworkType(NetworkType.UNMETERED).build())
        .build()
    wm.enqueueUniquePeriodicWork("review",ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,req)
}
class ReviewWorker(ctx:Context,p:WorkerParameters):CoroutineWorker(ctx,p) {
    override suspend fun doWork():Result {
        val app=applicationContext as Drive
        return try {
            withTimeout(60000){app.ready.first {it}}
            if(app.secrets.read("review")=="yes") app.vault.runTask("Integridad") { app.vault.audit() }
            Result.success()
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            if(runAttemptCount<2) Result.retry() else Result.failure()
        }
    }
}
