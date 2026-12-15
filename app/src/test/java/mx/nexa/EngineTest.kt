package mx.nexa

import org.junit.*
import org.junit.Assert.*
import java.security.MessageDigest

class EngineTest {
    @Before fun hostLibrary() {
        Assume.assumeTrue(System.getenv("NEXA_HOST_TESTS")=="1")
    }
    @Test fun restoresOrderedChunksAndRejectsSubstitution() {
        val key=randomKey()
        val source=List(3) { n-> ByteArray(512*1024+n) { (it+n).toByte() } }
        fun aad(i:Int)=Rules.part("upload-1",i).toByteArray()
        val blocks=source.mapIndexed { i,bytes-> Engine.transform(key,bytes,aad(i),false) }
        val sha=MessageDigest.getInstance("SHA-256")
        source.forEach { sha.update(it) }
        val digest=sha.digest()
        blocks.forEachIndexed { i,block->sha.update(Engine.transform(key,block,aad(i),true)) }
        assertArrayEquals(digest,sha.digest())
        assertThrows(SecurityException::class.java) { Engine.transform(key,blocks[1],aad(0),true) }
        assertThrows(SecurityException::class.java) { Engine.transform(randomKey(),blocks[0],aad(0),true) }
        assertThrows(SecurityException::class.java) { Engine.transform(key,blocks[0].copyOf(8),aad(0),true) }
    }
    @Test fun samePlaintextUsesNewNonce() {
        val key=randomKey()
        val data=ByteArray(64)
        val ctx="NX1/index".toByteArray()
        val a=Engine.transform(key,data,ctx,false)
        val b=Engine.transform(key,data,ctx,false)
        assertFalse(a.contentEquals(b))
    }
}
