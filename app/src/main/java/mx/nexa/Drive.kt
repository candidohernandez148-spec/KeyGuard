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
            coil.Coil.imageLoader(this).memoryCache?.clear()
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
        scope.launch { uploads.observe() }
        scope.launch { monitor() }
        scope.launch {
            td.stage.collect {
                ready.value=false
                if(it=="Listo") {
                    destinations.value=emptyList()
                    if(secrets.read("key")!=null) open()
                }
                if(it=="Configurar API") vault.entries.value=emptyList()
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
    fun key(value:String)=act {
        require(runCatching { value.trim().bytes().size==32 }.getOrDefault(false)) { "Clave de recuperación inválida" }
        secrets.put("key",value.trim())
        open()
        refresh()
    }
    private fun open() {
        vault.local()
        ready.value=true
        if(secrets.read("rebuild-${td.saved}-${td.owner}")=="yes") {
            act { vault.runTask("Reconstruir índice"){ vault.sync(force=true,auto=true) } }
        }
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
            destinations.value=emptyList()
            notice.value="Destino listo. Pulsa Nube para subir o Sincronizar para recuperar."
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
    fun signOut()=act {
        search?.cancelAndJoin()
        notice.value=""
        stop()
        uploads.saved.value=null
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
