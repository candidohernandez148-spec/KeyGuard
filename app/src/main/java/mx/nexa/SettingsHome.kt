package mx.nexa

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal enum class Preference(val title:String,val mark:Mark,val panel:Boolean=false) {
    Family("Almacenamiento compartido",Mark.Albums),
    Backup("Respaldo automático",Mark.Sync),
    Destination("Cuenta y canales",Mark.Cloud),
    Storage("Almacenamiento",Mark.Folder,true),
    Restore("Recuperación",Mark.Copies),
    Index("Índices y versiones",Mark.Clock,true),
    Access("Seguridad",Mark.Lock,true),
    Transfers("Red y transferencias",Mark.Transfer,true),
    Look("Apariencia y videos",Mark.Photos),
    Tools("Documentos y widgets",Mark.Phone),
    Trash("Papelera",Mark.Bin),
    Health("Diagnóstico",Mark.Settings,true),
    Updates("Actualizaciones",Mark.Info,true)
}

@Composable
internal fun SettingsHome(location:String,backup:String,pending:Int,scroll:ScrollState,open:(Preference)->Unit) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(bottom=24.dp)) {
        SettingsGroup(SettingsSection.ACCOUNT.title,listOf(Preference.Destination to location),open)
        SettingsGroup(SettingsSection.BACKUP.title,listOf(
            Preference.Backup to backup,Preference.Transfers to "Red, velocidad y verificación",
            Preference.Index to "Copias, historial y sincronización"),open)
        SettingsGroup(SettingsSection.STORAGE.title,listOf(
            Preference.Storage to "Uso por carpeta y estado de las copias",Preference.Trash to "Conservación en Telegram"),open)
        SettingsGroup(SettingsSection.FAMILY.title,listOf(Preference.Family to "Invitaciones, permisos y actividad"),open)
        SettingsGroup(SettingsSection.PRIVACY.title,listOf(
            Preference.Restore to if(pending>0) "$pending pendientes de revisión" else "Clave y recuperación de índices",
            Preference.Access to "Bloqueo y verificación de clave"),open)
        SettingsGroup(SettingsSection.APPEARANCE.title,listOf(Preference.Look to "Tema y reproducción"),open)
        SettingsGroup(SettingsSection.SYSTEM.title,listOf(Preference.Tools to "",Preference.Health to "",Preference.Updates to ""),open)
        Text("NexaDrive "+BuildConfig.VERSION_NAME,Modifier.align(Alignment.CenterHorizontally).padding(top=18.dp),
            color=c.onSurfaceVariant,style=MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ColumnScope.SettingsGroup(label:String,options:List<Pair<Preference,String>>,open:(Preference)->Unit) {
    val c=MaterialTheme.colorScheme
    Text(label,Modifier.padding(start=4.dp,top=16.dp,bottom=8.dp),
        color=c.primary,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold)
    Surface(color=c.surfaceContainerLow,shape=RoundedCornerShape(18.dp),
        border=BorderStroke(.5.dp,c.outlineVariant.copy(alpha=.55f))) {
        Column {
            options.forEachIndexed { index,(page,summary)->
                if(index>0) HorizontalDivider(Modifier.padding(start=52.dp),thickness=.5.dp,color=c.outlineVariant.copy(alpha=.55f))
                Row(Modifier.fillMaxWidth().clickable {open(page)}.heightIn(min=54.dp).padding(horizontal=14.dp,vertical=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Symbol(page.mark,sizeDp=21,tint=c.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(page.title,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.Medium)
                        if(summary.isNotBlank()) Text(summary,color=c.onSurfaceVariant,style=MaterialTheme.typography.bodySmall,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    Box(Modifier.graphicsLayer(rotationZ=180f)) { Symbol(Mark.Chevron,sizeDp=17,tint=c.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
internal fun PreferenceHeader(page:Preference,back:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(end=12.dp),verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick=back) { Symbol(Mark.Back,"Volver a ajustes") }
        Text(page.title,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,letterSpacing=(-.5).sp)
    }
}
