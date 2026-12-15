package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun requiresValidApiPair() {
        assertTrue(Rules.valid(" 456 ","acF1".repeat(8)))
        listOf("0","-1","2147483648","").forEach { assertFalse(Rules.valid(it,"a".repeat(32))) }
        listOf("z".repeat(32),"a".repeat(31),"").forEach { assertFalse(Rules.valid("1234",it)) }
    }
    @Test fun filters() {
        assertTrue(Rules.matches(" pdf ","Viajes","Ticket.PDF","Viajes",true,true))
        assertFalse(Rules.matches("","Viajes","Ticket.PDF","Mar",false,false))
        assertFalse(Rules.matches("","","Ticket.PDF","Mar",true,false))
    }
    @Test fun identifiersBindPosition() {
        assertNotEquals(Rules.part("a",0),Rules.part("a",1))
        assertNotEquals(Rules.part("a",0),Rules.part("b",0))
    }
    @Test fun namesAreLeafOnly() {
        assertEquals("Archivo",Rules.safeName("../.."))
        assertEquals("Doc",Rules.safeName("../../Doc"))
    }
}
