package mx.nexa

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONObject

internal object BackupSetup {
    fun marker(account:Long)="backup-setup-$account"
    fun needed(done:Boolean,camera:Boolean,documents:Boolean,shared:Boolean)=
        !done && !camera && !documents && !shared
    fun target(account:Long,channel:Destination?):Destination {
        require(account>0)
        if(channel==null) return Destination(account,"Mensajes guardados")
        require(channel.id<0)
        return channel
    }
}

@Composable
internal fun SetupAfterLogin(app:Drive,user:Long) {
    val context=LocalContext.current
    var allowed by remember {mutableStateOf(context.canReadGallery())}
    var requested by rememberSaveable(user) {mutableStateOf(false)}
    var folders by rememberSaveable(user) {mutableStateOf(arrayListOf<String>())}
    var wifi by rememberSaveable(user) {mutableStateOf(true)}
    var choosingChannel by rememberSaveable(user) {mutableStateOf(false)}
    val pending by app.settingUp.collectAsState()
    val permission=rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        allowed=context.canReadGallery()
    }
    DisposableEffect(context) {
        val life=(context as? LifecycleOwner)?.lifecycle
        val observer=LifecycleEventObserver { _,event->
            if(event==Lifecycle.Event.ON_RESUME) allowed=context.canReadGallery()
        }
        life?.addObserver(observer)
        onDispose {life?.removeObserver(observer)}
    }
    LaunchedEffect(user) {
        if(!allowed && !requested && app.secrets.read("media-request-$user")==null) {
            requested=true
            app.secrets.put("media-request-$user","yes")
            permission.launch(photoPermissions())
        }
    }
    val discovery=rememberDiscovery(allowed)
    fun skip() { if(!pending) app.skipSetup(user) }
    BackHandler { if(!pending && choosingChannel) choosingChannel=false else skip() }
    if(!allowed) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            DriveWordmark()
            Text("Respalda tus fotos y videos",style=MaterialTheme.typography.headlineSmall)
            Text("Permite el acceso para buscar carpetas en este teléfono. Tú eliges cuáles se guardan y en qué destino.")
            Button(onClick={permission.launch(photoPermissions())}) {Text("Permitir fotos y videos")}
            OutlinedButton(onClick={context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.packageName)))}) {Text("Abrir permisos de Android")}
            TextButton(onClick={skip()}) {Text("Ahora no")}
        }
        return
    }
    if(!choosingChannel) {
        FolderDialog(app,discovery,wifi,false,{skip()},setupSelection=folders.toSet()) { ids,wireless->
            folders=ArrayList(ids)
            wifi=wireless
            choosingChannel=true
        }
        return
    }
    val names=remember(user) {
        val list=JSONObject(app.secrets.read("channels-$user") ?: "{}")
        list.keys().asSequence().mapNotNull { key->
            val id=key.toLongOrNull()?.takeIf {it<0} ?: return@mapNotNull null
            Destination(id,list.getString(key),app.secrets.read("group-$user-$id")?.toLongOrNull())
        }.toList()
    }
    val selected=discovery.folders.filter {it.id in folders}
    val progress by app.vault.progress.collectAsState()
    val state by app.setupMessage.collectAsState()
    SetupDestination(user,names,selected,wifi,app.interval(),pending,
        !discovery.loading && !discovery.failed && selected.size==folders.size && selected.isNotEmpty(),
        if(pending) progress else state,
        onBack={choosingChannel=false},onSkip={skip()},
        search={value->
            withContext(Dispatchers.IO) {
                check(app.ready.value && app.td.saved==user)
                withTimeout(30000) {
                    if(value.contains("t.me/",true)) listOf(app.td.fromInvite(value)) else app.td.channels(value)
                }
            }
        },
        activate={choice->app.completeSetup(user,folders.toSet(),wifi,choice)})
}

