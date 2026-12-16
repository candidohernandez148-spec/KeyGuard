package mx.nexa

import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.security.MessageDigest

data class UploadRow(val token:String,val label:String,val owner:Long,val state:WorkInfo.State?,val attempt:Int,val stamp:String="")

class Queue(private val app:Drive) {
    private val manager=WorkManager.getInstance(app)
    private val storage get()=app.secrets
    private val prefix="work-"
    private val changes=MutableStateFlow(0)
    val saved=MutableStateFlow<Pair<Uri,String>?>(null)
    val rows=MutableStateFlow<List<UploadRow>>(emptyList())

    suspend fun observe() {
        combine(manager.getWorkInfosByTagFlow("uploads"),changes,app.ready) { jobs,_,ready ->
            if(!ready) return@combine emptyList<UploadRow>()
            val byToken=jobs.sortedByDescending { it.state.isFinished }.mapNotNull { info ->
                info.tags.firstOrNull { it.startsWith(prefix) }?.let { it to info }
            }.toMap()
            storage.keys(prefix).mapNotNull { token ->
                val raw=storage.read(token) ?: return@mapNotNull null
                val data=JSONObject(raw)
                val info=byToken[token]
                UploadRow(token,(if(data.has("download")) "↓ " else "↑ ")+data.optString("name","Archivo"),data.getLong("owner"),info?.state,
                    info?.runAttemptCount ?: 0,data.optString("source"))
            }.sortedBy { it.state!=WorkInfo.State.RUNNING }
        }.collect { rows.value=it }
    }

    fun add(uri:Uri,folder:String,owner:Long,item:LocalMedia?=null) {
        check(owner==app.td.owner && owner!=0L && app.ready.value)
        val data=json("uri" to uri.toString(),"folder" to folder,"owner" to owner)
        val token=prefix+MessageDigest.getInstance("SHA-256").digest(data.toString().toByteArray()).b64()
        if(item!=null) data.put("source",item.stamp).put("date",item.date)
        val name=app.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)
            ?.use { if(it.moveToFirst()) it.getString(0) else null } ?: "Archivo"
        check(owner==app.td.owner && app.ready.value)
        storage.put(token,data.put("manualAt",System.currentTimeMillis()).put("name",Rules.safeName(name)).toString())
        enqueue(token)
    }

    fun download(uri:Uri,file:Entry,owner:Long) {
        check(owner==app.td.owner && owner!=0L && app.ready.value)
        val token=prefix+java.util.UUID.randomUUID().toString()
        val row=json("uri" to uri.toString(),"owner" to owner,"download" to file.id,
            "uid" to file.uid,"sha" to file.hash,"name" to file.name)
        storage.put(token,row.toString())
        enqueue(token)
    }

    fun enqueue(token:String,priority:Boolean=false) {
        val row=JSONObject(requireNotNull(storage.read(token)))
        check(row.getLong("owner")==app.td.owner) { "Vuelve al destino original para reintentar." }
        val work=OneTimeWorkRequestBuilder<Upload>()
            .setInputData(workDataOf("task" to token))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag("uploads").addTag(token).build()
        if(priority && android.os.Build.VERSION.SDK_INT>=31) {
            val urgent=OneTimeWorkRequestBuilder<Upload>().setInputData(workDataOf("task" to token))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag("uploads").addTag(token).build()
            manager.enqueueUniqueWork(token,ExistingWorkPolicy.REPLACE,urgent)
        } else manager.enqueueUniqueWork(token,ExistingWorkPolicy.KEEP,work)
        changed()
    }
    fun cancel(token:String) { manager.cancelUniqueWork(token) }
    fun changed() { changes.update { it+1 } }
    fun forget(token:String) {
        storage.remove(token)
        if(token.matches(Regex("work-[a-f0-9-]{36}"))) app.cacheDir.resolve(token).deleteRecursively()
        changed()
    }
}
