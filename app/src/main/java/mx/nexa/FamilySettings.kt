package mx.nexa

import android.content.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private fun Drive.shareText(value:String) {
    val send=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,value)
    startActivity(Intent.createChooser(send,"Compartir con…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
@Composable
internal fun FamilySettings(app:Drive,incoming:String,open:()->Unit) {
    val service=app.family
    val state by service.view.collectAsState()
    val status by service.status.collectAsState()
    val busy by service.busy.collectAsState()
    val user=app.td.saved
    var code by remember {mutableStateOf("")}
    var raw by remember(incoming) { mutableStateOf(incoming) }
    var token by remember(incoming) {mutableStateOf(incoming.takeIf {it.startsWith("NXREQ.")}.orEmpty())}
    var proof by remember(state.owner,user) {mutableStateOf("")}
    var qr by remember {mutableStateOf(false)}
    var configured by remember {mutableStateOf(service.exists())}
    var prompt by remember {mutableStateOf("")}
    var confirm by remember { mutableStateOf<()->Unit>({}) }
    fun ask(text:String,action:()->Unit) {prompt=text;confirm=action}
    val read=rememberLauncherForActivityResult(GetContent()) {uri->
        if(uri!=null) app.act { val value=FamilyInvite.decode(app,uri);FamilyInvite.parse(value);raw=value }
    }
    val restore=rememberLauncherForActivityResult(OpenDocument()) {uri->
        if(uri!=null) service.launch {importIdentity(uri,proof)}
    }
    val save=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) {uri->
        if(uri!=null) service.launch {exportIdentity(uri,proof);statusMessage(this,"Copia guardada. Conserva el código aparte.")}
    }
    LaunchedEffect(state,busy) {configured=service.exists()}
    LaunchedEffect(user) { if(configured && !busy) service.launch {sync()} }
    if(prompt.isNotEmpty()) AlertDialog(onDismissRequest={prompt=""},title={Text("Confirmar")},text={Text(prompt)},
        confirmButton={TextButton(onClick={prompt="";confirm()}){Text("Continuar")}},
        dismissButton={TextButton(onClick={prompt=""}){Text("Cancelar")}})
    if(status.isNotBlank()) Text(status,color=MaterialTheme.colorScheme.primary)
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(!configured) {
        Text("Una galería para todos",style=MaterialTheme.typography.titleLarge)
        Text("Los miembros actuales y futuros podrán ver y descargar todo lo que respaldes aquí. Tus carpetas se activan por separado.")
        service.parked().forEach {chat->
            OutlinedButton(enabled=!busy,onClick={service.launch {reopen(chat)}}) {Text("Volver al canal "+chat)}
        }
        if(app.td.owner<0) OutlinedButton(enabled=!busy,onClick={
            ask("Crear en «"+app.td.location.value+"». El historial personal seguirá separado. Usa primero un canal de prueba.") {
                service.launch {create()}
            }
        }) {Text("Crear en mi canal actual")}
        else Text("Para crear una biblioteca, selecciona primero tu canal privado en Cuenta y canales.")
        HorizontalDivider()
        Text("Unirse con enlace",style=MaterialTheme.typography.titleMedium)
        OutlinedTextField(raw,{raw=it.take(8192)},label={Text("Enlace de NexaDrive o Telegram")},maxLines=4)
        TextButton(onClick={read.launch("image/*")}) { Text("Leer QR desde una imagen") }
        val parsed=remember(raw) {runCatching {FamilyInvite.parse(raw)}.getOrNull()}
        if(parsed?.second.isNullOrBlank()) OutlinedTextField(code,{code=it.take(32)},label={Text("Código del propietario")})
        else Text("Verifica con el propietario · "+parsed?.second)
        Button(enabled=!busy && parsed!=null,onClick={
            val (url,pin)=requireNotNull(parsed)
            ask("Entrar en el canal privado de Telegram y preparar la solicitud de acceso. Las cargas seguirán desactivadas.") {
                service.launch {join(url,pin.ifEmpty {code})}
            }
        }) { Text("Unirme al almacenamiento") }
        HorizontalDivider()
        OutlinedTextField(proof,{proof=it},label={Text("Código de recuperación del propietario")})
        TextButton(enabled=!busy && proof.isNotBlank(),onClick={restore.launch(arrayOf("*/*"))}) {Text("Recuperar desde archivo")}
        return
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Canal "+state.chat,Modifier.weight(1f))
        IconButton(enabled=!busy,onClick={service.launch {sync()}}){Symbol(Mark.Sync,"Actualizar permisos")}
    }
    if(state.owner && state.account==user) {
        TextButton(enabled=!busy,onClick={ask("Se detendrán los respaldos compartidos. La identidad quedará cifrada en este equipo para volver al canal. Guarda antes una copia de recuperación.") { service.launch {park()} }}) {
            Text("Cambiar de biblioteca")
        }
    }
    if(!state.ready) {
        if(state.request.isNotBlank() && state.account==user) {
            Text("Comparte esta solicitud con el propietario y compara la huella por otra vía. Después pulsa Actualizar permisos.")
            val fp=remember(state.request) {
                val packet=org.json.JSONObject(android.util.Base64.decode(state.request.substring(6),android.util.Base64.URL_SAFE).decodeToString())
                FamilyKeys.fingerprint(FamilyKeys.inspect(packet).device().signer())
            }
            Text(fp)
            Button(onClick={app.shareText(state.request)}) { Text("Enviar solicitud") }
        }
        if(!state.owner && state.account==user) TextButton(enabled=!busy,onClick={service.launch {leave()}}) { Text("Descartar acceso local") }
        if(state.account==user) TextButton(enabled=!busy,onClick={service.launch {sync(true)}}) {Text("Reconstruir índice")}
        return
    }
    Button(onClick=open) { Text("Ver galería compartida") }
    if(!state.write) Text("Solo lectura. Comprueba los permisos en NexaDrive y Telegram.")
    FamilyControls(service,state,busy,::ask)
    if(state.owner) {
        var hours by remember {mutableIntStateOf(24)}
        var reusable by remember {mutableStateOf(false)}
        Text("Invitar integrantes",style=MaterialTheme.typography.titleMedium)
        Text("Antes de invitar, guarda tu copia cifrada de recuperación. Solo aprueba solicitudes de personas que reconozcas.")
        Text("Código del propietario · "+state.fingerprint)
        Row {
            listOf(1,24,168).forEach {h->FilterChip(selected=hours==h,onClick={hours=h},label={Text(if(h==168) "7 días" else "$h h")})}
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(reusable,{reusable=it})
            Text(if(reusable) "Enlace reutilizable" else "Limitar a un integrante")
        }
        OutlinedButton(enabled=!busy,onClick={service.launch {invite(hours,reusable)}}){ Text("Generar enlace") }
        if(state.link.isNotEmpty()) {
            val link=FamilyInvite.format(state.link,state.fingerprint)
            val value="Abre NexaDrive → Ajustes → Almacenamiento compartido y pega este mensaje.\n"+link+"\nCanal de Telegram: "+state.link
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick={app.shareText(value)}){Text("Compartir enlace")}
                TextButton(onClick={
                    app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("NexaDrive",link))
                    service.status.value="Enlace copiado"
                }) {Text("Copiar")}
                TextButton(onClick={qr=!qr}) {Text("QR")}
            }
            if(qr) Image(remember(link){FamilyInvite.qr(link).asImageBitmap()},"Invitación",Modifier.size(255.dp))
            TextButton(enabled=!busy,onClick={ask("Revocar los enlaces creados en este equipo. Los miembros actuales conservan su acceso."){service.launch {revokeLinks()}}}) {Text("Revocar enlaces")}
        }
        TextButton(enabled=!busy,onClick={
            val value=app.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            if(value.startsWith("NXREQ.") && value.length<8192) token=value
            else service.status.value="Copia primero la solicitud NXREQ del invitado."
        }) {Text("Pegar solicitud")}
        OutlinedTextField(token,{token=it.take(8192)},label={Text("Solicitud NXREQ del invitado")},maxLines=3)
        Button(enabled=!busy && token.isNotBlank(),onClick={
            val request=token.trim()
            service.launch {
                val name=review(request)
                withContext(Dispatchers.Main) {
                    ask("Comprueba con la persona esta huella antes de autorizar el historial completo.\n$name") {
                        service.launch {approve(request);token=""}
                    }
                }
            }
        }){Text("Revisar solicitud")}
        Text("Para respaldar, concede en Telegram solo el permiso de publicar en el canal.")
        state.members.drop(1).distinctBy { it.user() }.forEach { d->
            TextButton(enabled=!busy,onClick={ask("Retirar todos los dispositivos de "+d.user()+" y cambiar la clave para futuras cargas. Las descargas anteriores se conservan."){service.launch {remove(d.user())}}}) { Text("Retirar cuenta "+d.user()) }
        }
        HorizontalDivider()
        Text("Recuperación del propietario",style=MaterialTheme.typography.titleMedium)
        if(proof.isBlank()) OutlinedButton(onClick={proof=randomKey().b64()}) {Text("Preparar copia cifrada")}
        else {
            Text("Guarda este código separado del archivo. No lo compartas.")
            SelectionContainer {Text(proof)}
            Button(enabled=!busy,onClick={save.launch("NexaDrive-recuperacion.nxf")}) {Text("Guardar copia cifrada")}
        }
        OutlinedButton(enabled=!busy,onClick={service.launch {snapshot()}}) {Text("Respaldar índice en el canal")}
        TextButton(enabled=!busy,onClick={service.launch {purge(emptyList())}}) {Text("Reintentar eliminaciones confirmadas")}
        if(app.td.owner==state.chat) {
            val entries by app.vault.entries.collectAsState()
            var archives by remember {mutableStateOf(false)}
            val rows=entries.filter { !it.privateItem && it.trashed==0L && (archives || !it.archived) && GalleryRules.media(it.mime) }
            Row(verticalAlignment=Alignment.CenterVertically) {Checkbox(archives,{archives=it});Text("Incluir archivados")}
            OutlinedButton(enabled=!busy && rows.isNotEmpty(),onClick={
                ask("Copiar "+rows.size+" elementos ("+android.text.format.Formatter.formatFileSize(app,rows.sumOf {it.size})+") para todos. Confirma que guardaste una copia independiente. El proceso consume datos y no elimina originales.") {
                    service.launch {migrate(rows)}
                }
            }) {Text("Importar historial personal")}
        }
    }
    if(state.write) FamilyFolders(app)
    OutlinedButton(enabled=!busy,onClick={service.launch {sync(true)}}) {Text("Reconstruir índice desde Telegram")}
    if(!state.owner) TextButton(enabled=!busy,onClick={ask("Quitar el acceso de este teléfono y detener sus respaldos. Para volver necesitarás aprobación.") { service.launch {schedule(emptySet(),false,true);leave()} }}) {Text("Desvincular teléfono")}
}

