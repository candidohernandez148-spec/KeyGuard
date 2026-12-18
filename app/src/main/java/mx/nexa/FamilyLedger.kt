package mx.nexa

import android.content.Context
import android.database.sqlite.*
import org.json.*
import java.util.UUID

internal const val ROSTER="NF1/access"
internal const val EVENT="NF1/event"
internal fun JSONObject.device()=getJSONObject("device")
internal fun JSONObject.signer()=getString("sign")
internal fun JSONObject.user()=getLong("user")
internal fun JSONArray.objects()=List(length()) { getJSONObject(it) }

internal class FamilyCache(ctx:Context):SQLiteOpenHelper(ctx,"family.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE records(scope TEXT,id INTEGER,tag TEXT,packet BLOB,PRIMARY KEY(scope,id))")
    }
    override fun onUpgrade(db:SQLiteDatabase,old:Int,new:Int)=error("Versión de catálogo desconocida")
    fun load(scope:String):List<Record> {
        val rows=mutableListOf<Record>()
        readableDatabase.rawQuery("SELECT id,tag,packet FROM records WHERE scope=? ORDER BY id",arrayOf(scope)).use {
            while(it.moveToNext()) rows.add(Record(it.getLong(0),it.getString(1),it.getBlob(2)))
        }
        return rows
    }
    fun persist(scope:String,rows:List<Record>,reset:Boolean) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            if(reset) db.execSQL("DELETE FROM records WHERE scope=?",arrayOf(scope))
            rows.forEach {db.execSQL("INSERT OR REPLACE INTO records VALUES(?,?,?,?)",arrayOf(scope,it.id,it.tag,it.bytes))}
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
internal data class Record(val id:Long,val tag:String,val bytes:ByteArray)
internal data class SharedItem(val id:Long,val revision:Long,val author:Long,val meta:JSONObject) {
    val uid=meta.getString("uid")
    val hash=meta.getString("hash")
    val trash=meta.optLong("trash")
    val purged=meta.optBoolean("purged")
    val title=meta.getString("title")
    val video=meta.getString("mime").startsWith("video/")
}
internal class FamilyLedger(val chat:Long,val root:String,val identity:JSONObject) {
    val self=identity.device()
    val owner get()=root==self.signer()
    val scope="NF1/"+chat+"/"+FamilyKeys.fingerprint(root)
    var version=0L
    var roster=JSONObject()
    var keys=JSONObject()
    val files=linkedMapOf<String,SharedItem>()
    val activity=ArrayDeque<String>()
    val noRemoval get()=!owner && devices.any { it.signer()==self.signer() && it.optBoolean("noRemoval") }
    val writable get()=owner || devices.any { it.signer()==self.signer() && !it.optBoolean("readOnly") }
    private fun log(line:String) {
        activity.addFirst(line)
        if(activity.size>40) activity.removeLast()
    }
    fun fork():FamilyLedger {
        val copy=FamilyLedger(chat,root,identity)
        copy.version=version
        copy.roster=roster
        copy.keys=keys
        copy.files.putAll(files)
        copy.activity.addAll(activity)
        return copy
    }
    val devices get()=roster.getJSONArray("devices").objects()
    fun access(members:List<JSONObject>,rotate:Boolean):ByteArray {
        require(owner && members.size in 1..32 && members.first().signer()==root)
        val epoch=UUID.randomUUID().toString()
        val ring=JSONObject(keys.toString())
        if(rotate || ring.length()==0) ring.put(epoch,randomKey().b64())
        val current=if(rotate || version==0L) epoch else roster.getString("key")
        val seals=JSONObject()
        members.forEach {
            val key=it.signer()
            seals.put(key,FamilyKeys.wrap(it,ring.toString().toByteArray(),"$scope/$epoch/$key"))
        }
        return FamilyKeys.sign(identity,json("scope" to scope,"prev" to version,"epoch" to epoch,"key" to current,
            "devices" to JSONArray(members),"seals" to seals)).toString().toByteArray()
    }
    fun event(data:JSONObject):ByteArray {
        check(writable) { "Este dispositivo solo puede consultar la biblioteca" }
        val key=keys.getString(roster.getString("key")).bytes()
        val public=self.signer()
        val encrypted=FamilyKeys.cipher(key,data.toString().toByteArray(),"$scope/$version/$public")
        return FamilyKeys.sign(identity,json("scope" to scope,"version" to version,"sign" to public,
            "data" to encrypted.b64())).toString().toByteArray()
    }
    fun replay(records:List<Record>) {
        val initial=version
        val valid=mutableMapOf<Long,JSONObject>()
        if(initial>0L) valid[initial]=roster
        for(r in records) if(r.tag==ROSTER) {
            val packet=runCatching { JSONObject(r.bytes.decodeToString()) }.getOrNull() ?: continue
            val body=runCatching {FamilyKeys.verify(packet,root)}.getOrNull() ?: continue
            if(body.optString("scope")!=scope) continue
            if(body.getLong("prev")!=version) {
                if(valid.values.any { it.getString("epoch")==body.getString("epoch") }) continue
                error("Historial de permisos incompleto. Reconstruye el catálogo.")
            }
            valid[r.id]=body
            version=r.id
            roster=body
        }
        check(version>0) { "No se encontró la biblioteca. Verifica el código del propietario." }
        val public=self.signer()
        check(devices.any { it.signer()==public && it.user()==self.user() }) { "Dispositivo pendiente de aprobación o retirado" }
        val box=roster.getJSONObject("seals").getString(public)
        keys=JSONObject(FamilyKeys.unwrap(identity,box,"$scope/"+roster.getString("epoch")+"/"+public).decodeToString())
        var active=initial
        for(r in records) {
            // Access must be checked first, but activity follows Telegram message order.
            if(r.id in valid) {
                val before=valid[active]?.getJSONArray("devices")?.objects().orEmpty()
                val after=valid.getValue(r.id).getJSONArray("devices").objects()
                after.filter { d->before.none { it.signer()==d.signer() } }.forEach { log("Dispositivo vinculado · "+it.user()) }
                before.filter { d->after.none { it.signer()==d.signer() } }.forEach { log("Acceso retirado · "+it.user()) }
                after.filter { d->before.any { it.signer()==d.signer() && it.optBoolean("readOnly")!=d.optBoolean("readOnly") } }
                    .forEach { log("Permiso actualizado · "+it.user()) }
                active=r.id
                continue
            }
            if(r.tag!=EVENT || active==0L) continue
            val packet=runCatching { JSONObject(r.bytes.decodeToString()) }.getOrNull() ?: continue
            val body=runCatching {FamilyKeys.inspect(packet)}.getOrNull() ?: continue
            if(body.optString("scope")!=scope || body.optLong("version")!=active) continue
            val access=valid.getValue(active)
            val author=access.getJSONArray("devices").objects().firstOrNull { it.signer()==body.optString("sign") } ?: continue
            if(author.optBoolean("readOnly") || runCatching {FamilyKeys.verify(packet,author.signer())}.isFailure) continue
            val bytes=FamilyKeys.cipher(keys.getString(access.getString("key")).bytes(),body.getString("data").bytes(),
                "$scope/$active/"+author.signer(),true)
            val event=JSONObject(bytes.decodeToString())
            apply(r.id,author,event)
            val item=files[event.optString("uid")]
            if(item?.revision==r.id) {
                val verb=when {item.purged->"Eliminación";item.trash>0->"Papelera";item.id==r.id->"Respaldo";else->"Restauración"}
                log("$verb · "+author.user()+" · "+item.title.take(60))
            }
        }
    }
    fun apply(id:Long,author:JSONObject,data:JSONObject) {
        if(author.optBoolean("readOnly")) return
        val uid=data.getString("uid")
        val old=files[uid]
        if(data.getString("op")=="add") {
            if(old==null) files[uid]=SharedItem(id,id,author.user(),data.put("origin",FamilyKeys.fingerprint(author.signer())).put("favorite",false))
            return
        }
        if(old==null || old.purged) return
        if(data.optString("op")=="favorite") {
            if(old.trash==0L) files[uid]=old.copy(meta=JSONObject(old.meta.toString()).put("favorite",data.getBoolean("value")))
            return
        }
        if(data.optString("op") !in setOf("trash","purge")) return
        if(old.revision!=data.getLong("prev") || !FamilyPolicy.mayRemove(author.signer()==root,true,
            author.user()==old.author,author.optBoolean("noRemoval"))) return
        if(old.purged) return
        if(data.optString("op")=="purge") {
            if(author.signer()==root && old.trash>0) {
                files[uid]=old.copy(revision=id,meta=JSONObject(old.meta.toString()).put("purged",true))
            }
            return
        }
        if(data.optString("op")!="trash") return
        val trash=data.getLong("trash")
        if(trash==0L && old.trash==0L || trash>0 && old.trash>0) return
        files[uid]=old.copy(revision=id,meta=JSONObject(old.meta.toString()).put("trash",trash))
    }
}
