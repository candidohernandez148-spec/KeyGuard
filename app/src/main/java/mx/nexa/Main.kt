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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*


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
    private var familyReview by mutableStateOf(false)
    private var familyLink by mutableStateOf("")
    private var shortcut by mutableIntStateOf(-1)
    private var mode by mutableIntStateOf(0)
    private var accent by mutableIntStateOf(0)
    private var updates by mutableStateOf(false)
    private var unlocked by mutableStateOf(false)
    private var incoming by mutableStateOf(emptyList<Uri>())
    @Suppress("DEPRECATION")
    private fun accept(i:Intent?) {
        familyReview=i?.getBooleanExtra("familyReview",false)==true
        shortcut=i?.getIntExtra("tab",-1) ?: -1
        updates=i?.getBooleanExtra("updates",false)==true
        val incomingLink=when(i?.action) {
            Intent.ACTION_VIEW -> i.dataString
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }
        if(incomingLink!=null && incomingLink.length<=8192 &&
            (incomingLink.startsWith("NXREQ.") || runCatching {FamilyInvite.parse(incomingLink)}.isSuccess)) familyLink=incomingLink
        val files=when(i?.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        incoming=files.distinct().filter { it.scheme=="content" && it.authority!=packageName }.take(100)
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent);accept(intent) }
    override fun onUserInteraction() {
        super.onUserInteraction()
        armTimeout()
    }
    private val lock=Runnable { if(app.pin.value) unlocked=false }
    private fun armTimeout() {
        window.decorView.removeCallbacks(lock)
        if(unlocked && app.pin.value) window.decorView.postDelayed(lock,(app.secrets.read("timeout")?.toLongOrNull() ?: 2L).coerceIn(1,15)*60000L)
    }
    override fun onStop() {
        window.decorView.removeCallbacks(lock)
        super.onStop()
        unlocked=false
    }
    private var authenticating=false
    private fun verify(success:()->Unit) {
        if(authenticating) return
        authenticating=true
        val prompt=BiometricPrompt(this,ContextCompat.getMainExecutor(this),object:BiometricPrompt.AuthenticationCallback(){
            override fun onAuthenticationSucceeded(r:BiometricPrompt.AuthenticationResult) { authenticating=false;if(!isFinishing && !isDestroyed) { success();armTimeout() } }
            override fun onAuthenticationError(code:Int,msg:CharSequence) { authenticating=false;if(code!=5 && code!=10 && code!=13) app.td.error.value=msg.toString() }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Desbloquear NexaDrive").setAllowedAuthenticators(
            androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
        ).build())
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null) accept(intent)
        window.attributes=window.attributes.apply { preferredRefreshRate=120f }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val ui=getSharedPreferences("appearance",0)
        mode=ui.getInt("mode",0)
        accent=ui.getInt("accent",0)
        setContent {
            val dark=if(mode==0) isSystemInDarkTheme() else mode>1
            val scheme=if(android.os.Build.VERSION.SDK_INT>=31) {
                if(dark) dynamicDarkColorScheme(this@Main).copy(surface=Color.Black,background=Color.Black)
                else dynamicLightColorScheme(this@Main)
            } else if(dark) darkColorScheme(
                primary=Color(0xFFA8C7FA),onPrimary=Color(0xFF062E6F),surface=Color.Black,background=Color.Black,
                onSurface=Color(0xFFE3E3E3),onSurfaceVariant=Color(0xFFC4C7C5),surfaceContainer=Color(0xFF16181C),
                surfaceVariant=Color(0xFF292C32),primaryContainer=Color(0xFF084288),onPrimaryContainer=Color(0xFFD3E3FD))
            else lightColorScheme(primary=Color(0xFF0B57D0),onPrimary=Color.White,surface=Color.White,background=Color.White,
                onSurface=Color(0xFF1F1F1F),onSurfaceVariant=Color(0xFF444746),surfaceContainer=Color(0xFFF1F4F9),
                surfaceVariant=Color(0xFFE8EDF5),primaryContainer=Color(0xFFD3E3FD),onPrimaryContainer=Color(0xFF041E49))
            val canvas=when(mode){2->Color(0xff16181d);3->Color.Black;else->scheme.surface}
            val color=when(accent) {
                1->if(dark) Color(0xff77dfd2) else Color(0xff00695c)
                2->if(dark) Color(0xffcdb7ff) else Color(0xff6536ad)
                else->scheme.primary
            }
            MaterialTheme(
                colorScheme=scheme.copy(background=canvas,surface=canvas,primary=color,
                    surfaceContainer=if(mode==3) Color.Black else scheme.surfaceContainer,
                    surfaceContainerLow=if(mode==3) Color.Black else scheme.surfaceContainerLow,
                    surfaceContainerHigh=if(mode==3) Color.Black else scheme.surfaceContainerHigh,
                    onPrimary=if(accent==0) scheme.onPrimary else if(dark) Color(0xff15212a) else Color.White,
                    primaryContainer=if(accent==0) scheme.primaryContainer else androidx.compose.ui.graphics.lerp(canvas,color,.16f),
                    onPrimaryContainer=if(accent==0) scheme.onPrimaryContainer else color),
                shapes=Shapes(extraSmall=RoundedCornerShape(8.dp),small=RoundedCornerShape(12.dp),
                    medium=RoundedCornerShape(16.dp),large=RoundedCornerShape(22.dp),extraLarge=RoundedCornerShape(26.dp))) {
                Surface(Modifier.fillMaxSize()) {
                    val diagnostic by app.diagnostic.collectAsState()
                    val error by app.td.error.collectAsState()
                    val stage by app.td.stage.collectAsState()
                    val ready by app.ready.collectAsState()
                    val setupAccount by app.setupAccount.collectAsState()
                    val pin by app.pin.collectAsState()
                    val browsing=stage=="Listo" && ready && (!pin || unlocked)
                    Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=if(browsing) 0.dp else 18.dp)) {
                        if(!browsing) DriveWordmark(Modifier.padding(vertical=18.dp))
                        diagnostic?.let { Text(it,Modifier.clickable { app.diagnostic.value=null },color=scheme.error) }
                        if(!browsing && error.isNotBlank()) Text(error,Modifier.fillMaxWidth().clickable{app.td.error.value=""}.padding(8.dp),color=scheme.error)
                        when {
                            pin && !unlocked -> Button(onClick={verify{unlocked=true}}){Text("Desbloquear")}
                            stage!="Listo" -> key(stage) { Login(stage) }
                            !ready -> Recovery()
                            else -> Box(Modifier.fillMaxSize()) {
                                val external=familyLink.isNotEmpty() || incoming.isNotEmpty() || updates || shortcut>=0
                                LaunchedEffect(setupAccount,external) {
                                    if(setupAccount>0L && external) app.skipSetup(setupAccount)
                                }
                                if(setupAccount>0L && !external) {
                                    key(setupAccount) { SetupAfterLogin(app,setupAccount) }
                                } else Browser(pin)
                                if(error.isNotBlank()) Snackbar(
                                    modifier=Modifier.align(Alignment.BottomCenter).padding(start=12.dp,end=12.dp,bottom=76.dp),
                                    action={ TextButton(onClick={app.td.error.value=""}) {Text("Cerrar",color=MaterialTheme.colorScheme.inversePrimary)} }
                                ) {Text(error)}
                            }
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
        if(stage in setOf("Teléfono","Código","Correo","Código de correo","Contraseña 2FA")) {
            AccessScreen(app,stage)
            return
        }
        var value by remember { mutableStateOf("") }
        var hash by remember { mutableStateOf("") }
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(22.dp))
            Text(if(stage=="Configurar API") "Conecta Telegram" else stage,style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.SemiBold,letterSpacing=(-.8).sp)
            if(stage=="Conectando" || stage=="Cerrando") LinearProgressIndicator()
            else if(stage=="Configurar API") {
                    Text("NexaDrive es un cliente independiente. Introduce tus credenciales de la API de Telegram para empezar.")
                    TextButton(onClick={startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://my.telegram.org/apps")))}) { Text("Obtener credenciales en Telegram") }
                    Field("API ID",value){value=it}
                    Field("API Hash",hash,true){hash=it}
                Button(modifier=Modifier.fillMaxWidth(),enabled=value.isNotBlank() && hash.isNotBlank(),onClick={
                    app.configure(value,hash)
                }) { Text("Continuar") }
            }
            if(stage!="Configurar API" && stage!="Cerrando") TextButton(onClick={app.signOut()}){Text("Cambiar credenciales")}
        }
    }
    @Composable private fun Recovery() {
        val loading by app.linking.collectAsState()
        val status by app.loginStatus.collectAsState()
        var create by remember { mutableStateOf(false) }
        var input by remember { mutableStateOf("") }
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text("Tu bóveda",style=MaterialTheme.typography.headlineMedium)
            Text(status)
            if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if(create) {
                val code=remember {randomKey().b64()}
                Text("Solo para una biblioteca nueva. Esta clave no abre archivos anteriores. Guárdala fuera del teléfono.")
                SelectionContainer { Text(code,fontWeight=FontWeight.Bold) }
                Button(onClick={app.key(code)}) { Text("Guardé la clave · Crear bóveda nueva") }
                TextButton(onClick={create=false}) { Text("Volver") }
            } else {
                Field("Clave de recuperación original",input,true){input=it}
                Button(enabled=input.isNotBlank(),onClick={app.key(input)}) { Text("Recuperar archivos") }
                OutlinedButton(onClick={app.recoverAccount()}) { Text("Volver a buscar en Telegram") }
                TextButton(onClick={create=true}){Text("Es mi primera bóveda")}
                TextButton(onClick={app.signOut()}){Text("Cambiar de cuenta o API")}
            }
        }
    }
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun Browser(pin:Boolean) {
        val vault=app.vault
        var panel by remember { mutableStateOf<Preference?>(null) }
        var setting by remember { mutableStateOf<Preference?>(null) }
        val settingsScroll=rememberScrollState()
        var document by remember { mutableStateOf<Entry?>(null) }
        document?.let { DocumentView(app,it){document=null} }
        var pdf by remember { mutableStateOf<Entry?>(null) }
        LaunchedEffect(updates) { if(updates) {panel=Preference.Updates;updates=false} }
        panel?.let { page->
            ControlPanel(app,page,{panel=null}) {
                        OutlinedButton(onClick={
                            verify {
                                unlocked=true
                                app.pin.value=!pin
                                app.secrets.put("bio",if(pin) "no" else "yes")
                            }
                        }){Text(if(pin) "Desactivar bloqueo" else "Activar bloqueo con huella o clave del teléfono")}
            }
        }
        pdf?.let { PdfView(app,it){pdf=null} }
        if(incoming.isNotEmpty()) AlertDialog(onDismissRequest={incoming=emptyList()},
            title={Text("Compartir con NexaDrive")},text={Text("¿Cifrar y subir ${incoming.size} archivos a ${app.td.location.value}?")},
            confirmButton={TextButton(enabled=!vault.busy.collectAsState().value,onClick={
                val chosen=incoming
                val destination=app.td.owner
                incoming=emptyList()
                app.task("Compartidos") {
                    check(td.owner==destination)
                    for(item in chosen) upload(item,"Compartidos",manualAt=System.currentTimeMillis())
                }
            }) {Text("Subir")}},dismissButton={TextButton(onClick={incoming=emptyList()}){Text("Cancelar")}})

        val all by vault.entries.collectAsState()
        var emptyBin by remember {mutableStateOf<List<Entry>>(emptyList())}
        var emptyCode by remember {mutableStateOf("")}
        if(emptyBin.isNotEmpty()) AlertDialog(onDismissRequest={emptyBin=emptyList()},
            title={Text("Vaciar papelera de Telegram")},
            text={Column {
                Text("Se eliminarán definitivamente ${emptyBin.size} copias de Telegram. Los originales del teléfono se conservan. Escribe la cantidad para confirmar.")
                Field("Cantidad",emptyCode){emptyCode=it.take(8)}
            }},
            confirmButton={TextButton(enabled=emptyCode==emptyBin.size.toString() && !vault.busy.collectAsState().value,onClick={
                val batch=emptyBin
                emptyBin=emptyList()
                app.task("Vaciar papelera"){for(e in batch){currentCoroutineContext().ensureActive();delete(e)}}
            }){Text("Eliminar definitivamente")}},dismissButton={TextButton(onClick={emptyBin=emptyList()}){Text("Cancelar")}})
        var bin by remember { mutableStateOf(false) }
        val entries=remember(all,bin) { all.filter { GalleryRules.permitted(it.privateItem,false,it.trashed>0,bin) } }
        var fix by remember { mutableStateOf<Entry?>(null) }
        val original=rememberLauncherForActivityResult(OpenDocument()) { uri ->
            val file=fix
            fix=null
            if(file!=null && uri!=null) app.task("Reparación"){ repair(file,uri) }
        }
        var editing by remember { mutableStateOf<Entry?>(null) }
        var rename by remember { mutableStateOf("") }
        var move by remember { mutableStateOf("") }
        var hour by remember { mutableIntStateOf(app.startHour()) }
        var minute by remember { mutableIntStateOf(app.startMinute()) }
        var interval by remember { mutableIntStateOf(app.interval()) }
        var period by remember { mutableIntStateOf(app.vault.retentionDays()) }
        var cameraEnabled by remember { mutableStateOf(app.secrets.read("camera")=="yes") }
        var wifi by remember { mutableStateOf(app.secrets.read("wifi")!="no") }
        var chooseAlbums by remember { mutableStateOf(false) }
        var albumCount by remember { mutableIntStateOf(app.photoSelection()?.size ?: 1) }
        val stars by vault.stars.collectAsState()
        val uploads by app.uploads.rows.collectAsState()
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
        val busy=vault.uiBusy()
        var tab by remember { mutableIntStateOf(3) }
        LaunchedEffect(shortcut) { if(shortcut in listOf(0,1,4,5)) {tab=shortcut;shortcut=-1} }
        val discovery=rememberDiscovery(tab==4 || (tab==2 && setting==Preference.Backup) || chooseAlbums)
        if(chooseAlbums) FolderDialog(app,discovery,wifi,busy,{chooseAlbums=false}) { ids,wireless ->
            app.camera(ids.isNotEmpty(),wireless,ids)
            wifi=wireless
            cameraEnabled=ids.isNotEmpty()
            albumCount=ids.size
            chooseAlbums=false
        }
        val queueRequested by app.openQueue.collectAsState()
        LaunchedEffect(queueRequested) { if(queueRequested) { tab=1;app.openQueue.value=false } }
        var search by remember { mutableStateOf("") }
        var folder by remember { mutableStateOf("") }
        var favorites by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf<Entry?>(null) }
        var pending by remember { mutableStateOf<Entry?>(null) }
        var confirmLink by remember { mutableStateOf(false) }
        var forget by remember { mutableStateOf(false) }
        if(confirmLink) AlertDialog(onDismissRequest={confirmLink=false},
            title={Text("Vincular con Telegram")},
            text={Text("Se enviará una copia cifrada de tu clave y lista de destinos a Mensajes guardados. Para abrirla en otro dispositivo necesitas la misma cuenta, API ID y API Hash personales. Telegram conoce esas credenciales. Quien acceda a tus mensajes y al API Hash también podría abrirla. Si compartes la API, conserva solo el vínculo local. Guarda además tu clave original.")},
            confirmButton={TextButton(onClick={confirmLink=false;verify {app.publishLink()} }){Text("Vincular y comprobar")}},
            dismissButton={TextButton(onClick={confirmLink=false}){Text("Cancelar")}})
        var logout by remember { mutableStateOf(false) }
        var show by remember { mutableStateOf(false) }
        fun settingsBack() { setting=null;show=false;invite="" }
        BackHandler(tab!=3){if(tab!=2 || setting==null) tab=3;settingsBack()}
        val sizes=remember(entries){ entries.groupingBy { it.hash }.eachCount() }
        val picker=rememberLauncherForActivityResult(OpenMultipleDocuments()){ uris ->
            uris.forEach { uri ->
                runCatching { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                app.schedule(uri,folder.trim())
            }
            if(uris.isNotEmpty()) tab=1
        }
        val download by app.uploads.saved.collectAsState()
        val savedUri=download?.first
        val mime=download?.second ?: "application/octet-stream"
        val save=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")){ uri ->
            val e=selected
            if(uri!=null && e!=null) {
                runCatching { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                app.uploads.saved.value=null
                val owner=app.td.owner
                app.act { app.uploads.download(uri,e,owner) }
                tab=1
            }
        }
        var channels by remember { mutableStateOf(listOf<Destination>()) }
        var batch by remember { mutableStateOf(listOf<Uri>()) }
        val distribute=rememberLauncherForActivityResult(OpenMultipleDocuments()) { files ->
            batch=files.distinct()
        }
        if(batch.isNotEmpty()) {
            val targets=remember(batch) { mutableStateListOf<Long>() }
            AlertDialog(onDismissRequest={batch=emptyList()},title={Text("Distribuir entre canales")},
                text={Column {
                    Text("Se repartirá cada uno de los ${batch.size} archivos a un solo canal, por turnos. Se conservarán los originales.")
                    LazyColumn(Modifier.heightIn(max=240.dp)) {
                        items(channels,key={it.id}) { dest ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(dest.id in targets,{ if(it) targets.add(dest.id) else targets.remove(dest.id) })
                                Text(dest.name+" · "+dest.id.toString().takeLast(5))
                            }
                        }
                    }
                }},confirmButton={TextButton(enabled=targets.isNotEmpty() && !busy,onClick={
                    val plan=batch.mapIndexed { i,uri -> targets[i%targets.size] to uri }.groupBy({it.first},{it.second})
                    val account=app.td.saved
                    batch=emptyList()
                    app.task("Distribución") {
                        var finished=0
                        for((chat,files) in plan) {
                            check(td.saved==account)
                            td.route(chat) { route ->
                                val destination=if(chat==td.owner) this else Vault(ctx,route,store,database).apply { local() }
                                for(uri in files) {
                                    currentCoroutineContext().ensureActive()
                                    destination.upload(uri,"Distribuidos",manualAt=System.currentTimeMillis())
                                    report.value="Procesados · ${++finished}"
                                }
                            }
                        }
                    }
                    tab=1
                }){Text("Distribuir")}},dismissButton={TextButton(onClick={batch=emptyList()}){Text("Cancelar")}})
        }
        var restoreSet by remember { mutableStateOf(emptyList<Entry>()) }
        var restoreOwner by remember { mutableLongStateOf(0L) }
        var confirmRestore by remember { mutableStateOf(false) }
        val tree=rememberLauncherForActivityResult(OpenDocumentTree()){ uri ->
            val snapshot=restoreSet
            val chat=restoreOwner
            restoreSet=emptyList()
            if(uri!=null && snapshot.isNotEmpty() && chat==app.td.owner) {
                app.task("Restaurar copias"){ restoreCopies(uri,chat,snapshot) }
                tab=1
            }
        }
        if(confirmRestore) AlertDialog(onDismissRequest={confirmRestore=false},
            title={Text("Descargar biblioteca")},
            text={Text("Se crearán copias de ${restoreSet.size} archivos activos en una carpeta nueva. Se excluyen los privados y la papelera. Necesitas ${Formatter.formatFileSize(this@Main,restoreSet.sumOf { it.size })} y espacio temporal. Mantén la app abierta.")},
            confirmButton={TextButton(onClick={confirmRestore=false;tree.launch(null)}){Text("Elegir carpeta")}},
            dismissButton={TextButton(onClick={confirmRestore=false;restoreSet=emptyList()}){Text("Cancelar")}})
        var sort by remember { mutableIntStateOf(0) }
        val tabs=remember { listOf("Nube","Transferencias","Ajustes","Fotos","Colecciones","Buscar") }
        val switchTab:(Int)->Unit={ tab=it;settingsBack() }
        var shared by remember(app.td.saved) { mutableStateOf(app.family.exists()) }
        val revision by app.channelRevision.collectAsState()
        val familyState by app.family.view.collectAsState()
        val familyBusy by app.family.busy.collectAsState()
        LaunchedEffect(revision) {
            if(revision>0L) {
                roots=app.roots()
                cameraEnabled=app.secrets.read("camera")=="yes"
                albumCount=app.photoSelection()?.size ?: 0
                channels=emptyList()
                if(!app.family.exists()) shared=false
            }
        }
        LaunchedEffect(familyState.account) { if(familyState.account==0L && !app.family.exists()) shared=false }
        LaunchedEffect(familyReview) {
            if(familyReview) {tab=2;setting=Preference.Family;familyReview=false}
        }
        LaunchedEffect(familyLink) {
            if(familyLink.isNotEmpty()) {tab=2;setting=Preference.Family}
        }
        val timelineState=androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        Column(Modifier.fillMaxSize()) {
            if(tab==2 && setting!=null) PreferenceHeader(requireNotNull(setting),::settingsBack)
            else TransferHeader(app,tab,tabs[tab],uploads.size,busy,switchTab)
            if(tab in 3..5 && (familyState.account!=0L || shared)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    FilterChip(selected=shared,onClick={shared=true},label={Text("Compartido")})
                    FilterChip(selected=!shared,onClick={shared=false},label={Text("Personal")})
                }
            }
            if(tab==4 && !shared) DiscoveryButton(discovery){chooseAlbums=true}
            val gallery=tab in 3..5
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal=if(gallery) 0.dp else 16.dp),
                verticalArrangement=Arrangement.spacedBy(if(gallery) 0.dp else 10.dp)) {

                when(tab) {
                    3,4,5 -> key(tab,app.td.saved,app.td.owner) {
                        if(shared) FamilyGallery(app,tab) {tab=2;setting=Preference.Family}
                        else Gallery(app,tab==4,tab==5,timelineState,{callback ->verify(callback)}) { path ->
                            folder=path
                            tab=0
                        }
                    }
                    0 -> {
                        var cloudMenu by remember {mutableStateOf(false)}
                        var chooseFolder by remember {mutableStateOf(false)}
                        val pendingRestore=remember(busy,location,tab,app.td.owner) { app.secrets.read(vault.resumeKey())!=null }
                        val totalSize=remember(entries) { entries.sumOf { it.size } }
                        Surface(shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(end=8.dp)) {
                                    Text(location,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                                    Text(Formatter.formatFileSize(this@Main,totalSize),fontSize=27.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-.7).sp)
                                    Text(if(entries.size==1) "1 archivo" else "${entries.size} archivos",style=MaterialTheme.typography.bodySmall)
                                }
                                if(!bin) Button(onClick={picker.launch(arrayOf("*/*"))},contentPadding=PaddingValues(horizontal=16.dp)) {
                                    Symbol(Mark.Plus,sizeDp=18)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Subir")
                                }
                                Box {
                                    IconButton(onClick={cloudMenu=true}) { Symbol(Mark.More,"Opciones de Nube") }
                                    DropdownMenu(cloudMenu,{cloudMenu=false}) {
                                        DropdownMenuItem(text={Text("Almacenamiento")},leadingIcon={Symbol(Mark.Folder)},onClick={cloudMenu=false;panel=Preference.Storage})
                                        DropdownMenuItem(text={Text("Respaldo automático")},leadingIcon={Symbol(Mark.Sync)},onClick={cloudMenu=false;tab=2;setting=Preference.Backup})
                                        if(!bin) DropdownMenuItem(text={Text("Carpeta de destino")},leadingIcon={Symbol(Mark.Albums)},onClick={cloudMenu=false;chooseFolder=true})
                                        if(!bin && !pendingRestore && entries.isNotEmpty()) DropdownMenuItem(enabled=!busy,
                                            text={Text("Descargar biblioteca")},leadingIcon={Symbol(Mark.Download)},onClick={
                                                cloudMenu=false;restoreSet=entries;restoreOwner=app.td.owner;confirmRestore=true
                                            })
                                        if(bin) DropdownMenuItem(enabled=!busy && entries.isNotEmpty(),
                                            text={Text("Vaciar papelera",color=MaterialTheme.colorScheme.error)},onClick={
                                                cloudMenu=false;emptyCode="";emptyBin=entries.toList()
                                            })
                                    }
                                }
                            }
                        }
                        if(chooseFolder) {
                            var draft by remember {mutableStateOf(folder)}
                            AlertDialog(onDismissRequest={chooseFolder=false},title={Text("Carpeta de destino")},text={
                                OutlinedTextField(draft,{draft=it.take(100)},singleLine=true,
                                    label={Text("Carpeta o álbum")},supportingText={Text("Déjala vacía para ver todos los archivos.")})
                            },confirmButton={TextButton(onClick={folder=draft.trim();chooseFolder=false}){Text("Aplicar")}},
                                dismissButton={TextButton(onClick={chooseFolder=false}){Text("Cancelar")}})
                        }
                        if(pendingRestore) Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(enabled=!busy,onClick={app.task("Reanudar biblioteca"){resumeCopies()};tab=1}) {Text("Reanudar descarga")}
                            TextButton(enabled=!busy,onClick={ app.task("Cerrar lote"){forgetRestore();report.value="Se conservaron las copias descargadas."};tab=1 }){Text("Cerrar lote")}
                        }
                        OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine=true,
                            shape=RoundedCornerShape(16.dp),leadingIcon={Symbol(Mark.Search)},
                            placeholder={Text(if(folder.isEmpty()) "Buscar archivos" else "Buscar en $folder",maxLines=1,overflow=TextOverflow.Ellipsis)},
                            trailingIcon={if(search.isNotBlank()) IconButton(onClick={search=""}){Symbol(Mark.Close,"Limpiar")}})
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            AssistChip(onClick={sort=(sort+1)%3},label={Text(listOf("Recientes","Nombre","Tamaño")[sort])})
                            FilterChip(!bin && folder.isEmpty() && !favorites,{folder="";favorites=false;bin=false},{Text("Todo")})
                            FilterChip(bin,{bin=!bin;folder="";search="";favorites=false},{Text("Papelera")})
                            FilterChip(favorites,{favorites=!favorites},{Text("★ Favoritos")})
                            remember(entries,folder) { (listOf(folder)+entries.map{it.folder}).distinct().filter {it.isNotBlank()} }.forEach { f ->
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
                        // The entire filtered index is already in memory. Keep row identity on insert.
                        LazyColumn {
                            if(visible.isEmpty()) item { Text("Sin archivos aquí. Sube documentos o sincroniza tu bóveda.",Modifier.padding(vertical=18.dp)) }
                            items(visible,key={it.id}) { e ->
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    val kind=when {
                                        e.mime.startsWith("image/")->Mark.Photos
                                        e.mime.startsWith("video/")->Mark.Video
                                        else->Mark.Document
                                    }
                                    Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainer,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                                        Symbol(kind,sizeDp=21,tint=MaterialTheme.colorScheme.primary)
                                    }
                                    Column(Modifier.weight(1f).padding(start=12.dp).clickable(enabled=!bin) {
                                        editing=e;rename=e.name;move=e.folder
                                    }.padding(vertical=12.dp)) {
                                        Text(e.name,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                        if(bin) Text(if(e.trashDays==0) "Sin vencimiento" else "${CloudRemoval.daysLeft(e.trashed,System.currentTimeMillis(),e.trashDays)} días restantes",fontSize=12.sp)
                                        Text(Formatter.formatShortFileSize(this@Main,e.size)+" · "+e.folder.ifBlank{"Raíz"}+
                                            (if((sizes[e.hash]?:0)>1) " · Duplicado" else ""),fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if(bin) {
                                        TextButton(enabled=!busy,onClick={app.task("Restaurar"){edit(e,trash=0L)}}){Text("Restaurar")}
                                        IconButton(enabled=!busy,onClick={pending=e}){Symbol(Mark.Bin,"Borrar definitivamente",tint=MaterialTheme.colorScheme.error)}
                                    } else {
                                        if(e.uid in stars) Symbol(Mark.Heart,"Favorito",17,MaterialTheme.colorScheme.primary)
                                        IconButton(onClick={editing=e;rename=e.name;move=e.folder}) {Symbol(Mark.More,"Opciones de ${e.name}")}
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                    1 -> {
                        TransferInfo(app)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                            TransferButtons(app,uploads.isNotEmpty())
                            TextButton(enabled=savedUri!=null,onClick={
                                val uri=savedUri ?: return@TextButton
                                val open=Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                runCatching { startActivity(Intent.createChooser(open,"Abrir archivo")) }
                                    .onFailure { app.td.error.value="No hay una app para este tipo de archivo" }
                            }) { Text("Abrir copia verificada") }
                        }
                        var showRecent by remember { mutableStateOf(false) }
                        TextButton(onClick={showRecent=true}) { Text("Historial de transferencias") }
                        if(showRecent) {
                            val recent=remember { vault.recent() }
                            AlertDialog(onDismissRequest={showRecent=false},title={Text("Últimas transferencias")},
                                text={ LazyColumn { if(recent.isEmpty()) item {Text("Sin actividad reciente")}
                                    items(recent) {Text(it,Modifier.padding(vertical=6.dp),fontSize=13.sp)} } },
                                confirmButton={TextButton(onClick={showRecent=false}){Text("Cerrar")}})
                        }
                        Text("Transferencias pendientes · ${uploads.size}",fontWeight=FontWeight.Bold)
                        LazyColumn(Modifier.weight(1f)) {
                            items(uploads,key={it.token}) { row ->
                                val active=row.state?.isFinished==false
                                val same=row.owner==app.td.owner
                                val status=if(row.held) { if(row.state==WorkInfo.State.RUNNING) "Pausa al terminar el bloque" else "En pausa" } else when(row.state) {
                                    WorkInfo.State.RUNNING -> "En proceso"
                                    WorkInfo.State.ENQUEUED -> if(row.attempt>0) "Reintento pendiente" else "En cola"
                                    WorkInfo.State.BLOCKED -> "En espera"
                                    WorkInfo.State.CANCELLED -> "Cancelada"
                                    else -> "Interrumpida"
                                }
                                Column(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
                                    Text(row.label,maxLines=2,fontWeight=FontWeight.Medium)
                                    Text(if(same) status else "Selecciona el destino original",fontSize=13.sp)
                                    if(row.issue.isNotBlank()) Text(row.issue,fontSize=12.sp,color=MaterialTheme.colorScheme.error)
                                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                                        if(same && row.state==WorkInfo.State.ENQUEUED && !row.held)
                                            TextButton(onClick={app.act {app.uploads.enqueue(row.token,true)}}){Text("Priorizar")}
                                        if(row.held) {
                                            TextButton(enabled=same && row.state!=WorkInfo.State.RUNNING,onClick={app.act {app.uploads.resume(row.token)}}){Text("Reanudar")}
                                            if(!active) TextButton(onClick={app.act {app.uploads.forget(row.token)}}){Text("Quitar de la lista")}
                                        } else if(active) {
                                            TextButton(enabled=same,onClick={app.act {app.uploads.hold(row.token)}}){Text("Pausar")}
                                            TextButton(onClick={app.uploads.cancel(row.token)}) { Text("Cancelar") }
                                        }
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
                    else -> if(setting==null) {
                        val pendingIds by app.pendingIndexes.collectAsState()
                        SettingsHome(location,if(cameraEnabled) "$albumCount carpetas · Cada $interval h" else "Elegir fotos, videos y carpetas",pendingIds.size,settingsScroll) { option->
                            if(option.panel) panel=option else setting=option
                        }
                    } else key(setting) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=24.dp),
                            verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            when(setting) {
                            Preference.Family -> FamilySettings(app,familyLink) {familyLink="";shared=true;switchTab(3)}
                            Preference.Look -> {
                                SectionTitle("Apariencia")
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    listOf("Sistema","Claro","Oscuro","AMOLED").forEachIndexed { n,name->
                                        FilterChip(mode==n,{mode=n;getSharedPreferences("appearance",0).edit().putInt("mode",n).apply()},{Text(name)})
                                    }
                                }
                                Row {
                                    listOf("Dinámico","Jade","Violeta").forEachIndexed { n,name->
                                        TextButton(onClick={accent=n;getSharedPreferences("appearance",0).edit().putInt("accent",n).apply()}){Text(if(accent==n) "✓ $name" else name)}
                                    }
                                }
                                var autoplay by remember { mutableStateOf(app.secrets.read("autoplay")=="yes") }
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text("Reproducir videos sin sonido al abrirlos",Modifier.weight(1f))
                                    Switch(autoplay,{autoplay=it;app.secrets.put("autoplay",if(it) "yes" else "no")})
                                }
                            }
                            Preference.Tools -> {
                                ScanButton(app)
                                TextButton(onClick={app.widget(null)}){Text("Quitar foto del widget")}
                            }
                            Preference.Trash -> {
                                Text("Conservar en la nube durante",style=MaterialTheme.typography.titleMedium)
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    for(days in listOf(30,60,90,0)) FilterChip(period==days,{
                                        app.secrets.put("trash-days",days.toString());period=days
                                    },{Text(if(days==0) "Sin límite" else "$days días")},enabled=!busy)
                                }
                                Text("Solo para nuevas eliminaciones. Los originales del teléfono se conservan.",fontSize=13.sp)
                            }
                            Preference.Backup -> {
                                SectionTitle("Respaldo de fotos y videos")
                                if(android.os.Build.VERSION.SDK_INT>=28) {
                                    var compact by remember {mutableStateOf(app.secrets.read("quality")=="compact")}
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text("Ahorrar espacio en fotos JPEG",Modifier.weight(1f))
                                        Switch(compact,{ compact=it; app.secrets.put("quality",if(it) "compact" else "original") },enabled=!busy)
                                    }
                                    Text(if(compact) "Copias automáticas nuevas de hasta 2560 px. Pueden perder detalle y metadatos. Los videos y los originales del teléfono se conservan." else "Calidad original para fotos y videos.",fontSize=13.sp)
                                }
                                if(!cameraEnabled && !backup) OutlinedButton(enabled=!busy,onClick={
                                    familyLink=""
                                    app.requestSetup()
                                }) {Text("Configurar carpetas y destino")}
                                Text(if(cameraEnabled) "$albumCount carpetas · Cada $interval h según Android"+(if(wifi) " · Solo Wi-Fi" else "") else "Selecciona los álbumes del teléfono para respaldarlos.",fontSize=13.sp)
                                var kind by remember { mutableStateOf(app.secrets.read("camera-kind") ?: "all") }
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    for((id,title) in listOf("all" to "Ambos","photos" to "Solo fotos","videos" to "Solo videos")) {
                                        FilterChip(kind==id,{
                                            app.secrets.put("camera-kind",id)
                                            kind=id
                                            if(cameraEnabled) app.camera(true,wifi)
                                        },{Text(title)},enabled=!busy)
                                    }
                                }
                                DiscoveryButton(discovery){chooseAlbums=true}
                                if(cameraEnabled) {
                                    var instant by remember { mutableStateOf(app.secrets.read("instant")=="yes") }
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text("Respaldar al detectar cambios",Modifier.weight(1f))
                                        Switch(instant,{instant=it;app.secrets.put("instant",if(it) "yes" else "no");app.watchPhotos()},enabled=!busy)
                                    }
                                    if(instant) Text("Adicional al horario. Respeta red, batería y carpetas seleccionadas.",fontSize=12.sp)
                                }
                                if(cameraEnabled) TextButton(enabled=!busy,onClick={
                                    app.camera(false,wifi);cameraEnabled=false;albumCount=0
                                }) { Text("Desactivar respaldo de fotos") }
                                SectionTitle("Frecuencia de respaldo")
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    for(hours in listOf(1,6,12,24)) FilterChip(interval==hours,{
                                        app.secrets.put("interval",hours.toString());interval=hours
                                        if(cameraEnabled) app.camera(true,wifi)
                                        roots.firstOrNull()?.let { app.backups(Uri.parse(it)) }
                                    },{Text("$hours h")},enabled=!busy)
                                }
                                OutlinedButton(enabled=!busy,onClick={
                                    val now=java.time.LocalTime.now()
                                    android.app.TimePickerDialog(this@Main,{ _,h,m ->
                                        hour=h;minute=m
                                        app.secrets.put("backup-minute",m.toString())
                                        app.secrets.put("backup-hour",h.toString())
                                        if(cameraEnabled) app.camera(true,wifi)
                                        roots.firstOrNull()?.let { app.backups(Uri.parse(it)) }
                                    },if(hour<0) now.hour else hour,minute,true).show()
                                }) { Text(if(hour<0) "Programar primer respaldo" else "Inicio aproximado · %02d:%02d".format(hour,minute)) }
                                if(hour>=0) TextButton(enabled=!busy,onClick={
                                    hour=-1
                                    app.secrets.remove("backup-hour")
                                    if(cameraEnabled) app.camera(true,wifi)
                                    roots.firstOrNull()?.let { app.backups(Uri.parse(it)) }
                                }) { Text("Quitar hora de inicio") }
                                SectionTitle("Otras carpetas")
                                Text("Respaldo periódico de todos los archivos directamente dentro de cada carpeta, sin subcarpetas. Evita repetir los álbumes seleccionados arriba.",fontSize=13.sp)
                                roots.forEach { dir ->
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text(android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(dir)),Modifier.weight(1f))
                                        TextButton(enabled=!busy,onClick={app.backups(Uri.parse(dir),true);roots=app.roots()}) {Text("Quitar")}
                                    }
                                }
                                OutlinedButton(enabled=!busy,onClick={directory.launch(null)}) {Text("Agregar carpeta")}
                                Text("Los nombres y contenidos se cifran antes de subirlos. Conserva otra copia de los documentos importantes.")
                            }
                            Preference.Destination -> {
                                Text("Destino actual",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                                Text(location,style=MaterialTheme.typography.titleLarge)
                                Text(app.network.state.collectAsState().value,style=MaterialTheme.typography.bodySmall)
                                SectionTitle("Cambiar destino")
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
                                val savedChannels=remember(app.td.saved,revision,location,choices) {
                                    val list=org.json.JSONObject(app.secrets.read("channels-${app.td.saved}") ?: "{}")
                                    list.keys().asSequence().map { Destination(it.toLong(),list.getString(it),app.secrets.read("group-${app.td.saved}-$it")?.toLongOrNull()) }.toList()
                                }
                                if(savedChannels.isNotEmpty()) OutlinedButton(enabled=!busy,onClick={
                                    channels=savedChannels.filter { it.id<0 }
                                    distribute.launch(arrayOf("*/*"))
                                }) { Text("Distribuir archivos entre canales") }
                                val user=app.td.saved
                                val active=app.td.owner
                                val familyId=remember(user,revision,familyState.account,familyState.chat,familyBusy) {
                                    app.family.activeChannel()
                                }
                                var detach by remember(user,revision) {mutableStateOf<ChannelDetach?>(null)}
                                val linked=(savedChannels+listOfNotNull(
                                    if(active<0L) Destination(active,location) else null,
                                    familyId?.takeIf {it<0}?.let {Destination(it,"Biblioteca compartida")}
                                )).distinctBy {it.id}.filter {it.id<0L}
                                val options=(choices+linked+Destination(user,"Mensajes guardados")).distinctBy {it.id}
                                options.forEach { loc ->
                                    val canSelect=loc.id==user || loc.id!=familyId || savedChannels.any {it.id==loc.id} || loc in choices
                                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                        TextButton(modifier=Modifier.weight(1f),enabled=canSelect && !busy && !backup && !cameraEnabled && !finding && loc.id!=active,onClick={
                                            app.select(loc)
                                            folder=""
                                        }) {Text(loc.name,maxLines=2,overflow=TextOverflow.Ellipsis)}
                                        if(linked.any {it.id==loc.id}) TextButton(enabled=!busy && !finding && !familyBusy,onClick={
                                            detach=ChannelDetach(user,loc,loc.id==active,loc.id==familyId)
                                        }) {Text("Desvincular")}
                                    }
                                }
                                detach?.let {request->
                                    DetachDialog(request,busy || finding || familyBusy,{detach=null}) {
                                        detach=null
                                        if(request.active) folder=""
                                        app.unlink(request)
                                    }
                                }
                                HorizontalDivider()
                                TextButton(enabled=!busy,onClick={forget=false;logout=true}){Text("Cerrar sesión",color=MaterialTheme.colorScheme.error)}
                            }
                            Preference.Restore -> {
                                Text("Cuenta vinculada en este teléfono. Actualiza la copia para otros dispositivos si cambias de canal.",fontSize=13.sp)
                                val verifiedLink=remember(busy,location) { app.secrets.read("link-verified-${app.td.saved}")?.toLongOrNull() }
                                if(verifiedLink!=null) Text("Última comprobación · "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(verifiedLink)),fontSize=12.sp)
                                Button(enabled=!busy,onClick={confirmLink=true}){Text(if(verifiedLink==null) "Vincular con Telegram" else "Actualizar vinculación")}
                                OutlinedButton(enabled=!busy,onClick={verify {app.verifyLink()}}) {Text("Comprobar clave y destino")}
                                val recoveryStatus by app.loginStatus.collectAsState()
                                val destinations by app.indexResults.collectAsState()
                                val pendingIds by app.pendingIndexes.collectAsState()
                                if(recoveryStatus.isNotBlank()) Text(recoveryStatus,style=MaterialTheme.typography.bodySmall)
                                destinations.forEach { (id,result)->
                                    Text(result,style=MaterialTheme.typography.bodySmall,
                                        color=if(id in pendingIds) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                                }
                                if(pendingIds.isNotEmpty()) Button(enabled=!busy,onClick={app.refreshLibrary(true)}) {
                                    Text("Reintentar pendientes (${pendingIds.size})")
                                }
                                OutlinedButton(enabled=!busy,onClick={app.refreshLibrary()}) {Text("Recuperar todos los índices")}
                                OutlinedButton(onClick={if(show) show=false else verify {show=true}}) { Text(if(show) "Ocultar clave" else "Ver clave de recuperación") }
                                if(show) SelectionContainer { Text(app.secrets.read("key").orEmpty()) }
                                OutlinedButton(onClick={panel=Preference.Index}) {Text("Índices y versiones")}
                            }
                            else -> Unit
                            }
                        }
                    }
                }
            }
            PhotoBar(tab,tabs,switchTab)
        }
        editing?.let { entry ->
            ModalBottomSheet(onDismissRequest={editing=null}) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(entry.name,style=MaterialTheme.typography.titleLarge,maxLines=2)
                    Text(Formatter.formatFileSize(this@Main,entry.size)+" · "+entry.mime+" · ${entry.parts.length()} bloques",fontSize=13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        if(entry.mime=="application/pdf" || entry.name.endsWith(".pdf",true))
                            TextButton(onClick={editing=null;pdf=entry}){Text("Leer PDF")}
                        if(readable(entry)) TextButton(onClick={editing=null;document=entry}){Text("Vista previa")}
                        TextButton(enabled=!busy,onClick={editing=null;app.shareCopy(entry)}) {Text("Compartir copia descifrada")}
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(enabled=!busy,onClick={editing=null;selected=entry;save.launch(entry.name)}) {
                            Symbol(Mark.Download,sizeDp=18);Text("  Descargar")
                        }
                        TextButton(enabled=!busy,onClick={editing=null;app.task("Favorito"){star(entry)}}) {
                            Symbol(Mark.Heart,sizeDp=18);Text(if(entry.uid in stars) "  Quitar favorito" else "  Favorito")
                        }
                    }
                    HorizontalDivider()
                    Field("Nombre",rename){rename=it}
                    Field("Carpeta o álbum",move){move=it}
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        TextButton(enabled=!busy,onClick={fix=entry;editing=null;original.launch(arrayOf("*/*"))},modifier=Modifier.weight(1f)) {Text("Elegir original y reparar la nube")}
                        Button(enabled=rename.isNotBlank() && !busy,onClick={
                            val name=rename.trim()
                            val destination=move.trim()
                            app.task("Editar"){ edit(entry,name,destination) }
                            editing=null
                        }){Text("Guardar")}
                    }
                    HorizontalDivider()
                    TextButton(enabled=!busy,onClick={editing=null;pending=entry}) {
                        Symbol(Mark.Bin,sizeDp=18,tint=MaterialTheme.colorScheme.error)
                        Text("  "+CloudRemoval.action,color=MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(18.dp))
                }
            }
        }
        if(logout || pending!=null) AlertDialog(onDismissRequest={logout=false;pending=null},
            title={Text(if(logout) "¿Guardaste tu clave?" else if(bin) "¿Eliminar definitivamente?" else "¿Eliminar de la nube?")},
            text={if(logout) Column {
                Text("Se borrarán la sesión, las credenciales de API y el índice local. Se conservará el vínculo cifrado con esta cuenta en este teléfono, salvo que elijas olvidarlo. Las copias de Telegram se conservan.")
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=forget,onCheckedChange={forget=it})
                    Text("Olvidar vínculo en este teléfono")
                }
            } else Text(if(bin) "Se eliminará ${pending?.name} y sus bloques del destino. Es irreversible." else CloudRemoval.confirmation(1,1,app.vault.retentionDays()))},
            confirmButton={TextButton(enabled=!busy,onClick={
                if(logout) app.signOut(forget) else pending?.let { entry ->
                    if(entry.trashed>0) app.task("Borrar"){ delete(entry) }
                    else app.task(CloudRemoval.action){edit(entry,trash=System.currentTimeMillis())}
                }
                logout=false;pending=null
            }){Text(if(!logout && !bin) "Mover a papelera" else "Confirmar")}},
            dismissButton={TextButton(onClick={logout=false;pending=null}){Text("Cancelar")}})
    }
}
