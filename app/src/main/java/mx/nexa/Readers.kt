package mx.nexa

import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.*
import android.widget.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import java.io.File

@Composable
fun StreamVideo(vault:Vault,entry:Entry) {
    BlockPlayer(vault.store,entry.uid) { VaultSource(vault,entry) }
}

@Composable
internal fun BlockPlayer(store:Secure,uid:String,create:()->android.media.MediaDataSource) {
    val ctx=LocalContext.current
    val source=remember(uid){create()}
    val player=remember(uid){MediaPlayer()}
    var failed by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var muted by remember(uid) { mutableStateOf(store.read("autoplay")=="yes") }
    var position by remember { mutableFloatStateOf(0f) }
    var speed by remember { mutableFloatStateOf(1f) }
    val marker="play-"+uid
    var duration by remember { mutableIntStateOf(1) }
    var aspect by remember { mutableFloatStateOf(1.77f) }
    val scope=rememberCoroutineScope()
    DisposableEffect(player) {
        val life=(ctx as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,evt->if(evt==Lifecycle.Event.ON_PAUSE && ctx !is Cinema && ready && playing) {player.pause();playing=false} }
        life?.addObserver(observer)
        player.setOnPreparedListener {
            ready=true
            duration=it.duration.coerceAtLeast(1)
            position=(store.read(marker)?.toIntOrNull() ?: 0).coerceIn(0,duration).toFloat()
            if(position>0) it.seekTo(position.toInt())
            if(it.videoHeight>0) aspect=it.videoWidth.toFloat()/it.videoHeight
            if(muted && life?.currentState?.isAtLeast(Lifecycle.State.RESUMED)==true) {
                it.setVolume(0f,0f);it.start();playing=true
            }
        }
        player.setOnCompletionListener { playing=false;position=0f;it.seekTo(0) }
        player.setOnErrorListener { _,_,_->failed=true;ready=false;playing=false;true }
        onDispose {
            life?.removeObserver(observer)
            if(ready) runCatching { store.put(marker,if(position+2000<duration) position.toInt().toString() else "0") }
            source.close();player.release()
        }
    }
    LaunchedEffect(playing) {while(playing) { position=player.currentPosition.toFloat();delay(400) }}
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
        if(failed) Text("No se pudo reproducir. Comprueba la conexión o guarda una copia.",color=androidx.compose.ui.graphics.Color.White)
        else {
            AndroidView(factory={ context-> SurfaceView(context).apply {
                holder.addCallback(object:SurfaceHolder.Callback {
                    var started=false
                    override fun surfaceCreated(h:SurfaceHolder) {
                        player.setDisplay(h)
                        if(!started) {
                            started=true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO){player.setDataSource(source)}
                                    player.prepareAsync()
                                } catch(_:Exception) {failed=true}
                            }
                        }
                    }
                    override fun surfaceChanged(h:SurfaceHolder,f:Int,w:Int,height:Int) {}
                    override fun surfaceDestroyed(h:SurfaceHolder) {runCatching {player.setDisplay(null)}}
                })
            }},modifier=Modifier.weight(1f,fill=false).aspectRatio(aspect))
            if(!ready) CircularProgressIndicator()
            else Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={if(playing) player.pause() else player.start();playing=!playing}) {
                    Text(if(playing) "Pausa" else "Reproducir",color=androidx.compose.ui.graphics.Color.White)
                }
                TextButton(onClick={
                    muted=!muted
                    val level=if(muted) 0f else 1f
                    player.setVolume(level,level)
                }) { Text(if(muted) "Sonido" else "Silenciar",color=androidx.compose.ui.graphics.Color.White) }
                TextButton(enabled=playing,onClick={
                    val desired=when(speed){1f->1.25f;1.25f->1.5f;1.5f->2f;else->1f}
                    runCatching { player.playbackParams=player.playbackParams.setSpeed(desired);speed=desired }
                }) { Text("${speed}×",color=androidx.compose.ui.graphics.Color.White) }
                Slider(position,{position=it;player.seekTo(it.toInt())},valueRange=0f..duration.toFloat(),modifier=Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun PdfView(app:Drive,entry:Entry,close:()->Unit) {
    var file by remember {mutableStateOf<File?>(null)}
    var issue by remember {mutableStateOf(false)}
    var count by remember {mutableIntStateOf(0)}
    var page by remember {mutableIntStateOf(0)}
    var zoom by remember(page) {mutableFloatStateOf(1f)}
    var pan by remember(page) {mutableStateOf(Offset.Zero)}
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(entry.id) {
        val temp=File.createTempFile("nx-view-",".pdf",File(app.cacheDir,"view").apply{mkdirs()})
        try {
            withContext(Dispatchers.IO) {app.vault.runTask("PDF") {app.vault.preview(entry,temp)}}
            file=temp
            awaitCancellation()
        } catch(e:CancellationException){throw e}
          catch(_:Exception){issue=true}
        finally {temp.delete()}
    }
    LaunchedEffect(file,page) {
        val doc=file ?: return@LaunchedEffect
        try {
            val result=withContext(Dispatchers.IO) {
                PdfRenderer(ParcelFileDescriptor.open(doc,ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                    pdf.openPage(page).use { p->
                        val factor=2100f/maxOf(p.width,p.height)
                        val image=Bitmap.createBitmap((factor*p.width).toInt().coerceAtLeast(1),(factor*p.height).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                        image.eraseColor(Color.WHITE)
                        p.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        image to pdf.pageCount
                    }
                }
            }
            count=result.second;bitmap=result.first
        } catch(e:CancellationException){throw e}
          catch(_:Exception){issue=true}
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(12.dp)) {
                TextButton(onClick=close){Text("Cerrar · ${entry.name}",maxLines=1)}
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                    if(issue) Text("PDF no disponible o protegido por contraseña")
                    else bitmap?.let { image ->
                        Box(Modifier.fillMaxSize().clipToBounds().pointerInput(page) {
                            detectTransformGestures { _,delta,scale,_->
                                zoom=(zoom*scale).coerceIn(1f,5f)
                                val x=size.width*(zoom-1)/2f
                                val y=size.height*(zoom-1)/2f
                                pan=Offset((pan.x+delta.x).coerceIn(-x,x),(pan.y+delta.y).coerceIn(-y,y))
                            }
                        }) { Image(image.asImageBitmap(),entry.name,Modifier.fillMaxSize().graphicsLayer{
                            scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y
                        }) }
                    } ?: CircularProgressIndicator()
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    TextButton(enabled=page>0,onClick={page--}){Text("Anterior")}
                    Text("${page+1} / $count")
                    TextButton(enabled=page+1<count,onClick={page++}){Text("Siguiente")}
                }
            }
        }
    }
}

