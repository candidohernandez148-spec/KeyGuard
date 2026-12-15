package mx.nexa

import android.Manifest.permission.*
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as Col
import android.util.Size
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

data class LocalMedia(val uri:Uri,val name:String,val mime:String,val album:String,val date:Long,val size:Long,val modified:Long) {
    val stamp=sourceId(uri,size,modified)
}
fun sourceId(uri:Uri,size:Long,modified:Long)=MessageDigest.getInstance("SHA-256")
    .digest("$uri|$size|$modified".toByteArray()).b64()
fun photoPermissions()=when {
    Build.VERSION.SDK_INT>=34 -> arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO,READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT>=33 -> arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO)
    else -> arrayOf(READ_EXTERNAL_STORAGE)
}
fun Context.canReadGallery()=photoPermissions().any { checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED }
fun Context.listDeviceMedia():List<LocalMedia> {
    if(!canReadGallery()) return emptyList()
    val result=mutableListOf<LocalMedia>()
    for(collection in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
        val columns=arrayOf(Col._ID,Col.DISPLAY_NAME,Col.MIME_TYPE,"bucket_display_name","datetaken",Col.SIZE,Col.DATE_MODIFIED)
        try {
            contentResolver.query(collection,columns,null,null,null)?.use { c->
                while(c.moveToNext()) {
                    val mime=c.getString(2) ?: continue
                    if(!GalleryRules.media(mime) || c.getLong(5)<=0L) continue
                    result.add(LocalMedia(ContentUris.withAppendedId(collection,c.getLong(0)),c.getString(1)?:"Archivo",
                        mime,c.getString(3)?:"Teléfono",c.getLong(4).takeIf { it>0 } ?: c.getLong(6)*1000L,c.getLong(5),c.getLong(6)))
                }
            }
        } catch(_:SecurityException) { /* Only one media category may be granted. */ }
    }
    return result.sortedByDescending { it.date }
}
fun Context.thumbnail(uri:Uri):String? {
    if(Build.VERSION.SDK_INT<29) return null
    return runCatching {
        val bmp=contentResolver.loadThumbnail(uri,Size(200,200),null)
        val out=ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG,68,out)
        out.toByteArray().takeIf { it.size in 1..65536 }?.b64()
    }.getOrNull()
}
suspend fun Context.hashLocal(uri:Uri):String {
    val digest=MessageDigest.getInstance("SHA-256")
    requireNotNull(contentResolver.openInputStream(uri)).use { input ->
        val buf=ByteArray(128*1024)
        while(true) {
            currentCoroutineContext().ensureActive()
            val n=input.read(buf)
            if(n<0) break
            digest.update(buf,0,n)
        }
    }
    return digest.digest().b64()
}

fun Drive.camera(enabled:Boolean,wifi:Boolean) {
    val manager=androidx.work.WorkManager.getInstance(this)
    secrets.put("camera",if(enabled) "yes" else "no")
    secrets.put("wifi",if(wifi) "yes" else "no")
    if(!enabled) { manager.cancelUniqueWork("camera");return }
    val req=androidx.work.PeriodicWorkRequestBuilder<CameraWorker>(6,java.util.concurrent.TimeUnit.HOURS)
        .setConstraints(androidx.work.Constraints.Builder()
            .setRequiredNetworkType(if(wifi) androidx.work.NetworkType.UNMETERED else androidx.work.NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true).build())
        .setInputData(androidx.work.workDataOf("owner" to td.owner)).addTag("files").build()
    manager.enqueueUniquePeriodicWork("camera",androidx.work.ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,req)
}

class CameraWorker(ctx:Context,p:androidx.work.WorkerParameters):androidx.work.CoroutineWorker(ctx,p) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val app=applicationContext as Drive
        val owner=inputData.getLong("owner",0)
        try {
            withTimeout(60000){ app.ready.first { it } }
            check(owner!=0L && app.td.owner==owner && app.canReadGallery())
            val known=app.vault.entries.value.map { it.source }.toHashSet()
            for(item in app.listDeviceMedia().filter { it.album.equals("Camera",true) && it.stamp !in known }) {
                ensureActive()
                if(app.secrets.read("camera")!="yes") break
                if(app.secrets.read("wifi")=="yes") {
                    val net=app.getSystemService(android.net.ConnectivityManager::class.java)
                    if(net.getNetworkCapabilities(net.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)!=true)
                        return@withContext Result.retry()
                }
                app.vault.runTask("Cámara") {
                    check(owner==app.td.owner)
                    app.vault.upload(item.uri,"Cámara",item.stamp,item.date)
                }
            }
            Result.success()
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            app.td.error.value="Respaldo de cámara pendiente. Comprueba acceso a Fotos y conexión."
            if(Reliability.canRetry(runAttemptCount,e)) Result.retry() else Result.failure()
        }
    }
}
