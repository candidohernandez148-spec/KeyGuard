package mx.nexa

import android.content.*
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.util.zip.ZipFile

@Composable
fun Usage(app:Drive,stats:Map<String,List<Entry>>) {
    val v=app.vault
    val accent=MaterialTheme.colorScheme.primary
    val palette=listOf(accent,MaterialTheme.colorScheme.tertiary,Color(0xff369b83))
    val amounts=remember(stats){stats.values.map { group->group.sumOf { it.size } }}
    val total=amounts.sum().coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(14.dp),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
        amounts.forEachIndexed { i,n -> if(n>0) Box(Modifier.fillMaxHeight().weight(n.toFloat()/total).background(palette[i%3],RoundedCornerShape(5.dp))) }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
        stats.keys.forEachIndexed { i,k -> Text("● $k",color=palette[i%3],fontSize=12.sp) }
    }
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick={expanded=!expanded}){Text(if(expanded) "Ocultar actividad" else "Historial y canales")}
    if(!expanded) return
    val rows=JSONObject(app.secrets.read(v.scopeName("usage")) ?: "{}")
    val dates=rows.keys().asSequence().toList().sorted().takeLast(30)
    if(dates.isNotEmpty()) {
        val peak=dates.maxOf { rows.getLong(it) }.coerceAtLeast(1)
        Text("Uso total con papelera · ${dates.first()} a ${dates.last()}",fontSize=12.sp)
        Row(Modifier.height(78.dp).fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(2.dp)){
            dates.forEach { k-> Box(Modifier.weight(1f).fillMaxHeight((rows.getLong(k).toFloat()/peak).coerceIn(.02f,1f)).background(accent,RoundedCornerShape(4.dp))) }
        }
    }
    val saved=app.td.saved
    val channels=JSONObject(app.secrets.read("channels-$saved") ?: "{}").put(saved.toString(),"Mensajes guardados")
    Text("Último tamaño registrado por destino")
    channels.keys().asSequence().toList().forEach { id->
        val log=JSONObject(app.secrets.read("usage-$saved-$id") ?: "{}")
        val last=log.keys().asSequence().maxOrNull()
        Text(channels.getString(id)+" · "+(if(last==null) "Sin medición" else Formatter.formatFileSize(app,log.getLong(last))),fontSize=13.sp)
    }
    val errors=JSONArray(app.secrets.read(v.scopeName("incidents")) ?: "[]")
    if(errors.length()>0) Text("Incidencias recientes")
    for(i in errors.length()-1 downTo maxOf(0,errors.length()-5)) Text(errors.getString(i),fontSize=12.sp)
}

fun Drive.shareCopy(entry:Entry) {
    task("Preparar copia") {
        require(!entry.privateItem && entry.trashed==0L)
        val root=File(cacheDir,"sharing").apply { mkdirs() }
        val dir=File(root,java.util.UUID.randomUUID().toString()).apply { check(mkdir()) }
        val copy=File(dir,Rules.safeName(entry.name))
        preview(entry,copy)
        val uri=FileProvider.getUriForFile(this@shareCopy,"$packageName.updates",copy)
        val send=Intent(Intent.ACTION_SEND).setType(entry.mime).putExtra(Intent.EXTRA_STREAM,uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        withContext(Dispatchers.Main) { startActivity(Intent.createChooser(send,"Compartir copia").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        scope.launch { delay(600000);dir.deleteRecursively() }
    }
}

fun readable(e:Entry)=e.mime.startsWith("audio/") || e.name.substringAfterLast('.',"").lowercase() in listOf("txt","json","zip","log","csv","md")

@Composable
fun DocumentView(app:Drive,e:Entry,close:()->Unit) {
    var message by remember {mutableStateOf("Descargando y verificando…")}
    var audio by remember {mutableStateOf<Uri?>(null)}
    LaunchedEffect(e.uid) {
        val file=File.createTempFile("doc-",".bin",File(app.cacheDir,"view").apply {mkdirs()})
        try {
            val result=withContext(Dispatchers.IO) {
                app.vault.runTask("Leer") { app.vault.preview(e,file) }
                when {
                    e.mime.startsWith("audio/")->""
                    e.name.endsWith(".zip",true)->ZipFile(file).use { zip ->
                        "ZIP · ${zip.size()} entradas · Primeras 500\n\n"+zip.entries().asSequence().take(500).joinToString("\n") {
                            it.name.take(160)+"  ·  "+Formatter.formatShortFileSize(app,it.size.coerceAtLeast(0L))
                        }
                    }
                    else -> file.bufferedReader().use { reader->
                        val data=CharArray(131073)
                        var n=0
                        while(n<data.size) {
                            val k=reader.read(data,n,data.size-n)
                            if(k<0) break
                            n+=k
                        }
                        if(n>131072) String(data,0,131072)+"\n… Vista parcial" else String(data,0,n)
                    }
                }
            }
            message=result
            if(e.mime.startsWith("audio/")) audio=Uri.fromFile(file)
            awaitCancellation()
        } catch(cancel:CancellationException){throw cancel}
        catch(_:Exception){ message="No se pudo leer el documento." }
        finally {file.delete()}
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                TextButton(onClick=close){Text("Cerrar · "+e.name,maxLines=1)}
                Text(e.mime+" · "+Formatter.formatFileSize(app,e.size)+" · ${e.parts.length()} bloques",fontSize=13.sp)
                Text("SHA-256 · "+e.hash,fontSize=11.sp)
                audio?.let { Player(it,e.uid) } ?: Text(message,Modifier.verticalScroll(rememberScrollState()).padding(top=12.dp))
            }
        }
    }
}
