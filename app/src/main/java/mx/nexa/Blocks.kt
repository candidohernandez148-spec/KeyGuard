package mx.nexa

import android.content.Context
import android.media.MediaDataSource
import android.net.ConnectivityManager
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import java.io.IOException

class Blocks(val context:Context,val store:Secure) {
    private val folder=File(context.cacheDir,"nx-blocks")
    val metered get()=context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
    @Volatile private var slowUntil=0L
    @Volatile private var recentRate=0L
    val lanes get()=if(android.os.SystemClock.elapsedRealtime()<slowUntil || store.read("lanes")=="1") 1 else SyncPolicy.lanes(metered,(Runtime.getRuntime().maxMemory()/1048576).toInt(),recentRate)
    fun size()=folder.listFiles()?.sumOf { it.length() } ?: 0L
    @Synchronized fun trim(limit:Long=0) {
        var total=size()
        for(file in folder.listFiles().orEmpty().sortedBy { it.lastModified() }) {
            if(total<=limit) break
            val n=file.length()
            if(file.delete()) total-=n
        }
    }
    fun file(chat:Long,id:Long,tag:String):File {
        val name=MessageDigest.getInstance("SHA-256").digest("$chat/$id/$tag".toByteArray()).b64().replace('/','_')
        return File(folder,name)
    }
    @Synchronized fun remember(file:File,data:ByteArray) {
        val ceiling=(store.read("limit-cache")?.toLongOrNull() ?: 128L)*1048576
        val cap=minOf(ceiling,context.cacheDir.usableSpace/16)
        if(cap<data.size) return
        folder.mkdirs()
        trim(minOf(cap-data.size,(folder.usableSpace-67108864L).coerceAtLeast(0L)))
        if(folder.usableSpace<67108864L+data.size) return
        val temp=File.createTempFile("nx-",".part",folder)
        try { temp.writeBytes(data);temp.renameTo(file) } finally { temp.delete() }
    }
    suspend fun throttle(bytes:Long,start:Long) {
        val elapsed=android.os.SystemClock.elapsedRealtime()-start
        if(bytes>262144 && elapsed>0) {
            val measured=TransferTools.rate(bytes,elapsed)
            recentRate=if(recentRate==0L) measured else (recentRate*3+measured)/4
        }
        if(bytes>262144 && elapsed>2000 && bytes*1000/elapsed<524288) slowUntil=android.os.SystemClock.elapsedRealtime()+60000
        val global=store.read("limit-all")?.toIntOrNull() ?: 0
        val mobile=if(metered) store.read("limit-mobile")?.toIntOrNull() ?: 0 else 0
        val limit=listOf(global,mobile).filter { it>0 }.minOrNull() ?: return
        delay(TransferTools.delayMs(bytes,limit,android.os.SystemClock.elapsedRealtime()-start))
    }
}

// MediaPlayer seeks directly to authenticated blocks; decrypted video never needs a disk file.
class VaultSource(private val vault:Vault,private val entry:Entry):MediaDataSource() {
    private val active=Job()
    private var last=-1L
    private var buffer=ByteArray(0)
    private val owner=vault.td.owner
    override fun getSize()=entry.size
    @Synchronized override fun readAt(position:Long,target:ByteArray,offset:Int,size:Int):Int {
        if(position<0 || position>=entry.size) return -1
        if(size==0) return 0
        val part=position/entry.chunk
        val inside=(position%entry.chunk).toInt()
        if(owner!=vault.td.owner || !active.isActive) throw IOException("Sesión cerrada")
        if(part!=last) {
            try {
                buffer=runBlocking(Dispatchers.IO+active) {
                    withTimeout(90000) {
                        if(last<0) vault.validate(entry)
                        vault.block(entry,part.toInt(),false)
                    }
                }
                last=part
            } catch(e:Exception) { throw IOException("No se pudo verificar el video",e) }
        }
        val n=minOf(size,buffer.size-inside)
        if(n<=0) throw IOException("Bloque incompleto")
        buffer.copyInto(target,offset,inside,inside+n)
        return n
    }
    override fun close() { active.cancel() }
}
