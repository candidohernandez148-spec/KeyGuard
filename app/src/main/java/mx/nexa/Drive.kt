package mx.nexa

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

class Drive:Application() {
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    lateinit var secrets:Secure
    lateinit var td:Telegram
    lateinit var vault:Vault
    val ready=MutableStateFlow(false)
    val pin=MutableStateFlow(false)
    var job:Job?=null
    override fun onCreate() {
        super.onCreate()
        secrets=Secure(this)
        td=Telegram(this,secrets,scope)
        vault=Vault(this,td,secrets)
        scope.launch {
            td.stage.collect {
                ready.value=false
                if(it=="Listo" && secrets.read("key")!=null) open()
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
    }
    fun task(label:String,block:suspend Vault.()->Unit) {
        if(job?.isActive==true || vault.busy.value) return
        job=act { vault.runTask(label) { vault.block() } }
    }
    fun select(loc:Destination)=task("Cambiar destino") {
        check(secrets.read("directory").isNullOrBlank()) { "Desactiva antes el respaldo periódico" }
        td.owner=loc.id
        td.location.value=loc.name
        secrets.put("destination-${td.saved}",loc.id.toString())
        local()
        sync()
    }
    fun refresh()=task("Sincronizar"){ sync() }
    fun schedule(uri:Uri,folder:String) {
        val path=json("uri" to uri.toString(),"folder" to folder,"owner" to td.owner).toString()
        val token="work-"+java.security.MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).b64()
        secrets.put(token,path)
        val data=workDataOf("task" to token)
        val req=OneTimeWorkRequestBuilder<Upload>().setInputData(data)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag("uploads").build()
        WorkManager.getInstance(this).enqueueUniqueWork(token,ExistingWorkPolicy.KEEP,req)
        if(!vault.busy.value) vault.progress.value="En cola"
    }
    fun stop() {
        job?.cancel()
        WorkManager.getInstance(this).cancelAllWorkByTag("uploads")
        vault.paused.value=false
    }
    fun signOut()=act {
        stop()
        backups(null)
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
            app.vault.runTask("Subida") { check(app.td.owner==owner); app.vault.upload(uri,path.getString("folder")) }
            app.secrets.remove(token)
            Result.success()
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            app.td.error.value="Subida interrumpida. Vuelve a seleccionar el archivo para reanudar."
            if(runAttemptCount<2 && e !is SecurityException) Result.retry() else Result.failure()
        }
    }
}
