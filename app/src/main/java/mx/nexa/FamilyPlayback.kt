package mx.nexa

import android.media.MediaDataSource
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.util.UUID

// Read just the requested 4 MiB part. Check membership and the active item before returning bytes.
internal class FamilySource(private val family:FamilyLibrary,private val item:SharedItem):MediaDataSource() {
    private val context=family.view.value
    private val channel=FamilyChannel(family.app,context.account,context.chat)
    private val key=item.meta.getString("key").bytes()
    private val ids=item.meta.getJSONArray("parts")
    private val scope="NF1/"+context.chat+"/"+context.fingerprint
    private val running=Job()
    private var last=-1
    private var buffer=ByteArray(0)
    override fun getSize()=item.meta.getLong("size")
    private fun guard() {
        val state=family.view.value
        if(!running.isActive || !state.ready || state.account!=context.account || state.chat!=context.chat ||
            state.fingerprint!=context.fingerprint || family.account!=state.account ||
            (state!==context && state.items.none {it.uid==item.uid && it.hash==item.hash && it.trash==0L}))
            throw IOException("El acceso a este video cambió")
    }
    @Synchronized override fun readAt(position:Long,target:ByteArray,offset:Int,size:Int):Int {
        if(position<0 || position>=getSize()) return -1
        if(size==0) return 0
        guard()
        val index=(position/PIECE).toInt()
        val start=(position%PIECE).toInt()
        if(index!=last) {
            try {
                val tag=part(item.uid,index)
                buffer=runBlocking(Dispatchers.IO+running) {
                    withTimeout(90000) {
                        val begin=android.os.SystemClock.elapsedRealtime()
                        val bytes=channel.read(ids.getLong(index),tag)
                        val plain=FamilyKeys.cipher(key,bytes,scope+tag,true)
                        check(plain.size.toLong()==minOf(PIECE.toLong(),getSize()-index.toLong()*PIECE))
                        family.app.vault.blocks.throttle(plain.size.toLong(),begin)
                        plain
                    }
                }
                last=index
            } catch(e:Exception){throw IOException("Bloque de video no disponible",e)}
        }
        guard()
        val n=minOf(size,buffer.size-start)
        if(n<=0) throw IOException("Bloque incompleto")
        buffer.copyInto(target,offset,start,start+n)
        return n
    }
    override fun close(){running.cancel()}
}

internal fun FamilyLibrary.copyOut(item:SharedItem,output:Uri?) {
    val current=view.value
    launch {
        check(current.account==account && activeChannel()==current.chat)
        val dir=File(File(app.cacheDir,"sharing"),UUID.randomUUID().toString()).apply {check(mkdirs())}
        var shared=false
        try {
            val temp=File(dir,Rules.safeName(item.title))
            fetch(item,temp)
            if(output==null) {
                val uri=FileProvider.getUriForFile(app,app.packageName+".updates",temp)
                val intent=Intent(Intent.ACTION_SEND).setType(item.meta.getString("mime")).putExtra(Intent.EXTRA_STREAM,uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                withContext(Dispatchers.Main) {
                    app.startActivity(Intent.createChooser(intent,"Compartir copia").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                shared=true
                app.scope.launch { delay(600000);dir.deleteRecursively() }
            } else temp.inputStream().use {src->requireNotNull(app.contentResolver.openOutputStream(output,"wt")).use {dst->src.copyTo(dst)}}
            status.value="Copia verificada"
        } finally { if(!shared) dir.deleteRecursively() }
    }
}
