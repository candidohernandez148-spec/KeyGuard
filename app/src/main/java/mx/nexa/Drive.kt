package mx.nexa

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

class Drive:Application(),coil.ImageLoaderFactory {
    override fun newImageLoader():coil.ImageLoader {
        val low=getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
        return coil.ImageLoader.Builder(this)
            .memoryCache { coil.memory.MemoryCache.Builder(this@Drive).maxSizePercent(if(low) .10 else .18).build() }
            .diskCachePolicy(coil.request.CachePolicy.DISABLED)
            .build()
    }
    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || level==android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            { coil.Coil.imageLoader(this).memoryCache?.clear();if(::vault.isInitialized) vault.clearPreviews() }
    }
    val network by lazy { Network(this) }
    val diagnostic=MutableStateFlow<String?>(null)
    private val exits by lazy { ExitInfo(this) }
    private val handler=CoroutineExceptionHandler { _, e ->
        diagnostic.value="Error interno · "+e.javaClass.simpleName
    }
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO+handler)
    val destinations=MutableStateFlow<List<Destination>>(emptyList())
    val finding=MutableStateFlow(false)
    val notice=MutableStateFlow("")
    private var search:Job?=null
    lateinit var secrets:Secure
    lateinit var td:Telegram
    lateinit var vault:Vault
    lateinit var uploads:Queue
    val openQueue=MutableStateFlow(false)
    val linking=MutableStateFlow(false)
    val loginStatus=MutableStateFlow("")
    private val accounts by lazy { AccountLink(secrets,td) }
    private var loginJob:Job?=null
    val ready=MutableStateFlow(false)
    val pin=MutableStateFlow(false)
    var job:Job?=null
    override fun onCreate() {
        super.onCreate()
        cacheDir.resolve("view").deleteRecursively()
        cacheDir.resolve("sharing").deleteRecursively()
        diagnostic.value=exits.previous(this)
        secrets=Secure(this)
        td=Telegram(this,secrets,scope)
        vault=Vault(this,td,secrets)
        uploads=Queue(this)
        network.start()
        scope.launch { combine(ready,pin,td.location) { a,b,c -> Triple(a,b,c) }.collect { notifyPicker() } }
        scope.launch { uploads.observe() }
        scope.launch { monitor() }
        scope.launch {
            td.stage.collect {
                ready.value=false
                if(it=="Listo") {
                    destinations.value=emptyList()
                    recoverAccount()
                } else {
                    loginJob?.cancel()
                    if(it=="Configurar API") {
                        vault.entries.value=emptyList()
                        vault.stars.value=emptySet()
                        vault.report.value=""
                        loginStatus.value=""
                    }
                }
            }
        }
        act {
            pin.value=secrets.read("bio")=="yes"
            secrets.read("config")?.let { td.start(JSONObject(it)) }
        }
    }
    fun act(block:suspend ()->Unit):Job=scope.launch {
        td.error.value=""
        try { block() } catch(e:CancellationException) {
            if(e is TimeoutCancellationException) td.error.value="Se agotó la espera. Intenta de nuevo."
        } catch(e:Throwable) {
            td.error.value=when(e) {
                is UnsatisfiedLinkError -> "Biblioteca nativa no disponible"
                is SecurityException -> "Revisa los permisos o la clave de recuperación"
                else -> e.message?.take(130) ?: "Operación fallida"
            }
        }
    }
    fun configure(id:String,hash:String)=act {
        val api=id.trim().toIntOrNull()
        require(api!=null && Rules.valid(id,hash)) { "Verifica el ID y los 32 caracteres del hash" }
        val cfg=json("id" to api,"hash" to hash.trim(),"db" to randomKey().b64())
        secrets.put("config",cfg.toString())
        td.start(cfg)
    }
    fun recoverAccount() {
        if(!linking.compareAndSet(false,true)) return
        val account=td.saved
        loginJob=act {
            try {
                loginStatus.value="Buscando tu bóveda…"
                val active=secrets.read("key")
                val binding=secrets.read("key-account")
                if(active!=null && (binding==null || binding==account.toString())) {
                    // First run after upgrading a previously authenticated installation.
                    accounts.activate(account,active)
                    accounts.remember(account)
                } else {
                    val data=accounts.local(account) ?: withTimeout(45000) { accounts.find(account) }
                    if(data==null) {
                        loginStatus.value="No se encontró una clave vinculada. Si ya tienes archivos, usa tu clave original."
                        return@act
                    }
                    accounts.apply(data,account)
                }
                open(account)
            } finally { linking.value=false }
        }
    }
    fun key(value:String) {
        if(!linking.compareAndSet(false,true)) return
        val account=td.saved
        loginJob=act {
            try {
                require(runCatching { value.trim().bytes().size==32 }.getOrDefault(false)) { "Clave de recuperación inválida" }
                val known=accounts.local(account)
                check(known==null || known.getString("key")==value.trim()) { "Ya existe una clave vinculada a esta cuenta." }
                accounts.activate(account,value.trim())
                accounts.remember(account)
                open(account)
            } finally {linking.value=false}
        }
    }
    private suspend fun open(account:Long) {
        check(td.stage.value=="Listo" && td.saved==account && account>0)
        vault.local()
        check(td.stage.value=="Listo" && td.saved==account)
        ready.value=true
        linking.value=false
        refreshLibrary()
    }
    fun refreshLibrary()=task("Recuperando biblioteca") {
        val user=td.saved
        val active=td.owner
        val channelList=JSONObject(store.read("channels-$user") ?: "{}")
        val chats=(listOf(active,user)+channelList.keys().asSequence().mapNotNull { it.toLongOrNull() }.filter { it<0 }.toList()).distinct()
        var errors=0
        var total=0
        try {
            for((i,chat) in chats.withIndex()) {
                currentCoroutineContext().ensureActive()
                check(td.stage.value=="Listo" && user==td.saved && active==td.owner)
                loginStatus.value="Recuperando índices · ${i+1} de ${chats.size}"
                try {
                    if(chat==active) {
                        if(!sync(force=true,auto=true)) errors++
                        total+=entries.value.size
                    } else td.route(chat) { route ->
                        val other=Vault(ctx,route,store,database)
                        other.local()
                        if(!other.sync(force=true,auto=true)) errors++
                        total+=other.entries.value.size
                    }
                } catch(e:Exception) {
                    if(e is CancellationException && e !is TimeoutCancellationException) throw e
                    errors++
                    if(e is TelegramFailure && e.code==429) { errors+=chats.size-i-1;break }
                }
            }
            report.value="Índices · $total archivos en ${chats.size} destinos"+if(errors>0) " · $errors pendientes" else ""
            if(errors>0) td.error.value="Recuperación parcial. Revisa la conexión y pulsa Recuperar todos los índices."
        } finally { loginStatus.value="" }
    }
    fun verifyLink()=task("Verificar recuperación") {
        val id=td.saved
        val destination=td.owner
        val remote=withTimeout(45000L) { accounts.find(id) }
        check(id==td.saved && destination==td.owner)
        store.remove("link-verified-$id")
        check(remote!=null && verifyKey(remote.getString("key"))) { "No se encontró una copia compatible. Actualiza la vinculación." }
        check(remote.getLong("active")==destination) { "La clave coincide, pero cambió el destino. Actualiza la vinculación." }
        store.put("link-verified-$id",System.currentTimeMillis().toString())
        report.value="Clave y destino verificados en Telegram"
    }
    fun publishLink()=task("Vincular cuenta") {
        val account=td.saved
        accounts.remember(account)
        accounts.publish(ctx,account)
        report.value="Vinculación cifrada comprobada en Mensajes guardados."
    }
    fun task(label:String,block:suspend Vault.()->Unit) {
        if(job?.isActive==true || vault.busy.value) return
        job=act { vault.runTask(label) { vault.block() } }
    }
    fun findChannels(query:String,byLink:Boolean=false) {
        val manual=byLink || query.trim().contains("t.me/",ignoreCase=true)
        if(!finding.compareAndSet(false,true)) return
        destinations.value=emptyList()
        notice.value=""
        search=act {
            try {
                exits.mark(if(manual) "ENLACE" else "BUSCAR")
                val list=withTimeout(30000) {
                    if(manual) listOf(td.fromInvite(query)) else td.channels(query)
                }
                destinations.value=list
                if(manual) notice.value=if(list.single().id==td.owner) "Este canal ya es tu destino." else "Enlace verificado. Toca el nombre para usar el canal."
                else if(list.isEmpty()) notice.value="No se encontró un canal privado propio. Busca por título y revisa el borrado automático y los grupos vinculados."
            } catch(timeout:TimeoutCancellationException) {
                notice.value="La búsqueda tardó demasiado. Intenta de nuevo."
            } catch(cancel:CancellationException) { throw cancel }
              catch(e:IllegalArgumentException) { notice.value=if(manual) e.message ?: "Invitación no válida." else "No se pudo buscar el canal." }
              catch(e:Exception) { notice.value="No se pudo consultar Telegram. Reintenta. · BUSCAR-"+e.javaClass.simpleName }
            finally { exits.clear(); finding.value=false }
        }
    }
    fun select(loc:Destination)=task("Cambiar destino") {
        check(secrets.read("directory").isNullOrBlank() && secrets.read("camera")!="yes") { "Desactiva antes el respaldo periódico" }
        try {
            exits.mark("ELEGIR")
            val verified=if(loc.id==td.saved) Destination(td.saved,"Mensajes guardados")
                else withTimeout(15000) { td.channel(loc.id,loc.groupId) }
            exits.mark("INDICE")
            val cache=readLocal(verified.id)
            verified.groupId?.let { secrets.put("group-${td.saved}-${verified.id}",it.toString()) }
            secrets.put("destination-${td.saved}",verified.id.toString())
            if(verified.id!=td.saved) {
                val list=JSONObject(secrets.read("channels-${td.saved}") ?: "{}")
                list.put(verified.id.toString(),verified.name)
                secrets.put("channels-${td.saved}",list.toString())
            }
            td.owner=verified.id
            td.location.value=verified.name
            applyLocal(cache)
            accounts.remember(td.saved)
            destinations.value=emptyList()
            notice.value="Destino listo. Actualiza la vinculación para incluir este cambio en otros dispositivos."
        } finally { exits.clear() }
    }
    fun refresh()=task("Sincronizar"){ sync() }
    fun schedule(uri:Uri,folder:String) {
        val owner=td.owner
        act { uploads.add(uri,folder,owner) }
    }
    fun stop() {
        job?.cancel()
        WorkManager.getInstance(this).cancelAllWorkByTag("uploads")
        vault.paused.value=false
    }
    fun signOut(forget:Boolean=false)=act {
        loginJob?.cancelAndJoin()
        linking.value=false
        if(forget && td.saved>0) accounts.forget(td.saved)
        search?.cancelAndJoin()
        notice.value=""
        stop()
        uploads.saved.value=null
        automaticIndex(false)
        deviceSync(false)
        releaseAlerts(false)
        widget(null)
        scheduleReview(false)
        backups(null)
        camera(false,false)
        ready.value=false
        pin.value=false
        try { td.logout() } catch(e:Exception) {
            pin.value=secrets.read("bio")=="yes"
            ready.value=td.stage.value=="Listo" && secrets.read("key")!=null
            throw e
        }
    }
}
class Upload(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val app=applicationContext as Drive
        try {
            withTimeout(60000) { app.ready.first { it } }
            val token=requireNotNull(inputData.getString("task"))
            val path=JSONObject(requireNotNull(app.secrets.read(token)))
            val owner=path.getLong("owner")
            if(app.td.owner!=owner) return@withContext Result.failure()
            val uri=Uri.parse(path.getString("uri"))
            if(path.has("download")) {
                app.vault.runTask("Descarga") {
                    check(app.td.owner==owner)
                    val e=app.vault.entries.value.singleOrNull {
                        it.id==path.getLong("download") && it.uid==path.getString("uid") &&
                        it.hash==path.getString("sha") && it.trashed==0L && !it.privateItem
                    } ?: error("El archivo no está disponible en este destino.")
                    app.vault.download(e,uri,token)
                    app.uploads.saved.value=uri to e.mime
                }
            } else app.vault.runTask("Subida") { check(app.td.owner==owner); app.vault.upload(uri,path.getString("folder"),path.optString("source"),path.optLong("date"),path.optLong("manualAt")) }
            app.uploads.forget(token)
            Result.success()
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            if(Reliability.canRetry(runAttemptCount,e)) return@withContext Result.retry()
            app.td.error.value=when(e) {
                is SecurityException -> "Acceso perdido o bloque dañado. Revisa los permisos y verifica el archivo."
                is IllegalStateException -> e.message ?: "Telegram rechazó la subida."
                else -> "Transferencia interrumpida. Revisa la cola."
            }
            Result.failure()
        }
    }
}
