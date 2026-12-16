package mx.nexa

import android.content.Context
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// Only open this record after TDLib has identified the signed-in account.
class AccountLink(private val store:Secure,private val td:Telegram) {
    companion object {
        const val TAG="NexaDriveRecoveryV1"
        const val PREFIX="linked-account/"
    }
    private fun checkAccount(id:Long) {
        check(id>0 && td.saved==id && td.owner!=0L && td.stage.value=="Listo") { "Cambió la sesión de Telegram." }
    }
    private fun context(id:Long,api:Int)="$TAG/$id/$api".toByteArray()
    private fun material(id:Long):Pair<ByteArray,ByteArray> {
        checkAccount(id)
        val config=JSONObject(requireNotNull(store.read("config")))
        val aad=context(id,config.getInt("id"))
        val hash=config.getString("hash").trim().lowercase()
        require(hash.matches(Regex("[a-f0-9]{32}")))
        val mac=Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(hash.toByteArray(),"HmacSHA256"))
        return mac.doFinal(aad) to aad
    }
    fun profile(id:Long):JSONObject {
        checkAccount(id)
        val key=requireNotNull(store.read("key"))
        require(key.bytes().size==32 && store.read("key-account")==id.toString())
        val channels=JSONObject(store.read("channels-$id") ?: "{}")
        val groups=JSONObject()
        channels.keys().forEach { chat->store.read("group-$id-$chat")?.let { groups.put(chat,it) } }
        return json("account" to id,"key" to key,"active" to td.owner,"channels" to channels,"groups" to groups)
    }
    @Synchronized fun remember(id:Long) {
        val data=profile(id)
        store.put(PREFIX+id,data.toString())
    }
    fun forget(id:Long) { store.remove(PREFIX+id) }
    private fun validate(data:JSONObject,id:Long):JSONObject {
        checkAccount(id)
        require(data.getLong("account")==id && data.getString("key").bytes().size==32)
        val channels=data.getJSONObject("channels")
        val active=data.getLong("active")
        require(active==id || active<0)
        channels.keys().forEach { require(it.toLong()<0) }
        return data
    }
    fun local(id:Long):JSONObject? {
        checkAccount(id)
        return store.read(PREFIX+id)?.let {validate(JSONObject(it),id)}
    }
    fun seal(id:Long):ByteArray {
        val (secret,aad)=material(id)
        return Engine.transform(secret,profile(id).toString().toByteArray(),aad,false)
    }
    fun unseal(id:Long,bytes:ByteArray):JSONObject {
        val (secret,aad)=material(id)
        return validate(JSONObject(Engine.transform(secret,bytes,aad,true).decodeToString()),id)
    }
    suspend fun publish(ctx:Context,id:Long) {
        val msg=td.call(obj("getChat","chat_id" to id))
        check(msg.getLong("id")==id && msg.optInt("message_auto_delete_time")==0) { "Desactiva el borrado automático en Mensajes guardados." }
        val data=seal(id)
        val file=File.createTempFile("nx-link-",".bin",ctx.cacheDir)
        try {
            file.writeBytes(data)
            checkAccount(id)
            val number=td.send(file,TAG,chat=id)
            checkAccount(id)
            val saved=td.call(obj("getMessage","chat_id" to id,"message_id" to number))
            val decoded=unseal(id,td.read(saved,TAG))
            check(decoded.getString("key")==store.read("key") && decoded.getLong("active")==td.owner)
            store.put("link-verified-$id",System.currentTimeMillis().toString())
        } finally { file.delete() }
    }
    suspend fun find(id:Long):JSONObject? {
        checkAccount(id)
        val search=td.call(obj("searchChatMessages","chat_id" to id,"query" to TAG,
            "from_message_id" to 0L,"offset" to 0,"limit" to 50))
        val rows=search.getJSONArray("messages")
        var found=false
        for(i in 0 until rows.length()) {
            val m=rows.getJSONObject(i)
            if(m.optLong("chat_id")!=id || m.optJSONObject("sender_id")?.optLong("user_id")!=id ||
                !m.isNull("forward_info") || m.optJSONObject("content")?.optJSONObject("caption")?.optString("text")!=TAG) continue
            found=true
            try {return unseal(id,td.read(m,TAG))}
            catch(e:CancellationException) {throw e}
            catch(_:SecurityException) {continue}
            catch(_:IllegalArgumentException) {continue}
            catch(_:MessageMissing) {continue}
        }
        check(!found) { "Se encontró una vinculación que no se pudo abrir. Revisa tu API original o usa tu clave." }
        return null
    }
    fun activate(id:Long,key:String) {
        checkAccount(id)
        require(key.bytes().size==32)
        store.put("key-account",id.toString())
        store.put("key",key)
    }
    suspend fun apply(data:JSONObject,id:Long) {
        validate(data,id)
        val channels=data.getJSONObject("channels")
        val groups=data.getJSONObject("groups")
        val active=data.getLong("active")
        val dest=if(active==id) Destination(id,"Mensajes guardados") else try {
            withTimeout(20000) {td.channel(active,groups.optString(active.toString()).toLongOrNull())}
        } catch(e:Exception) {
            if(e is CancellationException && e !is TimeoutCancellationException) throw e
            td.error.value="El canal anterior no está disponible. Revisa los destinos en Ajustes."
            Destination(id,"Mensajes guardados")
        }
        checkAccount(id)
        channels.keys().forEach { chat->groups.optString(chat).toLongOrNull()?.let {store.put("group-$id-$chat",it.toString())} }
        store.put("channels-$id",channels.toString())
        store.put("destination-$id",dest.id.toString())
        td.owner=dest.id
        td.location.value=dest.name
        activate(id,data.getString("key"))
        remember(id)
    }
}
