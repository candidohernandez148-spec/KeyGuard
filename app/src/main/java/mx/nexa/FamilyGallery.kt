package mx.nexa

import android.net.Uri
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import java.io.File
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FamilyGallery(app:Drive,tab:Int,settings:()->Unit) {
    val family=app.family
    val view by family.view.collectAsState()
    val lifecycle=(androidx.compose.ui.platform.LocalContext.current as? LifecycleOwner)?.lifecycle
    var resumed by remember {mutableStateOf(lifecycle==null || lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(lifecycle) {
        val listener=LifecycleEventObserver {_,_->resumed=lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED)==true}
        lifecycle?.addObserver(listener)
        onDispose {lifecycle?.removeObserver(listener)}
    }
    val busy by family.busy.collectAsState()
    val status by family.status.collectAsState()
    var query by remember {mutableStateOf("")}
    var search by remember {mutableStateOf(tab==5)}
    var album by remember {mutableStateOf("")}
    var permanent by remember {mutableStateOf(false)}
    var starred by remember {mutableStateOf(false)}
    var bin by remember {mutableStateOf(false)}
    var selected by remember {mutableStateOf(setOf<String>())}
    var active by remember {mutableStateOf("")}
    var targets by remember {mutableStateOf(listOf<SharedItem>())}
    var add by remember {mutableStateOf(listOf<Uri>())}
    val picker=rememberLauncherForActivityResult(OpenMultipleDocuments()) {add=it}
    LaunchedEffect(app.td.saved,resumed) {
        if(!resumed) return@LaunchedEffect
        while(isActive) {
            if(!family.busy.value && app.ready.value && family.exists()) family.launch {sync()}.join()
            delay(SyncPolicy.fallbackMs)
        }
    }
    fun allowed(row:SharedItem)=FamilyPolicy.mayRemove(view.owner,view.write,row.author==view.account,view.noRemoval)
    val visible=remember(view.items,query,bin,album,starred) {
        view.items.filter { (it.trash>0)==bin && (!starred || it.meta.optBoolean("favorite")) && (album.isEmpty() || it.meta.optString("folder")==album) && (it.title.contains(query,true) || it.meta.optString("folder").contains(query,true) || it.author.toString().contains(query)) }
    }
    val grid=rememberLazyGridState()
    val navigation=rememberCoroutineScope()
    var months by remember {mutableStateOf(false)}
    val jumps=remember(visible) {
        val format=java.text.SimpleDateFormat("MMMM yyyy",java.util.Locale.forLanguageTag("es-MX"))
        val indices=linkedMapOf<String,Int>()
        visible.forEachIndexed { i,row->
            val time=row.meta.optLong("date")
            indices.putIfAbsent(if(time>0) format.format(java.util.Date(time)) else "Sin fecha",i)
        }
        indices
    }
    if(months) AlertDialog(onDismissRequest={months=false},title={Text("Ir a una fecha")},text={
        val rows=jumps.entries.toList()
        androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max=380.dp)) {
            items(rows.size) {i->
                TextButton(onClick={months=false;navigation.launch {grid.scrollToItem(rows[i].value)}}) {Text(rows[i].key)}
            }
        }
    },confirmButton={TextButton(onClick={months=false}) {Text("Cerrar")}})
    val drag=Modifier.pointerInput(grid,visible) {
        var last:Int?=null
        detectDragGesturesAfterLongPress(onDragStart={last=null}) {change,_->
            val point=change.position
            val hit=grid.layoutInfo.visibleItemsInfo.firstOrNull { c->
                point.x>=c.offset.x && point.y>=c.offset.y && point.x<c.offset.x+c.size.width && point.y<c.offset.y+c.size.height
            }?.index
            if(hit!=null && last!=hit && hit in visible.indices) {
                val a=last ?: hit
                selected=selected+(minOf(a,hit)..maxOf(a,hit)).map {visible[it].uid}
                last=hit
            }
            change.consume()
        }
    }
    val chosen=visible.filter {it.uid in selected}
    BackHandler(selected.isNotEmpty()) {selected=emptySet()}
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            if(selected.isNotEmpty()) {
                IconButton(onClick={selected=emptySet()}) { Symbol(Mark.Close,"Cancelar selección") }
                Text(chosen.size.toString(),Modifier.weight(1f))
                if(bin && view.owner) TextButton(enabled=!busy && chosen.isNotEmpty(),onClick={permanent=true;targets=chosen}) {
                    Text("Eliminar siempre",color=MaterialTheme.colorScheme.error)
                }
                TextButton(enabled=!busy && chosen.isNotEmpty() && chosen.all {allowed(it)},onClick={permanent=false;targets=chosen}) { Text(if(bin) "Restaurar" else "Eliminar de la nube") }
            } else {
                if(jumps.size>1) IconButton(onClick={months=true}) {Symbol(Mark.Calendar,"Ir a una fecha")}
                IconButton(onClick=settings) { Symbol(Mark.Settings,"Administrar almacenamiento") }
                if(view.write && !bin) IconButton(onClick={picker.launch(arrayOf("image/*","video/*"))}) { Symbol(Mark.Cloud,"Subir fotos o videos") }
                IconButton(onClick={search=!search;query=""}) { Symbol(Mark.Search,"Buscar en la biblioteca") }
                TextButton(onClick={bin=!bin;starred=false;active=""}) { Text(if(bin) "Ver fotos" else "Papelera") }
                IconButton(enabled=!busy,onClick={family.launch {sync()}}) { Symbol(Mark.Sync,"Sincronizar") }
            }
        }
        if(tab==4 && selected.isEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(!bin) FilterChip(selected=starred,onClick={starred=!starred},label={Text("Favoritos")})
            (listOf("")+view.items.map {it.meta.optString("folder")}.filter {it.isNotEmpty()}.distinct().sorted()).forEach {label->
                FilterChip(selected=album==label,onClick={album=label},label={Text(label.ifBlank {"Todos"})})
            }
        }
        if(search) OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=12.dp),label={Text("Nombre, álbum o cuenta")},singleLine=true)
        if(view.newDevices>0) TextButton(onClick=settings) {Text("Revisar dispositivos nuevos · "+view.newDevices)}
        Text(status.ifBlank { " " },Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=6.dp),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
        if(!view.ready) TextButton(onClick=settings) {Text("Revisar acceso compartido")}
        else if(visible.isEmpty()) Text(if(bin) "Papelera vacía" else "Aún no hay fotos compartidas",Modifier.padding(18.dp))
        else LazyVerticalGrid(GridCells.Fixed(3),modifier=drag,state=grid,horizontalArrangement=Arrangement.spacedBy(2.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            items(visible,key={it.uid}) { row->
                val checked=row.uid in selected
                val bytes by produceState<ByteArray?>(null,row.uid) {
                    value=withContext(Dispatchers.Default) {runCatching {row.meta.optString("thumb").takeIf {it.length in 1..150000}?.bytes()}.getOrNull()}
                }
                fun toggle(){ selected=if(checked) selected-row.uid else selected+row.uid }
                Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)
                    .combinedClickable(onClick={if(selected.isNotEmpty() || bin) toggle() else active=row.uid},onLongClick={toggle()}),
                    contentAlignment=Alignment.Center) {
                    if(bytes!=null) AsyncImage(bytes,row.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    else Text(row.title,Modifier.padding(8.dp),maxLines=2)
                    if(row.video) {
                        Symbol(Mark.Play,"Video",tint=Color.White)
                        val duration=MediaRules.duration(row.meta.optLong("duration"))
                        if(duration.isNotEmpty()) Text(duration,Modifier.align(Alignment.BottomEnd).background(Color(0x99000000)).padding(3.dp),color=Color.White)
                    }
                    if(row.meta.optBoolean("favorite")) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {Symbol(Mark.Heart,"Favorito",16,Color.White,true)}
                    if(checked) Box(Modifier.fillMaxSize().background(Color(0x990F1640)),contentAlignment=Alignment.Center) {Text("✓",color=Color.White,style=MaterialTheme.typography.headlineLarge)}
                }
            }
        }
    }
    visible.firstOrNull { it.uid==active }?.let {row->
        key(row.uid) {
            FamilyViewer(app,row,if(allowed(row)) ({ permanent=false;targets=listOf(row) }) else null) {active=""}
        }
    }
    if(targets.isNotEmpty()) {
        var count by remember(targets) {mutableStateOf("")}
        AlertDialog(onDismissRequest={targets=emptyList()},title={Text(if(permanent) "Eliminar definitivamente" else if(bin) "Restaurar para todos" else "Eliminar de la nube")},
            text={Column {
                Text(if(permanent) "Se eliminarán los bloques compartidos de Telegram para todos. No se puede deshacer. Se conservarán los registros del índice y los originales personales." else if(bin) "Volverán a la galería compartida." else "Se moverán "+targets.size+" elementos a la papelera para todos. Los originales del teléfono se conservan.")
                if(permanent || targets.size>=5) OutlinedTextField(count,{count=it},label={Text("Escribe "+targets.size+" para confirmar")})
            }},confirmButton={TextButton(enabled=!busy && ((!permanent && targets.size<5) || count==targets.size.toString()),onClick={
                val rows=targets
                val restore=bin
                val purgeNow=permanent
                family.launch {if(purgeNow) purge(rows) else trash(rows,restore)}
                targets=emptyList();active="";selected=emptySet()
            }) { Text(if(permanent) "Eliminar definitivamente" else if(bin) "Restaurar" else "Mover a papelera") }},
            dismissButton={TextButton(onClick={targets=emptyList()}){Text("Cancelar")}})
    }
    if(add.isNotEmpty()) AlertDialog(onDismissRequest={add=emptyList()},title={Text("Compartir con todos")},
        text={Text("Los "+add.size+" elementos serán visibles para todos los integrantes actuales y futuros.")},
        confirmButton={TextButton(enabled=!busy && view.write,onClick={
            val uris=add
            add=emptyList()
            family.launch {
                for(uri in uris) {
                    val type=app.contentResolver.getType(uri) ?: error("Tipo desconocido")
                    val title=app.contentResolver.query(uri,arrayOf("_display_name"),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: "Archivo"
                    publish(uri,title,type,"Compartido",System.currentTimeMillis(),-1)
                }
            }
        }){Text("Subir")}},dismissButton={TextButton(onClick={add=emptyList()}){Text("Cancelar")}})
}

