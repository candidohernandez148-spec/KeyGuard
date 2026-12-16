package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class FolderRulesTest {
    @Test fun previousSettingsRemainCameraOnly() {
        assertTrue(FolderRules.selected("vol/DCIM/Camera","Camera",null))
        assertFalse(FolderRules.selected("vol/DCIM/Screenshots","Screenshots",null))
        assertFalse(FolderRules.selected("vol/DCIM/Camera","Camera",emptySet()))
    }
    @Test fun independentFoldersOnSameOrDifferentStorage() {
        val camera=FolderRules.id("internal","DCIM/Camera/","4")
        val chat=FolderRules.id("internal","Android/media/Chat/Images/","5")
        val screens=FolderRules.id("card","Pictures/Screenshots/","4")
        val allowed=setOf(camera,chat,screens)
        assertEquals(3,allowed.size)
        assertTrue(allowed.all { FolderRules.selected(it,"",allowed) })
        assertFalse(FolderRules.selected(FolderRules.id("card","DCIM/Camera/","4"),"Camera",allowed))
        assertFalse(FolderRules.selected("internal/Other/Images","Images",allowed))
        assertEquals(camera,FolderRules.id("internal","DCIM/Camera","8"))
    }
    @Test fun respectsPreviousCopies() {
        assertFalse(FolderRules.pending(true,"existing",setOf("existing")))
        assertFalse(FolderRules.pending(false,"new",emptySet()))
        assertTrue(FolderRules.pending(true,"new",setOf("existing")))
    }
}
