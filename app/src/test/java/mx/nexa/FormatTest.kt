package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class FormatTest {
    @Test fun keysAreIndependent() {
        val a=randomKey()
        assertEquals(32,a.size)
        assertFalse(a.contentEquals(randomKey()))
    }
}
