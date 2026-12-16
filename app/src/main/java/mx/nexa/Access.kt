package mx.nexa

import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import org.json.JSONObject

data class Delivery(val method:String="",val next:String="",val deadline:Long=0L,
                    val length:Int=0,val destination:String="",val hint:String="") {
    val numeric get()=method in setOf("TelegramMessage","Sms","Call","MissedCall","Fragment")
    fun seconds(now:Long)=((deadline-now).coerceAtLeast(0)+999)/1000
    fun allowed(now:Long)=next.isNotEmpty() && seconds(now)==0L
    val instruction get()=when(method) {
        "TelegramMessage"->"Abre el chat de servicio Telegram en un dispositivo con la sesión iniciada. Allí encontrarás el código."
        "Sms"->"Revisa los mensajes SMS de tu teléfono."
        "SmsWord"->"Escribe la palabra que llegó por SMS."
        "SmsPhrase"->"Escribe la frase que llegó por SMS."
        "Call"->"Contesta la llamada de Telegram y escucha el código."
        "MissedCall"->"Escribe los últimos $length dígitos de la llamada perdida."
        "FlashCall"->"Introduce el número de la llamada de verificación."
        "Fragment"->"Consulta el código en Fragment para tu número anónimo."
        "Email"->"Revisa el correo de inicio de sesión que indica Telegram."
        "FirebaseAndroid","FirebaseIos"->"Este método requiere la aplicación oficial de Telegram. Usa otra opción si aparece disponible."
        else->"Usa el método de verificación que indique Telegram."
    }
    val nextLabel get()=when(next) {
        "TelegramMessage"->"Recibir en Telegram"
        "Sms","SmsWord","SmsPhrase"->"Solicitar SMS"
        "MissedCall","Call","FlashCall"->"Solicitar llamada"
        "Email"->"Reenviar correo"
        else->"Solicitar otro código"
    }
    companion object {
        fun parse(info:JSONObject,email:Boolean,now:Long):Delivery {
            val type=info.optJSONObject("type")
            val number=info.optString("phone_number").filter { it in '0'..'9' }
            return Delivery(
                if(email) "Email" else type?.optString("@type").orEmpty().removePrefix("authenticationCodeType"),
                if(email) "Email" else info.optJSONObject("next_type")?.optString("@type").orEmpty().removePrefix("authenticationCodeType"),
                now+1000L*info.optInt("timeout").coerceAtLeast(0),
                (if(email) info.optInt("length") else type?.optInt("length") ?: 0).coerceIn(0,64),
                if(email) info.optString("email_address_pattern") else if(number.isNotEmpty()) "••• "+number.takeLast(4) else ""
            )
        }
        fun phone(raw:String):String? {
            val compact=raw.filterNot { it.isWhitespace() || it in "()-" }
            val number=if(compact.startsWith("+")) compact else if(compact.length==10) "+52$compact" else "+$compact"
            return number.takeIf { it.matches(Regex("[+][1-9][0-9]{6,14}")) && (!it.startsWith("+52") || it.length==13) }
        }
    }
}

