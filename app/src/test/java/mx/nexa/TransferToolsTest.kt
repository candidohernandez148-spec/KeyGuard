package mx.nexa

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class TransferToolsTest {
    @Test fun updates() {
        assertTrue(ReleaseCheck.newer("0.4.0","v0.10.0"))
        assertFalse(ReleaseCheck.newer("0.4.0","v0.4.0"))
        assertFalse(ReleaseCheck.newer("0.4.0","v0.3.1"))
        assertFalse(ReleaseCheck.newer("0.4.0","v1.0.0-beta"))
    }
    @Test fun adaptive() {
        assertEquals(1,TransferTools.lanes(true,512))
        assertEquals(1,TransferTools.lanes(false,192))
        assertEquals(2,TransferTools.lanes(false,512))
    }
    @Test fun throttleAndProgress() {
        assertEquals(500L,TransferTools.delayMs(1048576L,1024,500))
        assertEquals(0L,TransferTools.delayMs(1048576L,0,300))
        assertEquals(120L,TransferTools.rate(60L,500L))
        assertEquals(2L,TransferTools.eta(220L,60L,120L))
    }
    @Test fun seeks() {
        assertEquals(1L to 0,TransferTools.partOffset(8388608L))
        assertEquals(512L to 5,TransferTools.partOffset(4294967301L))
    }
    @Test fun incremental() {
        assertFalse(TransferTools.canSkip(100,101,false))
        assertFalse(TransferTools.canSkip(100,95,true))
        assertTrue(TransferTools.canSkip(100,95,false))
        assertFalse(TransferTools.canSkip(0,20,false))
    }
    @Test fun memories() {
        val epoch=Instant.parse("2024-02-29T12:00:00Z").toEpochMilli()
        assertTrue(TransferTools.memoryDay(epoch,LocalDate.of(2028,2,29),ZoneOffset.UTC))
        assertFalse(TransferTools.memoryDay(epoch,LocalDate.of(2024,2,29),ZoneOffset.UTC))
    }
}
