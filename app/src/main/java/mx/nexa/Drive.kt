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
    internal val channelRevision=MutableStateFlow(0L)
    val finding=MutableStateFlow(false)
    val notice=MutableStateFlow("")
    private var search:Job?=null
    lateinit var secrets:Secure
    lateinit var td:Telegram
    lateinit var vault:Vault
    lateinit var uploads:Queue
    internal val family by lazy { FamilyLibrary(this) }
    val openQueue=MutableStateFlow(false)
    val linking=MutableStateFlow(false)
    val loginStatus=MutableStateFlow("")
    val indexResults=MutableStateFlow<Map<Long,String>>(emptyMap())
    val pendingIndexes=MutableStateFlow<Set<Long>>(emptySet())
    private val accounts by lazy { AccountLink(secrets,td) }
    private var loginJob:Job?=null
    val ready=MutableStateFlow(false)
    internal val setupAccount=MutableStateFlow(0L)
    internal val settingUp=MutableStateFlow(false)
    internal val setupMessage=MutableStateFlow("")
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
        cacheDir.resolve("compact").deleteRecursively()
        network.start()
        listenChanges()
        scope.launch { combine(ready,pin,td.location) { a,b,c -> Triple(a,b,c) }.collect { notifyPicker() } }
        scope.launch { uploads.observe() }
        scope.launch { monitor() }
        scope.launch {
            td.stage.collect {
                family.clear()
                setupAccount.value=0L
                ready.value=false
                if(it=="Listo") {
                    destinations.value=emptyList()
                    recoverAccount()
                } else {
                    loginJob?.cancel()
                    indexResults.value=emptyMap()
                    pendingIndexes.value=emptySet()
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
                    val data=accounts.local(account) ?: withTimeout(45000) { Reliability.read { accounts.find(account) } }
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
        // Queue behind work already holding the vault. Do not silently drop recovery at login.
        val marker=BackupSetup.marker(account)
        val done=secrets.read(marker)!=null
        val offer=BackupSetup.needed(done,secrets.read("camera")=="yes",roots().isNotEmpty(),family.exists())
        if(!offer && !done) secrets.put(marker,"existing")
        setupMessage.value=""
        setupAccount.value=if(offer) account else 0L
        linking.value=false
        ready.value=true
        refreshLibrary()
    }

    @Synchronized fun refreshLibrary(onlyPending:Boolean=false) {
        val account=td.saved
        val active=td.owner
        if(!ready.value || account<=0L || active==0L) return
        val prior=job
        job=act {
            prior?.join()
            vault.runTask("Recuperando biblioteca") {
                check(account==td.saved && active==td.owner && ready.value)
                vault.recoverDestinations(account,active,onlyPending)
            }
        }
    }

    private suspend fun Vault.recoverDestinations(user:Long,active:Long,onlyPending:Boolean) {
        val names=JSONObject(store.read("channels-$user") ?: "{}")
        val all=(listOf(active,user)+names.keys().asSequence().mapNotNull {it.toLongOrNull()}.filter {it<0}.toList()).distinct()
        val chats=if(onlyPending) all.filter {it in pendingIndexes.value} else all
        if(chats.isEmpty()) return
        fun guard() { check(td.stage.value=="Listo" && user==td.saved && active==td.owner && ready.value) }
        fun title(chat:Long)=if(chat==user) "Mensajes guardados" else names.optString(chat.toString(),"Canal $chat")
        val results=if(onlyPending) indexResults.value.toMutableMap() else linkedMapOf<Long,String>()
        val pending=chats.toMutableSet()
        for(chat in chats) results[chat]="${title(chat)} · Pendiente"
        indexResults.value=results.toMap()
        pendingIndexes.value=pending.toSet()
        try {
            for((i,chat) in chats.withIndex()) {
                currentCoroutineContext().ensureActive()
                guard()
                val name=title(chat)
                loginStatus.value="Índice ${i+1}/${chats.size} · $name"
                var stop=false
                var count=0
                var ok=false
                val status=try {
                    if(chat==active) {
                        ok=reconcileAtLogin()
                        count=entries.value.size
                    } else td.route(chat) { route ->
                        val other=Vault(ctx,route,store,database)
                        other.local()
                        ok=other.reconcileAtLogin()
                        count=other.entries.value.size
                    }
                    if(ok) "$count registros" else "Parcial · $count registros. Revisa la clave o la conexión."
                } catch(e:Exception) {
                    when(e) {
                        is TimeoutCancellationException,is java.io.IOException -> "Conexión interrumpida"
                        is CancellationException -> throw e
                        is TelegramFailure -> if(e.code==429) {
                            stop=true
                            "Telegram pidió una pausa"
                        } else "Telegram (${e.code}) · Revisa el acceso"
                        is SecurityException -> "Comprueba la clave y los permisos"
                        else -> "No se pudo completar la revisión"
                    }
                }
                currentCoroutineContext().ensureActive()
                guard()
                results[chat]="$name · $status"
                if(ok) pending.remove(chat)
                indexResults.value=results.toMap()
                pendingIndexes.value=pending.toSet()
                if(stop) break
            }
            report.value="Índices revisados · ${chats.size-pending.size} de ${chats.size} destinos"
            if(pending.isNotEmpty()) td.error.value="Recuperación parcial. En Ajustes puedes reintentar los destinos pendientes."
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
    fun select(loc:Destination)=task("Cambiar destino") { changeDestination(loc) }

    internal fun requestSetup() {
        if(!ready.value || td.saved<=0 || secrets.read("camera")=="yes" || roots().isNotEmpty()) return
        setupMessage.value=""
        setupAccount.value=td.saved
    }

    internal fun skipSetup(account:Long) {
        if(settingUp.value || account!=td.saved || setupAccount.value!=account) return
        secrets.put(BackupSetup.marker(account),"skipped")
        setupAccount.value=0L
    }

    internal fun completeSetup(account:Long,ids:Set<String>,wifi:Boolean,channel:Destination?) {
        if(ids.isEmpty() || !settingUp.compareAndSet(false,true)) return
        val destination=BackupSetup.target(account,channel)
        setupMessage.value=""
        scope.launch {
            try {
                fun guard() {
                    check(ready.value && td.saved==account && setupAccount.value==account && td.stage.value=="Listo")
                    check(canReadGallery() && secrets.read("camera")!="yes" && roots().isEmpty())
                }
                guard()
                vault.runTask("Verificando destino") {
                    guard()
                    if(td.owner!=destination.id) {
                        check(vault.changeDestination(destination))
                    } else {
                        td.verifyDestination()
                        check(vault.sync(force=true,auto=true))
                    }
                    guard()
                    check(td.owner==destination.id)
                    secrets.put("camera-kind","all")
                    camera(true,wifi,ids)
                    secrets.put(BackupSetup.marker(account),"active")
                    notice.value="Respaldo programado en "+td.location.value
                    setupAccount.value=0L
                }
            } catch(e:Exception) {
                if(e is CancellationException && e !is TimeoutCancellationException) throw e
                setupMessage.value="No se activó el respaldo. Comprueba el acceso, el destino y la conexión."
            } finally {settingUp.value=false}
        }
    }

    private suspend fun Vault.changeDestination(loc:Destination):Boolean {
        val account=td.saved
        check(secrets.read("directory").isNullOrBlank() && secrets.read("camera")!="yes") { "Desactiva antes el respaldo periódico" }
        try {
            exits.mark("ELEGIR")
            val verified=if(loc.id==td.saved) Destination(td.saved,"Mensajes guardados")
                else withTimeout(15000) { td.channel(loc.id,loc.groupId) }
            check(account>0 && account==td.saved && ready.value)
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
            channelRevision.value++
            destinations.value=emptyList()
            notice.value="Recuperando índice del destino…"
            pendingIndexes.value=pendingIndexes.value+verified.id
            indexResults.value=indexResults.value+(verified.id to "${verified.name} · Pendiente")
            // The local index is already visible while the selected channel is checked.
            val ok=try {sync(force=true,auto=true)}
                catch(e:Exception) {
                    notice.value="Destino seleccionado. Reintenta la recuperación en Ajustes."
                    throw e
                }
            notice.value=if(ok) "Destino listo · ${entries.value.size} registros. Actualiza la vinculación si cambiaste de canal."
                else "Índice parcial. Reintenta en Recuperación con Telegram."
            pendingIndexes.value=if(ok) pendingIndexes.value-verified.id else pendingIndexes.value+verified.id
            indexResults.value=indexResults.value+(verified.id to ("${verified.name} · "+if(ok) "${entries.value.size} registros" else "Parcial"))
            return ok
        } finally { exits.clear() }
    }
    internal fun unlink(request:ChannelDetach) {
        if(job?.isActive==true || finding.value || vault.busy.value || family.busy.value) {
            td.error.value="Espera a que termine la operación e inténtalo de nuevo."
            return
        }
        job=act {
            // Family imports acquire this lock before the personal vault mutex.
            family.exclusive {
                vault.runTask("Desvincular canal") {
                    val user=request.user
                    val chat=request.channel.id
                    check(ready.value && user==td.saved && (family.activeChannel()==chat)==request.shared) {
                        "Cambió la cuenta o la biblioteca. Vuelve a elegir el canal."
                    }
                    val profile=request.withoutChannel(accounts.profile(user))
                    val fallback=if(request.active) vault.readLocal(user) else null
                    val values=mutableMapOf(
                        "channels-$user" to profile.getJSONObject("channels").toString(),
                        "destination-$user" to profile.getLong("active").toString(),
                        AccountLink.PREFIX+user to profile.toString()
                    )
                    val remove=mutableSetOf("group-$user-$chat","link-verified-$user")
                    if(request.shared) {
                        val identity="family-v1-$user"
                        val folders="family-folders-$user-$chat"
                        values[identity+"/saved/"+chat]=requireNotNull(secrets.read(identity))
                        remove.add(identity)
                        remove.add(folders)
                        remove.add("family-care-$user-$chat")
                        WorkManager.getInstance(this@Drive).cancelUniqueWork("family-care-$user-$chat")
                        WorkManager.getInstance(this@Drive).cancelUniqueWork(folders)
                    }
                    if(request.active) {
                        camera(false,secrets.read("wifi")!="no")
                        backups(null)
                        automaticIndex(false)
                        deviceSync(false)
                        scheduleReview(false)
                    }
                    val queued=secrets.keys("work-").filter { token->
                        secrets.read(token)?.let {JSONObject(it).optLong("owner")==chat}==true
                    }
                    queued.forEach {values["paused-$it"]="yes"}
                    check(ready.value && td.saved==user && td.stage.value=="Listo")
                    secrets.commitChanges(values,remove)
                    if(fallback!=null) {
                        td.owner=user
                        td.location.value="Mensajes guardados"
                        vault.applyLocal(fallback)
                        vault.clearPreviews()
                        uploads.saved.value=null
                    }
                    if(request.shared) family.clear()
                    pendingIndexes.value=pendingIndexes.value-chat
                    indexResults.value=indexResults.value-chat
                    destinations.value=destinations.value.filterNot {it.id==chat}
                    channelRevision.value++
                    queued.forEach {uploads.cancel(it)}
                    uploads.changed()
                    notice.value="Canal desvinculado en este teléfono. Si usas recuperación en Telegram, actualiza la vinculación en Ajustes → Recuperación."
                }
            }
        }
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
        if(td.saved>0 && family.exists()) {
            val user=td.saved
            val chat=JSONObject(requireNotNull(secrets.read("family-v1-$user"))).getLong("chat")
            WorkManager.getInstance(this@Drive).cancelUniqueWork("family-folders-$user-$chat")
            if(forget) secrets.remove("family-v1-$user")
            family.clear()
        }
        if(forget && td.saved>0) {
            secrets.keys("family-v1-"+td.saved+"/saved/").forEach {secrets.remove(it)}
            accounts.forget(td.saved)
        }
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
        val token=inputData.getString("task") ?: return@withContext Result.failure()
        try {
            withTimeout(60000) { app.ready.first { it } }
            if(app.uploads.held(token)) return@withContext Result.success()
            if(app.secrets.read("save-data")=="yes" && app.vault.blocks.metered) return@withContext Result.retry()
            val path=JSONObject(requireNotNull(app.secrets.read(token)))
            val owner=path.getLong("owner")
            if(app.td.owner!=owner) return@withContext Result.failure()
            val uri=Uri.parse(path.getString("uri"))
            if(path.has("download")) {
                app.vault.runTask("Descarga") {
                    app.vault.individualPause={ app.uploads.held(token) }
                    app.vault.checkpoint()
                    check(app.td.owner==owner)
                    val e=app.vault.entries.value.singleOrNull {
                        it.id==path.getLong("download") && it.uid==path.getString("uid") &&
                        it.hash==path.getString("sha") && it.trashed==0L && !it.privateItem
                    } ?: error("El archivo no está disponible en este destino.")
                    app.vault.download(e,uri,token)
                    app.uploads.saved.value=uri to e.mime
                }
            } else app.vault.runTask("Subida") {
                app.vault.individualPause={ app.uploads.held(token) }
                app.vault.checkpoint()
                check(app.td.owner==owner); app.vault.upload(uri,path.getString("folder"),path.optString("source"),path.optLong("date"),path.optLong("manualAt")) }
            app.uploads.forget(token)
            Result.success()
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            if(e is TransferPaused) return@withContext Result.success()
            app.uploads.recordFailure(token,e)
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
