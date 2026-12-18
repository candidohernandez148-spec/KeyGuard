package mx.nexa

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
private fun TransferLine(value:String,primary:Boolean=false) {
    Text(value.ifBlank { " " },Modifier.fillMaxWidth(),maxLines=1,softWrap=false,
        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        color=if(primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        style=MaterialTheme.typography.bodyMedium)
}

@Composable
fun TransferInfo(app:Drive) {
    val v=app.vault
    val item by v.meter.collectAsState()
    val active by v.busy.collectAsState()
    val paused by v.paused.collectAsState()
    val network by app.network.state.collectAsState()
    val report by v.report.collectAsState()
    val progress by v.progress.collectAsState()
    val login by app.loginStatus.collectAsState()
    val batch by v.batch.collectAsState()
    val current=item?.takeIf { active }
    val folder=batch?.takeIf { it.total>0 }
    val details=current?.let {
        val speed=Formatter.formatShortFileSize(app,it.speed)
        val done=Formatter.formatShortFileSize(app,it.done)
        val percent=if(it.total>0) "${(100.0*it.done/it.total).toInt().coerceIn(0,100)} % · " else ""
        "$percent$done · $speed/s · ${BackupPolicy.remaining(it.done,it.total,it.speed)}"
    }
    val ratio=folder?.let { it.done.toFloat()/it.total }
        ?: current?.takeIf { it.total>0 }?.let { it.done.toFloat()/it.total }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        TransferLine(network,true)
        TransferLine(if(paused) "En pausa" else login.ifBlank { progress })
        TransferLine(folder?.let { "${it.folder} · ${it.folderDone} de ${it.folderTotal}   /   Total ${it.done} de ${it.total}" }
            ?: current?.name ?: report)
        Box(Modifier.fillMaxWidth().height(5.dp),contentAlignment=Alignment.Center) {
            if(active && ratio==null && !paused) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress={ratio?.coerceIn(0f,1f) ?: 0f},modifier=Modifier.fillMaxWidth())
        }
        TransferLine(details ?: if(current!=null || folder!=null) report else "")
    }
}

@Composable
fun TransferButtons(app:Drive,queued:Boolean) {
    val active by app.vault.busy.collectAsState()
    val paused by app.vault.paused.collectAsState()
    OutlinedButton(enabled=active,onClick={
        if(app.vault.busy.value) app.vault.paused.value=!paused
    }) {
        Box(contentAlignment=Alignment.Center) {
            Text("Reanudar",color=androidx.compose.ui.graphics.Color.Transparent,modifier=Modifier.clearAndSetSemantics {})
            Text(if(paused) "Reanudar" else "Pausar")
        }
    }
    TextButton(enabled=active || queued,onClick={app.stop()}) { Text("Cancelar transferencias") }
}

