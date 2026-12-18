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
import kotlinx.coroutines.sync.withLock

data class LocalMedia(val uri:Uri,val name:String,val mime:String,val album:String,val date:Long,val size:Long,val modified:Long,val folderId:String,val duration:Long=0L) {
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
fun Context.fullGalleryAccess()=photoPermissions().filterNot { it=="android.permission.READ_MEDIA_VISUAL_USER_SELECTED" }
    .all { checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED }

fun Context.listDeviceMedia(firstPage:((List<LocalMedia>)->Unit)?=null):List<LocalMedia> {
    if(!canReadGallery()) return emptyList()
    val result=mutableListOf<LocalMedia>()
    for(collection in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
        val videos=collection==MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val columns=arrayOf(Col._ID,Col.DISPLAY_NAME,Col.MIME_TYPE,"bucket_display_name","datetaken",Col.SIZE,Col.DATE_MODIFIED,"bucket_id") +
            (if(Build.VERSION.SDK_INT>=29) arrayOf(Col.VOLUME_NAME,Col.RELATIVE_PATH) else emptyArray<String>()) + (if(videos) arrayOf("duration") else emptyArray<String>())
        try {
            contentResolver.query(collection,columns,null,null,"date_added DESC")?.use { c->
                while(c.moveToNext()) {
                    val mime=c.getString(2) ?: continue
                    if(!GalleryRules.media(mime) || c.getLong(5)<=0L) continue
                    val volume=if(Build.VERSION.SDK_INT>=29) c.getString(8) ?: "external" else "external"
                    val path=if(Build.VERSION.SDK_INT>=29) c.getString(9).orEmpty() else ""
                    val folder=FolderRules.id(volume,path,c.getString(7) ?: c.getString(3).orEmpty())
                    result.add(LocalMedia(ContentUris.withAppendedId(collection,c.getLong(0)),c.getString(1)?:"Archivo",
                        mime,c.getString(3)?:"Teléfono",c.getLong(4).takeIf { it>0 } ?: c.getLong(6)*1000L,c.getLong(5),c.getLong(6),folder,if(videos) c.getLong(columns.lastIndex) else 0L))
                    if(result.size==144) firstPage?.invoke(result.sortedByDescending { it.date })
                }
            }
        } catch(_:SecurityException) { /* Only one media category may be granted. */ }
    }
    return result.sortedByDescending { it.date }
}
fun Context.thumbnail(uri:Uri):String? {
    if(Build.VERSION.SDK_INT<29) return null
    return runCatching {
        val bmp=contentResolver.loadThumbnail(uri,Size(384,384),null)
        val out=ByteArrayOutputStream()
        bmp.compress(if(Build.VERSION.SDK_INT>=30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP,80,out)
        if(out.size()>65536) {
            out.reset()
            val small=Bitmap.createScaledBitmap(bmp,maxOf(1,bmp.width/2),maxOf(1,bmp.height/2),true)
            small.compress(Bitmap.CompressFormat.WEBP,72,out)
            if(small!==bmp) small.recycle()
        }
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

fun Drive.photoSelection():Set<String>? {
    if(secrets.read("camera")!="yes") return emptySet()
    val json=secrets.read("photo-folders") ?: return null // a previous camera-only installation
    val array=org.json.JSONArray(json)
    return (0 until array.length()).map { array.getString(it) }.toSet()
}
fun Drive.interval()=secrets.read("interval")?.toIntOrNull()?.takeIf { it in listOf(1,6,12,24) } ?: 6
fun Drive.camera(enabled:Boolean,wifi:Boolean,folders:Set<String>?=null) {
    if(folders!=null) secrets.put("photo-folders",org.json.JSONArray(folders.toList()).toString())
    if(!enabled) secrets.remove("photo-folders")
    val manager=androidx.work.WorkManager.getInstance(this)
    secrets.put("camera",if(enabled) "yes" else "no")
    secrets.put("wifi",if(wifi) "yes" else "no")
    watchPhotos()
    if(!enabled) { manager.cancelUniqueWork("camera");return }
    val req=androidx.work.PeriodicWorkRequestBuilder<CameraWorker>(interval().toLong(),java.util.concurrent.TimeUnit.HOURS)
        .setInitialDelay(backupDelay(),java.util.concurrent.TimeUnit.MILLISECONDS)
        .setConstraints(androidx.work.Constraints.Builder()
            .setRequiredNetworkType(if(wifi || secrets.read("save-data")=="yes") androidx.work.NetworkType.UNMETERED else androidx.work.NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true).setRequiresCharging(secrets.read("charging")=="yes").build())
        .setInputData(androidx.work.workDataOf("owner" to td.owner)).addTag("files").build()
    manager.enqueueUniquePeriodicWork("camera",androidx.work.ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,req)
}

private val cameraLock=kotlinx.coroutines.sync.Mutex()

class CameraWorker(ctx:Context,p:androidx.work.WorkerParameters):androidx.work.CoroutineWorker(ctx,p) {
    override suspend fun doWork():Result=cameraLock.withLock { withContext(Dispatchers.IO) {
        val app=applicationContext as Drive
        val owner=inputData.getLong("owner",0)
        try {
            withTimeout(60000){ app.ready.first { it } }
            check(owner!=0L && app.td.owner==owner && app.canReadGallery())
            if(app.secrets.read("save-data")=="yes" && app.vault.blocks.metered) return@withContext Result.retry()
            app.vault.runTask("Comprobar cambios en Telegram") {
                check(owner==app.td.owner && app.vault.sync(auto=true)) { "Sincronización incompleta" }
            }
            val known=app.vault.entries.value.map { it.source }.toHashSet()
            val selected=app.photoSelection()
            val media=app.listDeviceMedia()
            val kind=app.secrets.read("camera-kind")
            val pending=BackupPolicy.order(media.filter { MediaRules.allows(kind,it.mime) &&
                FolderRules.pending(FolderRules.selected(it.folderId,it.album,selected),it.stamp,known) })
            val totals=pending.groupingBy { it.folderId }.eachCount()
            val processed=mutableMapOf<String,Int>()
            for((index,item) in pending.withIndex()) {
                val count=processed[item.folderId] ?: 0
                app.vault.batch.value=BackupBatch(owner,index,pending.size,item.stamp,item.album,count,totals.getValue(item.folderId))
                ensureActive()
                if(app.secrets.read("camera")!="yes") return@withContext Result.success()
                if(kind!=app.secrets.read("camera-kind")) return@withContext Result.retry()
                if(app.secrets.read("wifi")=="yes") {
                    val net=app.getSystemService(android.net.ConnectivityManager::class.java)
                    if(net.getNetworkCapabilities(net.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)!=true)
                        return@withContext Result.retry()
                }
                app.vault.runTask("Fotos ${index+1}/${pending.size}") {
                    check(owner==app.td.owner)
                    ensureActive()
                    check(MediaRules.allows(app.secrets.read("camera-kind"),item.mime))
                    check(FolderRules.selected(item.folderId,item.album,app.photoSelection()))
                    app.vault.upload(item.uri,if(item.album.equals("Camera",true)) "Cámara" else item.album,item.stamp,item.date)
                }
                processed[item.folderId]=count+1
            }
            app.secrets.put(app.vault.scopeName("last-backup"),System.currentTimeMillis().toString())
            app.vault.report.value="Respaldo revisado · ${pending.size} elementos procesados"
            Result.success()
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            app.td.error.value="Respaldo de fotos pendiente. Comprueba acceso a Fotos y conexión."
            if(Reliability.canRetry(runAttemptCount,e)) Result.retry() else Result.failure()
        } finally {
            app.vault.batch.value=null
            if(inputData.getBoolean("watch",false) && !isStopped && owner==app.td.owner) app.watchPhotos()
        }
    } }
}

fun Drive.startMinute()=secrets.read("backup-minute")?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0
fun Drive.startHour()=secrets.read("backup-hour")?.toIntOrNull()?.takeIf { it in 0..23 } ?: -1
fun Drive.backupDelay():Long {
    val hour=startHour()
    if(hour<0) return 0
    val now=java.time.ZonedDateTime.now()
    var next=now.withHour(hour).withMinute(startMinute()).withSecond(0).withNano(0)
    if(!next.isAfter(now)) next=next.plusDays(1)
    return java.time.Duration.between(now,next).toMillis()
}
