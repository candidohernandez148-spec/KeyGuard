package mx.nexa

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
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
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun todayKey()=LocalDate.now()

private data class Tile(val local:LocalMedia?,val cloud:Entry?) {
    val key=local?.uri?.toString() ?: "cloud-${cloud!!.id}"
    val name=cloud?.name ?: local!!.name
    val video=(cloud?.mime ?: local!!.mime).startsWith("video/")
    val date=cloud?.date?.takeIf { it>0 } ?: local?.date ?: 0L
    val album=cloud?.folder?.ifBlank { "Raíz" } ?: local!!.album
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(tile:Tile,app:Drive,selected:Boolean,click:()->Unit,hold:()->Unit,cover:Boolean=false,star:Boolean=false,selecting:Boolean=false) {
    val context=LocalContext.current
    val bytes by produceState<ByteArray?>(null,tile.key,tile.cloud?.uid) {
        if(tile.local==null && tile.cloud!=null) value=withContext(Dispatchers.IO) { app.vault.thumbnail(tile.cloud) }
    }
    val request=remember(tile.key,bytes) {
        ImageRequest.Builder(context).data(tile.local?.uri ?: bytes)
            .diskCachePolicy(CachePolicy.DISABLED).size(320).apply {
                if(tile.video && tile.local!=null) decoderFactory(VideoFrameDecoder.Factory())
            }.build()
    }
    val colors=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(if(cover) 22.dp else if(selected) 16.dp else 0.dp)
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
        .background(if(selected) colors.primaryContainer else colors.surfaceVariant)
        .combinedClickable(onClick=click,onLongClick=hold)
        .semantics { if(selected) stateDescription="Seleccionada" }) {
        if(tile.local!=null || bytes!=null) AsyncImage(request,tile.name,
            Modifier.fillMaxSize().padding(if(selected) 7.dp else 0.dp).clip(shape),contentScale=ContentScale.Crop)
        else Column(Modifier.align(Alignment.Center).padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Symbol(if(tile.video) Mark.Play else Mark.Photos,sizeDp=26,tint=colors.onSurfaceVariant)
            Text(tile.name,maxLines=1,fontSize=11.sp,overflow=TextOverflow.Ellipsis)
        }
        if(!cover && (tile.video || star || tile.cloud!=null)) {
            Box(Modifier.fillMaxWidth().height(36.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.42f)))))
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(7.dp),verticalAlignment=Alignment.CenterVertically) {
                if(star) Symbol(Mark.Heart,"Favorito",16,Color.White,true)
                Spacer(Modifier.weight(1f))
                if(tile.cloud!=null) Symbol(Mark.Cloud,"En la nube",16,Color.White,true)
                if(tile.video) Symbol(Mark.Play,"Video",17,Color.White)
            }
        }
        if(tile.cloud!=null && tile.cloud.trashed>0) {
            val days=CloudRemoval.daysLeft(tile.cloud.trashed,System.currentTimeMillis())
            Text("$days días",Modifier.align(Alignment.TopEnd).padding(4.dp)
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
private fun Player(uri:Uri) {
    val context=LocalContext.current
    val player=remember(uri) { ExoPlayer.Builder(context).build().apply {
        setMediaItem(MediaItem.fromUri(uri));prepare()
    } }
    DisposableEffect(player) {
        val life=(context as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_PAUSE) player.pause() }
        life?.addObserver(observer)
        onDispose { life?.removeObserver(observer);player.release() }
    }
    AndroidView(factory={ PlayerView(it).apply { this.player=player } },modifier=Modifier.fillMaxSize())
}

@Composable
private fun Viewer(app:Drive,tile:Tile,previous:(()->Unit)?,next:(()->Unit)?,removeCloud:(()->Unit)?,close:()->Unit) {
    val context=LocalContext.current
    var uri by remember { mutableStateOf(tile.local?.uri) }
    var failure by remember { mutableStateOf(false) }
    LaunchedEffect(tile.key) {
        if(uri!=null || tile.video) return@LaunchedEffect
        val file=withContext(Dispatchers.IO) {
            val dir=File(context.cacheDir,"view").apply { mkdirs() }
            File(dir,java.util.UUID.randomUUID().toString())
        }
        try {
            withContext(Dispatchers.IO) {
                app.vault.runTask("Abrir") { app.vault.preview(requireNotNull(tile.cloud),file) }
            }
            uri=Uri.fromFile(file)
            awaitCancellation()
        } catch(e:CancellationException) { throw e }
          catch(_:Exception) { failure=true }
        finally { file.delete() }
    }
    val opening=remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(tile.key){opening.animateTo(1f,androidx.compose.animation.core.tween(180))}
    val favorites by app.vault.stars.collectAsState()
    var editingPhoto by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    val date=if(tile.date>0) Instant.ofEpochMilli(tile.date).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy  ·  HH:mm",Locale.forLanguageTag("es-MX"))) else "Sin fecha"
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Column(Modifier.fillMaxSize().background(Color.Black).graphicsLayer {alpha=opening.value;scaleX=.95f+.05f*opening.value;scaleY=scaleX}.safeDrawingPadding()) {
            if(editingPhoto && uri!=null) PhotoEdit(requireNotNull(uri)){editingPhoto=false}
            Row(verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=close){ Symbol(Mark.Back,"Volver",tint=Color.White) }
                Text(date,Modifier.weight(1f),maxLines=1,color=Color.White,fontSize=15.sp)
                tile.cloud?.let { e->
                    IconButton(onClick={app.vault.star(e)}) {
                        Symbol(Mark.Heart,"Favorito",tint=if(e.uid in favorites) Color(0xFFFFACC2) else Color.White,heavy=e.uid in favorites)
                    }
                }
                IconButton(onClick={info=!info}) { Symbol(Mark.More,"Detalles",tint=Color.White) }
            }
            Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
                val source=uri
                when {
                    failure -> Text("No se pudo abrir. Revisa la conexión y sincroniza.",color=Color.White)
                    source==null && tile.video && tile.cloud!=null -> StreamVideo(app.vault,tile.cloud)
                    source==null -> CircularProgressIndicator()
                    tile.video -> Player(source)
                    else -> {
                        val touch=Modifier.pointerInput(source) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed=false)
                                var swipe=Offset.Zero
                                var pinch=zoom>1f
                                do {
                                    val event=awaitPointerEvent()
                                    if(event.changes.size>1) pinch=true
                                    val pan=event.calculatePan()
                                    if(pinch) {
                                        zoom=(zoom*event.calculateZoom()).coerceIn(1f,6f)
                                        val x=size.width*(zoom-1f)/2
                                        val y=size.height*(zoom-1f)/2
                                        shift=Offset((shift.x+pan.x).coerceIn(-x,x),(shift.y+pan.y).coerceIn(-y,y))
                                    } else swipe+=pan
                                    event.changes.forEach { it.consume() }
                                } while(event.changes.any { it.pressed })
                                if(!pinch && kotlin.math.abs(swipe.y)>size.height*.14f && kotlin.math.abs(swipe.y)>kotlin.math.abs(swipe.x)) {
                                    if(swipe.y<0) info=true else if(info) info=false else close()
                                }
                                if(!pinch && kotlin.math.abs(swipe.x)>size.width*.18f && kotlin.math.abs(swipe.x)>kotlin.math.abs(swipe.y)) {
                                    if(swipe.x<0) next?.invoke() else previous?.invoke()
                                }
                            }
                        }
                        val request=remember(source){ImageRequest.Builder(context).data(source).size(2400)
                            .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build()}
                        AsyncImage(request,tile.name,Modifier.fillMaxSize().then(touch)
                            .graphicsLayer(scaleX=zoom,scaleY=zoom,translationX=shift.x,translationY=shift.y),
                            onError={failure=true})
                    }
                }
            }
            if(info) Column(Modifier.fillMaxWidth().background(Color(0xFF202124),RoundedCornerShape(18.dp)).padding(18.dp)) {
                Text(tile.name,color=Color.White,fontWeight=FontWeight.Medium)
                Text(tile.album+" · "+android.text.format.Formatter.formatFileSize(context,tile.cloud?.size ?: tile.local!!.size),color=Color.LightGray)
                Text(if(tile.cloud!=null) "Copia cifrada en NexaDrive" else "Solo en el dispositivo",color=Color.LightGray)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                IconButton(enabled=previous!=null,onClick={previous?.invoke()}) { Symbol(Mark.Back,"Anterior",tint=if(previous!=null) Color.White else Color.Gray) }
                if(tile.cloud==null && tile.local!=null) {
                    TextButton(onClick={
                        val owner=app.td.owner
                        app.act { app.uploads.add(tile.local.uri,tile.local.album,owner,tile.local) }
                        close()
                    }) { Symbol(Mark.Cloud,tint=Color.White); Text("  Respaldar",color=Color.White) }
                } else TextButton(onClick={info=!info}) {Text("Información",color=Color.White)}
                if(!tile.video && uri!=null && tile.cloud?.privateItem!=true) TextButton(onClick={editingPhoto=true}) {Text("Editar",color=Color.White)}
                if(removeCloud!=null) IconButton(onClick=removeCloud) { Symbol(Mark.Bin,CloudRemoval.action,tint=Color.White) }
                IconButton(enabled=next!=null,onClick={next?.invoke()},modifier=Modifier.graphicsLayer(rotationZ=180f)) {
                    Symbol(Mark.Back,"Siguiente",tint=if(next!=null) Color.White else Color.Gray)
                }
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
    val busy by app.vault.busy.collectAsState()
    var local by remember { mutableStateOf<List<LocalMedia>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf(context.canReadGallery()) }
    var fullAccess by remember { mutableStateOf(context.fullGalleryAccess()) }
    val permission=rememberLauncherForActivityResult(RequestMultiplePermissions()) { refresh++ }
    val deleteLocal=rememberLauncherForActivityResult(StartIntentSenderForResult()) {
        if(it.resultCode==Activity.RESULT_OK) refresh++
    }
    LaunchedEffect(refresh) {
        allowed=context.canReadGallery()
        fullAccess=context.fullGalleryAccess()
        local=try { withContext(Dispatchers.IO){ context.listDeviceMedia() } }
            catch(cancel:CancellationException) { throw cancel }
            catch(_:Exception) { app.td.error.value="No se pudo leer la galería. Revisa Fotos y videos en los permisos de Android."; emptyList() }
    }
    var section by remember(collections) { mutableStateOf(if(collections) "Álbumes" else "Todo") }
    var album by remember(collections) { mutableStateOf("") }
    val prefs=remember { context.getSharedPreferences("gallery-ui",0) }
    var columns by remember { mutableIntStateOf(prefs.getInt("columns",3).coerceIn(3,5)) }
    var menu by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focus=LocalFocusManager.current
    val state=if(!collections && !searching) timeline else rememberLazyGridState()
    fun resize(n:Int) { columns=n; prefs.edit().putInt("columns",n).apply() }

    var chosen by remember(section,album,query) { mutableStateOf(setOf<String>()) }
    var viewer by remember { mutableStateOf<Tile?>(null) }
    var action by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var privateOpen by remember { mutableStateOf(false) }
    val owner=app.td.owner
    var autoTags by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf(mapOf<String,String>()) }
    var coverVersion by remember { mutableIntStateOf(0) }
    val covers=remember(owner,entries,coverVersion) {
        val map=org.json.JSONObject(app.secrets.read("covers-$owner") ?: "{}")
        map.keys().asSequence().associateWith {map.getString(it)}
    }
    LaunchedEffect(searching,collections,local,busy) {
        if((searching || collections) && !busy) tags=withContext(Dispatchers.IO) {
            val keys=app.secrets.keys("labels-").toHashSet()
            local.filter { "labels-"+it.stamp in keys }.associate { it.stamp to app.secrets.read("labels-"+it.stamp).orEmpty() }
        }
    }
    DisposableEffect(context) {
        val life=(context as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,event->
            if(event==Lifecycle.Event.ON_RESUME) refresh++
            if(event==Lifecycle.Event.ON_STOP) {
                privateOpen=false
                viewer=null
                action=""
                if(section=="Privada") section="Álbumes"
            }
        }
        life?.addObserver(observer)
        onDispose { life?.removeObserver(observer) }
    }
    val combined=remember(entries,local) {
        val media=entries.filter { GalleryRules.media(it.mime) }
        val bySource=media.asReversed().filter { CloudRemoval.bindOriginal(it.source,it.trashed) }.associateBy { it.source }
        val stamps=local.map { it.stamp }.toHashSet()
        (local.map { Tile(it,bySource[it.stamp]) } + media.filter { it.source !in stamps || bySource[it.source]?.id!=it.id }.map { Tile(null,it) })
            .sortedByDescending { it.date }
    }
    val visible=remember(combined,section,stars,privateOpen,todayKey()) {
        val duplicates=entries.groupingBy { it.hash }.eachCount()
        combined.filter { t->
            val e=t.cloud
            when(section) {
                "Privada" -> privateOpen && e?.privateItem==true && e.trashed==0L
                "Papelera" -> e!=null && !e.privateItem && e.trashed>0
                else -> e?.privateItem!=true && (e?.trashed ?: 0L)==0L && when(section) {
                    "Favoritos" -> e!=null && e.uid in stars
                    "Recuerdos" -> TransferTools.memoryDay(t.date,LocalDate.now())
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
    val terms=remember(visible,searching,today,tags) {
        if(!searching) emptyMap() else {
            val dateFormat=DateTimeFormatter.ofPattern("EEEE d MMMM yyyy",Locale.forLanguageTag("es-MX"))
            visible.associate { t ->
                val date=if(t.date>0) dateFormat.format(Instant.ofEpochMilli(t.date).atZone(zone)) else ""
                t.key to PhotoLabels.normalize("${t.name} ${t.album} ${label(t)} $date ${tags[t.local?.stamp].orEmpty()} "+if(t.video) "video" else "foto")
            }
        }
    }
    val smart=remember(visible,tags,collections) {
        if(!collections) emptyMap() else {
            val map=linkedMapOf<String,MutableList<Tile>>()
            visible.forEach { tile ->
                tags[tile.local?.stamp].orEmpty().split(' ').filter { it.isNotBlank() }.distinct().forEach { tag ->
                    map.getOrPut(tag) { mutableListOf() }.add(tile)
                }
            }
            map.filterValues { it.size>=2 }
        }
    }
    var smartTag by remember(section) { mutableStateOf("") }
    val tiles=remember(visible,album,query,terms,smart,smartTag) {
        val needle=PhotoLabels.normalize(query)
        if(smartTag.isNotBlank()) smart[smartTag].orEmpty() else visible.filter { (album.isEmpty() || it.album==album) &&
            (needle.isEmpty() || PhotoLabels.match(needle,terms[it.key].orEmpty())) }
    }
    val selected=tiles.filter { it.key in chosen }
    val remote=selected.mapNotNull { it.cloud }
    val timelineScope=rememberCoroutineScope()
    val groups=remember(tiles,today) { tiles.groupBy { label(it) } }
    val bin=section=="Papelera"
    val home=if(collections) "Álbumes" else "Todo"
    val albumList=collections && section==home && album.isEmpty() && smartTag.isEmpty()
    fun reset() { smartTag="";album="";section=home;privateOpen=false;query="";chosen=emptySet() }
    BackHandler(chosen.isNotEmpty() || smartTag.isNotEmpty() || album.isNotEmpty() || section!=home || query.isNotEmpty()) {
        if(chosen.isNotEmpty()) chosen=emptySet() else reset()
    }
    LaunchedEffect(section,album,smartTag,query) {
        if(collections || searching || section!=home) state.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize()) {
        if(searching) {
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=6.dp),
                singleLine=true,shape=CircleShape,placeholder={Text("Busca por nombre, álbum o fecha",fontSize=14.sp)},
                leadingIcon={ Symbol(Mark.Search) },
                trailingIcon={if(query.isNotEmpty()) IconButton(onClick={query=""}) {Symbol(Mark.Close,"Limpiar")}},
                colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=Color.Transparent,
                    focusedBorderColor=Color.Transparent,focusedContainerColor=MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor=MaterialTheme.colorScheme.surfaceContainer))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=14.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("Todo","Recuerdos","Videos","Nube","Sin copia").forEach { mode ->
                    FilterChip(section==mode,{section=mode;focus.clearFocus()},{Text(mode)},shape=CircleShape)
                }
            }
        }
        if(!allowed || !fullAccess) {
            TextButton(onClick={permission.launch(photoPermissions())},modifier=Modifier.padding(horizontal=6.dp)) {
                Text(if(allowed) "Acceso parcial · Ampliar selección" else "Mostrar fotos y videos del teléfono")
            }
        }
        if(bin) Text("Se eliminan tras 30 días al sincronizar.",Modifier.padding(horizontal=16.dp),fontSize=13.sp)
        if(selected.isEmpty()) {
            if(collections && !albumList || !collections && !searching && section!=home) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick={reset()}) {Symbol(Mark.Back,"Volver")}
                    Text(smartTag.ifEmpty {album.ifEmpty { section }},fontSize=18.sp,fontWeight=FontWeight.Medium)
                }
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick={chosen=emptySet()}){Symbol(Mark.Close,"Cancelar selección")}
                Text(selected.size.toString(),Modifier.padding(end=12.dp),fontWeight=FontWeight.SemiBold)
                if(!bin && section!="Privada" && selected.all { it.local?.mime?.startsWith("image/")==true }) {
                    TextButton(enabled=!busy,onClick={autoTags=true}) {Text("Etiquetar")}
                }
                if(collections && album.isNotEmpty() && selected.size==1) {
                    TextButton(onClick={
                        val map=org.json.JSONObject(app.secrets.read("covers-$owner") ?: "{}")
                        map.put(album,selected.first().key)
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
                if(!bin && section!="Privada" && remote.isNotEmpty()) {
                    TextButton(enabled=!busy,onClick={action=CloudRemoval.action}) {
                        Symbol(Mark.Bin,sizeDp=19,tint=MaterialTheme.colorScheme.error)
                        Text(" "+CloudRemoval.action,color=MaterialTheme.colorScheme.error)
                    }
                }
                if(remote.size==selected.size && !busy) {
                    val operations=when {
                        bin -> listOf("Restaurar","Eliminar definitivamente")
                        section=="Privada" -> listOf("Sacar de privada")
                        else -> listOf("Álbum","Favorito","Privada")+
                            (if(selected.size==1) listOf("Renombrar") else emptyList())+
                            (if(Build.VERSION.SDK_INT>=30 && selected.all { it.local!=null } && selected.size<=100) listOf("Liberar espacio") else emptyList())
                    }
                    operations.forEach { label->
                        TextButton(onClick={
                            input=if(label=="Renombrar") remote.single().name else ""
                            if(label=="Privada") unlock { action=label } else action=label
                        }) { Text(label) }
                    }
                }
            }
        }
        if(albumList) {
            val albums=remember(tiles){tiles.groupBy { it.album }.toList()}
            LazyVerticalGrid(GridCells.Fixed(2),state=state,contentPadding=PaddingValues(horizontal=14.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                val actions=listOf("Recuerdos" to Mark.Photos,"Videos" to Mark.Play,"Favoritos" to Mark.Heart,"Papelera" to Mark.Bin,"Privada" to Mark.Lock,"Duplicados" to Mark.Copies)
                items(actions.size) { i->
                    val (title,mark)=actions[i]
                    Surface(onClick={
                        if(title=="Privada") unlock {privateOpen=true;section=title}
                        else section=title
                    },shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.heightIn(min=64.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Symbol(mark,sizeDp=22,tint=MaterialTheme.colorScheme.primary)
                            Text(title,Modifier.padding(start=10.dp),fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
                if(smart.isNotEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                    Column {
                        Text("Por etiquetas",fontSize=18.sp,fontWeight=FontWeight.Medium)
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            smart.entries.sortedByDescending { it.value.size }.take(30).forEach { (tag,media)->
                                AssistChip(onClick={smartTag=tag},label={Text("$tag · ${media.size}")})
                            }
                        }
                    }
                }
                item(span={GridItemSpan(maxLineSpan)}) {
                    Text("Álbumes",Modifier.padding(top=9.dp),fontSize=20.sp,fontWeight=FontWeight.Medium)
                }
                items(albums.size,key={albums[it].first}) { i->
                    val pair=albums[i]
                    Column {
                        PhotoTile(pair.second.firstOrNull { it.key==covers[pair.first] } ?: pair.second.first(),app,false,{album=pair.first},{album=pair.first},cover=true)
                        Text(pair.first,Modifier.clickable {album=pair.first}.padding(top=7.dp,start=3.dp),fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text("${pair.second.size} elementos",Modifier.padding(start=3.dp),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp)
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
                detectDragGesturesAfterLongPress(onDragStart={ last=null }) { change,_ ->
                    val point=change.position
                    val hit=state.layoutInfo.visibleItemsInfo.firstOrNull { cell ->
                        point.x>=cell.offset.x && point.x<cell.offset.x+cell.size.width &&
                        point.y>=cell.offset.y && point.y<cell.offset.y+cell.size.height
                    }?.key as? String
                    if(hit!=null && hit!=last && !hit.startsWith("date-") && tiles.any {it.key==hit}) {
                        chosen=chosen+hit
                        last=hit
                    }
                    change.consume()
                }
            }
            Box(Modifier.fillMaxSize()) {
            LazyVerticalGrid(GridCells.Fixed(columns),state=state,modifier=zoomGrid.then(drag).fillMaxSize(),
                horizontalArrangement=Arrangement.spacedBy(2.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                if(tiles.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                    Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Symbol(if(searching) Mark.Search else Mark.Photos,sizeDp=46,tint=MaterialTheme.colorScheme.primary)
                        Text(if(searching) "Sin resultados" else "Sin fotos en esta vista",Modifier.padding(top=12.dp),fontSize=19.sp)
                        TextButton(onClick={if(searching) reset() else { refresh++;app.refresh() }}) {Text(if(searching) "Limpiar búsqueda" else "Actualizar y sincronizar")}
                    }
                }
                groups.entries.forEachIndexed { index,(day,sectionItems) ->
                    item(span={GridItemSpan(maxLineSpan)},key="date-$day") {
                        Row(Modifier.fillMaxWidth().padding(start=16.dp,end=4.dp,top=if(index==0) 0.dp else 8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(day,Modifier.weight(1f),fontSize=17.sp,fontWeight=FontWeight.Medium)
                            if(index==0 && selected.isEmpty()) Box {
                                IconButton(onClick={menu=true}) {Symbol(Mark.More,"Opciones de vista",21)}
                                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                                    for(n in 3..5) DropdownMenuItem(text={Text("$n columnas")},onClick={resize(n);menu=false},
                                        trailingIcon={if(columns==n) Symbol(Mark.Check)})
                                    DropdownMenuItem(text={Text("Actualizar y sincronizar")},onClick={refresh++;app.refresh();menu=false})
                                    if(!collections && !searching) for(mode in listOf("Todo","Recuerdos","Videos","Nube","Sin copia"))
                                        DropdownMenuItem(text={Text(mode)},onClick={section=mode;menu=false})
                                }
                            }
                            val marked=sectionItems.all { it.key in chosen }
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
                    items(sectionItems.size,key={sectionItems[it].key}) { i ->
                        val tile=sectionItems[i]
                        val toggle={ chosen=if(tile.key in chosen) chosen-tile.key else chosen+tile.key }
                        PhotoTile(tile,app,tile.key in chosen,{ if(chosen.isNotEmpty()) toggle() else {focus.clearFocus();viewer=tile} },toggle,
                            star=tile.cloud?.uid in stars,selecting=chosen.isNotEmpty())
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
        val pos=tiles.indexOfFirst { it.key==tile.key }
        key(tile.key) {
            Viewer(app,tile,
                if(pos>0) ({ viewer=tiles[pos-1] }) else null,
                if(pos>=0 && pos<tiles.lastIndex) ({ viewer=tiles[pos+1] }) else null,
                if(!bin && !busy && section!="Privada" && tile.cloud!=null && pos>=0) ({
                    viewer=null
                    chosen=setOf(tile.key)
                    action=CloudRemoval.action
                }) else null
            ) { viewer=null }
        }
    }
    if(autoTags) AlertDialog(onDismissRequest={autoTags=false},
        title={Text("Etiquetar fotos propias")},text={Text("Procesa solo tus fotos locales seleccionadas con el modelo del teléfono. Guarda las etiquetas cifradas para Buscar, sin subirlas a Telegram.")},
        confirmButton={TextButton(onClick={
            val items=selected.mapNotNull { it.local }
            autoTags=false
            chosen=emptySet()
            app.task("Etiquetar"){ app.classify(items) }
        }) { Text("Procesar") }},dismissButton={TextButton(onClick={autoTags=false}){Text("Cancelar")}})
    if(action.isNotEmpty()) {
        val affected=if(action==CloudRemoval.action) selected.filter { it.cloud!=null } else selected
        val editing=action=="Renombrar" || action=="Álbum"
        AlertDialog(onDismissRequest={action=""},title={Text("$action · ${affected.size}")},text={
            if(editing) OutlinedTextField(input,{input=it.take(100)},singleLine=true,label={Text(if(action=="Álbum") "Nombre del álbum" else "Nuevo nombre")})
            else Text(when(action) {
                "Liberar espacio" -> "Espacio estimado: ${android.text.format.Formatter.formatFileSize(context,affected.sumOf { it.local?.size ?: 0L })}. Se volverán a leer y verificar los bloques. Android te pedirá permiso para borrar solo los originales seleccionados del teléfono."
                "Privada" -> "Se ocultará la copia en NexaDrive y se pedirá biometría. El original sigue en la galería de Samsung."
                CloudRemoval.action -> CloudRemoval.confirmation(affected.size,affected.count { it.local==null })
                "Eliminar definitivamente" -> "Se borrarán los bloques de Telegram. Es irreversible."
                else -> "¿Aplicar a la selección?"
            })
        },confirmButton={TextButton(enabled=!busy && affected.isNotEmpty() && (!editing || input.isNotBlank()),onClick={
            val operation=action
            val name=input.trim()
            val target=affected.toList()
            action=""
            chosen=emptySet()
            app.task(operation) {
                check(owner==td.owner)
                for(tile in target) {
                    val e=requireNotNull(tile.cloud)
                    when(operation) {
                        "Liberar espacio" -> confirmLocal(e,requireNotNull(tile.local))
                        "Favorito" -> star(e)
                        "Privada" -> edit(e,hidden=true)
                        "Sacar de privada" -> edit(e,hidden=false)
                        "Renombrar" -> edit(e,name=name)
                        "Álbum" -> edit(e,folder=name)
                        CloudRemoval.action -> edit(e,trash=System.currentTimeMillis())
                        "Restaurar" -> edit(e,trash=0L)
                        "Eliminar definitivamente" -> delete(e)
                    }
                }
                if(operation=="Liberar espacio" && Build.VERSION.SDK_INT>=30) {
                    check(context.canReadGallery())
                    check(target.all { row -> entries.any { it.id==row.cloud?.id && it.trashed==0L } })
                    val request=MediaStore.createDeleteRequest(ctx.contentResolver,target.map { requireNotNull(it.local).uri })
                    withContext(Dispatchers.Main) { deleteLocal.launch(IntentSenderRequest.Builder(request.intentSender).build()) }
                }
            }
        }){Text(if(action==CloudRemoval.action) "Mover a papelera" else "Confirmar")}},dismissButton={TextButton(onClick={action=""}){Text("Cancelar")}})
    }
}
