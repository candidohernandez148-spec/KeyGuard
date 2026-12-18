package mx.nexa

import android.content.Context
import android.net.Uri
import androidx.room.Room
import java.io.*
import java.security.MessageDigest
import org.json.JSONObject

class EncryptedIndex(private val context:Context,private val store:Secure) {
    private val db by lazy { Room.databaseBuilder(context,IndexDb::class.java,"nexa.db").build() }
    private val dao get()=db.records()
    private fun scope(account:Long,chat:Long,key:ByteArray):String=
        MessageDigest.getInstance("SHA-256").digest(key+"index/v1/$account/$chat".toByteArray()).b64()
    private fun decode(row:IndexDb.Record,key:ByteArray):Entry {
        val plain=Engine.transform(key,row.payload,"${row.scope}/${row.number}".toByteArray(),true)
        return Entry(row.number,JSONObject(plain.decodeToString()))
    }
    private fun encode(s:String,e:Entry,key:ByteArray)=IndexDb.Record(s,e.id,
        Engine.transform(key,e.meta.toString().toByteArray(),"$s/${e.id}".toByteArray(),false))

    private fun decodedPages(scope:String,decode:(IndexDb.Record)->Entry?):List<Entry> {
        return db.runInTransaction(java.util.concurrent.Callable {
            IndexPages.read({cursor->dao.page(scope,cursor,IndexPages.size)},{it.number},decode)
        })
    }
    fun read(account:Long,chat:Long,key:ByteArray):List<Entry> {
        val s=scope(account,chat,key)
        val legacy="index-$chat"
        val previous=store.read(legacy)
        if(previous!=null) {
            val map=JSONObject(previous)
            val old=map.keys().asSequence().map { Entry(it.toLong(),map.getJSONObject(it)) }.toList()
            db.runInTransaction(Runnable {
                val existing=dao.load(s).map { it.number }.toHashSet()
                for(e in old) if(e.id !in existing) dao.write(encode(s,e,key))
                val result=dao.load(s).associate { it.number to decode(it,key) }
                check(old.all { result[it.id]?.meta?.toString()==it.meta.toString() }) { "Índice anterior conservado. Verifica la migración." }
            })
            store.remove(legacy)
        }
        var damaged=false
        val result=decodedPages(s) { row ->
            try { decode(row,key) } catch(_:SecurityException) {damaged=true;null}
            catch(_:org.json.JSONException) {damaged=true;null}
            catch(_:IllegalArgumentException) {damaged=true;null}
        }
        if(damaged) store.put("rebuild-$account-$chat","yes")
        return result
    }

    // Staged rows never appear in the live index. Reuse only after matching the current Telegram revision.
    private fun stage(account:Long,chat:Long,key:ByteArray)="scan/"+scope(account,chat,key)
    fun staged(account:Long,chat:Long,key:ByteArray):Map<Long,Entry> =
        decodedPages(stage(account,chat,key)) { row ->
            try { decode(row,key) }
            catch(_:SecurityException) { null }
            catch(_:IllegalArgumentException) { null }
            catch(_:org.json.JSONException) { null }
        }.associateBy { it.id }

    fun checkpoint(account:Long,chat:Long,key:ByteArray,rows:Collection<Entry>) {
        if(rows.isEmpty()) return
        val s=stage(account,chat,key)
        db.runInTransaction(Runnable { for(e in rows) dao.write(encode(s,e,key)) })
    }
    fun finishScan(account:Long,chat:Long,key:ByteArray)=dao.clearScope(stage(account,chat,key))

    fun persist(account:Long,chat:Long,key:ByteArray,old:List<Entry>,next:List<Entry>) {
        val s=scope(account,chat,key)
        val before=old.associateBy { it.id }
        val keep=next.map { it.id }.toHashSet()
        check(keep.size==next.size)
        db.runInTransaction(Runnable {
            for(e in next) if(before[e.id]!==e) dao.write(encode(s,e,key))
            for(id in before.keys) if(id !in keep) dao.remove(s,id)
        })
    }

    // The random export id and authenticated positions prevent mixing or truncating records.
    fun export(uri:Uri,account:Long,chat:Long,key:ByteArray,files:List<Entry>) {
        val salt=randomKey()
        val tag="NXI1/${scope(account,chat,key)}/${salt.b64()}"
        DataOutputStream(requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).buffered()).use { out ->
            out.writeUTF("NXI1")
            out.write(salt)
            val sorted=files.sortedByDescending { it.id }
            out.writeInt(sorted.size)
            fun frame(n:Int,plain:ByteArray) {
                val data=Engine.transform(key,plain,"$tag/${sorted.size}/$n".toByteArray(),false)
                out.writeInt(data.size)
                out.write(data)
            }
            frame(-1,"OK".toByteArray())
            sorted.forEachIndexed { n,e -> frame(n,json("id" to e.id,"entry" to e.meta).toString().toByteArray()) }
        }
    }

    fun restore(uri:Uri,account:Long,chat:Long,key:ByteArray):List<Entry> =
        DataInputStream(requireNotNull(context.contentResolver.openInputStream(uri)).buffered()).use { input ->
            require(input.readUTF()=="NXI1") { "Formato de índice desconocido" }
            val salt=ByteArray(32).also { input.readFully(it) }
            val tag="NXI1/${scope(account,chat,key)}/${salt.b64()}"
            val count=input.readInt()
            require(count in 0..500000)
            fun frame(n:Int):String {
                val size=input.readInt()
                require(size in 29..16777245)
                val bytes=ByteArray(size).also { input.readFully(it) }
                return Engine.transform(key,bytes,"$tag/$count/$n".toByteArray(),true).decodeToString()
            }
            require(frame(-1)=="OK")
            List(count) { i ->
                val item=JSONObject(frame(i))
                Entry(item.getLong("id"),item.getJSONObject("entry"))
            }.also { require(input.read()==-1) }
        }
    fun erase() { db.clearAllTables() }
}
