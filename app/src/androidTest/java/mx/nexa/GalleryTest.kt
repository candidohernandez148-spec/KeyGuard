package mx.nexa

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.json.*
import org.junit.*

class GalleryTest {
    @get:Rule val screen=createAndroidComposeRule<ComponentActivity>()
    @Test fun navigateSelectSearchAndResize() {
        val drive=screen.activity.application as Drive
        val now=System.currentTimeMillis()
        val data=(1L..12L).map { n ->
            Entry(n,json("uid" to "sample-$n","name" to "Foto $n","folder" to "Cancún",
                "size" to 1024L,"date" to now,"mime" to "image/jpeg","sha" to "hash-$n","parts" to JSONArray()))
        }
        screen.setContent {
            MaterialTheme {
                var tab by remember { mutableIntStateOf(3) }
                val labels=listOf("Archivos","Transferencias","Ajustes","Fotos","Colecciones","Buscar")
                val state=rememberLazyGridState()
                Column(Modifier.fillMaxSize()) {
                    PhotoHeader(tab,labels[tab],0,false,{tab=it},{})
                    Box(Modifier.weight(1f)) {
                        key(tab) { Gallery(drive,tab==4,tab==5,state,{},{}) }
                    }
                    PhotoBar(tab,labels){tab=it}
                }
            }
        }
        screen.runOnIdle { drive.vault.entries.value=data }
        screen.onNodeWithText("Hoy").assertIsDisplayed()
        screen.onNodeWithContentDescription("Opciones de vista").performClick()
        screen.onNodeWithText("4 columnas").performClick()
        screen.onNodeWithContentDescription("Seleccionar Hoy").performClick()
        screen.onNodeWithText("Eliminar de la nube",substring=true).performClick()
        screen.onNodeWithText("No se borrará ningún archivo del teléfono",substring=true).assertExists()
        screen.onNodeWithText("Mover a papelera").assertExists()
        screen.onNodeWithText("Cancelar").performClick()
        screen.runOnIdle { Assert.assertEquals(data,drive.vault.entries.value) }
        screen.onNodeWithContentDescription("Cancelar selección").performClick()
        screen.onNodeWithText("Colecciones").performClick()
        screen.onNodeWithText("Favoritos").assertIsDisplayed()
        screen.onNodeWithText("Cancún").performClick()
        screen.onNodeWithContentDescription("Volver").performClick()
        screen.onNodeWithText("Buscar").performClick()
        screen.onNode(hasSetTextAction()).performTextInput("cancun")
        screen.onNodeWithText("Hoy").assertExists()
        screen.onNode(hasSetTextAction()).performTextReplacement("no_existe")
        screen.onNodeWithText("Sin resultados").assertExists()
    }
}
