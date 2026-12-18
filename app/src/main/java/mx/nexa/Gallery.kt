package mx.nexa

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.lifecycle.*
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun todayKey()=LocalDate.now()

internal data class Tile(val local:LocalMedia?,val cloud:Entry?) {
    val key=local?.uri?.toString() ?: "cloud-${cloud!!.id}"
    val name=cloud?.name ?: local!!.name
    val video=(cloud?.mime ?: local!!.mime).startsWith("video/")
    val duration=if(video) MediaRules.duration(local?.duration?.takeIf { it>0 } ?: cloud?.meta?.optLong("duration") ?: 0L) else ""
    val date=cloud?.date?.takeIf { it>0 } ?: local?.date ?: 0L
    val album=cloud?.folder?.ifBlank { "Raíz" } ?: local!!.album
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(tile:Tile,app:Drive,selected:Boolean,click:()->Unit,hold:()->Unit,cover:Boolean=false,star:Boolean=false,selecting:Boolean=false,status:String="") {
    val context=LocalContext.current
    val haptic=androidx.compose.ui.platform.LocalHapticFeedback.current
    val bytes by produceState<ByteArray?>(null,tile.key,tile.cloud?.uid) {
        if(tile.local==null && tile.cloud!=null) value=withContext(Dispatchers.IO) { app.vault.thumbnail(tile.cloud) }
    }
    val thumbSize=if(cover) 512 else if(Runtime.getRuntime().maxMemory()<256L*1048576) 224 else 320
    val request=remember(tile.key,bytes,tile.local?.stamp,tile.cloud?.uid,thumbSize) {
        ImageRequest.Builder(context).data(tile.local?.uri ?: bytes)
            .diskCachePolicy(CachePolicy.DISABLED).size(thumbSize).apply {
                if(tile.video && tile.local!=null) decoderFactory(VideoFrameDecoder.Factory())
                if(tile.local==null && tile.cloud!=null && !tile.cloud.privateItem)
                    memoryCacheKey("thumb/"+thumbSize+"/"+app.td.saved+"/"+app.td.owner+"/"+tile.cloud.uid)
                if(tile.cloud?.privateItem==true) memoryCachePolicy(CachePolicy.DISABLED)
            }.build()
    }
    val colors=MaterialTheme.colorScheme
    val hasPreview=tile.local!=null || bytes!=null
    val inset by animateDpAsState(if(selected) 6.dp else 0.dp,tween(145),label="Selección de foto")
    val shape=RoundedCornerShape(if(cover) 15.dp else 3.dp+inset)
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
        .background(if(selected) colors.primaryContainer else colors.surfaceVariant)
        .combinedClickable(onClick=click,onLongClick={ haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress);hold() })
        .semantics { if(selected) stateDescription="Seleccionada" }) {
        if(hasPreview) AsyncImage(request,tile.name,
            Modifier.fillMaxSize().padding(inset).clip(shape),contentScale=ContentScale.Crop)
        else Column(Modifier.align(Alignment.Center).padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Symbol(if(tile.video) Mark.Play else Mark.Photos,sizeDp=26,tint=colors.onSurfaceVariant)
            Text(tile.name,maxLines=1,fontSize=11.sp,overflow=TextOverflow.Ellipsis)
        }
        if(!cover && !selected && (star || tile.video || status.isNotEmpty() || tile.local==null)) {
            val ink=if(hasPreview) Color.White else colors.onSurfaceVariant
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().drawWithCache {
                val shade=Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.56f)))
                onDrawBehind { if(hasPreview) drawRect(shade) }
            }.padding(start=6.dp,end=6.dp,top=14.dp,bottom=5.dp),
                horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                if(star) Symbol(Mark.Heart,"Favorito",15,ink,true)
                if(tile.video) {
                    Symbol(Mark.Play,"Video",13,ink)
                    if(tile.duration.isNotEmpty()) Text(tile.duration,color=ink,fontSize=10.sp,maxLines=1,modifier=Modifier.weight(1f,fill=false))
                }
                if(!tile.video || tile.duration.isEmpty()) Spacer(Modifier.weight(1f))
                val mark=when(status) {
                    "Verificada" -> Mark.Check
                    "Solo aquí" -> Mark.Phone
                    "Subiendo" -> Mark.Transfer
                    "Pendiente" -> Mark.Clock
                    "Error" -> Mark.Info
                    else -> if(tile.local==null) Mark.Cloud else null
                }
                if(mark!=null) Symbol(mark,status.ifEmpty { "En la nube" },15,if(status=="Error") Color(0xffffb4a9) else ink,true)
            }
        }
        if(tile.cloud!=null && tile.cloud.trashed>0) {
            val days=CloudRemoval.daysLeft(tile.cloud.trashed,System.currentTimeMillis(),tile.cloud.trashDays)
            Text(if(tile.cloud.trashDays==0) "Sin límite" else "$days días",Modifier.align(Alignment.TopEnd).padding(4.dp)
                .background(Color.Black.copy(alpha=.72f),RoundedCornerShape(8.dp)).padding(horizontal=5.dp),
                fontSize=11.sp,color=Color.White)
        }
        if(selecting) Box(Modifier.padding(6.dp).size(21.dp)
            .background(if(selected) colors.primary else Color.Black.copy(alpha=.20f),CircleShape)
            .border(1.5.dp,Color.White,CircleShape),contentAlignment=Alignment.Center) {
                if(selected) Symbol(Mark.Check,sizeDp=15,tint=colors.onPrimary,heavy=true)
            }
    }
}

@Composable
fun Player(uri:Uri,mark:String) {
    val context=LocalContext.current
    val storage=(context.applicationContext as Drive).secrets
    val player=remember(uri) { ExoPlayer.Builder(context).build().apply {
        setMediaItem(MediaItem.fromUri(uri))
        if(storage.read("autoplay")=="yes") { volume=0f;playWhenReady=true }
        seekTo(storage.read("play-$mark")?.toLongOrNull() ?: 0L)
        prepare()
    } }
    DisposableEffect(player) {
        val life=(context as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_PAUSE && context !is Cinema) player.pause() }
        life?.addObserver(observer)
        onDispose {
            life?.removeObserver(observer)
            val ms=player.currentPosition
            runCatching { storage.put("play-$mark",if(ms+2000<player.duration) ms.toString() else "0") }
            player.release()
        }
    }
    var muted by remember(player) {mutableStateOf(player.volume==0f)}
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory={ PlayerView(it).apply { this.player=player } },modifier=Modifier.fillMaxSize())
        TextButton(onClick={muted=!muted;player.volume=if(muted) 0f else 1f},
            modifier=Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha=.6f),CircleShape)) {
            Text(if(muted) "Activar sonido" else "Silenciar",color=Color.White)
        }
    }
}

@Composable
internal fun Viewer(app:Drive,tile:Tile,previous:(()->Unit)?,next:(()->Unit)?,slides:Boolean,toggleSlides:()->Unit,removeCloud:(()->Unit)?,close:()->Unit,canPresent:Boolean=next!=null) {
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        key(tile.key) {
            PhotoContent(app,tile,previous,next,slides,toggleSlides,removeCloud,close,canPresent)
        }
    }
}

