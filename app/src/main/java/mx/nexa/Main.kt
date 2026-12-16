package mx.nexa

import android.content.Intent
import androidx.work.WorkInfo
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.view.WindowManager
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.List

import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*

class Main:FragmentActivity() {
    private val app get()=application as Drive
    private var unlocked by mutableStateOf(false)
    override fun onStop() {
        super.onStop()
        unlocked=false
    }
    private fun verify(success:()->Unit) {
        val prompt=BiometricPrompt(this,ContextCompat.getMainExecutor(this),object:BiometricPrompt.AuthenticationCallback(){
            override fun onAuthenticationSucceeded(r:BiometricPrompt.AuthenticationResult) { success() }
            override fun onAuthenticationError(code:Int,msg:CharSequence) { app.td.error.value=msg.toString() }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Desbloquear NexaDrive").setNegativeButtonText("Cancelar").build())
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val dark=isSystemInDarkTheme()
            val scheme=if(dark) darkColorScheme(primary=Color(0xFF79E6C4),onPrimary=Color(0xFF00382E),
                surface=Color.Black,background=Color.Black,primaryContainer=Color(0xFF17443C),
                onPrimaryContainer=Color(0xFFB4F9E4))
            else lightColorScheme(primary=Color(0xFF006B58),surface=Color(0xFFF7FAF9),background=Color(0xFFF7FAF9),
                primaryContainer=Color(0xFFCCF5E9),onPrimaryContainer=Color(0xFF073D35))
            MaterialTheme(colorScheme=scheme) {
                Surface(Modifier.fillMaxSize()) {
                    val diagnostic by app.diagnostic.collectAsState()
                    val error by app.td.error.collectAsState()
                    val stage by app.td.stage.collectAsState()
                    val ready by app.ready.collectAsState()
                    val pin by app.pin.collectAsState()
                    Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=18.dp)) {
                        Row(Modifier.fillMaxWidth().padding(vertical=16.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text("Nexa",fontWeight=FontWeight.Black,fontSize=25.sp)
                            Text("Drive",fontSize=25.sp,color=scheme.primary)
                            Spacer(Modifier.weight(1f))
                            if(ready && (!pin || unlocked)) {
                                TextButton(onClick={app.openQueue.value=true}){Text("Cola")}
                                IconButton(onClick={app.refresh()}) { Icon(Icons.Default.Refresh,"Sincronizar") }
                            }
                        }
                        diagnostic?.let { Text(it,Modifier.clickable { app.diagnostic.value=null },color=scheme.error) }
                        if(error.isNotBlank()) Text(error,Modifier.fillMaxWidth().clickable{app.td.error.value=""}.padding(8.dp),color=scheme.error)
                        when {
                            pin && !unlocked -> Button(onClick={verify{unlocked=true}}){Text("Desbloquear")}
                            stage!="Listo" -> key(stage) { Login(stage) }
                            !ready -> Recovery()
                            else -> Browser(pin)
                        }
                    }
                }
            }
        }
    }
    @Composable private fun Field(name:String,value:String,secret:Boolean=false,change:(String)->Unit) {
        OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(name)},singleLine=true,
            visualTransformation=if(secret) PasswordVisualTransformation() else VisualTransformation.None)
    }
    @Composable private fun Login(stage:String) {
        var value by remember { mutableStateOf("") }
        var hash by remember { mutableStateOf("") }
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(22.dp))
            Text(stage,style=MaterialTheme.typography.headlineMedium)
            if(stage=="Conectando" || stage=="Cerrando") LinearProgressIndicator()
            else if(stage!="Autorización no compatible") {
                if(stage=="Configurar API") {
                    Text("Cliente independiente que usa la API de Telegram. Los archivos cifrados se guardan en Mensajes guardados.")
                    TextButton(onClick={startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://my.telegram.org/apps")))}) { Text("Obtener credenciales en Telegram ↗") }
                    Field("API ID",value){value=it}
                    Field("API Hash",hash,true){hash=it}
                } else Field(if(stage=="Teléfono") "Número con prefijo internacional" else stage,value,stage.contains("2FA")||stage.startsWith("Código")){value=it}
                Button(modifier=Modifier.fillMaxWidth(),enabled=value.isNotBlank(),onClick={
                    if(stage=="Configurar API") app.configure(value,hash) else app.act{app.td.login(value)}
                }) { Text("Continuar") }
            }
            if(stage!="Configurar API" && stage!="Cerrando") TextButton(onClick={app.signOut()}){Text("Cambiar credenciales")}
        }
    }
    @Composable private fun Recovery() {
        var restore by remember { mutableStateOf(false) }
        var input by remember { mutableStateOf("") }
        val code=remember {randomKey().b64()}
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text("Tu bóveda",style=MaterialTheme.typography.headlineMedium)
            if(restore) {
                Field("Clave de recuperación",input,true){input=it}
            } else {
                Text("Guarda esta clave fuera del teléfono. Si la pierdes, Telegram no podrá recuperar tus archivos.")
                SelectionContainer { Text(code,fontWeight=FontWeight.Bold) }
            }
            Button(onClick={app.key(if(restore) input else code)}) {Text(if(restore) "Recuperar archivos" else "Ya guardé mi clave")}
            TextButton(onClick={restore=!restore}){Text(if(restore) "Crear una bóveda" else "Tengo una clave")}
        }
    }
    @Composable private fun Browser(pin:Boolean) {
        val vault=app.vault
        val all by vault.entries.collectAsState()
        var bin by remember { mutableStateOf(false) }
        val entries=remember(all,bin) { all.filter { GalleryRules.permitted(it.privateItem,false,it.trashed>0,bin) } }
        var editing by remember { mutableStateOf<Entry?>(null) }
        var rename by remember { mutableStateOf("") }
        var move by remember { mutableStateOf("") }
        var cameraEnabled by remember { mutableStateOf(app.secrets.read("camera")=="yes") }
        var wifi by remember { mutableStateOf(app.secrets.read("wifi")!="no") }
        var chooseAlbums by remember { mutableStateOf(false) }
        var albumCount by remember { mutableIntStateOf(app.photoSelection()?.size ?: 1) }
        if(chooseAlbums) FolderDialog(app,wifi,{chooseAlbums=false}) { ids,wireless ->
            app.camera(ids.isNotEmpty(),wireless,ids)
            wifi=wireless
            cameraEnabled=ids.isNotEmpty()
            albumCount=ids.size
            chooseAlbums=false
        }
        val stars by vault.stars.collectAsState()
        val uploads by app.uploads.rows.collectAsState()
        val progress by vault.progress.collectAsState()
        val location by app.td.location.collectAsState()
        val choices by app.destinations.collectAsState()
        val finding by app.finding.collectAsState()
        val notice by app.notice.collectAsState()
        var channelName by remember { mutableStateOf("") }
        var invite by remember { mutableStateOf("") }
        var manual by remember { mutableStateOf(true) }
        var roots by remember { mutableStateOf(app.roots()) }
        val backup=roots.isNotEmpty()
        val directory=rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
            if(uri!=null) {
                runCatching {
                    contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    app.backups(uri)
                    roots=app.roots()
                }.onFailure { app.td.error.value="No se pudo conservar acceso a esta carpeta" }
            }
        }
        val busy by vault.busy.collectAsState()
        val paused by vault.paused.collectAsState()
        var tab by remember { mutableIntStateOf(3) }
        val queueRequested by app.openQueue.collectAsState()
        LaunchedEffect(queueRequested) { if(queueRequested) { tab=1;app.openQueue.value=false } }
        BackHandler(tab==1){tab=0}
        var search by remember { mutableStateOf("") }
        var folder by remember { mutableStateOf("") }
        var favorites by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf<Entry?>(null) }
        var pending by remember { mutableStateOf<Entry?>(null) }
        var logout by remember { mutableStateOf(false) }
        var show by remember { mutableStateOf(false) }
        val sizes=remember(entries){ entries.groupingBy { it.hash }.eachCount() }
        val picker=rememberLauncherForActivityResult(OpenMultipleDocuments()){ uris ->
            uris.forEach { uri ->
                runCatching { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                app.schedule(uri,folder.trim())
            }
            if(uris.isNotEmpty()) tab=1
        }
        var savedUri by remember { mutableStateOf<Uri?>(null) }
        var mime by remember { mutableStateOf("application/octet-stream") }
        val save=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")){ uri ->
            val e=selected
            if(uri!=null && e!=null) {
                savedUri=null
                app.task("Descarga"){
                    download(e,uri)
                    withContext(Dispatchers.Main) {
                        mime=e.meta.optString("mime","application/octet-stream")
                        savedUri=uri
                    }
                }
                tab=1
            }
        }
        var sort by remember { mutableIntStateOf(0) }
        val tabs=listOf("Archivos","Transferencias","Ajustes","Fotos","Colecciones")
        val routes=listOf(3 to Icons.Default.Home,4 to Icons.Default.Favorite,0 to Icons.AutoMirrored.Filled.List,2 to Icons.Default.Settings)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(tabs[tab],style=MaterialTheme.typography.headlineMedium)
                if(tab==0 || tab==3) Text(location,maxLines=1,fontSize=13.sp)
                when(tab) {
                    3,4 -> key(tab,location) {
                        Gallery(app,tab==4,{ callback -> verify(callback) }) { path ->
                            folder=path
                            tab=0
                        }
                    }
                    0 -> {
                        Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(Formatter.formatFileSize(this@Main,entries.sumOf { it.size }),style=MaterialTheme.typography.titleLarge)
                                    Text("${entries.size} archivos · AES-256",fontSize=13.sp)
                                }
                                Button(enabled=!bin,onClick={picker.launch(arrayOf("*/*"))}){Text("+ Subir")}
                            }
                        }
                        Field("Buscar archivos",search){search=it}
                        Field("Carpeta de destino · vacía para ver todo",folder){folder=it}
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            AssistChip(onClick={sort=(sort+1)%3},label={Text(listOf("Recientes","Nombre","Tamaño")[sort])})
                            FilterChip(!bin && folder.isEmpty() && !favorites,{folder="";favorites=false;bin=false},{Text("Todo")})
                            FilterChip(bin,{bin=!bin;folder="";search="";favorites=false},{Text("Papelera")})
                            FilterChip(favorites,{favorites=!favorites},{Text("★ Favoritos")})
                            entries.map{it.folder}.distinct().filter{it.isNotBlank()}.forEach { f ->
                                FilterChip(folder==f,{folder=f},{Text(f)})
                            }
                        }
                        val visible=remember(entries,search,folder,favorites,stars,sort) {
                            val filtered=entries.filter { Rules.matches(search,folder,it.name,it.folder,favorites,it.uid in stars) }
                            when(sort) {
                                1 -> filtered.sortedBy { it.name.lowercase() }
                                2 -> filtered.sortedByDescending { it.size }
                                else -> filtered
                            }
                        }
                        LazyColumn {
                            if(visible.isEmpty()) item { Text("Sin archivos aquí. Sube documentos o sincroniza tu bóveda.",Modifier.padding(vertical=18.dp)) }
                            items(visible,key={it.id}) { e ->
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable(enabled=!busy && !bin) {
                                        editing=e;rename=e.name;move=e.folder
                                    }.padding(vertical=12.dp)) {
                                        Text(e.name,fontWeight=FontWeight.Medium,maxLines=2)
                                        Text(Formatter.formatShortFileSize(this@Main,e.size)+" · "+e.folder.ifBlank{"Raíz"}+
                                            (if((sizes[e.hash]?:0)>1) " · Duplicado" else ""),fontSize=12.sp)
                                    }
                                    TextButton(onClick={vault.star(e)}){Text(if(e.uid in stars) "★" else "☆",fontSize=22.sp)}
                                    if(bin) TextButton(enabled=!busy,onClick={app.task("Restaurar"){edit(e,trash=0L)}}){Text("Restaurar")}
                                    else TextButton(enabled=!busy,onClick={selected=e;save.launch(e.name)}){Text("Guardar")}
                                    TextButton(enabled=!busy,onClick={pending=e}){Text(if(bin) "Borrar" else "Papelera",color=MaterialTheme.colorScheme.error)}
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                    1 -> {
                        Text(progress)
                        savedUri?.let { uri ->
                            Button(onClick={
                                val open=Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                runCatching { startActivity(Intent.createChooser(open,"Abrir archivo")) }
                                    .onFailure { app.td.error.value="No hay una app para este tipo de archivo" }
                            }) { Text("Abrir copia verificada") }
                        }
                        if(busy && !paused) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if(busy) OutlinedButton(onClick={vault.paused.value=!paused}){ Text(if(paused) "Reanudar" else "Pausar tras el bloque") }
                        if(busy || uploads.isNotEmpty()) TextButton(onClick={app.stop()}) { Text("Cancelar transferencias") }
                        Text("Subidas pendientes · ${uploads.size}",fontWeight=FontWeight.Bold)
                        LazyColumn(Modifier.weight(1f)) {
                            items(uploads,key={it.token}) { row ->
                                val active=row.state?.isFinished==false
                                val same=row.owner==app.td.owner
                                val status=when(row.state) {
                                    WorkInfo.State.RUNNING -> "En proceso"
                                    WorkInfo.State.ENQUEUED -> if(row.attempt>0) "Reintento pendiente" else "En cola"
                                    WorkInfo.State.BLOCKED -> "En espera"
                                    WorkInfo.State.CANCELLED -> "Cancelada"
                                    else -> "Interrumpida"
                                }
                                Column(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
                                    Text(row.label,maxLines=2,fontWeight=FontWeight.Medium)
                                    Text(if(same) status else "Selecciona el destino original",fontSize=13.sp)
                                    Row {
                                        if(active) TextButton(onClick={app.uploads.cancel(row.token)}) { Text("Cancelar") }
                                        else {
                                            TextButton(enabled=same,onClick={app.act { app.uploads.enqueue(row.token) }}) { Text("Reintentar") }
                                            TextButton(onClick={app.act { app.uploads.forget(row.token) }}) { Text("Quitar de la lista") }
                                        }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                    else -> Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text("Respaldo de fotos y videos",fontWeight=FontWeight.Bold)
                        Text(if(cameraEnabled) "$albumCount carpetas · Cada 6 horas según Android"+(if(wifi) " · Solo Wi-Fi" else "") else "Selecciona los álbumes del teléfono para respaldarlos.",fontSize=13.sp)
                        Button(enabled=!busy,onClick={chooseAlbums=true}) { Text("Elegir carpetas") }
                        if(cameraEnabled) TextButton(enabled=!busy,onClick={
                            app.camera(false,wifi);cameraEnabled=false;albumCount=0
                        }) { Text("Desactivar respaldo de fotos") }
                        HorizontalDivider()
                        Text("Telegram · $location",fontWeight=FontWeight.Bold)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            FilterChip(manual,{manual=true;channelName=""},{Text("Por enlace")},enabled=!finding)
                            FilterChip(!manual,{manual=false;invite=""},{Text("Por nombre")},enabled=!finding)
                        }
                        if(manual) Field("Enlace privado de Telegram",invite,true){invite=it}
                        else Field("Título del canal privado",channelName){channelName=it}
                        if(backup || cameraEnabled) Text("Desactiva los respaldos para cambiar de destino.")
                        Button(enabled=!busy && !backup && !cameraEnabled && !finding && (!manual || invite.isNotBlank()),onClick={
                            app.findChannels(if(manual) invite else channelName,manual)
                            invite=""
                            channelName=""
                        }){ Text(when { finding -> "Consultando…"; manual -> "Verificar enlace"; else -> "Buscar canal" }) }
                        if(finding) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if(notice.isNotBlank()) Text(notice)
                        val options=choices+Destination(app.td.saved,"Mensajes guardados")
                        options.forEach { loc ->
                            TextButton(enabled=!busy && !backup && !cameraEnabled && !finding && loc.id!=app.td.owner,onClick={
                                app.select(loc)
                                folder=""
                            }){Text(loc.name,maxLines=2)}
                        }
                        Text("Otras carpetas",fontWeight=FontWeight.Bold)
                        Text("Respaldo diario de todos los archivos directamente dentro de cada carpeta, sin subcarpetas. Evita repetir los álbumes seleccionados arriba.",fontSize=13.sp)
                        roots.forEach { dir ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(dir)),Modifier.weight(1f))
                                TextButton(enabled=!busy,onClick={app.backups(Uri.parse(dir),true);roots=app.roots()}) {Text("Quitar")}
                            }
                        }
                        OutlinedButton(enabled=!busy,onClick={directory.launch(null)}) {Text("Agregar carpeta")}
                        Text("Los nombres y contenidos se cifran antes de subirlos. Conserva otra copia de los documentos importantes.")
                        OutlinedButton(onClick={
                            verify {
                                unlocked=true
                                app.pin.value=!pin
                                app.secrets.put("bio",if(pin) "no" else "yes")
                            }
                        }){Text(if(pin) "Desactivar biometría" else "Activar biometría")}
                        OutlinedButton(onClick={show=!show}) { Text(if(show) "Ocultar clave" else "Ver clave de recuperación") }
                        if(show) SelectionContainer { Text(app.secrets.read("key").orEmpty()) }
                        Text("NexaDrive 0.2.1 · Android ARM64",style=MaterialTheme.typography.bodySmall)
                        TextButton(enabled=!busy,onClick={logout=true}){Text("Cerrar sesión y borrar datos locales")}
                    }
                }
            }
            if(busy && tab!=1) Text(progress,Modifier.clickable{tab=1}.padding(8.dp))
            NavigationBar(containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp,windowInsets=WindowInsets(0,0,0,0)) {
                routes.forEach { (i,icon) ->
                    NavigationBarItem(selected=tab==i,onClick={tab=i;show=false;invite=""},
                        icon={Icon(icon,tabs[i])},label={Text(tabs[i],fontSize=11.sp,maxLines=1)},
                        colors=NavigationBarItemDefaults.colors(indicatorColor=MaterialTheme.colorScheme.primaryContainer))
                }
            }
        }
        editing?.let { entry ->
            AlertDialog(onDismissRequest={editing=null},title={Text("Editar archivo")},text={
                Column {
                    Field("Nombre",rename){rename=it}
                    Field("Carpeta o álbum",move){move=it}
                }
            },confirmButton={TextButton(enabled=rename.isNotBlank(),onClick={
                val name=rename.trim()
                val destination=move.trim()
                app.task("Editar"){ edit(entry,name,destination) }
                editing=null
            }){Text("Guardar")}},dismissButton={TextButton(onClick={editing=null}){Text("Cancelar")}})
        }
        if(logout || pending!=null) AlertDialog(onDismissRequest={logout=false;pending=null},
            title={Text(if(logout) "¿Guardaste tu clave?" else if(bin) "¿Eliminar definitivamente?" else "¿Mover a la papelera?")},
            text={Text(if(logout) "Se borrarán tus credenciales, sesión e índice local. Necesitarás tu clave para restaurar." else if(bin) "Se eliminará ${pending?.name} y sus bloques del destino. Es irreversible." else "Se conservará durante 30 días antes de eliminarse en la próxima sincronización.")},
            confirmButton={TextButton(onClick={
                if(logout) app.signOut() else pending?.let { entry ->
                    if(entry.trashed>0) app.task("Borrar"){ delete(entry) }
                    else app.task("Papelera"){edit(entry,trash=System.currentTimeMillis())}
                }
                logout=false;pending=null
            }){Text("Confirmar")}},
            dismissButton={TextButton(onClick={logout=false;pending=null}){Text("Cancelar")}})
    }
}
