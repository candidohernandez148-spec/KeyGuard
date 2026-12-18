package mx.nexa

import android.content.*
import android.net.Uri
import android.provider.DocumentsContract as Docs
import androidx.paging.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.util.UUID

class CloudPages(private val rows:List<Entry>):PagingSource<Int,Entry>() {
    override fun getRefreshKey(state:PagingState<Int,Entry>):Int?=null
    override suspend fun load(params:LoadParams<Int>):LoadResult<Int,Entry> {
        val from=(params.key ?: 0).coerceIn(0,rows.size)
        val end=minOf(rows.size,from+params.loadSize)
        return LoadResult.Page(rows.subList(from,end),null,if(end<rows.size) end else null)
    }
}

fun Vault.scopeName(label:String)="$label-${td.saved}-${td.owner}"
fun Vault.history(kind:String,e:Entry) {
    if(e.privateItem) return
    runCatching {
        val k=scopeName("recent")
        val rows=JSONArray(store.read(k) ?: "[]")
        rows.put(json("at" to System.currentTimeMillis(),"type" to kind,"uid" to e.uid))
        while(rows.length()>60) rows.remove(0)
        store.put(k,rows.toString())
    }
}
fun Vault.recent():List<String> {
    val rows=JSONArray(store.read(scopeName("recent")) ?: "[]")
    val names=entries.value.filter { !it.privateItem && it.trashed==0L }.associate { it.uid to it.name }
    val fmt=java.text.SimpleDateFormat("dd MMM HH:mm",java.util.Locale.forLanguageTag("es-MX"))
    return (0 until rows.length()).reversed().mapNotNull { i->
        val row=rows.getJSONObject(i)
        val name=names[row.getString("uid")] ?: return@mapNotNull null
        fmt.format(java.util.Date(row.getLong("at")))+" · "+row.getString("type")+" · "+name
    }
}

// Keep the immutable selection separate from the small, frequently updated cursor.
fun Vault.resumeKey()=scopeName("restore-v2")
fun Vault.forgetRestore() {
    store.remove(resumeKey())
    store.remove(resumeKey()+"-selection")
}
suspend fun Vault.restoreCopies(tree:Uri,chat:Long,requested:List<Entry>) {
    check(chat==td.owner && requested.isNotEmpty() && store.read(resumeKey())==null)
    val cr=ctx.contentResolver
    cr.takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    val root=Docs.buildDocumentUriUsingTree(tree,Docs.getTreeDocumentId(tree))
    val target=requireNotNull(Docs.createDocument(cr,root,Docs.Document.MIME_TYPE_DIR,"NexaDrive-"+System.currentTimeMillis()))
    val plan=JSONArray()
    requested.forEach { e -> require(!e.privateItem && e.trashed==0L);plan.put(json("id" to e.id,"uid" to e.uid,"hash" to e.hash)) }
    store.put(resumeKey()+"-selection",plan.toString())
    store.put(resumeKey(),json("dir" to target.toString(),"next" to 0,"folders" to JSONObject()).toString())
    resumeCopies()
}
suspend fun Vault.resumeCopies() {
    val k=resumeKey()
    val state=JSONObject(requireNotNull(store.read(k)))
    val plan=JSONArray(requireNotNull(store.read(k+"-selection")))
    val lookup=entries.value.associateBy {it.id}
    val root=Uri.parse(state.getString("dir"))
    val dirs=state.getJSONObject("folders")
    val cr=ctx.contentResolver
    for(i in state.getInt("next") until plan.length()) {
        currentCoroutineContext().ensureActive()
        check(k==resumeKey())
        val item=plan.getJSONObject(i)
        val e=lookup[item.getLong("id")]
        check(e!=null && e.uid==item.getString("uid") && e.hash==item.getString("hash") && !e.privateItem && e.trashed==0L) { "Cambió la biblioteca. Revisa el lote antes de iniciar otro." }
        report.value="Restauración · ${i+1} de ${plan.length()}"
        if(!dirs.has(e.folder)) {
            val folder=requireNotNull(Docs.createDocument(cr,root,Docs.Document.MIME_TYPE_DIR,Rules.safeName(e.folder.ifBlank {"General"})))
            dirs.put(e.folder,folder.toString())
            store.put(k,state.toString())
        }
        if(!state.has("token")) {
            state.put("token","work-"+UUID.randomUUID())
            store.put(k,state.toString())
        }
        val token=state.getString("token")
        require(token.matches(Regex("work-[a-f0-9-]{36}")))
        val previous=state.optString("output").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
        if(previous==null || runCatching { ctx.hashLocal(previous) }.getOrNull()!=e.hash) {
            val uri=requireNotNull(Docs.createDocument(cr,Uri.parse(dirs.getString(e.folder)),e.mime,Rules.safeName(e.name)))
            state.put("output",uri.toString())
            store.put(k,state.toString())
            download(e,uri,token)
            check(ctx.hashLocal(uri)==e.hash) { "No se pudo verificar el archivo recuperado." }
        }
        state.remove("output")
        state.remove("token")
        state.put("next",i+1)
        store.put(k,state.toString())
        File(ctx.cacheDir,token).deleteRecursively()
    }
    forgetRestore()
    report.value="Restauración completa · ${plan.length()} archivos"
}

private val options=listOf("autoplay","save-data","camera-kind","interval","backup-hour","backup-minute","charging","wifi","limit-cache","limit-mobile","lanes","dedup","trash-days","reconnect","limit-all","timeout")
fun Vault.settings(uri:Uri,restore:Boolean) {
    val key=requireNotNull(store.read("key")).bytes()
    val aad="NexaDrive/settings/1".toByteArray()
    val cr=ctx.contentResolver
    if(!restore) {
        val obj=JSONObject()
        for(k in options) store.read(k)?.let {obj.put(k,it)}
        requireNotNull(cr.openOutputStream(uri,"wt")).use { it.write(Engine.transform(key,obj.toString().toByteArray(),aad,false)) }
    } else {
        val data=requireNotNull(cr.openInputStream(uri)).use { src ->
            val buf=ByteArray(65537)
            var n=0
            while(n<buf.size) {
                val count=src.read(buf,n,buf.size-n)
                if(count<0) break
                n+=count
            }
            require(n in 1..65536)
            buf.copyOf(n)
        }
        val obj=JSONObject(Engine.transform(key,data,aad,true).decodeToString())
        for(k in options) if(obj.has(k)) store.put(k,obj.getString(k))
    }
}
