package mx.nexa

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.File
import kotlinx.coroutines.*

internal fun Context.quickPrefix(uri:Uri):String?=runCatching {
    contentResolver.openInputStream(uri)?.use { input->
        val buffer=ByteArray(32768)
        var n=0
        while(n<buffer.size) {
            val read=input.read(buffer,n,buffer.size-n)
            if(read<=0) break
            n+=read
        }
        Integrity.digestHex(buffer.copyOf(n))
    }
}.getOrNull()

// A temporary derivative is never written to MediaStore. Keep originals for unsupported formats.
private fun Context.compactJpeg(item:LocalMedia):File? {
    if(Build.VERSION.SDK_INT<28 || item.mime!="image/jpeg" || item.size<524288L) return null
    val dir=File(cacheDir,"compact").apply {mkdirs()}
    val output=File.createTempFile("image-",".jpg",dir)
    try {
        val photo=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,item.uri)) { decoder,info,_->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val w=info.size.width
            val h=info.size.height
            val ratio=minOf(1.0,2560.0/maxOf(w,h))
            decoder.setTargetSize((w*ratio).toInt().coerceAtLeast(1),(h*ratio).toInt().coerceAtLeast(1))
        }
        try {
            output.outputStream().use {check(photo.compress(Bitmap.CompressFormat.JPEG,86,it))}
        } finally {photo.recycle()}
        if(output.length() in 1 until item.size) return output
    } catch(_:Exception) { /* Use the original when the platform cannot decode it. */ }
    output.delete()
    return null
}

internal suspend fun Drive.backupPhoto(item:LocalMedia) {
    val folder=if(item.album.equals("Camera",true)) "Cámara" else item.album
    val copy=if(secrets.read("quality")=="compact") compactJpeg(item) else null
    try {
        currentCoroutineContext().ensureActive()
        if(copy==null) vault.upload(item.uri,folder,item.stamp,item.date)
        else vault.upload(Uri.fromFile(copy),folder,item.stamp,item.date,derivative=item)
    } finally {copy?.delete()}
}
