package mx.nexa

import android.Manifest
import android.os.Build
import android.app.NotificationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp

internal fun FamilyLibrary.aliasKey(chat:Long,code:String)="device-name-$account-$chat-$code"

@Composable
internal fun SharedAlerts(service:FamilyLibrary,state:FamilyView) {
    val key="family-alerts-"+state.account
    val manager=service.app.getSystemService(NotificationManager::class.java)
    var on by remember(key) {mutableStateOf(manager.areNotificationsEnabled() && service.store.read(key)=="yes")}
    fun save(value:Boolean) {
        on=value
        service.store.put(key,if(value) "yes" else "no")
        if(!value) {manager.cancel(611);manager.cancel(612)}
    }
    val request=rememberLauncherForActivityResult(RequestPermission()) {save(it)}
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Avisar de nuevas fotos, videos y dispositivos",Modifier.weight(1f))
        Switch(on,{if(it && Build.VERSION.SDK_INT>=33) request.launch(Manifest.permission.POST_NOTIFICATIONS) else save(it)})
    }
    if(on) Text("Al sincronizar, sin mostrar nombres en la notificación.",style=MaterialTheme.typography.bodySmall)
}

@Composable
internal fun DeviceName(service:FamilyLibrary,chat:Long,code:String) {
    val key=service.aliasKey(chat,code)
    var current by remember(key) {mutableStateOf(service.store.read(key).orEmpty())}
    var edit by remember(key) {mutableStateOf(false)}
    TextButton(onClick={edit=true}) {Text(current.ifBlank {"Dar nombre al equipo"})}
    if(edit) {
        var draft by remember {mutableStateOf(current)}
        AlertDialog(onDismissRequest={edit=false},title={Text("Nombre en este teléfono")},
            text={OutlinedTextField(draft,{draft=it.take(32)},singleLine=true,label={Text("Nombre del equipo")})},
            confirmButton={TextButton(onClick={
                current=FamilyPolicy.alias(draft)
                if(current.isEmpty()) service.store.remove(key) else service.store.put(key,current)
                edit=false
            }) {Text("Guardar")}},dismissButton={TextButton(onClick={edit=false}){Text("Cancelar")}})
    }
}
