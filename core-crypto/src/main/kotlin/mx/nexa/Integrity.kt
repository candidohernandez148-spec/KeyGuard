package mx.nexa

import java.security.MessageDigest

object Integrity {
    fun sha256(bytes:ByteArray):ByteArray=MessageDigest.getInstance("SHA-256").digest(bytes)
    fun verifyBlock(expected:ByteArray,bytes:ByteArray) {
        check(MessageDigest.isEqual(expected,sha256(bytes))) { "La copia no coincide con el original" }
    }
    fun digestHex(bytes:ByteArray)=sha256(bytes).joinToString("") { "%02x".format(it) }
}
