package mx.nexa

import org.junit.Test
import org.junit.Assert.*
import kotlinx.coroutines.*
import java.io.IOException

class ReliabilityTest {
    @Test fun largeLibraryScanAndSearch()=runBlocking {
        for(n in listOf(10000,50000)) {
            val catalog=FolderCatalog()
            var matches=0
            var count=0
            val complete=Reliability.scan<Long>({ cursor->
                val top=if(cursor==0L) n.toLong() else cursor-1
                if(top<1) emptyList() else (top downTo maxOf(1L,top-99)).toList()
            },{it},{}) {id->
                val name=if(id%10==0L) "Cancún" else "Cámara"
                catalog.add("external_primary","DCIM/$name","bucket",name,"image/jpeg",4096)
                if(PhotoLabels.match("cancun",PhotoLabels.normalize("$name Foto$id"))) matches++
                count++
            }
            assertTrue(complete)
            assertEquals(n,count)
            assertEquals(n/10,matches)
            assertEquals(n,catalog.rows().sumOf { it.photos })
        }
    }

    @Test fun retriesReadsWithBackoffButNotRateLimits()=runBlocking {
        val waits=mutableListOf<Long>()
        var attempts=0
        val answer=Reliability.read({waits.add(it)}) {
            if(++attempts<3) throw IOException()
            "ok"
        }
        assertEquals("ok",answer)
        assertEquals(listOf(600L,1200L),waits)
        for(cause in listOf(TelegramFailure(429,"pause"),SecurityException(),CancellationException())) {
            val failure=runCatching { Reliability.read<Unit>({error("Unexpected retry")}) {throw cause} }
            assertSame(cause,failure.exceptionOrNull())
        }
    }
    @Test fun malformedOrderCannotComplete()=runBlocking {
        assertFalse(Reliability.scan<Long>({listOf(4L,9L)},{it},{}) {error("invalid page")})
        assertFalse(Reliability.scan<Long>({listOf(4L,0L)},{it},{}) {error("invalid id")})
    }
    @Test fun delayedAndOverlappingPages()=runBlocking {
        val seen=mutableListOf<Long>()
        val pages=ArrayDeque(listOf(emptyList(),listOf(9L,7L),listOf(7L,3L),emptyList(),emptyList()))
        val cursors=mutableListOf<Long>()
        val complete=Reliability.scan<Long>({ cursors.add(it);pages.removeFirst() },{it},{}) { seen.add(it) }
        assertTrue(complete)
        assertEquals(listOf(0L,0L,7L,3L,3L),cursors)
        assertEquals(listOf(9L,7L,3L),seen)
    }
    @Test fun emptyAndStalledPagesKeepCachedEntries()=runBlocking {
        val old=mapOf(3L to "one",2L to "two")
        val empty=Reliability.scan<Long>({emptyList()},{it},{}) {}
        val stalled=Reliability.scan<Long>({ listOf(3L) },{it},{}) {}
        assertFalse(empty)
        assertFalse(stalled)
        assertEquals(old,Reliability.merge(old,emptyMap(),empty) { error("Unexpected check") })
        assertEquals(old,Reliability.merge(old,mapOf(3L to "one"),stalled) { true })
    }
    @Test fun onlyExplicitMissingCanRemove()=runBlocking {
        val old=mapOf(3L to "gone",2L to "keep")
        val merged=Reliability.merge(old,mapOf(6L to "new"),true) {
            if(it==2L) throw IOException()
            true
        }
        assertEquals(listOf(6L,2L),merged.keys.toList())
    }
    @Test(expected=CancellationException::class) fun cancellationInterruptsCheck() {
        runBlocking { Reliability.merge(mapOf(42L to "cached"),mapOf(7L to "new"),true) { throw CancellationException() } }
    }
    @Test fun failedChannelLookupDoesNotChangeDestination() {
        assertEquals(-1009876543210L,Reliability.destination(77L,-1009876543210L))
        assertEquals(77L,Reliability.destination(77L,null))
        assertEquals(77L,Reliability.destination(77L,77L))
    }
    @Test fun retriesOnlyTransientFailures() {
        assertTrue(Reliability.canRetry(0,IOException()))
        assertTrue(Reliability.canRetry(1,TelegramFailure(503,"")))
        assertFalse(Reliability.canRetry(2,IOException()))
        assertTrue(Reliability.canRetry(0,TelegramFailure(429,"")))
        assertFalse(Reliability.canRetry(0,SecurityException()))
    }
}
