package mx.nexa

import android.net.Uri
import android.content.Context
import android.os.Build
import android.util.Size
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val words=mapOf("dog" to "perro","cat" to "gato","food" to "comida","sky" to "cielo",
    "water" to "agua","plant" to "planta","tree" to "árbol","flower" to "flor","beach" to "playa",
    "mountain" to "montaña","bird" to "ave","car" to "auto","vehicle" to "vehículo",
    "sunset" to "atardecer","sea" to "mar","animal" to "animal","building" to "edificio",
    "room" to "habitación","city" to "ciudad","fruit" to "fruta","cloud" to "nube","nature" to "naturaleza")
suspend fun Drive.classify(items:List<LocalMedia>) {
    val client=ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
    try {
        for((index,item) in items.withIndex()) {
            currentCoroutineContext().ensureActive()
            if(!item.mime.startsWith("image/")) continue
            vault.progress.value="Etiquetas locales · ${index+1} / ${items.size}"
            val image=if(Build.VERSION.SDK_INT>=29) InputImage.fromBitmap(contentResolver.loadThumbnail(item.uri,Size(512,512),null),0)
                else InputImage.fromFilePath(this,item.uri)
            val tags=suspendCancellableCoroutine<String> { continuation ->
                client.process(image).addOnSuccessListener { labels ->
                    continuation.resume(labels.filter { it.confidence>=.72f }.take(8).joinToString(" ") {
                        val name=it.text.lowercase()
                        "$name ${words[name].orEmpty()}"
                    })
                }.addOnFailureListener {continuation.resumeWithException(it)}
            }
            secrets.put("labels-"+item.stamp,tags)
        }
    } finally { client.close() }
}