@Composable
fun AccessScreen(app:Drive,stage:String) {
    val context=LocalContext.current
    val info by app.td.delivery.collectAsState()
    val busy by app.td.authBusy.collectAsState()
    var editing by remember(info) { mutableStateOf(false) }
    val phone=stage=="Teléfono" || editing
    val code=!phone && (stage=="Código" || stage=="Código de correo")
    val password=!phone && stage=="Contraseña 2FA"
    val mail=!phone && stage=="Correo"
    var text by remember(stage,info,editing) { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val number=Delivery.phone(text)
    var remaining by remember(info) { mutableLongStateOf(info.seconds(SystemClock.elapsedRealtime())) }
    LaunchedEffect(info) {
        while(remaining>0) { delay(500);remaining=info.seconds(SystemClock.elapsedRealtime()) }
    }
    val colors=MaterialTheme.colorScheme
    val title=when {
        phone->"Tu número de teléfono"
        password->"Verificación en dos pasos"
        mail->"Correo de acceso"
        info.method=="TelegramMessage"->"Revisa Telegram"
        info.method=="Email"->"Revisa tu correo"
        else->"Código de acceso"
    }
    val enabled=when {
        phone->number!=null
        password->text.isNotEmpty()
        mail->android.util.Patterns.EMAIL_ADDRESS.matcher(text.trim()).matches()
        else->text.isNotBlank() && (!info.numeric || info.length==0 || text.length==info.length)
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=6.dp,vertical=12.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(84.dp).background(colors.primaryContainer,CircleShape),contentAlignment=Alignment.Center) {
            Symbol(if(phone) Mark.Cloud else Mark.Lock,sizeDp=39,tint=colors.onPrimaryContainer)
        }
        Text(title,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
        Text(when {
            phone->"Conecta tu cuenta de Telegram a NexaDrive. Para México escribe 10 dígitos. Para otro país incluye el prefijo internacional."
            password->"Escribe tu contraseña de Telegram."+(if(info.hint.isBlank()) "" else " Pista · "+info.hint)
            mail->"Telegram solicita una dirección de correo para verificar tu cuenta."
            else->info.instruction
        },textAlign=TextAlign.Center,color=colors.onSurfaceVariant)
        if(code && info.destination.isNotBlank()) Text(info.destination,fontWeight=FontWeight.Medium)
        OutlinedTextField(value=text,onValueChange={ raw ->
            text=when {
                phone->raw.take(25)
                code && info.numeric->raw.filter { it in '0'..'9' }.take(if(info.length>0) info.length else 16)
                else->raw
            }
        },enabled=!busy,modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(18.dp),
            label={ Text(when {
                phone->"Número de teléfono"
                password->"Contraseña de Telegram"
                mail->"Correo electrónico"
                info.numeric && info.length>0->"Código de ${info.length} dígitos"
                else->"Código de verificación"
            }) },
            placeholder={if(phone) Text("+52  55 1234 5678")},
            keyboardOptions=KeyboardOptions(autoCorrectEnabled=false,keyboardType=when {
                phone->KeyboardType.Phone
                password->KeyboardType.Password
                mail->KeyboardType.Email
                code && info.numeric->KeyboardType.NumberPassword
                else->KeyboardType.Text
            }),
            textStyle=if(code && info.numeric) LocalTextStyle.current.copy(letterSpacing=6.sp,fontSize=22.sp,textAlign=TextAlign.Center) else LocalTextStyle.current,
            visualTransformation=if(password || code) PasswordVisualTransformation() else VisualTransformation.None)
        Button(enabled=enabled && !busy,onClick={
            if(phone) confirm=true else {
                val input=text
                text=""
                app.act {app.td.submit(stage,input)}
            }
        },modifier=Modifier.fillMaxWidth().height(54.dp),shape=RoundedCornerShape(18.dp)) {
            if(busy) CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)
            else Text(if(phone) "Continuar" else if(mail) "Enviar correo" else "Verificar")
        }
        if(code && info.method=="TelegramMessage") {
            OutlinedButton(onClick={
                val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage("org.telegram.messenger")
                runCatching { context.startActivity(intent) }.onFailure {app.td.error.value="Abre Telegram en el dispositivo donde ya iniciaste sesión."}
            }) {Text("Abrir Telegram")}
        }
        if(code && info.next.isNotEmpty()) {
            TextButton(enabled=!busy && remaining==0L,onClick={
                text=""
                app.act {app.td.resend(info)}
            }) {Text(info.nextLabel+if(remaining>0) " en ${remaining}s" else "")}
        }
        if(code && info.next.isEmpty()) Text("Telegram aún no ofrece otro método de envío.",fontSize=13.sp,color=colors.onSurfaceVariant)
        if(!phone) TextButton(enabled=!busy,onClick={editing=true;app.td.error.value=""}) { Text("Cambiar número") }
        if(editing) TextButton(enabled=!busy,onClick={editing=false}) {Text("Volver")}
        Text("NexaDrive es un cliente independiente. Nunca compartas tu código por chat.",fontSize=12.sp,textAlign=TextAlign.Center,color=colors.onSurfaceVariant)
        TextButton(enabled=!busy,onClick={app.signOut()}){Text("Cambiar credenciales de API")}
    }
    if(confirm && number!=null) AlertDialog(onDismissRequest={confirm=false},title={Text("¿Es correcto este número?")},
        text={Text(number,style=MaterialTheme.typography.titleLarge)},
        confirmButton={TextButton(enabled=!busy,onClick={
            confirm=false
            app.act {app.td.submit(stage,number,phone=true)}
        }){Text("Solicitar código")}},
        dismissButton={TextButton(onClick={confirm=false}){Text("Editar")}})
}