@Composable
internal fun SetupDestination(user:Long,saved:List<Destination>,folders:List<BackupFolder>,wifi:Boolean,interval:Int,
    pending:Boolean,valid:Boolean,status:String,onBack:()->Unit,onSkip:()->Unit,
    search:suspend (String)->List<Destination>,activate:(Destination?)->Unit) {
    var channelMode by rememberSaveable {mutableStateOf(false)}
    var chosen by remember {mutableStateOf<Destination?>(null)}
    var query by remember {mutableStateOf("")}
    var found by remember {mutableStateOf(emptyList<Destination>())}
    var loading by remember {mutableStateOf(false)}
    var hint by remember {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val target=if(channelMode) chosen else BackupSetup.target(user,null)
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp,vertical=8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(enabled=!pending,onClick=onBack){Symbol(Mark.Back,"Cambiar carpetas")}
            Text("2 de 2 · Destino",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            TextButton(enabled=!pending,onClick=onSkip){Text("Ahora no")}
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("¿Dónde guardamos tus copias?",style=MaterialTheme.typography.headlineSmall)
            Text("Se respaldarán las fotos y los videos actuales y futuros de las carpetas elegidas.")
            Surface(shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(folders.joinToString(" · ") { it.name },maxLines=3,style=MaterialTheme.typography.titleSmall)
                    Text("${folders.sumOf { it.photos }} fotos · ${folders.sumOf { it.videos }} videos")
                    Text("Cada $interval h · "+if(wifi) "Solo Wi-Fi" else "Wi-Fi o datos móviles",style=MaterialTheme.typography.bodySmall)
                }
            }
            DestinationRow("Mensajes guardados","En tu cuenta de Telegram",!channelMode,!pending && !loading) {channelMode=false;chosen=null}
            DestinationRow("Canal privado","Elige un canal de tu propiedad",channelMode,!pending && !loading) {channelMode=true}
            if(channelMode) {
                OutlinedTextField(query,{query=it.take(512);chosen=null;found=emptyList();hint=""},Modifier.fillMaxWidth(),
                    singleLine=true,enabled=!pending && !loading,label={Text("Nombre o enlace privado")})
                OutlinedButton(enabled=!pending && !loading,onClick={
                    chosen=null
                    loading=true
                    found=emptyList()
                    hint=""
                    scope.launch {
                        try {
                            found=search(query.trim())
                            if(found.isEmpty()) hint="No se encontró un canal privado propio."
                            else if(found.size==1) chosen=found[0]
                        } catch(_:TimeoutCancellationException) {hint="Telegram tardó demasiado. Vuelve a intentarlo."}
                        catch(e:CancellationException) {throw e}
                        catch(_:Exception) {hint="No se pudo verificar el canal. Comprueba el enlace o busca por nombre."}
                        finally {loading=false}
                    }
                }) { Text(if(query.isBlank()) "Buscar mis canales" else "Verificar o buscar") }
                if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(hint.isNotBlank()) Text(hint,color=MaterialTheme.colorScheme.error)
                (found+saved).distinctBy {it.id}.forEach { channel->
                    DestinationRow(channel.name,"Canal · "+channel.id.toString().takeLast(5),chosen?.id==channel.id,!loading && !pending) {chosen=channel}
                }
            }
        }
        if(!valid && !pending) Text("Comprueba el acceso a las carpetas seleccionadas.",style=MaterialTheme.typography.bodySmall)
        if(status.isNotBlank()) Text(status,style=MaterialTheme.typography.bodySmall,maxLines=3)
        if(pending) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(enabled=valid && !pending && !loading && target!=null,onClick={activate(if(channelMode) chosen else null)},
            modifier=Modifier.fillMaxWidth().padding(vertical=8.dp)) {
            Text(if(pending) "Preparando respaldo…" else if(target==null) "Selecciona un canal" else "Activar en "+target.name,maxLines=2)
        }
    }
}

@Composable
private fun DestinationRow(title:String,description:String,selected:Boolean,enabled:Boolean,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected,enabled,Role.RadioButton,onClick).padding(vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        RadioButton(selected,null,enabled=enabled)
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.titleMedium)
            Text(description,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
