package mx.nexa

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as Col
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.*
import kotlinx.coroutines.*

// Use the same folder identity as CameraWorker. No decoding or file hashing is needed here.
private suspend fun Context.discover():List<BackupFolder> {
    if(!canReadGallery()) return emptyList()
    val catalog=FolderCatalog()
    val modern=Build.VERSION.SDK_INT>=29
    val fields=arrayOf(Col.MIME_TYPE,Col.SIZE,"bucket_display_name","bucket_id")+
        if(modern) arrayOf(Col.VOLUME_NAME,Col.RELATIVE_PATH) else emptyArray<String>()
    val job=currentCoroutineContext()
    for(uri in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
        try {
            checkNotNull(contentResolver.query(uri,fields,null,null,null)).use { c->
                while(c.moveToNext()) {
                    job.ensureActive()
                    val name=c.getString(2)
                    catalog.add(if(modern) c.getString(4) ?: "external" else "external",
                        if(modern) c.getString(5).orEmpty() else "",c.getString(3) ?: name.orEmpty(),
                        name,c.getString(0) ?: continue,c.getLong(1))
                }
            }
        } catch(e:SecurityException) {
            if(fullGalleryAccess()) throw e
        }
    }
    return catalog.rows()
}

class Discovery {
    var folders by mutableStateOf(emptyList<BackupFolder>())
    var loading by mutableStateOf(true)
    var failed by mutableStateOf(false)
    var full by mutableStateOf(false)
    var refresh by mutableIntStateOf(0)
}

@Composable
fun rememberDiscovery(active:Boolean):Discovery {
    val ctx=LocalContext.current
    val state=remember { Discovery() }
    if(active) {
        DisposableEffect(ctx) {
            val handler=Handler(Looper.getMainLooper())
            val scan=Runnable {state.refresh++}
            val observer=object:ContentObserver(handler) {
                override fun onChange(selfChange:Boolean) {
                    handler.removeCallbacks(scan)
                    handler.postDelayed(scan,900)
                }
            }
            val life=(ctx as? LifecycleOwner)?.lifecycle
            val listener=LifecycleEventObserver { _,event->
                if(event==Lifecycle.Event.ON_RESUME) state.refresh++
            }
            life?.addObserver(listener)
            runCatching {ctx.contentResolver.registerContentObserver(Uri.parse("content://media"),true,observer)}
            onDispose {
                life?.removeObserver(listener)
                handler.removeCallbacks(scan)
                ctx.contentResolver.unregisterContentObserver(observer)
            }
        }
        LaunchedEffect(state.refresh) {
            state.loading=true
            state.failed=false
            state.full=ctx.fullGalleryAccess()
            if(!state.full) state.folders=emptyList()
            try {
                state.folders=withContext(Dispatchers.IO) {ctx.discover()}
            } catch(e:CancellationException) {throw e}
              catch(_:Exception) {state.failed=true;state.folders=emptyList()}
            finally {state.loading=false}
        }
    }
    return state
}

