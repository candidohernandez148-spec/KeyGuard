package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class GalleryRulesTest {
    @Test fun mediaOnly() {
        assertTrue(GalleryRules.media("image/jpeg"))
        assertTrue(GalleryRules.media("video/mp4"))
        assertFalse(GalleryRules.media("application/pdf"))
    }
    @Test fun destinationRetention() {
        assertFalse(GalleryRules.expired(1,1+GalleryRules.retention,60))
        assertTrue(GalleryRules.expired(1,1+2*GalleryRules.retention,60))
        assertEquals(30,CloudRemoval.daysLeft(1,1+GalleryRules.retention,60))
        assertEquals(30,GalleryRules.days(-1))
        assertTrue(CloudRemoval.confirmation(5,0,60).contains("60 días"))
    }
    @Test fun trashBoundaries() {
        val start=10000L
        assertFalse(GalleryRules.expired(0,Long.MAX_VALUE))
        assertFalse(GalleryRules.expired(start,start+GalleryRules.retention-1))
        assertTrue(GalleryRules.expired(start,start+GalleryRules.retention))
    }
    @Test fun privateAndDeletedHiddenByDefault() {
        assertFalse(GalleryRules.permitted(true,false,false,false))
        assertFalse(GalleryRules.permitted(false,false,true,false))
        assertTrue(GalleryRules.permitted(true,true,false,false))
        assertTrue(GalleryRules.permitted(false,false,true,true))
    }
    @Test fun columnsCycle() {
        assertEquals(listOf(4,5,3),listOf(3,4,5).map { GalleryRules.nextColumns(it) })
    }
}
