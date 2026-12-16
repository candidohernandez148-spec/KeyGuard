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

suspend fun Vault.restoreCopies(tree:Uri,chat:Long,requested:List<Entry>) {
    check(chat==td.owner && requested.isNotEmpty())
    val cr=ctx.contentResolver
    val root=Docs.buildDocumentUriUsingTree(tree,Docs.getTreeDocumentId(tree))
    fun create(parent:Uri,mime:String,name:String)=requireNotNull(Docs.createDocument(cr,parent,mime,name))
    val dir=Docs.Document.MIME_TYPE_DIR
    val target=create(root,dir,"NexaDrive-"+System.currentTimeMillis())
    val folders=mutableMapOf<String,Uri>()
    var done=0
    for(e in requested) {
        currentCoroutineContext().ensureActive()
        check(chat==td.owner && !e.privateItem && e.trashed==0L)
        val active=entries.value.firstOrNull { it.id==e.id && it.uid==e.uid && it.hash==e.hash }
        check(active!=null && !active.privateItem && active.trashed==0L)
        val parent=folders.getOrPut(e.folder) { create(target,dir,Rules.safeName(e.folder.ifBlank { "General" })) }
        val token="work-"+UUID.randomUUID()
        try {
            report.value="Restaurando ${done+1} de ${requested.size}"
            val uri=create(parent,e.mime,Rules.safeName(e.name))
            download(e,uri,token)
            done++
        } finally { File(ctx.cacheDir,token).deleteRecursively() }
    }
    report.value="Restauración completa · $done archivos"
}

private val options=listOf("interval","backup-hour","backup-minute","charging","wifi","limit-cache","limit-mobile","lanes","dedup","trash-days","reconnect","limit-all","timeout")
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