@Composable
fun DiscoveryButton(state:Discovery,open:()->Unit) {
    val count=state.folders.size
    Surface(onClick=open,modifier=Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=4.dp),
        color=MaterialTheme.colorScheme.primaryContainer,shape=RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Symbol(Mark.Folder,sizeDp=24)
            Column(Modifier.weight(1f)) {
                Text("Carpetas de respaldo",style=MaterialTheme.typography.titleSmall)
                Text(when {
                    state.loading -> "Buscando carpetas…"
                    count==0 -> "Configura el acceso a tus fotos"
                    count==1 -> "1 carpeta detectada"
                    else -> "$count carpetas detectadas"
                },style=MaterialTheme.typography.bodySmall)
            }
            Text("Elegir",style=MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun FolderDialog(app:Drive,state:Discovery,initialWifi:Boolean,busy:Boolean,close:()->Unit,setupSelection:Set<String>?=null,save:(Set<String>,Boolean)->Unit) {
    val ctx=LocalContext.current
    val owner=app.td.owner
    val setup=setupSelection!=null
    val previous=remember(owner) {setupSelection ?: app.photoSelection()}
    var wifi by remember { mutableStateOf(initialWifi) }
    var selected by remember(owner) { mutableStateOf(previous) }
    var query by remember {mutableStateOf("")}
    var only by remember {mutableStateOf(false)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){state.refresh++}
    val rows=state.folders
    LaunchedEffect(rows) {
        if(selected==null && rows.isNotEmpty()) selected=rows.filter {FolderRules.selected(it.id,it.name,null)}.map {it.id}.toSet()
    }
    val checked=selected.orEmpty()
    val missing=remember(checked,rows){checked-rows.map {it.id}.toSet()}
    val filtered=remember(rows,checked,query,only){matchingFolders(rows,query,only,checked)}
    val list=rememberLazyListState()
    LaunchedEffect(query,only) {list.scrollToItem(0)}
    val destination by app.td.location.collectAsState()
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=16.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick=close) {Symbol(Mark.Back,"Cancelar")}
                    Text(if(setup) "1 de 2 · Carpetas" else "Carpetas de respaldo",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    if(setup) TextButton(onClick=close){Text("Ahora no")}
                    IconButton(onClick={state.refresh++},enabled=!state.loading) {Symbol(Mark.Sync,"Buscar de nuevo")}
                }
                Text(if(setup) "Selecciona las carpetas que quieres respaldar. Después elegirás el destino." else "Destino · $destination",fontSize=13.sp,maxLines=2)
                OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().padding(vertical=8.dp),singleLine=true,
                    shape=RoundedCornerShape(24.dp),leadingIcon={Symbol(Mark.Search)},placeholder={Text("Buscar por nombre o ruta")},
                    trailingIcon={if(query.isNotBlank()) IconButton(onClick={query=""}){Symbol(Mark.Close,"Limpiar")}})
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                    FilterChip(only,{only=!only},{Text("Elegidas · ${checked.size}")})
                    TextButton(enabled=filtered.isNotEmpty(),onClick={selected=checked+filtered.map {it.id}}) { Text("Marcar visibles") }
                    TextButton(enabled=filtered.isNotEmpty(),onClick={selected=checked-filtered.map {it.id}.toSet()}) {Text("Desmarcar visibles")}
                }
                if(state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list) {
                    item {
                        if(!state.full) {
                            Text("Android limita las fotos y videos visibles. Permite el acceso completo para ver más carpetas.",fontSize=13.sp,color=MaterialTheme.colorScheme.error)
                            Row {
                                TextButton(onClick={permission.launch(photoPermissions())}){Text("Dar acceso")}
                                TextButton(onClick={ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))}){Text("Permisos")}
                            }
                        }
                        if(!state.loading) Text(when {
                            state.failed -> "No se pudo leer la galería. Pulsa Buscar de nuevo."
                            rows.isEmpty() -> "No hay carpetas visibles con fotos o videos."
                            filtered.isEmpty() -> "No hay coincidencias."
                            else -> "${filtered.size} de ${rows.size} carpetas · Solo se respaldarán las elegidas."
                        },fontSize=13.sp,modifier=Modifier.padding(vertical=8.dp))
                    }
                    items(filtered,key={it.id}) { f ->
                        val active=f.id in checked
                        Row(Modifier.fillMaxWidth().toggleable(active,role=Role.Checkbox,onValueChange={
                            selected=if(it) checked+f.id else checked-f.id
                        }).padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(active,null)
                            Column(Modifier.weight(1f).padding(start=12.dp)) {
                                Text(f.name,fontWeight=FontWeight.SemiBold)
                                Text("${f.photos} fotos · ${f.videos} videos",fontSize=13.sp)
                                Text(f.storage+" / "+f.path,fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        HorizontalDivider()
                    }
                    if(missing.isNotEmpty() && !state.loading && !state.failed) item {
                        Text("Se conservan ${missing.size} selecciones sin acceso o desconectadas.",fontSize=13.sp)
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Solo Wi-Fi",Modifier.weight(1f))
                    Switch(wifi,{wifi=it})
                }
                Button(enabled=!busy && !state.loading && !state.failed && selected!=null &&
                    (if(setup) checked.isNotEmpty() && missing.isEmpty() else checked.isNotEmpty() || previous?.isEmpty()!=true),onClick={save(checked,wifi)},
                    modifier=Modifier.fillMaxWidth().padding(bottom=10.dp)) {
                    Text(if(setup) "Continuar · ${checked.size}" else if(checked.isEmpty()) "Desactivar respaldo de fotos" else "Guardar selección · ${checked.size}")
                }
            }
        }
    }
}
