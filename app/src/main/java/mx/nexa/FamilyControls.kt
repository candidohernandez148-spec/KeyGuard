package mx.nexa

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp

@Composable
internal fun FamilyControls(service:FamilyLibrary,state:FamilyView,busy:Boolean,ask:(String,()->Unit)->Unit) {
    var expanded by remember(state.chat) {mutableStateOf(false)}
    var activity by remember(state.chat) {mutableStateOf(false)}
    val key=service.maintenanceKey(state.chat)
    var automatic by remember(key) {mutableStateOf(service.store.read(key)!=null)}
    SharedAlerts(service,state)
    if(state.newDevices>0) {
        Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.tertiaryContainer) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("Dispositivos nuevos · "+state.newDevices)
                TextButton(onClick={expanded=true;service.launch {acknowledgeDevices()}}) {Text("Revisar accesos")}
            }
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(if(state.owner) "Copia diaria del índice compartido" else "Sincronizar cada hora",Modifier.weight(1f))
        Switch(automatic,{service.maintenance(it);automatic=it},enabled=!busy)
    }
    if(automatic) Text("Red sin límite · Última revisión: "+recentTime(service.store.read("$key-last")),style=MaterialTheme.typography.bodySmall)
    Row {
        TextButton(onClick={expanded=!expanded}) {Text("Dispositivos · "+state.members.size)}
        TextButton(onClick={activity=!activity}) {Text("Actividad")}
    }
    if(expanded) {
        Text("Los permisos se aplican en NexaDrive 1.2.0 y posteriores. Revisa también los permisos del canal en Telegram.",style=MaterialTheme.typography.bodySmall)
        state.members.forEachIndexed {i,device->
            val code=FamilyKeys.fingerprint(device.signer())
            val readOnly=device.optBoolean("readOnly")
            Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(12.dp)) {
                    Text(when { i==0->"Propietario";device.user()==state.account->"Mi cuenta";else->"Cuenta "+device.user()})
                    Text(code,style=MaterialTheme.typography.bodySmall)
                    DeviceName(service,state.chat,code)
                    if(state.owner && i>0 && !readOnly) {
                        val denied=device.optBoolean("noRemoval")
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("Retirar sus aportes",Modifier.weight(1f))
                            Switch(!denied,{enabled->
                                ask(if(enabled) "¿Permitir que retire sus archivos compartidos?" else "¿Conservar sus aportes en la galería aunque tenga permiso de subir?") {
                                    service.launch {deviceAccess(device.signer(),false,state.version,!enabled)}
                                }
                            },enabled=!busy)
                        }
                    }
                    if(i>0) Text(if(readOnly) "Solo lectura" else "Puede aportar si Telegram lo permite",style=MaterialTheme.typography.bodySmall)
                    if(state.owner && i>0) Row {
                        TextButton(enabled=!busy,onClick={
                            val label=if(readOnly) "Permitir cargas" else "Dejar solo lectura"
                            ask("$label en el dispositivo $code") {service.launch {deviceAccess(device.signer(),!readOnly,state.version)}}
                        }) {Text(if(readOnly) "Permitir cargas" else "Solo lectura")}
                        TextButton(enabled=!busy,onClick={
                            ask("Retirar $code y renovar la clave para cargas futuras. Los demás equipos conservarán acceso.") {
                                service.launch { deviceAccess(device.signer(),null,state.version) }
                            }
                        }) {Text("Retirar")}
                    }
                }
            }
        }
    }
    if(activity) {
        Text("Últimos cambios",style=MaterialTheme.typography.titleMedium)
        state.activity.forEach { Text(it,style=MaterialTheme.typography.bodySmall,maxLines=2) }
    }
}