private fun statusMessage(service:FamilyLibrary,text:String) {service.status.value=text}

@Composable
private fun FamilyFolders(app:Drive) {
    val service=app.family
    val cfg=remember {service.folders()}
    var ids by remember {mutableStateOf(cfg.optJSONArray("ids")?.let {a->List(a.length()){a.getString(it)}.toSet()} ?: emptySet())}
    var recent by remember {mutableStateOf(cfg.optLong("after")>0)}
    var wifi by remember {mutableStateOf(cfg.optBoolean("wifi",true))}
    var scan by remember {mutableIntStateOf(0)}
    val permissions=rememberLauncherForActivityResult(RequestMultiplePermissions()) {scan++}
    val rows by produceState<List<LocalMedia>>(emptyList(),scan) {
        if(scan>0) value=withContext(Dispatchers.IO) {app.listDeviceMedia()}
    }
    HorizontalDivider()
    Text("Respaldo compartido · cada 6 h",style=MaterialTheme.typography.titleMedium)
    Text("Todo lo que se suba desde estas carpetas será visible para los integrantes actuales y futuros.")
    TextButton(onClick={if(app.canReadGallery()) scan++ else permissions.launch(photoPermissions())}) {Text("Buscar carpetas del teléfono")}
    if(scan>0) {
        rows.groupBy { it.folderId }.forEach { (id,items)->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(id in ids,{ ids=if(it) ids+id else ids-id })
                Text(items.first().album+" · "+items.size+" · "+android.text.format.Formatter.formatFileSize(app,items.sumOf {it.size}))
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {Checkbox(recent,{recent=it});Text("Solo capturas desde ahora")}
        Row(verticalAlignment=Alignment.CenterVertically) {Checkbox(wifi,{wifi=it});Text("Solo red sin límite")}
        Button(enabled=ids.isNotEmpty(),onClick={service.schedule(ids,recent,wifi);service.status.value="Respaldo compartido programado"}) {Text("Activar respaldo · "+ids.size+" carpetas")}
    }
    TextButton(onClick={ids=emptySet();service.schedule(ids,false,true);service.status.value="Respaldo detenido"}) {Text("Detener respaldo compartido")}
}
