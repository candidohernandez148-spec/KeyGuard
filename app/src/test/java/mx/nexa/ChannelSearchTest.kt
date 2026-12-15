package mx.nexa

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ChannelSearchTest {
    @Test fun newlyCreatedChannelAndBrokenNeighbor()=runBlocking {
        val items=ChannelSearch.find(" Fotos ",{ term,remote ->
            assertEquals("Fotos",term)
            if(remote) listOf(-3L,-4L) else listOf(42L,-2L,-3L)
        },{ id ->
            if(id==-2L) error("Unavailable")
            require(id!=-3L)
            Destination(id,"Fotos")
        })
        assertEquals(listOf(Destination(-4,"Fotos")),items)
    }
    @Test fun boundedAndUnique()=runBlocking {
        val items=ChannelSearch.find("",{ _,server ->
            assertFalse(server)
            listOf(-1L,-1L)+(-30L..-1L)
        },{ Destination(it,"Canal") })
        assertEquals(ChannelSearch.LIMIT,items.distinct().size)
    }
    @Test(expected=CancellationException::class) fun respectsCancel() {
        runBlocking { ChannelSearch.find("a",{_,_->listOf(-2L)},{throw CancellationException()}) }
    }
}
