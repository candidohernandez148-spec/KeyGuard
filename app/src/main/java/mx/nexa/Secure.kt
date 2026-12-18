package mx.nexa

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

fun ByteArray.b64() = Base64.encodeToString(this, Base64.NO_WRAP)
fun String.bytes() = Base64.decode(this, Base64.DEFAULT)
fun randomKey() = ByteArray(32).also { SecureRandom().nextBytes(it) }
fun json(vararg args: Pair<String,Any>) = JSONObject().apply { args.forEach { put(it.first,it.second) } }
object Engine {
    init { System.loadLibrary("nexa") }
    external fun paper(pixels:IntArray)
    external fun transform(key:ByteArray, data:ByteArray, aad:ByteArray, decode:Boolean):ByteArray
}
class Secure(ctx:Context) {
    private val prefs=ctx.getSharedPreferences("private",Context.MODE_PRIVATE)
    private val key by lazy {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("nexa",null) as? SecretKey) ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("nexa",PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    private fun encrypt(name:String,value:String):String {
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key)
        c.updateAAD(name.toByteArray())
        return (c.iv+c.doFinal(value.toByteArray())).b64()
    }
    @Synchronized fun put(name:String,value:String) {
        check(prefs.edit().putString(name,encrypt(name,value)).commit())
    }
    @Synchronized internal fun commitChanges(values:Map<String,String>,remove:Set<String>) {
        require(values.keys.none {it in remove})
        val edit=prefs.edit()
        values.forEach { (name,value)-> edit.putString(name,encrypt(name,value)) }
        remove.forEach {edit.remove(it)}
        check(edit.commit()) { "No se pudieron guardar los cambios." }
    }
    @Synchronized fun read(name:String):String? {
        val data=prefs.getString(name,null)?.bytes() ?: return null
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,data,0,12))
        c.updateAAD(name.toByteArray())
        return c.doFinal(data,12,data.size-12).decodeToString()
    }
    @Synchronized fun keys(prefix:String)=prefs.all.keys.filter { it.startsWith(prefix) }
    @Synchronized fun remove(name:String) { check(prefs.edit().remove(name).commit()) }
    @Synchronized fun clearSession() {
        val edit=prefs.edit()
        prefs.all.keys.filterNot { it.startsWith(AccountLink.PREFIX) || it.startsWith("family-v1-") || it.startsWith("family-used-") }.forEach {edit.remove(it)}
        check(edit.commit())
    }
    fun clear() { check(prefs.edit().clear().commit()) }
}
