package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class FolderRulesTest {
    @Test fun filtersAndAlbumPaths() {
        assertTrue(MediaRules.allows(null,"video/mp4"))
        assertFalse(MediaRules.allows("photos","video/mp4"))
        assertFalse(MediaRules.allows("videos","image/jpeg"))
        assertTrue(MediaRules.allows("videos","video/mp4"))
        assertTrue(MediaRules.allows("photos","image/jpeg"))
        assertEquals("Viajes/México",MediaRules.album(" Viajes / México "))
        assertNull(MediaRules.album("Viajes/../Privada"))
        assertNull(MediaRules.album("A//B"))
        assertTrue(MediaRules.sizeMatches(1,1048575))
        assertTrue(MediaRules.sizeMatches(2,1048576))
        assertFalse(MediaRules.sizeMatches(2,10485760))
        assertTrue(MediaRules.sizeMatches(3,10485760))
        assertEquals("1:01:02",MediaRules.duration(3662000L))
        assertEquals("0:01",MediaRules.duration(500L))
    }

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

    @Test fun discoverAcrossVolumesAndRetainExplicitChoices() {
        val catalog=FolderCatalog()
        catalog.add("external_primary","DCIM/Camera/","1","Cámara","image/jpeg",15)
        catalog.add("external_primary","DCIM/Camera/","1","Cámara","video/mp4",16)
        catalog.add("external_primary","DCIM/Camera/","1","Cámara","image/jpeg",0)
        catalog.add("external_primary","Download/","4","Descargas","application/pdf",10)
        val picked=catalog.rows().single()
        assertEquals(1,picked.photos)
        assertEquals(1,picked.videos)
        val selected=setOf(picked.id)
        catalog.add("card","DCIM/Camera/","1","Cámara","image/heic",10)
        catalog.add("external_primary","Android/media/com.whatsapp/Media/WhatsApp Images/","3","WhatsApp Images","image/png",36)
        val rows=catalog.rows()
        assertEquals(3,rows.size)
        assertEquals(2,matchingFolders(rows,"camara",false,selected).size)
        assertEquals(picked,matchingFolders(rows,"DCIM",true,selected).single())
        assertEquals("WhatsApp Images",matchingFolders(rows,"com.whatsapp",false,selected).single().name)
        assertEquals(1,matchingFolders(rows,"Externa · card",false,selected).size)
        assertFalse(FolderRules.selected("card/DCIM/Camera","Camera",selected))
        assertEquals(1,matchingFolders(rows,"",true,selected).size)
    }
}
