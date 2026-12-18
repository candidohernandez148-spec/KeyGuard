package mx.nexa

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ChannelDetachTest {
    @get:Rule val screen=createAndroidComposeRule<ComponentActivity>()
    private val channel=Destination(-22,"Familia")
    private fun profile()=json("account" to 53L,"key" to "unchanged","active" to -22L,
        "channels" to json("-22" to "Familia","-30" to "Fotos"),
        "groups" to json("-22" to 12,"-30" to 10))

    @Test fun activeFallsBackToSavedWithoutChangingOtherChannels() {
        val before=profile()
        val after=ChannelDetach(53,channel,true,true).withoutChannel(before)
        assertEquals(53L,after.getLong("active"))
        assertEquals("unchanged",after.getString("key"))
        for(key in listOf("channels","groups")) {
            assertFalse(after.getJSONObject(key).has("-22"))
            assertTrue(after.getJSONObject(key).has("-30"))
            assertTrue(before.getJSONObject(key).has("-22"))
        }
    }
    @Test fun inactivePreservesDestinationAndProtectsAccount() {
        val request=ChannelDetach(53,Destination(-30,"Fotos"),false,false)
        val after=request.withoutChannel(profile())
        assertEquals(-22L,after.getLong("active"))
        assertFalse(after.getJSONObject("channels").has("-30"))
        assertTrue(runCatching {request.copy(user=54).withoutChannel(profile())}.isFailure)
        assertTrue(runCatching {request.copy(active=true).withoutChannel(profile())}.isFailure)
        assertTrue(runCatching {request.copy(channel=Destination(53,"Mensajes guardados"))}.isFailure)
    }
    @Test fun dialogExplainsLocalScopeAndAllowsCancellation() {
        var confirmed=false
        var canceled=false
        screen.setContent {
            MaterialTheme {
                DetachDialog(ChannelDetach(53,channel,true,true),false,{canceled=true},{confirmed=true})
            }
        }
        screen.onNodeWithText("Mensajes guardados",substring=true).assertExists()
        screen.onNodeWithText("biblioteca compartida",substring=true).assertExists()
        screen.onNodeWithText("Cancelar").performClick()
        screen.runOnIdle {assertTrue(canceled);assertFalse(confirmed)}
    }
}
