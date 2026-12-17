package mx.nexa

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import org.json.JSONObject

data class BackupBatch(val chat:Long,val done:Int,val total:Int,val source:String="",val folder:String="",val folderDone:Int=0,val folderTotal:Int=0)

fun Vault.portableCovers():JSONObject {
    val source=JSONObject(store.read("covers-${td.owner}") ?: "{}")
    val result=JSONObject()
    for(album in source.keys()) {
        val value=source.optString(album)
        if(value.startsWith("cloud-")) result.put(album,value)
    }
    return result
}
fun Vault.restoreCovers(saved:JSONObject?) {
    if(saved==null) return
    val k="covers-${td.owner}"
    val current=JSONObject(store.read(k) ?: "{}")
    val allowed=entries.value.filter { !it.privateItem && it.trashed==0L }.map { "cloud-${it.id}" }.toSet()
    saved.keys().forEach { album->
        val value=saved.optString(album)
        if(value in allowed && !current.has(album)) current.put(album,value)
    }
    store.put(k,current.toString())
}

@Composable
fun Diagnostics(app:Drive) {
    val v=app.vault
    val rows by v.entries.collectAsState()
    val queue by app.uploads.rows.collectAsState()
    val stage by app.td.stage.collectAsState()
    val net by app.network.state.collectAsState()
    val live by app.td.connection.collectAsState()
    val batch by v.batch.collectAsState()
    val checks by v.verified.collectAsState()
    val busy=v.uiBusy()
    val location by app.td.location.collectAsState()
    val owner=app.td.owner
    val pending=queue.filter { it.owner==owner }
    val progress by v.progress.collectAsState()
    val transfer by v.meter.collectAsState()
    val time={ name:String -> app.secrets.read(v.scopeName(name))?.toLongOrNull()?.let { DateFormat.format("dd/MM/yyyy HH:mm",it).toString() } ?: "Sin registro" }
    val status=remember(busy,owner,rows,batch!=null) {listOf(
        "Último respaldo de fotos" to time("last-backup"),
        "Índice verificado" to time("snapshot-at"),
        "Comprobación del destino" to time("destination-at")
    )}
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("Diagnóstico",style=MaterialTheme.typography.titleMedium)
            Text("TDLib · $stage · "+if(live=="connectionStateReady") "Conectado" else net)
            Text(location,maxLines=1)
            val detail=transfer?.takeIf { busy }?.let { android.text.format.Formatter.formatShortFileSize(app,it.speed)+"/s · ${it.seconds}s restantes" }
            Text(if(busy) progress else "Sin transferencias activas",maxLines=1,fontSize=12.sp)
            Text(detail ?: batch?.let { "Respaldo · ${it.done} de ${it.total} revisados" } ?: " ",maxLines=1,fontSize=12.sp)
            Text("Integridad · "+app.secrets.read(v.scopeName("audit-status")).orEmpty().ifEmpty { "Sin revisión registrada" },fontSize=12.sp)
            Text("${rows.count {it.trashed==0L}} activos · ${checks.size} verificados en esta sesión")
            Text("Cola · ${pending.count { it.state?.isFinished==false }} pendientes · ${pending.count { it.state==androidx.work.WorkInfo.State.FAILED }} fallos")
            status.forEach { (name,date)->Text("$name · $date",fontSize=12.sp) }
            TextButton(enabled=!busy,onClick={app.task("Comprobar permisos"){
                td.verifyDestination()
                store.put(scopeName("destination-at"),System.currentTimeMillis().toString())
                report.value="Destino accesible · Permisos comprobados"
            }}) {Text("Comprobar destino")}
        }
    }
}
