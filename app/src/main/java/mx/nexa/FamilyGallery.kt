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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FamilyGallery(app:Drive,tab:Int,settings:()->Unit) {
    val family=app.family
    val view by family.view.collectAsState()
    val busy by family.busy.collectAsState()
    val status by family.status.collectAsState()
    var query by remember {mutableStateOf("")}
    var search by remember {mutableStateOf(tab==5)}
    var album by remember {mutableStateOf("")}
    var permanent by remember {mutableStateOf(false)}
    var bin by remember {mutableStateOf(false)}
    var selected by remember {mutableStateOf(setOf<String>())}
    var active by remember {mutableStateOf("")}
    var targets by remember {mutableStateOf(listOf<SharedItem>())}
    var add by remember {mutableStateOf(listOf<Uri>())}
    val picker=rememberLauncherForActivityResult(OpenMultipleDocuments()) {add=it}
    LaunchedEffect(app.td.saved) {
        while(isActive) {
            if(!family.busy.value && app.ready.value && family.exists()) family.launch {sync()}.join()
            delay(60000)
        }
    }
    fun allowed(row:SharedItem)=view.write && (view.owner || row.author==view.account)
    val visible=remember(view.items,query,bin,album) {
        view.items.filter { (it.trash>0)==bin && (album.isEmpty() || it.meta.optString("folder")==album) && (it.title.contains(query,true) || it.meta.optString("folder").contains(query,true)) }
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
                IconButton(onClick=settings) { Symbol(Mark.Settings,"Administrar almacenamiento") }
                if(view.write && !bin) IconButton(onClick={picker.launch(arrayOf("image/*","video/*"))}) { Symbol(Mark.Cloud,"Subir fotos o videos") }
                IconButton(onClick={search=!search;query=""}) { Symbol(Mark.Search,"Buscar en la biblioteca") }
                TextButton(onClick={bin=!bin;active=""}) { Text(if(bin) "Ver fotos" else "Papelera") }
                IconButton(enabled=!busy,onClick={family.launch {sync()}}) { Symbol(Mark.Sync,"Sincronizar") }
            }
        }
        if(tab==4 && selected.isEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            (listOf("")+view.items.map {it.meta.optString("folder")}.filter {it.isNotEmpty()}.distinct().sorted()).forEach {label->
                FilterChip(selected=album==label,onClick={album=label},label={Text(label.ifBlank {"Todos"})})
            }
        }
        if(search) OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=12.dp),label={Text("Nombre o álbum")},singleLine=true)
        if(status.isNotBlank()) Text(status,Modifier.padding(horizontal=14.dp,vertical=6.dp),style=MaterialTheme.typography.bodySmall)
        if(!view.ready) TextButton(onClick=settings) {Text("Revisar acceso compartido")}
        else if(visible.isEmpty()) Text(if(bin) "Papelera vacía" else "Aún no hay fotos compartidas",Modifier.padding(18.dp))
        else LazyVerticalGrid(GridCells.Fixed(3),horizontalArrangement=Arrangement.spacedBy(2.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            items(visible,key={it.uid}) { row->
                val checked=row.uid in selected
                val bytes=remember(row.uid) {row.meta.optString("thumb").takeIf {it.isNotEmpty()}?.bytes()}
                fun toggle(){ selected=if(checked) selected-row.uid else selected+row.uid }
                Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)
                    .combinedClickable(onClick={if(selected.isNotEmpty() || bin) toggle() else active=row.uid},onLongClick={toggle()}),
                    contentAlignment=Alignment.Center) {
                    if(bytes!=null) AsyncImage(bytes,row.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    else Text(row.title,Modifier.padding(8.dp),maxLines=2)
                    if(row.video) Symbol(Mark.Play,"Video",tint=Color.White)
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
    val export=rememberLauncherForActivityResult(CreateDocument(row.meta.getString("mime"))) {uri->
        val source=file
        if(uri!=null && source!=null) app.act {
            source.inputStream().use { input->requireNotNull(app.contentResolver.openOutputStream(uri,"wt")).use {input.copyTo(it)} }
        }
    }
    LaunchedEffect(retry) {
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
            Row(verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=close){Symbol(Mark.Back,"Volver",tint=Color.White)}
                Text(row.title,Modifier.weight(1f),maxLines=1,color=Color.White)
                TextButton(enabled=file!=null,onClick={export.launch(row.title)}) {Text("Guardar",color=Color.White)}
                if(remove!=null) IconButton(onClick=remove){Symbol(Mark.Bin,"Eliminar de la nube",tint=Color.White)}
            }
            Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                val source=file
                when {
                    failed->Button(onClick={failed=false;retry++}) {Text("Reintentar")}
                    source==null->CircularProgressIndicator()
                    row.video->Player(Uri.fromFile(source),row.uid)
                    else->AsyncImage(source,row.title,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                }
            }
        }
    }
}
