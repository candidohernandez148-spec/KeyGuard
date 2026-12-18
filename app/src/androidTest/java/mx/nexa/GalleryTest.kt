package mx.nexa

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.json.*
import org.junit.*

class GalleryTest {
    @get:Rule val screen=createAndroidComposeRule<ComponentActivity>()
    @Test fun viewerOpensAndRetriesWithoutLeavingDialog() {
        val app=screen.activity.application as Drive
        val dir=java.io.File(app.cacheDir,java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        fun photo(i:Int)=java.io.File(dir,"image-$i.png")
        fun write(i:Int) {
            val bitmap=android.graphics.Bitmap.createBitmap(64,64,android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.RED)
            photo(i).outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)) }
            bitmap.recycle()
        }
        val index=mutableIntStateOf(0)
        val slides=mutableStateOf(false)
        fun loaded() {
            screen.waitUntil(15000) { screen.onAllNodesWithTag("photo-ready").fetchSemanticsNodes().size==1 }
            screen.onNodeWithTag("photo-ready").assertIsDisplayed()
        }
        try {
            android.util.Log.i("NexaTest","opening first photo")
            write(0)
            screen.setContent {
                val f=photo(index.intValue)
                val tile=Tile(LocalMedia(android.net.Uri.fromFile(f),f.name,"image/png","Test",0L,f.length(),0L,"test"),null)
                MaterialTheme { Viewer(app,tile,null,{index.intValue=1},slides.value,{slides.value=!slides.value},null,{}) }
            }
            loaded()
            screen.onNodeWithContentDescription(CloudRemoval.action).assertDoesNotExist()
            screen.onNodeWithContentDescription("Presentación").assertDoesNotExist()
            screen.onNodeWithText("Presentación").assertDoesNotExist()
            screen.onNodeWithContentDescription("Más opciones").performClick()
            screen.onNodeWithText("Presentación").assertIsDisplayed().performClick()
            screen.onNodeWithText("Detener").assertIsDisplayed()
            screen.onNodeWithContentDescription("Más opciones").performClick()
            screen.onNodeWithText("Detener presentación").performClick()
            screen.onNodeWithText("Detener").assertDoesNotExist()
            screen.onNodeWithContentDescription("Detalles").performClick()
            loaded()
            screen.onNodeWithContentDescription("Detalles").performClick()
            android.util.Log.i("NexaTest","swiping to missing photo")
            screen.onNodeWithTag("photo-ready").performTouchInput { swipeLeft() }
            screen.waitUntil(15000) { screen.onAllNodesWithText("Reintentar").fetchSemanticsNodes().isNotEmpty() }
            android.util.Log.i("NexaTest","retrying photo")
            write(1)
            screen.onNodeWithText("Reintentar").performClick()
            loaded()
            screen.onNodeWithContentDescription("image-1.png").assertIsDisplayed()
        } finally { dir.deleteRecursively() }
    }
    @Test fun settingsGroupsAndNavigation() {
        screen.setContent {
            val scroll=androidx.compose.foundation.rememberScrollState()
            var selected by remember { mutableStateOf<Preference?>(null) }
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    val page=selected
                    if(page==null) {
                        PhotoHeader(2,"Ajustes",0,false,{},{})
                        Box(Modifier.padding(horizontal=16.dp)) {
                            SettingsHome("Mensajes guardados","3 carpetas · Cada 6 h",0,scroll) {selected=it}
                        }
                    } else PreferenceHeader(page) {selected=null}
                }
            }
        }
        screen.onNodeWithText("Respaldo automático").assertIsDisplayed()
        snapshot("settings")
        screen.onNodeWithText("Recuperación").performScrollTo().performClick()
        screen.onNodeWithContentDescription("Volver a ajustes").performClick()
        screen.onNodeWithText("Actualizaciones").performScrollTo().assertIsDisplayed().performClick()
        screen.onNodeWithContentDescription("Volver a ajustes").performClick()
        screen.onNodeWithText("Seguridad").assertExists()
    }
    @Test fun accessAndEncryptedIndex() {
        val app=screen.activity.application as Drive
        val sent=Delivery.parse(json("type" to obj("authenticationCodeTypeTelegramMessage","length" to 5),
            "phone_number" to "+525500000000","next_type" to obj("authenticationCodeTypeSms"),"timeout" to 30),false,1000L)
        Assert.assertEquals("TelegramMessage",sent.method)
        Assert.assertEquals(5,sent.length)
        Assert.assertEquals("••• 0000",sent.destination)
        Assert.assertFalse(sent.allowed(30999))
        Assert.assertTrue(sent.allowed(31000))
        Assert.assertEquals("Solicitar SMS",sent.nextLabel)
        val sms=Delivery.parse(json("type" to obj("authenticationCodeTypeSms")),false,1000)
        Assert.assertFalse(sms.allowed(Long.MAX_VALUE))
        Assert.assertFalse(Delivery.parse(json("type" to obj("authenticationCodeTypeSmsPhrase")),false,0).numeric)
        Assert.assertEquals("+525500000000",Delivery.phone("55 0000 0000"))
        Assert.assertNull(Delivery.phone("+52 123"))
        Assert.assertEquals("+34911234567",Delivery.phone("+34 911 234 567"))
        val authStage=mutableStateOf("Teléfono")
        screen.setContent { MaterialTheme { AccessScreen(app,authStage.value) } }
        screen.onNode(hasSetTextAction()).performTextInput("5500000000")
        screen.onNodeWithText("Continuar").performClick()
        screen.onNodeWithText("+525500000000").assertExists()
        screen.onNodeWithText("Editar").performClick()
        screen.runOnIdle {
            app.td.delivery.value=sent.copy(deadline=android.os.SystemClock.elapsedRealtime()+60000L)
            authStage.value="Código"
        }
        screen.onNodeWithText("Revisa Telegram").assertExists()
        screen.onNodeWithText("Solicitar SMS",substring=true).assertIsNotEnabled()
        screen.onNodeWithText("Verificar").assertIsNotEnabled()
        screen.runOnIdle { app.td.delivery.value=sms }
        screen.onNodeWithText("Revisa los mensajes SMS",substring=true).assertExists()
        screen.onNodeWithText("Abrir Telegram").assertDoesNotExist()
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
    @Test fun chooseOnlyRequestedFoldersAcrossRefresh() {
        val app=screen.activity.application as Drive
        val state=Discovery().apply {
            full=true
            loading=false
            folders=listOf(BackupFolder("external_primary/DCIM/Camera","Cámara",3,1))
        }
        var saved:Set<String>?=null
        var wireless=false
        screen.setContent {
            MaterialTheme {
                FolderDialog(app,state,true,false,{}) { ids,wifi->saved=ids;wireless=wifi }
            }
        }
        screen.onNodeWithText("Cámara").performClick()
        screen.runOnIdle {
            state.folders=state.folders+BackupFolder("card/WhatsApp/Images","WhatsApp",1,2)
        }
        screen.onNodeWithText("Guardar selección · 1").assertIsEnabled()
        screen.onNodeWithText("WhatsApp").assertExists()
        screen.onNodeWithText("Guardar selección · 1").performClick()
        screen.runOnIdle {
            Assert.assertEquals(setOf("external_primary/DCIM/Camera"),saved)
            Assert.assertTrue(wireless)
        }
    }
    private fun snapshot(name:String) {
        if(android.os.Build.VERSION.SDK_INT<26) return
        val bitmap=screen.onRoot().captureToImage().asAndroidBitmap()
        screen.activity.openFileOutput(name+".png",Context.MODE_PRIVATE).use {
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
        }
    }
    @Test fun transferProgressDoesNotMoveControls() {
        val app=screen.activity.application as Drive
        val v=app.vault
        val old=v.progress.value
        screen.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    TransferHeader(app,1,"Transferencias",0,v.uiBusy(),{})
                    TransferInfo(app)
                    Row { TransferButtons(app,true) }
                    TextButton(onClick={}) { Text("Historial de transferencias") }
                }
            }
        }
        fun position()=screen.onNodeWithText("Historial de transferencias").fetchSemanticsNode().boundsInRoot
        try {
            val anchor=position()
            repeat(8) { i->
                screen.runOnIdle {
                    v.busy.value=i%4!=3
                    v.progress.value=if(i%2==0) "Subida · bloque $i" else "Descarga · "+"nombre largo ".repeat(16)
                    v.batch.value=if(i in 1..4) BackupBatch(1,i,6,"source","Cámara",i,6) else null
                    v.meter.value=if(i%2==0) TransferMeter("archivo".repeat(30),i.toLong(),8L,800000L,60L) else null
                }
                Assert.assertEquals(anchor,position())
            }
        } finally {
            screen.runOnIdle {v.busy.value=false;v.meter.value=null;v.batch.value=null;v.progress.value=old}
        }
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
                    TransferHeader(drive,tab,labels[tab],0,drive.vault.uiBusy(),{tab=it})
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
        snapshot("gallery")
        screen.onNodeWithText("Foto 1").performClick()
        screen.onNodeWithContentDescription(CloudRemoval.action).assertIsDisplayed().performClick()
        screen.onNodeWithText("Mover a papelera").assertIsEnabled()
        screen.onNodeWithText("Cancelar").performClick()
        screen.onNodeWithContentDescription(CloudRemoval.action).assertIsDisplayed()
        screen.onNodeWithContentDescription("Volver").performClick()
        screen.waitUntil(5000) { screen.onAllNodesWithContentDescription(CloudRemoval.action).fetchSemanticsNodes().isEmpty() }
        screen.runOnIdle { Assert.assertEquals(data,drive.vault.entries.value) }
        screen.onNodeWithText("Videos").performClick()
        screen.onNodeWithContentDescription("Volver").performClick()
        screen.onNodeWithContentDescription("Opciones de vista").performClick()
        val menuAnchor=screen.onNodeWithText("Años").fetchSemanticsNode().boundsInRoot
        try {
            repeat(4) { i->
                screen.runOnIdle {
                    drive.vault.busy.value=i%2==0
                    drive.vault.meter.value=TransferMeter("foto.jpg",i.toLong(),4L,1024L,1L)
                    drive.vault.batch.value=if(i<3) BackupBatch(1,i,4) else null
                }
                Assert.assertEquals(menuAnchor,screen.onNodeWithText("Años").fetchSemanticsNode().boundsInRoot)
            }
        } finally {
            screen.runOnIdle { drive.vault.busy.value=false;drive.vault.meter.value=null;drive.vault.batch.value=null }
        }
        screen.onNodeWithText("Años").performClick()
        screen.onNodeWithText(java.time.LocalDate.now().year.toString()).assertExists()
        screen.onNodeWithContentDescription("Opciones de vista").performClick()
        screen.onNodeWithText("Días").performClick()
        screen.onNodeWithContentDescription("Opciones de vista").performClick()
        screen.onNodeWithText("4 columnas").performClick()
        screen.onNodeWithContentDescription("Seleccionar Hoy").performClick()
        try {
            screen.runOnIdle { drive.vault.busy.value=true }
            screen.onNodeWithText("Álbum").assertExists().assertIsNotEnabled()
            screen.onNodeWithContentDescription("Cancelar selección").assertExists()
        } finally { screen.runOnIdle {drive.vault.busy.value=false} }
        screen.mainClock.advanceTimeBy(650)
        screen.onNodeWithText("Álbum").assertIsEnabled()
        screen.onNodeWithText("Eliminar de la nube",substring=true).assertIsDisplayed().performClick()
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
        snapshot("albums")
        screen.onNodeWithText("Calendario").performClick()
        screen.onNodeWithContentDescription("Mes anterior con fotos").assertExists()
        screen.onNodeWithText("Cerrar").performClick()
        screen.onNodeWithTag("album-grid").performScrollToKey("Cancún")
        screen.onNodeWithText("Cancún").assertIsDisplayed().performClick()
        screen.onNodeWithContentDescription("Volver").performClick()
        screen.onNodeWithText("Buscar").performClick()
        screen.onNodeWithText("Tamaño").performClick()
        screen.onNodeWithText("Menos de 1 MB").performClick()
        screen.onNode(hasSetTextAction()).performTextInput("cancun")
        screen.waitUntil(10000) { screen.onAllNodesWithText("Hoy").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithText("Hoy").assertExists()
        screen.onNode(hasSetTextAction()).performTextReplacement("no_existe")
        screen.onNodeWithText("Sin resultados").assertExists()
    }
}
