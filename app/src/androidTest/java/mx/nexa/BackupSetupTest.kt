package mx.nexa

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BackupSetupTest {
    @get:Rule val screen=createAndroidComposeRule<ComponentActivity>()
    private val photos=BackupFolder("external_primary/DCIM/Camera","Cámara",3,1)
    private val channel=Destination(-77L,"Familia",77L)

    @Test fun preserveExistingSettingsAndRequireValidDestinations() {
        assertTrue(BackupSetup.needed(false,false,false,false))
        assertFalse(BackupSetup.needed(true,false,false,false))
        assertFalse(BackupSetup.needed(false,true,false,false))
        assertFalse(BackupSetup.needed(false,false,true,false))
        assertFalse(BackupSetup.needed(false,false,false,true))
        assertNotEquals(BackupSetup.marker(123),BackupSetup.marker(456))
        assertEquals(123L,BackupSetup.target(123,null).id)
        assertEquals(channel,BackupSetup.target(123,channel))
        assertTrue(runCatching {BackupSetup.target(123,Destination(456,"Otra cuenta"))}.isFailure)
    }

    @Test fun noFoldersArePreselected() {
        val app=screen.activity.application as Drive
        val state=Discovery().apply { loading=false;full=true;folders=listOf(photos) }
        var result:Set<String>?=null
        screen.setContent {MaterialTheme {
            FolderDialog(app,state,true,false,{},setupSelection=emptySet()) {ids,_->result=ids}
        }}
        screen.onNodeWithText("Continuar · 0").assertIsNotEnabled()
        screen.onNodeWithText("Cámara").performClick()
        screen.onNodeWithText("Continuar · 1").assertIsEnabled().performClick()
        screen.runOnIdle {assertEquals(setOf(photos.id),result)}
    }

    @Test fun savedMessagesRequiresConfirmationAndChannelModeDoesNotFallback() {
        var chosen:Destination?=null
        screen.setContent {MaterialTheme {
            SetupDestination(123,listOf(channel),listOf(photos),true,6,false,true,"",{},{},{emptyList()}) {
                chosen=BackupSetup.target(123,it)
            }
        }}
        screen.onNodeWithText("Activar en Mensajes guardados").assertIsEnabled()
        screen.onNodeWithText("Canal privado").performScrollTo().performClick()
        screen.onNodeWithText("Selecciona un canal").assertIsNotEnabled()
        screen.runOnIdle {assertNull(chosen)}
        screen.onNodeWithText("Familia").performScrollTo().performClick()
        screen.onNodeWithText("Activar en Familia").performClick()
        screen.runOnIdle {assertEquals(channel,chosen)}
        screen.onNodeWithText("Mensajes guardados").performScrollTo().performClick()
        screen.onNodeWithText("Activar en Mensajes guardados").performClick()
        screen.runOnIdle {assertEquals(123L,chosen?.id)}
    }
}