@Composable
private fun FamilyViewer(app:Drive,row:SharedItem,remove:(()->Unit)?,close:()->Unit) {
    var file by remember {mutableStateOf<File?>(null)}
    var failed by remember {mutableStateOf(false)}
    var retry by remember {mutableIntStateOf(0)}
    var info by remember {mutableStateOf(false)}
    var options by remember {mutableStateOf(false)}
    val busy by app.family.busy.collectAsState()
    val current by app.family.view.collectAsState()
    var hidden by remember { mutableStateOf(false) }
    var gesture by remember {mutableIntStateOf(0)}
    LaunchedEffect(info,options,gesture,file) {
        if(file!=null && !info && !options) {delay(4500);hidden=true}
    }
    val favorite=row.meta.optBoolean("favorite")
    val alias=remember(row.uid,current.chat) {
        app.secrets.read(app.family.aliasKey(current.chat,row.meta.optString("origin")))
    }
    val export=rememberLauncherForActivityResult(CreateDocument(row.meta.getString("mime"))) {uri->
        if(uri!=null) app.family.copyOut(row,uri)
    }
    LaunchedEffect(retry) {
        if(row.video) return@LaunchedEffect
        val tmp=File.createTempFile("family-",".bin",File(app.cacheDir,"view").apply {mkdirs()})
        try {
            withContext(Dispatchers.IO) { app.family.run {fetch(row,tmp)} }
            file=tmp
            awaitCancellation()
        } catch(e:CancellationException){throw e}
        catch(e:Exception){failed=true}
        finally {tmp.delete()}
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            if(!hidden || info || options) Row(verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=close){Symbol(Mark.Back,"Volver",tint=Color.White)}
                Text(row.title,Modifier.weight(1f),maxLines=1,color=Color.White,overflow=TextOverflow.Ellipsis)
                if(current.write) IconButton(enabled=!busy,onClick={app.family.launch {setFavorite(row,!favorite)}}) {
                    Symbol(Mark.Heart,"Favorito compartido",tint=if(favorite) Color(0xFFFFACC2) else Color.White,heavy=favorite)
                }
                IconButton(onClick={info=!info}){Symbol(Mark.Info,"Detalles",tint=Color.White)}
                if(remove!=null) IconButton(onClick=remove){Symbol(Mark.Bin,"Eliminar de la nube",tint=Color.White)}
                Box {
                    IconButton(onClick={options=true}) {Symbol(Mark.More,"Más opciones",tint=Color.White)}
                    DropdownMenu(expanded=options,onDismissRequest={options=false}) {
                        DropdownMenuItem(text={Text("Guardar copia")},enabled=!busy,onClick={options=false;export.launch(row.title)})
                        DropdownMenuItem(text={Text("Compartir")},enabled=!busy,onClick={options=false;app.family.copyOut(row,null)})
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(),contentAlignment=Alignment.Center) {
                val source=file
                when {
                    failed->Button(onClick={failed=false;retry++}) {Text("Reintentar")}
                    row.video->BlockPlayer(app.secrets,"shared-"+row.uid) {FamilySource(app.family,row)}
                    source==null->CircularProgressIndicator()
                    else->{
                        var zoom by remember {mutableFloatStateOf(1f)}
                        var offset by remember {mutableStateOf(Offset.Zero)}
                        AsyncImage(source,row.title,Modifier.fillMaxSize().pointerInput(Unit) {
                            detectTapGestures(onTap={hidden=!hidden;gesture++},onDoubleTap={point->
                                zoom=if(zoom>1f) 1f else 2.5f
                                offset=Offset((size.width/2f-point.x)*(zoom-1),(size.height/2f-point.y)*(zoom-1))
                            })
                        }.pointerInput(Unit) {
                            var down=0f
                            detectTransformGestures {center,pan,factor,_->
                                val previous=zoom
                                zoom=(zoom*factor).coerceIn(1f,6f)
                                if(zoom==1f && previous==1f) {
                                    down=(down+pan.y).coerceAtLeast(0f)
                                    if(down>size.height*.22f) {down=0f;close()}
                                } else down=0f
                                val anchor=Offset(center.x-size.width/2f,center.y-size.height/2f)
                                val moved=(offset-anchor)*(zoom/previous)+anchor+pan
                                val x=size.width*(zoom-1)/2
                                val y=size.height*(zoom-1)/2
                                offset=Offset(moved.x.coerceIn(-x,x),moved.y.coerceIn(-y,y))
                            }
                        }.graphicsLayer(scaleX=zoom,scaleY=zoom,translationX=offset.x,translationY=offset.y),contentScale=ContentScale.Fit)
                    }
                }
            }
            if(info) Column(Modifier.fillMaxWidth().heightIn(max=190.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                if(alias!=null) Text(alias,color=Color.White)
                Text("Respaldo de "+if(row.author==app.td.saved) "tu cuenta" else "la cuenta "+row.author,color=Color.White)
                Text(row.meta.optString("folder")+" · "+android.text.format.Formatter.formatFileSize(app,row.meta.getLong("size")),color=Color.LightGray)
                Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(row.meta.optLong("date"))),color=Color.LightGray)
                file?.let {Details(Uri.fromFile(it))}
            }
        }
    }
}
