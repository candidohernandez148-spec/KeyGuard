package mx.nexa

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class ChannelDetach(val user:Long,val channel:Destination,val active:Boolean,val shared:Boolean) {
    init {require(user>0 && channel.id<0)}
    fun withoutChannel(profile:JSONObject):JSONObject {
        val copy=JSONObject(profile.toString())
        val id=channel.id.toString()
        require(copy.getLong("account")==user && (copy.getLong("active")==channel.id)==active)
        val names=copy.getJSONObject("channels")
        require(active || shared || names.has(id)) { "El canal ya no está vinculado." }
        names.remove(id)
        copy.getJSONObject("groups").remove(id)
        if(active) copy.put("active",user)
        return copy
    }
}

@Composable
internal fun DetachDialog(request:ChannelDetach,busy:Boolean,cancel:()->Unit,confirm:()->Unit) {
    AlertDialog(onDismissRequest=cancel,title={Text("¿Desvincular canal?")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(request.channel.name+" · "+request.channel.id,style=MaterialTheme.typography.titleMedium)
            Text("Se quitará de este teléfono. Seguirás en el canal y conservarás los archivos de Telegram y del dispositivo.")
            if(request.active) Text("El destino volverá a Mensajes guardados. Se detendrán los respaldos personales y se pausarán las transferencias del canal.")
            else Text("Se pausarán las transferencias de este canal. El destino personal actual se mantendrá.")
            if(request.shared) Text("También se desconectará la biblioteca compartida y se detendrán sus respaldos aquí. Puedes volver desde Almacenamiento compartido.")
        }
    },confirmButton={TextButton(enabled=!busy,onClick=confirm){Text("Desvincular")}},
        dismissButton={TextButton(onClick=cancel){Text("Cancelar")}})
}
