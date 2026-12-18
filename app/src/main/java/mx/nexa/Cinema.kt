package mx.nexa

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import android.media.AudioManager
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

class Cinema:ComponentActivity() {
    private var compact by mutableStateOf(false)
    override fun onPictureInPictureModeChanged(mode:Boolean,config:android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(mode,config)
        compact=mode
    }
    override fun onStop() {
        super.onStop()
        if(!isChangingConfigurations && !isInPictureInPictureMode) finish()
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val app=application as Drive
        val chat=intent.getLongExtra("chat",0L)
        val id=intent.getStringExtra("uid")
        val local=intent.data
        val mark=intent.getStringExtra("mark") ?: run {finish();return}
        val entry=app.vault.entries.value.singleOrNull { it.uid==id && !it.privateItem && it.trashed==0L }
        if(!app.ready.value || chat!=app.td.owner || (local==null && entry==null)) {finish();return}
        setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                    if(!compact) Row {
                        TextButton(onClick={finish()}) {Text("Volver",color=Color.White)}
                        if(packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
                            TextButton(onClick={runCatching {enterPictureInPictureMode(PictureInPictureParams.Builder().build())}}) {
                                Text("Ventana flotante",color=Color.White)
                            }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                        if(local!=null) Player(local,mark) else StreamVideo(app.vault,requireNotNull(entry))
                        if(!compact) {
                            var feedback by remember { mutableStateOf("") }
                            val audio=getSystemService(AudioManager::class.java)
                            val music=AudioManager.STREAM_MUSIC
                            for(left in listOf(true,false)) Box(Modifier.align(if(left) Alignment.CenterStart else Alignment.CenterEnd)
                                .fillMaxHeight(.65f).fillMaxWidth(.18f).pointerInput(left) {
                                    var percent=0f
                                    detectVerticalDragGestures(onDragStart={
                                        percent=if(left) window.attributes.screenBrightness.takeIf {it>=0} ?: .5f
                                            else audio.getStreamVolume(music).toFloat()/audio.getStreamMaxVolume(music).coerceAtLeast(1)
                                    },onDragEnd={feedback=""},onDragCancel={feedback=""}) { change,dy->
                                        change.consume()
                                        percent=(percent-dy/size.height.coerceAtLeast(1)).coerceIn(if(left) .04f else 0f,1f)
                                        if(left) window.attributes=window.attributes.apply {screenBrightness=percent}
                                        else runCatching {audio.setStreamVolume(music,(audio.getStreamMaxVolume(music)*percent).roundToInt(),0)}
                                        feedback=(if(left) "Brillo " else "Volumen ")+(percent*100).roundToInt()+"%"
                                    }
                                })
                            if(feedback.isNotBlank()) Text(feedback,Modifier.background(Color.Black.copy(alpha=.68f)).padding(14.dp),color=Color.White)
                        }
                    }
                }
            }
        }
    }
}
fun Context.openMovie(app:Drive,uri:Uri?,entry:Entry?,mark:String) {
    startActivity(Intent(this,Cinema::class.java).apply {
        data=uri
        putExtra("chat",app.td.owner)
        putExtra("uid",entry?.uid)
        putExtra("mark",mark)
    })
}

@Composable
fun Details(uri:Uri) {
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val description by produceState("",uri) {
        value=withContext(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { src->
                    val exif=android.media.ExifInterface(src)
                    val w=exif.getAttributeInt("ImageWidth",0)
                    val h=exif.getAttributeInt("ImageLength",0)
                    val gps=FloatArray(2)
                    listOfNotNull(if(w*h>0) "$w × $h" else null,exif.getAttribute("Model"),
                        exif.getAttribute("DateTimeOriginal"),
                        exif.getAttribute("LensModel"),
                        exif.getAttributeInt("PhotographicSensitivity",exif.getAttributeInt("ISOSpeedRatings",0)).takeIf { it>0 }?.let { "ISO $it" },
                        exif.getAttributeDouble("FNumber",0.0).takeIf { it>0 }?.let { "ƒ/%.1f".format(it) },
                        exif.getAttributeDouble("FocalLength",0.0).takeIf { it>0 }?.let { "%.1f mm".format(it) },
                        exif.getAttributeDouble("ExposureTime",0.0).takeIf { it>0 }?.let { if(it<1) "1/${kotlin.math.round(1/it).toInt()} s" else "$it s" },
                        if(exif.getLatLong(gps)) "%.5f, %.5f".format(java.util.Locale.US,gps[0],gps[1]) else null).joinToString(" · ")
                }
            }.getOrNull().orEmpty()
        }
    }
    if(description.isNotBlank()) Text(description,color=Color.LightGray)
}
