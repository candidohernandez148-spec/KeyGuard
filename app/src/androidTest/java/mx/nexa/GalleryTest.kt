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
    @Test fun migrateAndReadEncryptedIndex() {
        val app=screen.activity.application as Drive
        val key=randomKey()
        val index=app.vault.database
        val meta=json("uid" to "unit","name" to "foto secreta.jpg","folder" to "fotos","size" to 45L,
            "sha" to "hash","parts" to JSONArray())
        app.secrets.put("index-900",json("7" to meta).toString())
        val rows=index.read(900,900,key)
        Assert.assertEquals("foto secreta.jpg",rows.single().name)
        Assert.assertNull(app.secrets.read("index-900"))
        Assert.assertEquals("unit",index.read(900,900,key).single().uid)
        Assert.assertTrue(index.read(900,901,key).isEmpty())
        Assert.assertTrue(index.read(900,900,randomKey()).isEmpty())
        val uri=android.net.Uri.fromFile(java.io.File(app.cacheDir,"test.nxi"))
        index.export(uri,900,900,key,rows)
        Assert.assertEquals("unit",index.restore(uri,900,900,key).single().uid)
        Assert.assertTrue(runCatching { index.restore(uri,900,901,key) }.isFailure)
        Assert.assertTrue(runCatching { index.restore(uri,900,900,randomKey()) }.isFailure)
        index.persist(900,900,key,rows,emptyList())
        Assert.assertTrue(index.read(900,900,key).isEmpty())
    }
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
                val labels=listOf("Nube","Transferencias","Ajustes","Fotos","Colecciones","Buscar")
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
        screen.waitUntil(10000) { screen.onAllNodesWithText("Hoy").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithText("Hoy").assertIsDisplayed()
        screen.onNodeWithContentDescription("Opciones de vista").performClick()
        screen.onNodeWithText("Años").performClick()
        screen.onNodeWithText(java.time.LocalDate.now().year.toString()).assertExists()
        screen.onNodeWithContentDescription("Opciones de vista").performClick()
        screen.onNodeWithText("Días").performClick()
        screen.onNodeWithContentDescription("Opciones de vista").performClick()
        screen.onNodeWithText("4 columnas").performClick()
        screen.onNodeWithContentDescription("Seleccionar Hoy").performClick()
        screen.onNodeWithText("Eliminar de la nube",substring=true).performClick()
        screen.onNodeWithText("No se borrará ningún archivo del teléfono",substring=true).assertExists()
        screen.onNodeWithText("Mover a papelera").assertIsNotEnabled()
        screen.onNodeWithText("Liberar espacio").assertDoesNotExist()
        screen.onNodeWithText("Etiquetar").assertDoesNotExist()
        screen.onNodeWithText("Cancelar").performClick()
        screen.runOnIdle { Assert.assertEquals(data,drive.vault.entries.value) }
        screen.onNodeWithContentDescription("Cancelar selección").performClick()
        screen.onNodeWithText("Colecciones").performClick()
        screen.onNodeWithText("Favoritos").assertIsDisplayed()
        screen.waitUntil(10000) { screen.onAllNodesWithTag("album-grid").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("album-grid").performScrollToKey("Cancún")
        screen.onNodeWithText("Cancún").assertIsDisplayed().performClick()
        screen.onNodeWithContentDescription("Volver").performClick()
        screen.onNodeWithText("Buscar").performClick()
        screen.onNode(hasSetTextAction()).performTextInput("cancun")
        screen.waitUntil(10000) { screen.onAllNodesWithText("Hoy").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithText("Hoy").assertExists()
        screen.onNode(hasSetTextAction()).performTextReplacement("no_existe")
        screen.onNodeWithText("Sin resultados").assertExists()
    }
}
