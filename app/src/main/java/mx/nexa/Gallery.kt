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

private data class Tile(val local:LocalMedia?,val cloud:Entry?) {
    val key=local?.uri?.toString() ?: "cloud-${cloud!!.id}"
    val name=cloud?.name ?: local!!.name
    val video=(cloud?.mime ?: local!!.mime).startsWith("video/")
    val date=cloud?.date?.takeIf { it>0 } ?: local?.date ?: 0L
    val album=cloud?.folder?.ifBlank { "Raíz" } ?: local!!.album
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(tile:Tile,app:Drive,selected:Boolean,click:()->Unit,hold:()->Unit) {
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
    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)
        .combinedClickable(onClick=click,onLongClick=hold)) {
        if(tile.local!=null || bytes!=null) AsyncImage(request,tile.name,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Text(tile.name,Modifier.align(Alignment.Center).padding(6.dp),maxLines=2,fontSize=11.sp)
        if(selected) Box(Modifier.fillMaxSize().background(Color(0x99036556)).border(3.dp,Color(0xFF5BF7C9)))
        Text(if(selected) "✓" else if(tile.cloud!=null) "☁" else "＋",
            Modifier.padding(4.dp).background(Color(0x99000000),RoundedCornerShape(10.dp)).padding(horizontal=6.dp),
            color=Color.White,fontWeight=FontWeight.Bold)
        if(tile.video) Text("▶",Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color.Black.copy(alpha=.6f)),color=Color.White)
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
private fun Viewer(app:Drive,tile:Tile,previous:(()->Unit)?,next:(()->Unit)?,close:()->Unit) {
    val context=LocalContext.current
    var uri by remember { mutableStateOf(tile.local?.uri) }
    var failure by remember { mutableStateOf(false) }
    LaunchedEffect(tile.key) {
        if(uri!=null) return@LaunchedEffect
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
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick=close){ Text("Cerrar",color=Color.White) }
                Text(tile.name,Modifier.weight(1f),maxLines=1,color=Color.White)
            }
            Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
                val source=uri
                when {
                    failure -> Text("No se pudo abrir. Revisa la conexión y sincroniza.",color=Color.White)
                    source==null -> CircularProgressIndicator()
                    tile.video -> Player(source)
                    else -> {
                        var zoom by remember { mutableFloatStateOf(1f) }
                        var shift by remember { mutableStateOf(Offset.Zero) }
                        val gestures=rememberTransformableState { factor,pan,_ ->
                            zoom=(zoom*factor).coerceIn(1f,6f)
                            shift=if(zoom==1f) Offset.Zero else shift+pan
                        }
                        val request=remember(source){ImageRequest.Builder(context).data(source).size(2400)
                            .diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build()}
                        AsyncImage(request,tile.name,Modifier.fillMaxSize().transformable(gestures)
                            .graphicsLayer(scaleX=zoom,scaleY=zoom,translationX=shift.x,translationY=shift.y),
                            onError={failure=true})
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(enabled=previous!=null,onClick={previous?.invoke()}) {Text("‹ Anterior",color=if(previous!=null) Color.White else Color.Gray)}
                TextButton(enabled=next!=null,onClick={next?.invoke()}) {Text("Siguiente ›",color=if(next!=null) Color.White else Color.Gray)}
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Gallery(app:Drive,collections:Boolean,unlock:(()->Unit)->Unit,openFiles:(String)->Unit) {
    val context=LocalContext.current
    val entries by app.vault.entries.collectAsState()
    val stars by app.vault.stars.collectAsState()
    val busy by app.vault.busy.collectAsState()
    var local by remember { mutableStateOf<List<LocalMedia>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf(context.canReadGallery()) }
    val permission=rememberLauncherForActivityResult(RequestMultiplePermissions()) { refresh++ }
    val deleteLocal=rememberLauncherForActivityResult(StartIntentSenderForResult()) {
        if(it.resultCode==Activity.RESULT_OK) refresh++
    }
    LaunchedEffect(refresh) {
        allowed=context.canReadGallery()
        local=withContext(Dispatchers.IO){ runCatching { context.listDeviceMedia() }.getOrDefault(emptyList()) }
    }
    var section by remember(collections) { mutableStateOf(if(collections) "Álbumes" else "Todo") }
    var album by remember(collections) { mutableStateOf("") }
    var columns by remember { mutableIntStateOf(3) }
    var chosen by remember(section,album) { mutableStateOf(setOf<String>()) }
    var viewer by remember { mutableStateOf<Tile?>(null) }
    var action by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var privateOpen by remember { mutableStateOf(false) }
    val owner=app.td.owner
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
        val bySource=media.asReversed().filter { it.source.isNotEmpty() }.associateBy { it.source }
        val stamps=local.map { it.stamp }.toHashSet()
        (local.map { Tile(it,bySource[it.stamp]) } + media.filter { it.source !in stamps || bySource[it.source]?.id!=it.id }.map { Tile(null,it) })
            .sortedByDescending { it.date }
    }
    val visible=remember(combined,section,stars,privateOpen) {
        val duplicates=entries.groupingBy { it.hash }.eachCount()
        combined.filter { t->
            val e=t.cloud
            when(section) {
                "Privada" -> privateOpen && e?.privateItem==true && e.trashed==0L
                "Papelera" -> e!=null && !e.privateItem && e.trashed>0
                else -> e?.privateItem!=true && (e?.trashed ?: 0L)==0L && when(section) {
                    "Favoritos" -> e!=null && e.uid in stars
                    "Videos" -> t.video
                    "Nube" -> e!=null
                    "Sin copia" -> e==null
                    "Duplicados" -> e!=null && (duplicates[e.hash] ?: 0)>1
                    else -> true
                }
            }
        }
    }
    val tiles=remember(visible,album) { if(album=="") visible else visible.filter { it.album==album } }
    val selected=tiles.filter { it.key in chosen }
    val remote=selected.mapNotNull { it.cloud }
    val groups=remember(tiles) {
        val format=DateTimeFormatter.ofPattern("d 'de' MMMM · yyyy",Locale("es","MX"))
        tiles.groupBy { if(it.date==0L) "Sin fecha" else Instant.ofEpochMilli(it.date).atZone(ZoneId.systemDefault()).format(format) }
    }
    val bin=section=="Papelera"
    BackHandler(chosen.isNotEmpty() || album.isNotEmpty() || section=="Privada") {
        when { chosen.isNotEmpty()->chosen=emptySet();album.isNotEmpty()->album="";else->section="Álbumes" }
    }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            val modes=if(collections) listOf("Álbumes","Favoritos","Duplicados","Privada","Papelera") else listOf("Todo","Videos","Nube","Sin copia")
            modes.forEach { mode ->
                FilterChip(section==mode,{
                    if(mode=="Privada") unlock { privateOpen=true;section=mode;album="" }
                    else { privateOpen=false;section=mode;album="" }
                },{Text(mode)})
            }
        }
        if(!collections && !allowed) {
            OutlinedButton(onClick={permission.launch(photoPermissions())}) { Text("Mostrar fotos y videos del teléfono") }
        } else if(!collections && Build.VERSION.SDK_INT>=34 &&
            context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)==android.content.pm.PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            TextButton(onClick={permission.launch(photoPermissions())}) { Text("Ampliar selección del teléfono") }
        }
        if(bin) Text("Se eliminan tras 30 días al sincronizar. Puedes restaurarlas antes.",fontSize=13.sp)
        if(selected.isEmpty()) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={if(album!="") album="" else columns=GalleryRules.nextColumns(columns)}) {
                    Text(if(album!="") "‹ Álbumes" else "$columns columnas")
                }
                Text(album.ifEmpty { "${tiles.size} elementos" },Modifier.weight(1f),maxLines=1)
                if(!collections) TextButton(onClick={refresh++}){Text("Actualizar")}
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={chosen=emptySet()}){Text("× ${selected.size}")}
                if(!bin && selected.any { it.cloud==null }) {
                    Button(enabled=!busy,onClick={
                        val pending=selected.filter { it.cloud==null }.mapNotNull { it.local }
                        app.act { pending.forEach { app.uploads.add(it.uri,it.album,owner,it) } }
                        chosen=emptySet()
                    }) { Text("Respaldar") }
                }
                if(remote.size==selected.size && !busy) {
                    val operations=when {
                        bin -> listOf("Restaurar","Eliminar definitivamente")
                        section=="Privada" -> listOf("Sacar de privada")
                        else -> listOf("Álbum","Favorito","Privada","Papelera")+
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
        if(section=="Álbumes" && album=="") {
            val albums=remember(tiles){tiles.groupBy { it.album }.toList()}
            LazyVerticalGrid(GridCells.Fixed(2),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                items(albums.size) { i->
                    val pair=albums[i]
                    Column {
                        PhotoTile(pair.second.first(),app,false,{album=pair.first},{album=pair.first})
                        Text(pair.first,fontWeight=FontWeight.Bold,maxLines=1)
                        Text("${pair.second.size} elementos",fontSize=12.sp)
                    }
                }
                item(span={GridItemSpan(maxLineSpan)}) { TextButton(onClick={openFiles("")}) { Text("Ver documentos y carpetas") } }
            }
        } else if(tiles.isEmpty()) {
            Text(if(!allowed && !collections) "También puedes subir archivos desde Archivos." else "Sin elementos en esta vista.",Modifier.padding(14.dp))
        } else {
            Text("Mantén pulsado para seleccionar · ☁ con copia · ＋ local",fontSize=12.sp)
            LazyVerticalGrid(GridCells.Fixed(columns),horizontalArrangement=Arrangement.spacedBy(2.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                groups.forEach { (day,sectionItems) ->
                    item(span={GridItemSpan(maxLineSpan)}) {
                        Text(day,Modifier.padding(vertical=10.dp),fontWeight=FontWeight.SemiBold)
                    }
                    items(sectionItems.size,key={sectionItems[it].key}) { i ->
                        val tile=sectionItems[i]
                        val toggle={ chosen=if(tile.key in chosen) chosen-tile.key else chosen+tile.key }
                        PhotoTile(tile,app,tile.key in chosen,{ if(chosen.isNotEmpty()) toggle() else viewer=tile },toggle)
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
                if(pos>=0 && pos<tiles.lastIndex) ({ viewer=tiles[pos+1] }) else null
            ) { viewer=null }
        }
    }
    if(action.isNotEmpty()) {
        val editing=action=="Renombrar" || action=="Álbum"
        AlertDialog(onDismissRequest={action=""},title={Text("$action · ${selected.size}")},text={
            if(editing) OutlinedTextField(input,{input=it.take(100)},singleLine=true,label={Text(if(action=="Álbum") "Nombre del álbum" else "Nuevo nombre")})
            else Text(when(action) {
                "Liberar espacio" -> "Se volverán a leer y verificar los bloques. Android te pedirá permiso para borrar solo los originales seleccionados del teléfono."
                "Privada" -> "Se ocultará la copia en NexaDrive y se pedirá biometría. El original sigue en la galería de Samsung."
                "Papelera" -> "La copia de la nube se podrá restaurar durante 30 días. El original local no se borra."
                "Eliminar definitivamente" -> "Se borrarán los bloques de Telegram. Es irreversible."
                else -> "¿Aplicar a la selección?"
            })
        },confirmButton={TextButton(enabled=!busy && selected.isNotEmpty() && (!editing || input.isNotBlank()),onClick={
            val operation=action
            val name=input.trim()
            val target=selected.toList()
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
                        "Papelera" -> edit(e,trash=System.currentTimeMillis())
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
        }){Text("Confirmar")}},dismissButton={TextButton(onClick={action=""}){Text("Cancelar")}})
    }
}