@Composable
private fun PhotoContent(app:Drive,tile:Tile,previous:(()->Unit)?,next:(()->Unit)?,slides:Boolean,toggleSlides:()->Unit,removeCloud:(()->Unit)?,close:()->Unit,canPresent:Boolean) {
    val context=LocalContext.current
    val locked=app.vault.uiBusy()
    val goNext by rememberUpdatedState(next)
    val goBack by rememberUpdatedState(previous)
    var attempt by remember { mutableIntStateOf(0) }
    var remote by remember { mutableStateOf(tile.local==null) }
    var uri by remember(attempt,remote) { mutableStateOf(if(remote) null else tile.local?.uri) }
    var failure by remember(attempt,remote) { mutableStateOf<String?>(null) }
    var ready by remember(attempt,remote) { mutableStateOf(false) }
    val chat=remember { app.td.owner }
    LaunchedEffect(attempt,remote) {
        if(!remote || tile.video) return@LaunchedEffect
        val file=File(File(context.cacheDir,"view"),java.util.UUID.randomUUID().toString())
        try {
            withTimeout(90000L) {
                withContext(Dispatchers.IO) {
                    file.parentFile?.mkdirs()
                    app.vault.photoPreview(requireNotNull(tile.cloud),file,chat)
                }
            }
            uri=Uri.fromFile(file)
            awaitCancellation()
        } catch(_:TimeoutCancellationException) {
            failure="Telegram tardó demasiado en responder."
        } catch(e:CancellationException) { throw e }
          catch(_:MessageMissing) { failure="La copia ya no está disponible. Sincroniza la galería." }
          catch(_:Exception) { failure="No se pudo verificar la copia. Revisa la conexión y sincroniza." }
        finally { file.delete() }
    }
    val favorites by app.vault.stars.collectAsState()
    var immersive by remember { mutableStateOf(false) }
    val tapsScope=rememberCoroutineScope()
    var delayedTap by remember { mutableStateOf<Job?>(null) }
    val preview by produceState<Any?>(tile.local?.uri,tile.key) {
        if(tile.local==null && !tile.video && tile.cloud!=null)
            value=withContext(Dispatchers.IO) { app.vault.thumbnail(tile.cloud) }
    }
    var editingPhoto by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    LaunchedEffect(slides,ready,info,editingPhoto,options) {
        if(slides && !info && !editingPhoto && !options && ready) {
            delay(4500)
            goNext?.invoke() ?: toggleSlides()
        }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    val date=if(tile.date>0) Instant.ofEpochMilli(tile.date).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy  ·  HH:mm",Locale.forLanguageTag("es-MX"))) else "Sin fecha"
    val scale=remember { androidx.compose.animation.core.Animatable(if(tile.video) 1f else .96f) }
    var closing by remember { mutableStateOf(false) }
    val latestClose by rememberUpdatedState(close)
    LaunchedEffect(closing) {
        if(closing) { scale.animateTo(.93f,tween(125));latestClose() }
        else scale.animateTo(1f,tween(175))
    }
    val chrome=!immersive || info || failure!=null || tile.video
    val backdrop=if(chrome) androidx.compose.ui.graphics.lerp(Color.Black,MaterialTheme.colorScheme.primary,.13f) else Color.Black
    Column(Modifier.fillMaxSize().background(backdrop).safeDrawingPadding()) {
        if(editingPhoto && uri!=null) PhotoEdit(requireNotNull(uri)){editingPhoto=false}
        if(chrome) Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={closing=true}){ Symbol(Mark.Back,"Volver",tint=Color.White) }
            Text(date,Modifier.weight(1f),maxLines=1,color=Color.White,fontSize=15.sp)
            tile.cloud?.let { e->
                IconButton(enabled=!locked && e.trashed==0L,onClick={app.task("Favorito"){star(e)}}) {
                    Symbol(Mark.Heart,"Favorito",tint=if(e.uid in favorites) Color(0xFFFFACC2) else Color.White,heavy=e.uid in favorites)
                }
            }
            if(removeCloud!=null) {
                IconButton(enabled=!locked,onClick=removeCloud) {
                    Symbol(Mark.Bin,CloudRemoval.action,tint=if(locked) Color.Gray else Color.White)
                }
            }
            if((!tile.video && (canPresent || slides)) || (tile.cloud?.privateItem!=true && (tile.cloud?.trashed ?: 0L)==0L)) Box {
                IconButton(onClick={options=true}) { Symbol(Mark.More,"Más opciones",tint=Color.White) }
                DropdownMenu(expanded=options,onDismissRequest={options=false}) {
                    if(tile.cloud?.privateItem!=true && (tile.cloud?.trashed ?: 0L)==0L) {
                        DropdownMenuItem(text={Text("Compartir")},enabled=tile.local!=null || !locked,onClick={
                            options=false
                            if(slides) toggleSlides()
                            if(tile.local!=null) {
                                val send=Intent(Intent.ACTION_SEND).setType(tile.local.mime)
                                    .putExtra(Intent.EXTRA_STREAM,tile.local.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                runCatching {context.startActivity(Intent.createChooser(send,"Compartir"))}
                                    .onFailure {app.td.error.value="No se pudo compartir el archivo."}
                            } else tile.cloud?.let {app.shareCopy(it);close()}
                        })
                    }
                    if(!tile.video && (canPresent || slides)) DropdownMenuItem(
                        text={Text(if(slides) "Detener presentación" else "Presentación")},
                        leadingIcon={Symbol(Mark.Albums)},enabled=ready || slides,
                        onClick={options=false;info=false;toggleSlides()})
                }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).graphicsLayer {scaleX=scale.value;scaleY=scale.value},
            contentAlignment=Alignment.Center) {
            val source=uri
            if(!ready && failure==null && !tile.video && preview!=null) {
                val small=remember(preview) { ImageRequest.Builder(context).data(preview).size(320)
                    .memoryCachePolicy(if(tile.local==null) CachePolicy.DISABLED else CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.DISABLED).build() }
                AsyncImage(small,null,Modifier.fillMaxSize())
            }
            when {
                failure!=null -> Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(failure.orEmpty(),color=Color.White)
                    Button(onClick={ remote=tile.local==null;attempt++ }) { Text("Reintentar") }
                }
                source==null && tile.video && tile.cloud!=null -> StreamVideo(app.vault,tile.cloud)
                source==null -> CircularProgressIndicator()
                tile.video -> Player(source,requireNotNull(tile.local).stamp)
                else -> {
                    val touch=Modifier.pointerInput(source) {
                        var last=0L
                        var previousPoint=Offset.Zero
                        awaitEachGesture {
                            val down=awaitFirstDown(requireUnconsumed=false)
                            var taps=true
                            var swipe=Offset.Zero
                            var pinch=zoom>1f
                            do {
                                val event=awaitPointerEvent()
                                if(event.changes.size>1) pinch=true
                                if(event.changes.size>1 || (event.changes.first().position-down.position).getDistance()>viewConfiguration.touchSlop) taps=false
                                val pan=event.calculatePan()
                                if(pinch) {
                                    val prior=zoom
                                    zoom=(zoom*event.calculateZoom()).coerceIn(1f,6f)
                                    val anchor=event.calculateCentroid(useCurrent=false)
                                    val moved=if(anchor==Offset.Unspecified) shift+pan else {
                                        val focal=anchor-Offset(size.width/2f,size.height/2f)
                                        (shift-focal)*(zoom/prior)+focal+pan
                                    }
                                    val x=size.width*(zoom-1f)/2
                                    val y=size.height*(zoom-1f)/2
                                    shift=Offset(moved.x.coerceIn(-x,x),moved.y.coerceIn(-y,y))
                                } else swipe+=pan
                                event.changes.forEach { it.consume() }
                            } while(event.changes.any { it.pressed })
                            if(taps) {
                                if(last>0 && down.uptimeMillis-last in 40L..viewConfiguration.doubleTapTimeoutMillis &&
                                    (previousPoint-down.position).getDistance()<viewConfiguration.touchSlop*5) {
                                    delayedTap?.cancel()
                                    zoom=if(zoom>1f) 1f else 2.5f
                                    shift=if(zoom==1f) Offset.Zero else Offset((size.width/2f-down.position.x)*(zoom-1),(size.height/2f-down.position.y)*(zoom-1))
                                    last=0L
                                } else {
                                    last=down.uptimeMillis;previousPoint=down.position
                                    val wait=viewConfiguration.doubleTapTimeoutMillis
                                    delayedTap?.cancel()
                                    delayedTap=tapsScope.launch { delay(wait); if(info) info=false else immersive=!immersive }
                                }
                            } else last=0L
                            if(!pinch && kotlin.math.abs(swipe.y)>size.height*.14f && kotlin.math.abs(swipe.y)>kotlin.math.abs(swipe.x)) {
                                if(swipe.y<0) info=true else if(info) info=false else if(immersive) immersive=false else closing=true
                            }
                            if(!pinch && kotlin.math.abs(swipe.x)>size.width*.18f && kotlin.math.abs(swipe.x)>kotlin.math.abs(swipe.y)) {
                                if(swipe.x<0) goNext?.invoke() else goBack?.invoke()
                            }
                        }
                    }
                    val request=remember(source,attempt){ImageRequest.Builder(context).data(source).crossfade(130).size(if(Runtime.getRuntime().maxMemory()<256L*1048576) 1200 else 2048)
                        .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(if(!remote && tile.cloud?.privateItem!=true) CachePolicy.ENABLED else CachePolicy.DISABLED).build()}
                    AsyncImage(request,tile.name,Modifier.fillMaxSize().testTag(if(ready) "photo-ready" else "photo-loading").then(touch)
                        .graphicsLayer(scaleX=zoom,scaleY=zoom,translationX=shift.x,translationY=shift.y),
                        onSuccess={ready=true},
                        onError={
                            if(!remote && tile.cloud!=null) remote=true
                            else failure=if(remote) "No se pudo leer la foto de Telegram." else "No se pudo leer la foto. Revisa los permisos."
                        })
                    if(!ready) CircularProgressIndicator()
                }
            }
        }
        if(info) Column(Modifier.fillMaxWidth().heightIn(max=160.dp).verticalScroll(rememberScrollState()).background(Color(0xFF202124),RoundedCornerShape(18.dp)).padding(18.dp)) {
            if(!tile.video) uri?.let { Details(it) }
            Text(tile.name,color=Color.White,fontWeight=FontWeight.Medium)
            Text(tile.album+" · "+android.text.format.Formatter.formatFileSize(context,tile.cloud?.size ?: tile.local!!.size),color=Color.LightGray)
            Text(if(tile.cloud!=null) "Copia cifrada en NexaDrive" else "Solo en el dispositivo",color=Color.LightGray)
        }
        if(chrome) Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(horizontal=4.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceEvenly) {
            IconButton(enabled=previous!=null,onClick={goBack?.invoke()}) {
                Symbol(Mark.Back,"Anterior",tint=if(previous!=null) Color.White else Color.Gray)
            }
            if(tile.video && tile.cloud?.privateItem!=true && (tile.cloud?.trashed ?: 0L)==0L) {
                IconButton(onClick={
                    context.openMovie(app,tile.local?.uri,tile.cloud,tile.local?.stamp ?: requireNotNull(tile.cloud).uid)
                    close()
                }) { Symbol(Mark.Expand,"Pantalla completa",tint=Color.White) }
            }
            if(slides && !tile.video) TextButton(onClick=toggleSlides) { Text("Detener",color=Color.White) }
            if(tile.cloud==null && tile.local!=null) {
                IconButton(onClick={
                    val owner=app.td.owner
                    app.act { app.uploads.add(tile.local.uri,tile.local.album,owner,tile.local) }
                    close()
                }) { Symbol(Mark.Cloud,"Respaldar",tint=Color.White) }
            }
            if(ready && tile.cloud?.privateItem!=true) IconButton(onClick={editingPhoto=true}) {Symbol(Mark.Edit,"Editar",tint=Color.White)}
            IconButton(onClick={info=!info}) { Symbol(Mark.Info,"Detalles",tint=if(info) Color(0xffa8c7fa) else Color.White) }
            IconButton(enabled=next!=null,onClick={goNext?.invoke()},modifier=Modifier.graphicsLayer(rotationZ=180f)) {
                Symbol(Mark.Back,"Siguiente",tint=if(next!=null) Color.White else Color.Gray)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Gallery(app:Drive,collections:Boolean,searching:Boolean,timeline:LazyGridState,unlock:(()->Unit)->Unit,openFiles:(String)->Unit) {
    val context=LocalContext.current
    val entries by app.vault.entries.collectAsState()
    val stars by app.vault.stars.collectAsState()
    val busy=app.vault.uiBusy()
    var local by remember { mutableStateOf<List<LocalMedia>>(emptyList()) }
    var scanned by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf(context.canReadGallery()) }
    var fullAccess by remember { mutableStateOf(context.fullGalleryAccess()) }
    val permission=rememberLauncherForActivityResult(RequestMultiplePermissions()) { refresh++ }
    LaunchedEffect(refresh) {
        allowed=context.canReadGallery()
        fullAccess=context.fullGalleryAccess()
        val initial=!scanned
        val scan=this
        local=try { withContext(Dispatchers.IO){
            context.listDeviceMedia { page->
                if(initial) scan.launch(Dispatchers.Main) { if(!scanned && allowed) local=page }
            }
        } }
            catch(cancel:CancellationException) { throw cancel }
            catch(_:Exception) { app.td.error.value="No se pudo leer la galería. Revisa Fotos y videos en los permisos de Android."; emptyList() }
        scanned=true
    }
    DisposableEffect(allowed,context) {
        val handler=android.os.Handler(android.os.Looper.getMainLooper())
        val reload=Runnable { refresh++ }
        val observer=object:android.database.ContentObserver(handler) {
            override fun onChange(selfChange:Boolean) {
                handler.removeCallbacks(reload)
                handler.postDelayed(reload,1500)
            }
        }
        if(allowed) runCatching {
            for(uri in listOf(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI))
                context.contentResolver.registerContentObserver(uri,true,observer)
        }
        onDispose {
            handler.removeCallbacks(reload)
            context.contentResolver.unregisterContentObserver(observer)
        }
    }
    var section by remember(collections) { mutableStateOf(if(collections) "Álbumes" else "Todo") }
    var album by remember(collections) { mutableStateOf("") }
    val prefs=remember { context.getSharedPreferences("gallery-ui",0) }
    var columns by remember { mutableIntStateOf(prefs.getInt("columns",3).coerceIn(3,5)) }
    var menu by remember { mutableStateOf(false) }
    var sizeFilter by remember { mutableIntStateOf(0) }
    var sizesOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focus=LocalFocusManager.current
    val state=if(!collections && !searching) timeline else rememberLazyGridState()
    fun resize(n:Int) { columns=n; prefs.edit().putInt("columns",n).apply() }

    var chosen by remember(section,album,query,sizeFilter) { mutableStateOf(setOf<String>()) }
    var slides by remember { mutableStateOf(false) }
    var grouping by remember { mutableIntStateOf(prefs.getInt("grouping",0)) }
    val queue by app.uploads.rows.collectAsState()
    val checked by app.vault.verified.collectAsState()
    val batch by app.vault.batch.collectAsState()
    val states=remember(queue) { queue.filter { it.stamp.isNotBlank() && it.owner==app.td.owner }.associateBy {it.stamp} }
    var viewer by remember { mutableStateOf<Tile?>(null) }
    var action by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var comparing by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(false) }
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }
    var privateOpen by remember { mutableStateOf(false) }
    val owner=app.td.owner
    var locationVersion by remember { mutableIntStateOf(0) }
    val places=remember(owner,locationVersion) {org.json.JSONObject(app.secrets.read(app.vault.scopeName("places")) ?: "{}")}
    fun placeId(t:Tile)=t.local?.stamp ?: "cloud-${t.cloud?.id}"
    var coverVersion by remember { mutableIntStateOf(0) }
    val covers=remember(owner,entries,coverVersion) {
        val map=org.json.JSONObject(app.secrets.read("covers-$owner") ?: "{}")
        map.keys().asSequence().associateWith {map.getString(it)}
    }
    DisposableEffect(context) {
        val life=(context as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,event->
            if(event==Lifecycle.Event.ON_RESUME) refresh++
            if(event==Lifecycle.Event.ON_STOP) {
                privateOpen=false
                slides=false;comparing=false
                viewer=null
                action=""
                if(section=="Privada") section="Álbumes"
            }
        }
        life?.addObserver(observer)
        onDispose { life?.removeObserver(observer) }
    }
    val combinedResult by produceState<List<Tile>?>(null,entries,local,scanned) {
        if(!scanned && entries.isEmpty()) return@produceState
        val snapshots=entries
        val originals=local
        value=withContext(Dispatchers.Default) {
        val entries=snapshots
        val local=originals
        val media=entries.filter { GalleryRules.media(it.mime) }
        val bySource=media.asReversed().filter { CloudRemoval.bindOriginal(it.source,it.trashed) }.associateBy { it.source }
        val stamps=local.map { it.stamp }.toHashSet()
        (local.map { Tile(it,bySource[it.stamp]) } + media.filter { it.source !in stamps || bySource[it.source]?.id!=it.id }.map { Tile(null,it) })
            .sortedByDescending { it.date }
        }
    }
    val combined=combinedResult.orEmpty()
    val visible=remember(combined,section,stars,privateOpen,todayKey(),pickedDate) {
        val duplicates=if(section=="Duplicados") entries.filter { !it.privateItem && it.trashed==0L }.groupingBy { it.hash }.eachCount() else emptyMap()
        combined.filter { t->
            val e=t.cloud
            when(section) {
                "Privada" -> privateOpen && e?.privateItem==true && e.trashed==0L
                "Archivo" -> e!=null && e.archived && !e.privateItem && e.trashed==0L
                "Papelera" -> e!=null && !e.privateItem && e.trashed>0
                else -> e?.privateItem!=true && (section!="Todo" || searching || e?.archived!=true) && (e?.trashed ?: 0L)==0L && when(section) {
                    "Favoritos" -> e!=null && e.uid in stars
                    "Recuerdos" -> TransferTools.memoryDay(t.date,LocalDate.now())
                    "Calendario" -> Instant.ofEpochMilli(t.date).atZone(ZoneId.systemDefault()).toLocalDate()==pickedDate
                    "Capturas" -> listOf("screenshot","captura").any { t.name.contains(it,true) || t.album.contains(it,true) }
                    "Videos" -> t.video
                    "Nube" -> e!=null
                    "Sin copia" -> e==null
                    "Duplicados" -> e!=null && (duplicates[e.hash] ?: 0)>1
                    else -> true
                }
            }
        }
    }
    val today=LocalDate.now()
    val zone=ZoneId.systemDefault()
    fun label(tile:Tile)=if(tile.date<=0L) "Sin fecha" else PhotoLabels.day(Instant.ofEpochMilli(tile.date).atZone(zone).toLocalDate(),today)
    val terms by produceState<Map<String,String>>(emptyMap(),visible,searching,today,locationVersion) {
        value=withContext(Dispatchers.Default) {
        if(!searching) emptyMap() else {
            val dateFormat=DateTimeFormatter.ofPattern("EEEE d MMMM yyyy",Locale.forLanguageTag("es-MX"))
            visible.associate { t ->
                val date=if(t.date>0) dateFormat.format(Instant.ofEpochMilli(t.date).atZone(zone)) else ""
                t.key to PhotoLabels.normalize("${t.name} ${t.album} ${label(t)} $date ${t.cloud?.mime ?: t.local?.mime} ${t.local?.folderId.orEmpty()} ${places.optString(placeId(t))} "+if(t.video) "video" else "foto")
            }
        }
    }
    }
    val tiles=remember(visible,album,query,terms,sizeFilter) {
        val needle=PhotoLabels.normalize(query)
        val words=needle.split(' ').filter { it.isNotEmpty() }
        if(needle.isEmpty() && album.isEmpty() && sizeFilter==0) visible else visible.filter {
            MediaRules.sizeMatches(sizeFilter,it.local?.size ?: it.cloud?.size ?: 0L) &&
            (album.isEmpty() || it.album==album || it.album.startsWith("$album/")) &&
            (needle.isEmpty() || words.all { word -> terms[it.key].orEmpty().contains(word) }) }
    }
    val byKey=remember(tiles) { tiles.associateBy { it.key } }
    val selected=remember(byKey,chosen) { chosen.mapNotNull { byKey[it] } }
    val remote=selected.mapNotNull { it.cloud }
    val timelineScope=rememberCoroutineScope()
    val groups=remember(tiles,today,collections,album,section,grouping) {
        if(collections && album.isEmpty() && section=="Álbumes") emptyMap() else {
            val names=mutableMapOf<LocalDate,String>()
            tiles.groupBy {
                if(it.date<=0) "Sin fecha" else {
                    val day=Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate()
                    names.getOrPut(day) { when(grouping) {
                        1->day.format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.forLanguageTag("es-MX"))).replaceFirstChar { it.uppercase() }
                        2->day.year.toString()
                        else->PhotoLabels.day(day,today)
                    } }
                }
            }
        }
    }
    // Match grid indices including date headings. Cancel obsolete reads during a fling.
    LaunchedEffect(state,groups,columns,section,collections) {
        if(collections || section=="Privada" || groups.isEmpty()) return@LaunchedEffect
        val cells=buildList<Tile?> {
            groups.values.forEach { add(null);addAll(it) }
        }
        val loader=coil.Coil.imageLoader(context)
        var lastStart=state.firstVisibleItemIndex
        snapshotFlow {state.firstVisibleItemIndex to (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1)}.collectLatest { (start,end) ->
            if(end<0) return@collectLatest
            val reverse=start<lastStart
            lastStart=start
            delay(70)
            val range=if(reverse) (start-1 downTo maxOf(0,start-columns)) else (end+1..minOf(cells.lastIndex,end+columns))
            for(i in range) {
                if(i !in cells.indices) continue
                val t=cells[i] ?: continue
                if(t.cloud?.privateItem==true || (t.video && t.local!=null)) continue
                val source=t.local?.uri ?: withContext(Dispatchers.IO) { t.cloud?.let(app.vault::thumbnail) } ?: continue
                val thumbSize=if(Runtime.getRuntime().maxMemory()<256L*1048576) 224 else 320
                loader.execute(ImageRequest.Builder(context).data(source).size(thumbSize)
                    .apply {if(t.local==null && t.cloud!=null) memoryCacheKey("thumb/"+thumbSize+"/"+app.td.saved+"/"+app.td.owner+"/"+t.cloud.uid)}
                    .diskCachePolicy(CachePolicy.DISABLED).build())
            }
        }
    }
    val bin=section=="Papelera"
    val home=if(collections) "Álbumes" else "Todo"
    if(calendar) PhotoCalendar(app,visible,pickedDate,{calendar=false}) {
        pickedDate=it;section="Calendario";calendar=false
    }
    if(comparing && selected.size==2) Dialog(onDismissRequest={comparing=false},properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()){
            TextButton(onClick={comparing=false}){Text("Cerrar comparación",color=Color.White)}
            selected.forEach { t->
                val data by produceState<Any?>(t.local?.uri,t.key) {
                    if(t.local==null && t.cloud!=null) value=withContext(Dispatchers.IO){ app.vault.thumbnail(t.cloud) }
                }
                AsyncImage(ImageRequest.Builder(context).data(data).diskCachePolicy(CachePolicy.DISABLED).build(),t.name,Modifier.fillMaxWidth().weight(1f))
                Text(t.name,color=Color.White,maxLines=1)
            }
        }
    }
    val memories=remember(visible,section,today) {
        if(section!="Recuerdos") emptyList() else visible.distinctBy { Instant.ofEpochMilli(it.date).atZone(zone).year }
    }
    val albumList=collections && section==home && album.isEmpty()
    fun reset() { album="";section=home;privateOpen=false;query="";sizeFilter=0;chosen=emptySet() }
    fun up() { if('/' in album) album=album.substringBeforeLast('/') else reset() }
    BackHandler(chosen.isNotEmpty() || album.isNotEmpty() || section!=home || sizeFilter!=0 || query.isNotEmpty()) {
        if(chosen.isNotEmpty()) chosen=emptySet() else up()
    }
    LaunchedEffect(section,album,query,sizeFilter) {
        if(collections || searching || section!=home) state.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize()) {
        if(searching) {
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=6.dp),
                singleLine=true,shape=RoundedCornerShape(16.dp),placeholder={Text("Nombre, fecha, formato o lugar",fontSize=14.sp)},
                leadingIcon={ Symbol(Mark.Search) },
                trailingIcon={if(query.isNotEmpty()) IconButton(onClick={query=""}) {Symbol(Mark.Close,"Limpiar")}},
                colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=Color.Transparent,
                    focusedBorderColor=Color.Transparent,focusedContainerColor=MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor=MaterialTheme.colorScheme.surfaceContainer))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=14.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Box {
                    val sizes=listOf("Tamaño","Menos de 1 MB","1 a 10 MB","10 MB o más")
                    FilterChip(sizeFilter!=0,{sizesOpen=true},{Text(sizes[sizeFilter])},shape=CircleShape)
                    DropdownMenu(sizesOpen,{sizesOpen=false}) {
                        sizes.forEachIndexed { n,text->
                            DropdownMenuItem(text={Text(if(n==0) "Todos los tamaños" else text)},onClick={sizeFilter=n;sizesOpen=false;focus.clearFocus()})
                        }
                    }
                }
                listOf("Todo","Recuerdos","Videos","Nube","Sin copia").forEach { mode ->
                    FilterChip(section==mode,{section=mode;focus.clearFocus()},{Text(mode)},shape=CircleShape)
                }
            }
        }
        if(!searching && !collections && selected.isEmpty() && section==home) {
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("Favoritos" to Mark.Heart,"Videos" to Mark.Video,"Sin copia" to Mark.Phone).forEach { (name,icon) ->
                    Surface(onClick={section=name},shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceContainer,
                        modifier=Modifier.weight(1f)) {
                        Row(Modifier.heightIn(min=40.dp).padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally)) {
                            if(androidx.compose.ui.platform.LocalDensity.current.fontScale<=1.1f)
                                Symbol(icon,sizeDp=16,tint=MaterialTheme.colorScheme.primary)
                            Text(name,style=MaterialTheme.typography.labelMedium,fontSize=12.sp,maxLines=2,
                                textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
        if(!allowed || !fullAccess) {
            TextButton(onClick={permission.launch(photoPermissions())},modifier=Modifier.padding(horizontal=6.dp)) {
                Text(if(allowed) "Ampliar acceso a fotos" else "Permitir acceso a fotos y videos")
            }
        }
        if(bin) Text("Solo Telegram · Los días restantes aparecen en cada copia.",Modifier.padding(horizontal=16.dp),fontSize=13.sp)
        if(selected.isEmpty()) {
            if(collections && !albumList || !collections && !searching && section!=home) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick={up()}) {Symbol(Mark.Back,"Volver")}
                    Text(album.ifEmpty { if(section=="Calendario") pickedDate.toString() else section },Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Medium,maxLines=1)
                    if(album.isNotEmpty() && tiles.any {it.cloud!=null}) TextButton(enabled=!busy,onClick={
                        unlock {
                            chosen=tiles.filter {it.cloud!=null}.map {it.key}.toSet()
                            action="Privada"
                        }
                    }) {Text("Proteger álbum")}
                }
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick={chosen=emptySet()}){Symbol(Mark.Close,"Cancelar selección")}
                Text(selected.size.toString(),Modifier.padding(end=12.dp),fontWeight=FontWeight.SemiBold)
                if(!bin && section!="Privada" && remote.isNotEmpty()) {
                    TextButton(enabled=!busy,onClick={action=CloudRemoval.action}) {
                        Symbol(Mark.Bin,sizeDp=19,tint=if(busy) LocalContentColor.current else MaterialTheme.colorScheme.error)
                        Text(" "+CloudRemoval.action,color=if(busy) LocalContentColor.current else MaterialTheme.colorScheme.error)
                    }
                }
                if(!bin && section!="Privada") TextButton(enabled=!busy,onClick={
                    input=places.optString(placeId(selected.first()))
                    action="Lugar"
                }){Text("Lugar")}
                if(!bin && section!="Privada" && selected.size==2 && selected.none {it.video})
                    TextButton(onClick={comparing=true}) {Text("Comparar")}
                if(!bin && section!="Privada" && selected.size==1) {
                    val single=selected.single()
                    if(single.local!=null && !single.video && android.os.Build.VERSION.SDK_INT>=29)
                        TextButton(onClick={action="Mostrar en pantalla de inicio"}){Text("Widget")}
                    if(single.cloud!=null) TextButton(enabled=!busy,onClick={app.shareCopy(single.cloud)}){Text("Compartir")}
                    else if(single.local!=null) TextButton(onClick={
                        val send=Intent(Intent.ACTION_SEND).setType(single.local.mime).putExtra(Intent.EXTRA_STREAM,single.local.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(send,"Compartir"))
                    }){Text("Compartir")}
                }
                if(collections && album.isNotEmpty() && selected.size==1) {
                    TextButton(onClick={
                        val map=org.json.JSONObject(app.secrets.read("covers-$owner") ?: "{}")
                        map.put(album,selected.first().cloud?.let {"cloud-${it.id}"} ?: selected.first().key)
                        app.secrets.put(app.vault.scopeName("dirty"),System.currentTimeMillis().toString())
                        app.secrets.put("covers-$owner",map.toString())
                        chosen=emptySet()
                        coverVersion++
                        album=""
                    }) {Text("Usar de portada")}
                }
                if(!bin && selected.any { it.cloud==null }) {
                    Button(enabled=!busy,onClick={
                        val pending=selected.filter { it.cloud==null }.mapNotNull { it.local }
                        app.act { pending.forEach { app.uploads.add(it.uri,it.album,owner,it) } }
                        chosen=emptySet()
                    }) { Text("Respaldar") }
                }
                if(remote.size==selected.size) {
                    val operations=when {
                        bin -> listOf("Restaurar","Eliminar definitivamente")
                        section=="Privada" -> listOf("Sacar de privada")
                        else -> listOf("Álbum","Favorito","Privada",if(remote.all { it.archived }) "Desarchivar" else "Archivar")+
                            (if(selected.size==1) listOf("Renombrar") else emptyList())
                    }
                    operations.forEach { label->
                        TextButton(enabled=!busy,onClick={
                            input=when(label) { "Renombrar"->remote.single().name; "Álbum"->remote.singleOrNull()?.folder.orEmpty(); else->"" }
                            if(label=="Privada") unlock { action=label } else action=label
                        }) { Text(label) }
                    }
                }
            }
        }
        if(album.isNotEmpty() && selected.isEmpty()) {
            val children=remember(tiles,album) { tiles.mapNotNull {
                if(it.album.startsWith("$album/")) it.album.removePrefix("$album/").substringBefore('/').takeIf { part->part.isNotBlank() } else null
            }.distinct().sorted() }
            if(children.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=14.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                children.forEach { child->
                    AssistChip(onClick={album+="/$child"},label={Text(child)},leadingIcon={Symbol(Mark.Folder,sizeDp=18)})
                }
            }
        }
        if(memories.isNotEmpty() && selected.isEmpty() && query.isBlank() && sizeFilter==0) {
            androidx.compose.foundation.lazy.LazyRow(contentPadding=PaddingValues(horizontal=12.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(memories.size) { i->
                    val t=memories[i]
                    Box(Modifier.size(110.dp)) {
                        PhotoTile(t,app,false,{viewer=t},{viewer=t},cover=true)
                        Text(Instant.ofEpochMilli(t.date).atZone(zone).year.toString(),
                            Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color.Black.copy(alpha=.62f),CircleShape)
                                .padding(horizontal=8.dp,vertical=2.dp),color=Color.White,fontSize=13.sp)
                    }
                }
            }
        }
        if(albumList) {
            val albums=remember(tiles){tiles.groupBy { it.album.substringBefore('/').ifEmpty { it.album } }.toList()}
            LazyVerticalGrid(GridCells.Adaptive(132.dp),modifier=Modifier.testTag(if(albums.isEmpty()) "album-empty" else "album-grid"),state=state,contentPadding=PaddingValues(horizontal=14.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                val actions=listOf("Recuerdos" to Mark.Clock,"Videos" to Mark.Video,"Favoritos" to Mark.Heart,"Papelera" to Mark.Bin,"Privada" to Mark.Lock,"Duplicados" to Mark.Copies,"Calendario" to Mark.Calendar,"Archivo" to Mark.Folder,"Capturas" to Mark.Phone,"Sin copia" to Mark.Cloud)
                items(actions.size) { i->
                    val (title,mark)=actions[i]
                    Surface(onClick={
                        if(title=="Calendario") calendar=true
                        else if(title=="Privada") unlock {privateOpen=true;section=title}
                        else section=title
                    },shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.heightIn(min=50.dp).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Symbol(mark,sizeDp=22,tint=MaterialTheme.colorScheme.primary)
                            Text(title,Modifier.padding(start=8.dp),fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
                item(span={GridItemSpan(maxLineSpan)}) {
                    Text("Álbumes",Modifier.padding(top=9.dp),fontSize=20.sp,fontWeight=FontWeight.Medium)
                }
                items(albums.size,key={albums[it].first}) { i->
                    val pair=albums[i]
                    Column {
                        PhotoTile(pair.second.firstOrNull { it.key==covers[pair.first] || (it.cloud!=null && "cloud-${it.cloud.id}"==covers[pair.first]) } ?: pair.second.first(),app,false,{album=pair.first},{album=pair.first},cover=true)
                        Text(pair.first,Modifier.clickable {album=pair.first}.padding(top=7.dp,start=3.dp),fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(if(pair.second.size==1) "1 elemento" else "${pair.second.size} elementos",Modifier.padding(start=3.dp),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp)
                    }
                }
                item(span={GridItemSpan(maxLineSpan)}) { TextButton(onClick={openFiles("")}) { Text("Ver documentos y carpetas") } }
            }
        } else {
            val zoomGrid=Modifier.pointerInput(columns) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed=false)
                    var factor=1f
                    var switched=false
                    do {
                        val event=awaitPointerEvent()
                        if(event.changes.count { it.pressed }>=2) {
                            factor*=event.calculateZoom()
                            if(!switched && (factor>1.24f || factor<.80f)) {
                                resize((columns+if(factor>1f) -1 else 1).coerceIn(3,5))
                                switched=true
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while(event.changes.any { it.pressed })
                }
            }
            val drag=Modifier.pointerInput(state,tiles) {
                var last:String?=null
                val indices=tiles.withIndex().associate { it.value.key to it.index }
                detectDragGesturesAfterLongPress(onDragStart={ last=null }) { change,_ ->
                    val point=change.position
                    val hit=state.layoutInfo.visibleItemsInfo.firstOrNull { cell ->
                        point.x>=cell.offset.x && point.x<cell.offset.x+cell.size.width &&
                        point.y>=cell.offset.y && point.y<cell.offset.y+cell.size.height
                    }?.key as? String
                    if(hit!=null && hit!=last && !hit.startsWith("date-") && hit in byKey) {
                        val from=last?.let {indices[it]}
                        val to=indices[hit]
                        chosen=if(from==null || to==null) chosen+hit else chosen+(minOf(from,to)..maxOf(from,to)).map {tiles[it].key}
                        last=hit
                    }
                    change.consume()
                }
            }
            Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(GridCells.Fixed(columns),state=state,modifier=zoomGrid.then(drag).fillMaxSize(),
                contentPadding=PaddingValues(start=3.dp,end=3.dp,bottom=16.dp),horizontalArrangement=Arrangement.spacedBy(3.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                if(tiles.isEmpty() && (combinedResult==null || !scanned || (query.isNotBlank() && terms.isEmpty() && visible.isNotEmpty()))) item(span={GridItemSpan(maxLineSpan)}) {
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        repeat(3) {
                            Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                                repeat(columns) {
                                    Box(Modifier.weight(1f).aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(4.dp)))
                                }
                            }
                        }
                    }
                } else if(tiles.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                    Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Symbol(if(searching) Mark.Search else Mark.Photos,sizeDp=46,tint=MaterialTheme.colorScheme.primary)
                        Text(if(searching) "Sin resultados" else "Aún no hay fotos",Modifier.padding(top=12.dp),fontSize=19.sp)
                        TextButton(onClick={if(searching) reset() else { refresh++;app.refresh() }}) {Text(if(searching) "Limpiar búsqueda" else "Actualizar y sincronizar")}
                    }
                }
                groups.entries.forEachIndexed { index,(day,sectionItems) ->
                    item(span={GridItemSpan(maxLineSpan)},key="date-$day",contentType="day") {
                        Row(Modifier.fillMaxWidth().padding(start=16.dp,end=4.dp,top=if(index==0) 0.dp else 8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
                            Text(day,Modifier.weight(1f,fill=false),maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=17.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-.3).sp)
                            Text(sectionItems.size.toString(),Modifier.padding(start=8.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if(index==0 && selected.isEmpty()) Box {
                                IconButton(onClick={menu=true}) {Symbol(Mark.View,"Opciones de vista",20)}
                                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                                    listOf("Días","Meses","Años").forEachIndexed { n,title->
                                        DropdownMenuItem(text={Text(title)},onClick={
                                            grouping=n;prefs.edit().putInt("grouping",n).apply();menu=false
                                            timelineScope.launch { state.scrollToItem(0) }
                                        },trailingIcon={if(grouping==n) Symbol(Mark.Check)})
                                    }
                                    for(n in 3..5) DropdownMenuItem(text={Text("$n columnas")},onClick={resize(n);menu=false},
                                        trailingIcon={if(columns==n) Symbol(Mark.Check)})
                                    DropdownMenuItem(text={Text("Actualizar y sincronizar")},onClick={refresh++;app.refresh();menu=false})
                                    if(!collections && !searching) for(mode in listOf("Todo","Recuerdos","Videos","Nube","Sin copia"))
                                        DropdownMenuItem(text={Text(mode)},onClick={section=mode;menu=false})
                                }
                            }
                            val marked=chosen.isNotEmpty() && sectionItems.all { it.key in chosen }
                            IconButton(onClick={
                                val keys=sectionItems.map { it.key }.toSet()
                                chosen=if(marked) chosen-keys else chosen+keys
                            }) {
                                val color=if(marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                Box(Modifier.size(20.dp).border(1.5.dp,color,CircleShape)
                                    .background(if(marked) color else Color.Transparent,CircleShape),contentAlignment=Alignment.Center) {
                                    Symbol(Mark.Check,if(marked) "Desmarcar $day" else "Seleccionar $day",14,
                                        if(marked) MaterialTheme.colorScheme.onPrimary else color,true)
                                }
                            }
                        }
                    }
                    items(sectionItems.size,key={sectionItems[it].key},contentType={"media"}) { i ->
                        val tile=sectionItems[i]
                        val toggle={ chosen=if(tile.key in chosen) chosen-tile.key else chosen+tile.key }
                        PhotoTile(tile,app,tile.key in chosen,{ if(chosen.isNotEmpty()) toggle() else {focus.clearFocus();viewer=tile} },toggle,
                            star=tile.cloud?.uid in stars,selecting=chosen.isNotEmpty(),status=when {
                                bin -> ""
                                tile.local!=null && batch?.source==tile.local.stamp -> "Subiendo"
                                tile.cloud?.uid in checked -> "Verificada"
                                tile.cloud!=null -> ""
                                else -> when(states[tile.local?.stamp]?.state) {
                                    androidx.work.WorkInfo.State.RUNNING -> "Subiendo"
                                    androidx.work.WorkInfo.State.ENQUEUED,androidx.work.WorkInfo.State.BLOCKED -> "Pendiente"
                                    androidx.work.WorkInfo.State.FAILED -> "Error"
                                    else -> "Solo aquí"
                                }
                            })
                    }
                }
            }
            if(groups.size>3 && tiles.size>30 && chosen.isEmpty()) {
                val offsets=remember(groups) {
                    var n=0
                    groups.map { (day,list)-> (day to n).also {n+=1+list.size} }
                }
                var position by remember { mutableIntStateOf(-1) }
                BoxWithConstraints(Modifier.align(Alignment.CenterEnd).fillMaxHeight(.85f).width(25.dp)
                    .pointerInput(offsets) {
                        detectVerticalDragGestures(onDragEnd={position=-1},onDragCancel={position=-1}) { change,_ ->
                            change.consume()
                            val index=(change.position.y*offsets.size/size.height).toInt().coerceIn(offsets.indices)
                            if(index!=position) {
                                position=index
                                timelineScope.launch { state.scrollToItem(offsets[index].second) }
                            }
                        }
                    }) {
                    val fraction=if(position>=0) position.toFloat()/offsets.lastIndex else state.firstVisibleItemIndex.toFloat()/maxOf(1,state.layoutInfo.totalItemsCount-1)
                    Box(Modifier.align(Alignment.TopEnd).offset(y=(maxHeight-44.dp)*fraction.coerceIn(0f,1f))
                        .width(10.dp).height(44.dp).background(MaterialTheme.colorScheme.primary,RoundedCornerShape(8.dp)))
                }
                offsets.getOrNull(position)?.let { (label,_) ->
                    Text(label,Modifier.align(Alignment.CenterEnd).padding(end=32.dp).background(MaterialTheme.colorScheme.primary,CircleShape)
                        .padding(horizontal=16.dp,vertical=8.dp),color=MaterialTheme.colorScheme.onPrimary)
                }
            }
            }
        }
    }
    viewer?.let { tile ->
        val pos=remember(tiles,tile.key) { tiles.indexOfFirst { it.key==tile.key } }
        val following=if(slides) tiles.asSequence().drop(pos+1).firstOrNull { !it.video } else tiles.getOrNull(pos+1)
        LaunchedEffect(tile.key,following?.key,section) {
            val next=following ?: return@LaunchedEffect
            if(section=="Privada" || next.video || next.cloud?.privateItem==true) return@LaunchedEffect
            delay(350)
            val src=next.local?.uri ?: withContext(Dispatchers.IO) {next.cloud?.let { app.vault.thumbnail(it) }}
            if(src!=null) coil.Coil.imageLoader(context).execute(ImageRequest.Builder(context).data(src)
                .size(if(next.local!=null && Runtime.getRuntime().maxMemory()>=256L*1048576) 2048 else 320)
                .diskCachePolicy(CachePolicy.DISABLED).build())
        }
        Viewer(app,tile,
            if(pos>0) ({ slides=false;viewer=tiles[pos-1] }) else null,
            if(pos>=0 && following!=null) ({ viewer=following }) else null,
            slides,{slides=!slides},
            if(!bin && section!="Privada" && tile.cloud!=null && byKey[tile.key]?.cloud?.uid==tile.cloud.uid) ({
                slides=false
                action=CloudRemoval.action
            }) else null,
            close={
                slides=false
                viewer=null
                if(pos>=0 && groups.isNotEmpty() && state.layoutInfo.visibleItemsInfo.none {it.key==tile.key}) {
                    var offset=0
                    for(sectionItems in groups.values) {
                        val index=sectionItems.indexOfFirst {it.key==tile.key}
                        if(index>=0) {
                            val target=offset+1+index
                            timelineScope.launch {state.scrollToItem(target)}
                            break
                        }
                        offset+=sectionItems.size+1
                    }
                }
            },
            canPresent=remember(tiles,pos) {pos>=0 && (pos+1 until tiles.size).any { !tiles[it].video }}
        )
    }
    var confirmation by remember(action) { mutableStateOf("") }
    if(action.isNotEmpty()) {
        // Keep the viewer open on cancel and never redirect a removal to a different backup.
        val viewed=viewer
        val affected=when {
            action!=CloudRemoval.action -> selected
            viewed==null -> selected.filter { it.cloud!=null }
            else -> listOfNotNull(byKey[viewed.key]?.takeIf {
                it.cloud!=null && it.cloud.uid==viewed.cloud?.uid && it.cloud.trashed==0L && !it.cloud.privateItem
            })
        }
        val guarded=action in listOf(CloudRemoval.action,"Eliminar definitivamente") && affected.size>=5
        val editing=action=="Renombrar" || action=="Álbum" || action=="Lugar"
        AlertDialog(onDismissRequest={action=""},title={Text("$action · ${affected.size}")},text={
            Column {
            if(editing) OutlinedTextField(input,{input=it.take(100)},singleLine=true,label={Text(if(action=="Lugar") "Lugar para buscar en este equipo" else if(action=="Álbum") "Álbum o ruta, por ejemplo Viajes/México" else "Nuevo nombre")})
            else Text(when(action) {
                "Mostrar en pantalla de inicio" -> "Esta foto quedará visible en los widgets de NexaDrive incluso con la aplicación bloqueada."
                "Archivar" -> "Oculta la selección en Fotos. Puedes verla en Colecciones → Archivo y en Buscar."
                "Desarchivar" -> "La selección volverá a Fotos."
                "Privada" -> "Se ocultará la copia en NexaDrive y se pedirá biometría. El original sigue en la galería de Samsung."
                CloudRemoval.action -> CloudRemoval.confirmation(affected.size,affected.count { it.local==null },app.vault.retentionDays())
                "Eliminar definitivamente" -> "Se borrarán los bloques de Telegram. Es irreversible."
                else -> "¿Aplicar a la selección?"
            })
            if(guarded) OutlinedTextField(confirmation,{ confirmation=it.take(6) },singleLine=true,
                label={Text("Escribe ${affected.size} para confirmar")})
            }
        },confirmButton={TextButton(enabled=(!guarded || confirmation==affected.size.toString()) && !busy && affected.isNotEmpty() && (action!="Álbum" || MediaRules.album(input)!=null) && (!editing || action=="Lugar" || input.isNotBlank()),onClick={
            val operation=action
            val name=input.trim()
            val target=affected.toList()
            if(operation==CloudRemoval.action) viewer=null
            action=""
            chosen=emptySet()
            app.task(operation) {
                check(owner==td.owner)
                if(operation=="Lugar") {
                    val saved=org.json.JSONObject(places.toString())
                    target.forEach { row->
                        if(name.isBlank()) saved.remove(placeId(row)) else saved.put(placeId(row),name)
                    }
                    store.put(scopeName("places"),saved.toString())
                    withContext(Dispatchers.Main) { locationVersion++ }
                    return@task
                }
                for(tile in target) {
                    if(operation=="Mostrar en pantalla de inicio") {
                        app.widget(requireNotNull(ctx.thumbnail(requireNotNull(tile.local).uri)))
                        continue
                    }
                    val e=requireNotNull(tile.cloud)
                    when(operation) {
                        "Favorito" -> star(e)
                        "Privada" -> edit(e,hidden=true)
                        "Sacar de privada" -> edit(e,hidden=false)
                        "Renombrar" -> edit(e,name=name)
                        "Álbum" -> edit(e,folder=requireNotNull(MediaRules.album(name)))
                        "Archivar" -> edit(e,archived=true)
                        "Desarchivar" -> edit(e,archived=false)
                        CloudRemoval.action -> edit(e,trash=System.currentTimeMillis())
                        "Restaurar" -> edit(e,trash=0L)
                        "Eliminar definitivamente" -> delete(e)
                    }
                }
            }
        }){Text(if(action==CloudRemoval.action) "Mover a papelera" else "Confirmar")}},dismissButton={TextButton(onClick={action=""}){Text("Cancelar")}})
    }
}

@Composable
private fun PhotoCalendar(app:Drive,tiles:List<Tile>,picked:LocalDate?,dismiss:()->Unit,choose:(LocalDate)->Unit) {
    val zone=ZoneId.systemDefault()
    val days=remember(tiles,zone) {
        val dates=linkedMapOf<LocalDate,Tile>()
        for(t in tiles) if(t.date>0 && t.cloud?.privateItem!=true && (t.cloud?.trashed ?: 0L)==0L) {
            dates.putIfAbsent(Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate(),t)
        }
        dates
    }
    val months=remember(days) { days.keys.map { YearMonth.from(it) }.distinct().sortedDescending() }
    var month by remember { mutableStateOf(picked?.let { YearMonth.from(it) } ?: months.firstOrNull() ?: YearMonth.now()) }
    val locale=Locale.forLanguageTag("es-MX")
    Dialog(onDismissRequest=dismiss,properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn,usePlatformDefaultWidth=false)) {
        Surface(Modifier.safeDrawingPadding().padding(12.dp).widthIn(max=480.dp),shape=RoundedCornerShape(22.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    val older=months.firstOrNull { it<month }
                    val newer=months.lastOrNull { it>month }
                    IconButton(enabled=older!=null,onClick={older?.let {month=it}}){Symbol(Mark.Back,"Mes anterior con fotos")}
                    Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy",locale)).replaceFirstChar { it.uppercase() },
                        Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center,fontWeight=FontWeight.SemiBold)
                    IconButton(enabled=newer!=null,onClick={newer?.let {month=it}},modifier=Modifier.graphicsLayer(rotationZ=180f)){Symbol(Mark.Back,"Mes siguiente con fotos")}
                }
                if(months.isEmpty()) Text("No hay fotos con fecha.")
                else {
                    val offset=month.atDay(1).dayOfWeek.value%7
                    LazyVerticalGrid(GridCells.Fixed(7),Modifier.fillMaxWidth().height(314.dp),userScrollEnabled=false,
                        horizontalArrangement=Arrangement.spacedBy(2.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        items(7) { Text("DLMMJVS"[it].toString(),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.labelMedium) }
                        items(offset+month.lengthOfMonth()) { i->
                            if(i>=offset) {
                                val date=month.atDay(i-offset+1)
                                val tile=days[date]
                                Box(Modifier.height(44.dp).fillMaxWidth().clip(RoundedCornerShape(7.dp))
                                    .clickable(enabled=tile!=null){choose(date)},contentAlignment=Alignment.Center) {
                                    if(tile!=null) {
                                        val src by produceState<Any?>(tile.local?.uri,tile.key,date) {
                                            value=tile.local?.uri ?: withContext(Dispatchers.IO) {tile.cloud?.let {app.vault.thumbnail(it)} }
                                        }
                                        val request=remember(src) {ImageRequest.Builder(app).data(src).size(128).diskCachePolicy(CachePolicy.DISABLED)
                                            .apply { if(tile.video && tile.local!=null) decoderFactory(VideoFrameDecoder.Factory()) }.build()}
                                        AsyncImage(request,null,Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary),contentScale=ContentScale.Crop)
                                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.45f)))
                                    }
                                    Text(date.dayOfMonth.toString(),color=if(tile!=null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.5f),fontSize=13.sp)
                                }
                            }
                        }
                    }
                }
                TextButton(onClick=dismiss,modifier=Modifier.align(Alignment.End)) {Text("Cerrar")}
            }
        }
    }
}
