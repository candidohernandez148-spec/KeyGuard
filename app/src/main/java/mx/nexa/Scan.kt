package mx.nexa

import android.net.Uri
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

@Composable
fun ScanButton(app:Drive) {
    var path by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val output=rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        val file=File(path)
        if(uri!=null && file.isFile) app.task("Escanear") {
            try {
                val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeFile(file.path,bounds)
                val options=BitmapFactory.Options().apply {
                    while(maxOf(bounds.outWidth,bounds.outHeight)/inSampleSize>2400) inSampleSize*=2
                }
                val image=requireNotNull(BitmapFactory.decodeFile(file.path,options))
                val pixels=IntArray(image.width*image.height)
                image.getPixels(pixels,0,image.width,0,0,image.width,image.height)
                Engine.paper(pixels)
                val rotation=when(android.media.ExifInterface(file.path).getAttributeInt("Orientation",1)){6->90;3->180;8->270;else->0}
                val rotated=rotation==90 || rotation==270
                val pdf=PdfDocument()
                try {
                    val w=if(rotated) image.height else image.width
                    val h=if(rotated) image.width else image.height
                    val page=pdf.startPage(PdfDocument.PageInfo.Builder(w,h,1).create())
                    page.canvas.translate(w/2f,h/2f)
                    page.canvas.rotate(rotation.toFloat())
                    page.canvas.drawBitmap(pixels,0,image.width,-image.width/2f,-image.height/2f,image.width,image.height,false,null)
                    pdf.finishPage(page)
                    requireNotNull(app.contentResolver.openOutputStream(uri)).use { pdf.writeTo(it) }
                } finally {pdf.close()}
                report.value="PDF guardado en el destino elegido"
            } finally {file.delete()}
        } else if(file.isFile) file.delete()
    }
    val camera=rememberLauncherForActivityResult(TakePicture()) { captured->
        if(captured) output.launch("Documento-${System.currentTimeMillis()}.pdf")
        else if(path.isNotEmpty()) File(path).delete()
    }
    TextButton(onClick={
        val file=File(File(app.cacheDir,"scan").apply {mkdirs()},UUID.randomUUID().toString()+".jpg")
        path=file.path
        runCatching { camera.launch(FileProvider.getUriForFile(app,app.packageName+".updates",file)) }
            .onFailure {app.td.error.value="No se pudo abrir la cámara."}
    }) { Text("Escanear a PDF") }
}
