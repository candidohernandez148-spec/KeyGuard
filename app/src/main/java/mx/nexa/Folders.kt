package mx.nexa

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.*
import kotlinx.coroutines.*

private data class AlbumOption(val id:String,val label:String,val count:Int)

@Composable
fun FolderDialog(app:Drive,initialWifi:Boolean,close:()->Unit,save:(Set<String>,Boolean)->Unit) {
    val ctx=LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var full by remember { mutableStateOf(ctx.fullGalleryAccess()) }
    var wifi by remember { mutableStateOf(initialWifi) }
    var folders by remember { mutableStateOf(listOf<AlbumOption>()) }
    var selected by remember { mutableStateOf(app.photoSelection()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){refresh++}
    DisposableEffect(ctx) {
        val life=(ctx as? LifecycleOwner)?.lifecycle
        val obs=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_RESUME) refresh++ }
        life?.addObserver(obs)
        onDispose { life?.removeObserver(obs) }
    }
    LaunchedEffect(refresh) {
        loading=true
        failed=false
        full=ctx.fullGalleryAccess()
        try {
            folders=withContext(Dispatchers.IO) {
                ctx.listDeviceMedia().groupBy { it.folderId }.map { (id,rows) ->
                    AlbumOption(id,rows.first().album,rows.size)
                }.sortedBy { it.label.lowercase() }
            }
            if(selected==null && folders.isNotEmpty())
                selected=folders.filter { it.label.equals("Camera",true) }.map { it.id }.toSet()
        } catch(cancel:CancellationException) { throw cancel }
          catch(_:Exception) { failed=true }
        finally { loading=false }
    }
    val checked=selected.orEmpty()
    AlertDialog(onDismissRequest=close,title={Text("Carpetas de fotos")},text={
        Column {
            Text("Se respaldarán las fotos y videos actuales y nuevos de las carpetas marcadas.",fontSize=13.sp)
            if(!full) {
                Text("Android limita el acceso a tus archivos.",color=MaterialTheme.colorScheme.error,fontSize=13.sp)
                Row {
                    TextButton(onClick={permission.launch(photoPermissions())}) {Text("Dar acceso")}
                    TextButton(onClick={ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))}){Text("Permisos")}
                }
            }
            if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if(failed) Text("No se pudo consultar la galería.")
            else if(folders.isEmpty()) Text("No hay carpetas visibles. Revisa los permisos de Fotos y videos.")
            else {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={ selected=folders.map { it.id }.toSet() }){Text("Marcar todas")}
                    TextButton(onClick={selected=emptySet()}){Text("Ninguna")}
                }
                LazyColumn(Modifier.weight(1f,fill=false).heightIn(max=330.dp)) {
                    items(folders,key={it.id}) { f ->
                        val active=f.id in checked
                        Row(Modifier.fillMaxWidth().clickable { selected=if(active) checked-f.id else checked+f.id }.padding(vertical=7.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(active,null)
                            Column(Modifier.padding(start=12.dp)) {
                                Text("${f.label} · ${f.count}",maxLines=1)
                                Text(f.id.removePrefix("external_primary/"),fontSize=11.sp,maxLines=2)
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Solo Wi-Fi",Modifier.weight(1f))
                Switch(wifi,{wifi=it})
            }
        }
    },confirmButton={TextButton(enabled=!loading && !failed && selected!=null,onClick={save(checked,wifi)}) {
        Text(if(checked.isEmpty()) "Desactivar" else "Respaldar (${checked.size})")
    }},dismissButton={TextButton(onClick=close){Text("Cancelar")}})
}
