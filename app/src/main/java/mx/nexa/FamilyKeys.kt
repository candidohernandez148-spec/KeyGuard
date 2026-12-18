package mx.nexa

import com.google.crypto.tink.*
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.hybrid.HpkeParameters
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.*
import java.security.spec.*
import javax.crypto.Cipher
import javax.crypto.spec.*

internal object FamilyKeys {
    init { HybridConfig.register() }
    fun hash(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
    fun fingerprint(publicKey:String)=hash(publicKey.bytes()).take(10).joinToString(""){"%02X".format(it)}.chunked(4).joinToString("-")
    private fun packed(key:KeysetHandle):String {
        val out=ByteArrayOutputStream()
        CleartextKeysetHandle.write(key,BinaryKeysetWriter.withOutputStream(out))
        return out.toByteArray().b64()
    }
    fun create(user:Long):JSONObject {
        val pair=KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val params=HpkeParameters.builder()
            .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
            .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
            .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
            .setVariant(HpkeParameters.Variant.TINK).build()
        val hybrid=KeysetHandle.generateNew(params)
        val device=json("user" to user,"sign" to pair.public.encoded.b64(),"box" to packed(hybrid.getPublicKeysetHandle()))
        return json("device" to device,"private" to pair.private.encoded.b64(),"secret" to packed(hybrid))
    }
    fun wrap(recipient:JSONObject,secret:ByteArray,context:String):String {
        val handle=KeysetHandle.readNoSecret(recipient.getString("box").bytes())
        return handle.getPrimitive(HybridEncrypt::class.java).encrypt(secret,context.toByteArray()).b64()
    }
    fun unwrap(identity:JSONObject,box:String,context:String):ByteArray {
        val handle=CleartextKeysetHandle.read(BinaryKeysetReader.withBytes(identity.getString("secret").bytes()))
        return handle.getPrimitive(HybridDecrypt::class.java).decrypt(box.bytes(),context.toByteArray())
    }
    fun sign(identity:JSONObject,body:JSONObject):JSONObject {
        val bytes=body.toString().toByteArray()
        val signer=Signature.getInstance("SHA256withECDSA")
        signer.initSign(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(identity.getString("private").bytes())))
        signer.update(bytes)
        return json("body" to bytes.b64(),"sig" to signer.sign().b64())
    }
    fun inspect(packet:JSONObject)=JSONObject(packet.getString("body").bytes().decodeToString())
    fun verify(packet:JSONObject,publicKey:String):JSONObject {
        val verifier=Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKey.bytes())))
        verifier.update(packet.getString("body").bytes())
        require(verifier.verify(packet.getString("sig").bytes())) { "Firma de dispositivo inválida" }
        return inspect(packet)
    }
    fun cipher(key:ByteArray,data:ByteArray,aad:String,read:Boolean=false):ByteArray {
        require(key.size==32)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        val spec=SecretKeySpec(key,"AES")
        if(read) {
            require(data.size>=28)
            cipher.init(Cipher.DECRYPT_MODE,spec,GCMParameterSpec(128,data,0,12))
        } else cipher.init(Cipher.ENCRYPT_MODE,spec)
        cipher.updateAAD(aad.toByteArray())
        return if(read) cipher.doFinal(data,12,data.size-12) else cipher.iv+cipher.doFinal(data)
    }
}
