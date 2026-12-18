package mx.nexa

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

internal data class StorageFacts(val photos:Int,val videos:Int,val repeatBytes:Long,val incomplete:Int) {
    companion object {
        fun scan(rows:List<Entry>):StorageFacts {
            val seen=hashSetOf<Pair<Long,String>>()
            var duplicate=0L
            var photos=0
            var videos=0
            var invalid=0
            for(row in rows) {
                if(row.trashed>0) continue
                if(row.mime.startsWith("video/")) videos++
                if(row.mime.startsWith("image/")) photos++
                if(!seen.add(row.size to row.hash)) duplicate+=row.size
                val count=if(row.size<=0) 0L else 1+(row.size-1)/row.chunk
                if(row.size<0 || row.parts.length().toLong()!=count ||
                    (0 until row.parts.length()).any {row.parts.optLong(it)<=0}) invalid++
            }
            return StorageFacts(photos,videos,duplicate,invalid)
        }
    }
}

internal fun recentTime(value:String?):String = value?.toLongOrNull()?.let {
    DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(it))
} ?: "Sin registro"

@Composable
internal fun HealthSummary(app:Drive,rows:List<Entry>) {
    val v=app.vault
    val owner=app.td.owner
    val busy=v.uiBusy()
    val account=app.td.saved
    val facts=remember(rows) {StorageFacts.scan(rows)}
    val pending by app.pendingIndexes.collectAsState()
    val family by app.family.view.collectAsState()
    val jobs by app.uploads.rows.collectAsState()
    val failed=jobs.count { it.owner==owner && it.issue.isNotEmpty() }
    val store=app.secrets
    val incomplete=owner in pending || store.read("rebuild-$account-$owner")=="yes"
    val issues=store.read(v.scopeName("audit-faults"))?.toIntOrNull()
    val colors=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=colors.surfaceContainerLow) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Estado del almacenamiento",style=MaterialTheme.typography.titleMedium)
            val alert=incomplete || facts.incomplete>0 || failed>0 || (issues ?: 0)>0
            Text(when {
                incomplete->"Índice pendiente de comprobar"
                facts.incomplete>0->"Referencias incompletas · "+facts.incomplete
                failed>0->"Transferencias por revisar · $failed"
                issues==null->"Falta la primera verificación de integridad"
                else->store.read(v.scopeName("audit-status")).orEmpty()
            },color=if(alert) colors.error else colors.primary,style=MaterialTheme.typography.bodyMedium)
            Text("Sincronización · "+recentTime(store.read(v.scopeName("sync-at"))),style=MaterialTheme.typography.bodySmall)
            Text("Copia del índice · "+recentTime(store.read(v.scopeName("snapshot-at"))),style=MaterialTheme.typography.bodySmall)
            Text("Verificación completa · "+recentTime(store.read(v.scopeName("audit-at"))),style=MaterialTheme.typography.bodySmall)
            if(facts.repeatBytes>0L) Text("Copias repetidas · "+Formatter.formatFileSize(app,facts.repeatBytes))
            if(family.ready && family.account==account) {
                HorizontalDivider()
                val active=remember(family.items){family.items.filter {it.trash==0L}}
                Text("Compartido · "+Formatter.formatFileSize(app,active.sumOf {it.meta.optLong("size")}))
                Text("${active.count {!it.video}} fotos · ${active.count {it.video}} videos · ${family.members.size} dispositivos",style=MaterialTheme.typography.bodySmall)
            }
            if(incomplete) TextButton(enabled=!busy,onClick={app.refreshLibrary()}) {Text("Revisar índices")}
        }
    }
}