@Composable
internal fun ControlPanel(app:Drive,page:Preference,close:()->Unit,lockControl:@Composable ()->Unit) {
    val files by app.vault.entries.collectAsState()
    val busy=app.vault.uiBusy()
    val store=app.secrets
    val v=app.vault
    val report by v.report.collectAsState()
    var download by remember { mutableStateOf(0L to 0L) }
    var updating by remember { mutableStateOf(false) }
    var candidate by remember {mutableStateOf<ReleaseCheck.Update?>(null)}
    var checking by remember {mutableStateOf(false)}
    var previews by remember {mutableStateOf(store.read("preview-updates")!="no")}
    var releaseInfo by remember {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val error by app.td.error.collectAsState()
    var cache by remember { mutableLongStateOf(0L) }
    var budget by remember { mutableIntStateOf(store.read("limit-cache")?.toIntOrNull() ?: 128) }
    var mobile by remember { mutableIntStateOf(store.read("limit-mobile")?.toIntOrNull() ?: 0) }
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var notices by remember { mutableStateOf(store.read("notify-work")=="yes") }
    val noticePermission=rememberLauncherForActivityResult(RequestPermission()) { granted -> notices=granted;store.put("notify-work",if(granted) "yes" else "no") }
    var alerts by remember { mutableStateOf(store.read("alerts")=="yes") }
    val notificationPermission=rememberLauncherForActivityResult(RequestPermission()){ granted ->
        alerts=granted;app.releaseAlerts(granted)
    }
    var serial by remember { mutableStateOf(store.read("lanes")=="1") }
    var cap by remember { mutableIntStateOf(store.read("limit-all")?.toIntOrNull() ?: 0) }
    var idle by remember { mutableIntStateOf(store.read("timeout")?.toIntOrNull() ?: 2) }
    val saveOptions=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if(uri!=null) app.task("Guardar ajustes"){ settings(uri,false);this.report.value="Ajustes cifrados guardados" }
    }
    val loadOptions=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) app.task("Recuperar ajustes"){ settings(uri,true);this.report.value="Reabre la app y confirma la programación de respaldos." }
    }
    var versions by remember { mutableStateOf<List<IndexVersion>?>(null) }
    var selectedVersion by remember { mutableStateOf<IndexVersion?>(null) }
    versions?.let { list->
        AlertDialog(onDismissRequest={versions=null},title={Text("Versiones del índice")},text={
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max=400.dp)) {
                if(list.isEmpty()) item { Text("No se encontraron copias en este destino.") }
                items(list.size) { i->
                    val version=list[i]
                    TextButton(onClick={selectedVersion=version;versions=null}) {
                        val date=java.text.DateFormat.getDateTimeInstance().format(java.util.Date(version.time))
                        Text("$date · "+if(version.incremental) "Incremental" else "Completa")
                    }
                }
            }
        },confirmButton={TextButton(onClick={versions=null}){Text("Cerrar")}})
    }
    selectedVersion?.let { version->
        AlertDialog(onDismissRequest={selectedVersion=null},title={Text("Recuperar esta versión")},
            text={Text("Se añadirán referencias faltantes si todavía existen en Telegram. Tus cambios actuales y los originales se conservan.")},
            confirmButton={TextButton(enabled=!busy,onClick={
                selectedVersion=null
                app.task("Recuperar versión") {
                    check(td.owner==version.chat && td.saved==version.account)
                    fromSnapshot(version.id)
                }
            }){Text("Recuperar")}},dismissButton={TextButton(onClick={selectedVersion=null}){Text("Cancelar")}})
    }
    var audit by remember { mutableStateOf(false) }
    val export=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if(uri!=null) app.task("Exportar índice"){this.export(uri)}
    }
    val restore=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) app.task("Importar índice"){this.restore(uri)}
    }
    val active=remember(files){files.filter { it.trashed==0L }}
    val stats=remember(files){ active.groupBy { when {
        it.mime.startsWith("image/")->"Fotos"
        it.mime.startsWith("video/")->"Videos"
        else->"Documentos"
    } } }
    val dup=remember(active){active.groupBy {it.hash}.values.flatMap { it.drop(1) }}
    LaunchedEffect(busy,budget) {if(page==Preference.Storage) cache=withContext(Dispatchers.IO){v.blocks.size()}}
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=18.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick=close){Symbol(Mark.Back,"Cerrar")}
                    Text(page.title,fontSize=21.sp,fontWeight=FontWeight.SemiBold)
                }
                var reveal by remember { mutableStateOf(false) }
                val panelStatus=error.ifBlank { report }
                if(panelStatus.isNotBlank()) Text(panelStatus,Modifier.fillMaxWidth().clickable(enabled=panelStatus.isNotBlank()){ reveal=true },
                    style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color=if(error.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if(reveal) AlertDialog(onDismissRequest={reveal=false},text={ Text(panelStatus) },confirmButton={
                    TextButton(onClick={reveal=false}) { Text("Cerrar") }
                })
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    when(page) {
                            Preference.Storage -> {
                            Text("Tamaño respaldado · ${app.td.location.collectAsState().value}",fontSize=14.sp)
                            Text(Formatter.formatFileSize(app,active.sumOf { it.size }),style=MaterialTheme.typography.headlineLarge)
                            HealthSummary(app,files)
                            Usage(app,stats)
                            var byFolder by remember {mutableStateOf(false)}
                            TextButton(onClick={byFolder=true}) {Text("Uso por carpeta")}
                            if(byFolder) {
                                val totals=remember(active) {active.groupBy {if(it.privateItem) "Privada" else it.folder.ifBlank {"Raíz"}}
                                    .map { (name,rows)-> Triple(name,rows.size,rows.sumOf {it.size}) }.sortedByDescending {it.third}}
                                AlertDialog(onDismissRequest={byFolder=false},title={Text("Espacio por carpeta")},text={
                                    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max=360.dp)) {
                                        if(totals.isEmpty()) item { Text("Sin archivos activos") }
                                        items(totals.size) { i->
                                            val (name,count,bytes)=totals[i]
                                            Text(name,fontWeight=FontWeight.Medium)
                                            Text("$count archivos · "+Formatter.formatFileSize(app,bytes),Modifier.padding(bottom=12.dp),fontSize=13.sp)
                                        }
                                    }
                                },confirmButton={TextButton(onClick={byFolder=false}) {Text("Cerrar")}})
                            }
                            val categories=remember(stats,dup,files) {stats+mapOf("Duplicados" to dup,"Papelera" to files.filter {it.trashed>0})}
                            for(label in listOf("Fotos","Videos","Documentos","Duplicados","Papelera")) {
                                val rows=categories[label].orEmpty()
                                Row {
                                    Text("$label · ${rows.size}",Modifier.weight(1f))
                                    Text(Formatter.formatShortFileSize(app,rows.sumOf { it.size }))
                                }
                            }
                            Text("Caché de bloques · "+Formatter.formatShortFileSize(app,cache))
                            Row {
                                TextButton(onClick={
                                    budget=when(budget){0->64;64->128;128->256;else->0}
                                    store.put("limit-cache",budget.toString())
                                    app.act {v.blocks.trim(budget*1048576L);cache=v.blocks.size()}
                                }){Text("Límite $budget MB")}
                                TextButton(enabled=!busy,onClick={app.act {v.blocks.trim();cache=v.blocks.size()}}){Text("Vaciar caché")}
                            }
                            }
                            Preference.Transfers -> {
                            Toggle("Verificar cada carga por descarga",store.read("verify-upload")=="yes",!busy) {
                                store.put("verify-upload",if(it) "yes" else "no")
                            }
                            Text("Comprueba cada bloque cifrado antes de confirmar la copia. Aumenta el tráfico de datos.",fontSize=12.sp)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("Notificación con pausa entre bloques",Modifier.weight(1f))
                                Switch(notices,{ on-> if(on && Build.VERSION.SDK_INT>=33) noticePermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) else { notices=on;store.put("notify-work",if(on) "yes" else "no") } })
                            }
                            OutlinedButton(onClick={serial=!serial;store.put("lanes",if(serial) "1" else "auto")}) {
                                Text(if(serial) "Un bloque a la vez" else "Automático · Hasta dos bloques")
                            }
                            OutlinedButton(onClick={
                                cap=when(cap) {0->512;512->1024;1024->2048;else->0}
                                store.put("limit-all",cap.toString())
                            }) {Text(if(cap==0) "Todas las redes · Sin límite general" else "Límite general · $cap KiB/s por bloque")}
                            Toggle("Nuevas transferencias solo en red sin límite",store.read("save-data")=="yes",!busy) { enabled->
                                store.put("save-data",if(enabled) "yes" else "no")
                                if(store.read("camera")=="yes") app.camera(true,store.read("wifi")!="no")
                            }
                            Text("Ahorro de datos para cargas, descargas y respaldo de fotos. Las vistas previas pueden usar datos.",fontSize=12.sp)
                            Toggle("Evitar subidas idénticas",store.read("dedup")!="off",!busy) { store.put("dedup",if(it) "on" else "off") }
                            Toggle("Sincronizar al reconectar en red sin límite",store.read("reconnect")!="off",true) {store.put("reconnect",if(it) "on" else "off")}
                            Toggle("Respaldos automáticos solo al cargar",store.read("charging")=="yes",!busy) { enabled->
                                store.put("charging",if(enabled) "yes" else "no")
                                if(store.read("camera")=="yes") app.camera(true,store.read("wifi")!="no")
                                app.roots().firstOrNull()?.let { app.backups(Uri.parse(it)) }
                            }
                            OutlinedButton(onClick={
                                mobile=when(mobile){0->256;256->512;512->1024;else->0}
                                store.put("limit-mobile",mobile.toString())
                            }){Text(if(mobile==0) "Red medida · Sin límite" else "Red medida · $mobile KiB/s")}
                            Text("Velocidad media aproximada por bloque. No limita otros mensajes de Telegram.",fontSize=12.sp)
                            }
                            Preference.Access -> {
                                lockControl()
                            OutlinedButton(onClick={idle=when(idle){1->2;2->5;5->15;else->1};store.put("timeout",idle.toString())}){
                                Text("Bloqueo por inactividad · $idle min")
                            }
                            Text("Ajustes cifrados con tu clave. No incluyen sesión, clave, destinos ni permisos.",fontSize=13.sp)
                            Row {
                                TextButton(enabled=!busy,onClick={saveOptions.launch("NexaDrive.nxs")}){Text("Guardar ajustes")}
                                TextButton(enabled=!busy,onClick={loadOptions.launch(arrayOf("*/*"))}){Text("Recuperar ajustes")}
                            }
                            OutlinedTextField(input,{input=it},singleLine=true,label={Text("Clave de recuperación")},visualTransformation=PasswordVisualTransformation())
                            TextButton(onClick={message=if(v.verifyKey(input)) "La clave coincide" else "La clave no coincide";input=""}){Text("Verificar clave")}
                            if(message.isNotBlank()) Text(message)
                            val locked by app.pin.collectAsState()
                            Toggle("Mostrar en el selector de Android",store.read("system-picker")=="yes",!locked) {
                                store.put("system-picker",if(it) "yes" else "no");app.notifyPicker()
                            }
                            Text("Solo lectura. Las apps podrán leer las copias que elijas. Se desactiva mientras uses el bloqueo. Se excluyen Privada y Papelera.",fontSize=12.sp)
                            }
                            Preference.Index -> {
                            Toggle("Índice diario en Telegram si hay cambios",store.read("auto-index")=="yes",!busy){app.automaticIndex(it)}
                            Text("Usa el destino activo en una red sin límite. La verificación vuelve a descargar el índice cifrado.",fontSize=12.sp)
                            Text("La copia del índice no contiene los archivos. Para recuperarla necesitas el mismo destino, cuenta y clave.",fontSize=13.sp)
                            Row {
                                TextButton(enabled=!busy,onClick={ export.launch("NexaDrive.nxi") }) {Text("Exportar índice")}
                                TextButton(enabled=!busy,onClick={ restore.launch(arrayOf("*/*")) }) {Text("Importar")}
                            }
                            Toggle("Sincronizar dispositivos en red sin límite",store.read("device-sync")=="yes",!busy){app.deviceSync(it)}
                            Text("Cada 30 minutos aproximadamente. Revisión completa cada seis horas para cambios antiguos.",fontSize=12.sp)
                            Row {
                                TextButton(enabled=!busy,onClick={app.task("Guardar índice"){snapshot()}}){Text("Copiar a Telegram")}
                                TextButton(enabled=!busy,onClick={app.task("Recuperar índice"){fromSnapshot()}}){Text("Recuperar copia")}
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton(enabled=!busy,onClick={app.task("Índice incremental"){incrementalSnapshot()}}){Text("Copia incremental")}
                                TextButton(enabled=!busy,onClick={app.task("Buscar versiones"){
                                    val found=this.versions()
                                    withContext(Dispatchers.Main) { versions=found }
                                }}){Text("Historial por fecha")}
                            }
                            TextButton(enabled=!busy,onClick={app.task("Sincronización completa"){sync(force=true)}}){Text("Sincronización completa")}
                            }
                            Preference.Health -> {
                                Diagnostics(app)
                            Toggle("Reparar con originales al verificar",store.read(v.scopeName("repair-authorized"))=="yes",!busy) {
                                store.put(v.scopeName("repair-authorized"),if(it) "yes" else "no")
                            }
                            Text("Solo en este destino. Si coincide el SHA-256, repone los bloques dañados y vuelve a comprobarlos. Excluye privados y copias comprimidas.",fontSize=12.sp)
                            Toggle("Verificación semanal al cargar en red sin límite",store.read("review")=="yes",!busy){app.scheduleReview(it)}
                            Text("La verificación puede descargar todos los bloques. "+store.read("audit-${app.td.owner}").orEmpty(),fontSize=13.sp)
                            OutlinedButton(enabled=!busy,onClick={audit=true}) {Text("Verificar integridad ahora")}
                            }
                            Preference.Updates -> {
                                DriveWordmark()
                            Text("Versión instalada "+BuildConfig.VERSION_NAME,style=MaterialTheme.typography.bodyMedium)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("Incluir versiones preliminares",Modifier.weight(1f))
                                Switch(previews,{enabled->
                                    previews=enabled
                                    store.put("preview-updates",if(enabled) "yes" else "no")
                                    releaseInfo=""
                                    candidate=null
                                },enabled=!checking && !updating)
                            }
                            Text(if(previews) "Las versiones de prueba pueden tener fallos. Tú decides si instalarlas."
                                else "Solo se mostrarán versiones estables.",style=MaterialTheme.typography.bodySmall)
                            Button(enabled=!checking && !updating,onClick={
                                candidate=null
                                checking=true
                                releaseInfo="Consultando GitHub…"
                                scope.launch {
                                    try {
                                        val found=withContext(Dispatchers.IO) { ReleaseCheck.find(previews) }
                                        candidate=found
                                        releaseInfo=found?.description ?: if(previews) "No hay una actualización más reciente."
                                            else "No hay una versión estable más reciente."
                                    } catch(e:CancellationException) {throw e}
                                    catch(_:Exception) {releaseInfo="No se pudo consultar GitHub. Inténtalo más tarde."}
                                    finally {checking=false}
                                }
                            }) {Text("Buscar actualizaciones")}
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("Avisar de actualizaciones",Modifier.weight(1f))
                                Switch(alerts,{enabled ->
                                    if(enabled && Build.VERSION.SDK_INT>=33) notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    else { alerts=enabled;app.releaseAlerts(enabled) }
                                })
                            }
                            if(releaseInfo.isNotEmpty()) Text(releaseInfo)
                            candidate?.let { update ->
                            if(update.notes.isNotBlank()) Text(update.notes,style=MaterialTheme.typography.bodySmall)
                            OutlinedButton(enabled=!updating,onClick={
                                download=0L to 0L
                                updating=true
                                scope.launch {
                                    try {
                                        val job=currentCoroutineContext().job
                                        val install=withContext(Dispatchers.IO) {
                                            SignedUpdate.prepare(app,update) { bytes,total->
                                                job.ensureActive()
                                                if(bytes<0 || bytes==total || bytes-download.first>=262144L) download=bytes to total
                                            }
                                        }
                                        app.startActivity(install)
                                    } catch(e:CancellationException) { throw e }
                                    catch(_:Exception) { releaseInfo="No se pudo descargar o validar la actualización. Se conserva la versión instalada." }
                                    finally { updating=false }
                                }
                            }) {Text(if(updating) "Preparando actualización…" else if(update.preview) "Descargar preliminar y abrir instalador" else "Descargar y abrir instalador")} }
                            if(updating) {
                                val (bytes,total)=download
                                if(total>0 && bytes>=0) LinearProgressIndicator(progress={(bytes.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                                else LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(when {
                                    bytes<0 -> "Verificando certificado y versión"
                                    bytes==0L -> "Consultando GitHub…"
                                    else -> android.text.format.Formatter.formatFileSize(app,bytes)+if(total>0) " de "+android.text.format.Formatter.formatFileSize(app,total) else ""
                                },style=MaterialTheme.typography.bodySmall)
                            }
                            var history by remember {mutableStateOf(false)}
                            TextButton(onClick={history=!history}) {Text(if(history) "Ocultar novedades" else "Historial de novedades")}
                            if(history) {
                                Text("1.3.0 · Sincronización por eventos, compresión JPEG opcional, reparación autorizada y permisos familiares.")
                                Text("1.2.0 · Estado del almacenamiento, reproducción por bloques y permisos por dispositivo.")
                                Text("1.1.3 · Configuración de carpetas y destino al iniciar sesión.")
                                Text("1.1.2 · Desvincular canales en este teléfono y conservar los archivos.")
                                Text("1.1.1 · Versión instalada y avisos de versiones estables y preliminares.")
                                Text("1.1.0 · Galería compartida, invitaciones y respaldo por carpetas.")
                                Text("1.0.2 · Papelera directa en el visor y la selección.")
                                Text("1.0.1 · Visor simplificado, ajustes por categoría y acciones de archivos agrupadas.")
                                Text("1.0.0 · Historial del índice, transferencias individuales, recuerdos y estadísticas por carpeta.")
                                Text("0.9.2 · Recuperación por destino, avances cifrados y copias alternativas.")
                                Text("0.9.1 · Controles estables durante cargas y descargas.")
                                Text("0.9.0 · Calendario con fotos, archivo, subálbumes, filtros de tamaño y progreso de respaldo por carpeta.")
                                Text("0.8.3 · Nueva galería, accesos rápidos y navegación compacta.")
                                Text("0.8.2 · Recuperación de fotos y reintentos en el visor.")
                            }
                            TextButton(onClick={runCatching { app.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(ReleaseCheck.page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                .onFailure {message="No se encontró un navegador"} }) {Text("Consultar versiones en GitHub")}
                            }
                        else -> Unit
                    }
                    Spacer(Modifier.height(22.dp))
                }
            }
        }
    }
    if(audit) AlertDialog(onDismissRequest={audit=false},title={Text("Verificar los archivos activos")},
        text={Text("Se comprobarán todas las referencias y el SHA-256 de cada archivo. Puede consumir muchos datos.")},
        confirmButton={TextButton(onClick={audit=false;app.task("Verificar"){this.audit()}}){Text("Continuar")}},
        dismissButton={TextButton(onClick={audit=false}){Text("Cancelar")}})
}

@Composable
private fun Toggle(text:String,initial:Boolean,enabled:Boolean,change:(Boolean)->Unit) {
    var on by remember { mutableStateOf(initial) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f))
        Switch(on,{change(it);on=it},enabled=enabled)
    }
}
