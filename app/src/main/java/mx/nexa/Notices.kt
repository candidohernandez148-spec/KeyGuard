package mx.nexa

import android.app.*
import android.content.*
import android.os.Build
import androidx.work.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

fun Drive.releaseAlerts(enabled:Boolean) {
    val wm=WorkManager.getInstance(this)
    secrets.put("alerts",if(enabled) "yes" else "no")
    if(!enabled) {
        wm.cancelUniqueWork("release-alerts")
        getSystemService(NotificationManager::class.java).cancel(600)
        return
    }
    val request=PeriodicWorkRequestBuilder<ReleaseAlert>(24,TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
    wm.enqueueUniquePeriodicWork("release-alerts",ExistingPeriodicWorkPolicy.UPDATE,request)
}
class ReleaseAlert(ctx:Context,p:WorkerParameters):CoroutineWorker(ctx,p) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val app=applicationContext as Drive
        if(app.secrets.read("alerts")!="yes") return@withContext Result.success()
        try {
            val update=ReleaseCheck.find(app.secrets.read("preview-updates")!="no") ?: return@withContext Result.success()
            val result=update.description
            val nm=app.getSystemService(NotificationManager::class.java)
            if((!update.preview || app.secrets.read("preview-updates")!="no") && nm.areNotificationsEnabled() &&
                app.secrets.read("alert-last")!=result && app.secrets.read("alerts")=="yes") {
                nm.createNotificationChannel(NotificationChannel("updates","Actualizaciones",NotificationManager.IMPORTANCE_DEFAULT))
                val intent=PendingIntent.getActivity(app,600,Intent(app,Main::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("updates",true),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                nm.notify(600,Notification.Builder(app,"updates").setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setGroup("nexa.updates").setContentTitle("NexaDrive").setContentText(result).setStyle(Notification.BigTextStyle().bigText(listOf(result,update.notes).filter {it.isNotBlank()}.joinToString("\n"))).setContentIntent(intent).setAutoCancel(true).build())
                app.secrets.put("alert-last",result)
            }
            Result.success()
        } catch(e:CancellationException) {throw e}
          catch(_:Exception) {if(runAttemptCount<2) Result.retry() else Result.failure()}
    }
}

fun Drive.watchPhotos() {
    val wm=WorkManager.getInstance(this)
    if(secrets.read("camera")!="yes" || secrets.read("instant")!="yes") {
        wm.cancelUniqueWork("photo-changes")
        return
    }
    val constraints=Constraints.Builder()
        .addContentUriTrigger(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,true)
        .addContentUriTrigger(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,true)
        .setTriggerContentUpdateDelay(20,TimeUnit.SECONDS)
        .setTriggerContentMaxDelay(2,TimeUnit.MINUTES)
        .setRequiredNetworkType(if(secrets.read("wifi")!="no" || secrets.read("save-data")=="yes") NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresCharging(secrets.read("charging")=="yes").setRequiresBatteryNotLow(true).build()
    val work=OneTimeWorkRequestBuilder<CameraWorker>().setConstraints(constraints)
        .setInputData(workDataOf("owner" to td.owner,"watch" to true)).addTag("files").build()
    wm.enqueueUniqueWork("photo-changes",ExistingWorkPolicy.REPLACE,work)
}