@Composable
fun PhotoEdit(uri:Uri,close:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var angle by remember { mutableIntStateOf(0) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var crop by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        source=withContext(Dispatchers.IO) {
            runCatching {
                if(android.os.Build.VERSION.SDK_INT>=28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder,info,_->
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    val largest=maxOf(info.size.width,info.size.height)
                    if(largest>3072) decoder.setTargetSampleSize((largest+3071)/3072)
                } else {
                    val opt=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,opt) }
                    opt.inSampleSize=1
                    while(maxOf(opt.outWidth,opt.outHeight)/opt.inSampleSize>3072) opt.inSampleSize*=2
                    opt.inJustDecodeBounds=false
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,opt) }
                }
            }.getOrNull()
        }
        failed=source==null
    }
    val filter=remember(brightness) { android.graphics.ColorMatrixColorFilter(floatArrayOf(
        1f,0f,0f,0f,brightness, 0f,1f,0f,0f,brightness, 0f,0f,1f,0f,brightness, 0f,0f,0f,1f,0f)) }
    val save=rememberLauncherForActivityResult(CreateDocument("image/jpeg")) { target->
        val original=source
        if(target!=null && original!=null) {
            saving=true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val side=minOf(original.width,original.height)
                        val w=if(crop) side else original.width
                        val h=if(crop) side else original.height
                        val rotated=angle%180!=0
                        val out=Bitmap.createBitmap(if(rotated) h else w,if(rotated) w else h,Bitmap.Config.ARGB_8888)
                        val canvas=android.graphics.Canvas(out)
                        canvas.drawColor(Color.WHITE)
                        canvas.translate(out.width/2f,out.height/2f)
                        canvas.rotate(angle.toFloat())
                        canvas.drawBitmap(original,-original.width/2f,-original.height/2f,Paint().apply {colorFilter=filter})
                        requireNotNull(context.contentResolver.openOutputStream(target,"wt")).use {check(out.compress(Bitmap.CompressFormat.JPEG,94,it))}
                        out.recycle()
                    }
                    close()
                } catch(_:Exception) {failed=true}
                finally {saving=false}
            }
        }
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(14.dp)) {
                Text("Editar copia JPEG · hasta 3072 px")
                Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
                    if(failed) Text("No se pudo leer o guardar la imagen")
                    else if(source==null) CircularProgressIndicator()
                    else AndroidView(factory={ ImageView(it) },modifier=Modifier.fillMaxSize(),update={ v->
                        val b=source!!
                        v.setImageBitmap(b)
                        v.colorFilter=filter
                        v.post {
                            val side=minOf(b.width,b.height)
                            val w=if(crop) side else b.width
                            val h=if(crop) side else b.height
                            val rotated=angle%180!=0
                            val scale=minOf(v.width.toFloat()/(if(rotated) h else w),v.height.toFloat()/(if(rotated) w else h))
                            v.scaleType=ImageView.ScaleType.MATRIX
                            v.imageMatrix=Matrix().apply {setTranslate(-b.width/2f,-b.height/2f);postRotate(angle.toFloat());postScale(scale,scale);postTranslate(v.width/2f,v.height/2f)}
                            val r=(side*scale/2).toInt()
                            v.clipBounds=if(crop) Rect(v.width/2-r,v.height/2-r,v.width/2+r,v.height/2+r) else null
                        }
                    })
                }
                Text("Brillo")
                Slider(brightness,{brightness=it},valueRange=-75f..75f)
                Row {
                    TextButton(onClick={angle=(angle+90)%360}){Text("Girar")}
                    TextButton(onClick={crop=!crop}){Text(if(crop) "Sin recorte" else "Cuadrado")}
                }
                Row {
                    TextButton(onClick=close){Text("Cancelar")}
                    Button(enabled=source!=null && !saving,onClick={save.launch("NexaDrive-${System.currentTimeMillis()}.jpg")}){Text("Guardar copia")}
                }
            }
        }
    }
}
