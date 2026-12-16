package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class CloudRemovalTest {
    @Test fun keepLocalOriginalSeparateUntilRestore() {
        assertTrue(CloudRemoval.bindOriginal("local",0))
        assertFalse(CloudRemoval.bindOriginal("local",500))
        assertFalse(CloudRemoval.bindOriginal("",0))
    }
    @Test fun exclusionsApplyToWorkersAndOldJobsButNotNewManualUploads() {
        assertTrue(CloudRemoval.blocked(500,0))
        assertTrue(CloudRemoval.blocked(500,499))
        assertTrue(CloudRemoval.blocked(500,500))
        assertFalse(CloudRemoval.blocked(500,501))
        assertFalse(CloudRemoval.blocked(0,0))
    }
    @Test fun scopeIsAccountAndDestination() {
        val k=CloudRemoval.exclusionKey(8,-75)
        assertNotEquals(k,CloudRemoval.exclusionKey(9,-75))
        assertNotEquals(k,CloudRemoval.exclusionKey(8,8))
    }
    @Test fun remainingDaysRoundUp() {
        val at=99999L
        assertEquals(30,CloudRemoval.daysLeft(at,at))
        assertEquals(1,CloudRemoval.daysLeft(at,at+GalleryRules.retention-1))
        assertEquals(0,CloudRemoval.daysLeft(at,at+GalleryRules.retention))
    }
    @Test fun warnAboutUnmatchedFiles() {
        assertTrue(CloudRemoval.confirmation(3,2).contains("identificada para 2"))
        assertFalse(CloudRemoval.confirmation(1,0).contains("identificada"))
    }
}
