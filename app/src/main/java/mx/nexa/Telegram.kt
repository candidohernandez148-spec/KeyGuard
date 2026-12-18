package mx.nexa

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.drinkless.tdlib.JsonClient
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.io.File

fun obj(type:String,vararg fields:Pair<String,Any>) = json("@type" to type,*fields)
class MessageMissing:IllegalStateException("Falta un mensaje en Telegram")
open class Telegram(private val ctx:Context,private val store:Secure,private val scope:CoroutineScope) {
    internal val changes=MutableSharedFlow<Change>(extraBufferCapacity=128)
    val connection=MutableStateFlow("")
    val stage=MutableStateFlow("Configurar API")
    val delivery=MutableStateFlow(Delivery())
    val authBusy=MutableStateFlow(false)
    val error=MutableStateFlow("")
    private val seq=AtomicLong()
    private val replies=ConcurrentHashMap<Long,CompletableDeferred<JSONObject>>()
    private var sent=ConcurrentHashMap<Pair<Long,Long>,CompletableDeferred<Long>>()
    @Volatile private var familyChat=0L
    @Volatile private var routing=0L
    suspend fun route(chat:Long,action:suspend (Telegram)->Unit) {
        require((chat<0 || chat==saved) && routing==0L && saved!=0L)
        val account=saved
        val target=object:Telegram(ctx,store,scope) {
            override suspend fun call(q:JSONObject):JSONObject {
                check(this@Telegram.saved==account && this@Telegram.owner!=0L)
                return this@Telegram.call(q)
            }
        }
        target.owner=chat
        target.saved=account
        (target as Telegram).sent=sent
        routing=chat
        try { target.verifyDestination();action(target) }
        finally { routing=0L }
    }
    @Volatile private var client=0
    @Volatile var owner=0L
    @Volatile var saved=0L
    val location=MutableStateFlow("Mensajes guardados")
    private var cfg=JSONObject()
    private var closing=false
    fun start(config:JSONObject) {
        check(client==0)
        cfg=config
        stage.value="Conectando"
        JsonClient.execute(obj("setLogVerbosityLevel","new_verbosity_level" to 0).toString())
        client=JsonClient.createClientId()
        scope.launch {
            while(client!=0) {
                val data=JsonClient.receive(1.0) ?: continue
                val row=JSONObject(data)
                if(row.optInt("@client_id")!=client) continue
                val extra=row.optLong("@extra")
                if(extra!=0L) {
                    replies.remove(extra)?.complete(row)
                    continue
                }
                when(row.optString("@type")) {
                    "updateNewMessage","updateMessageContent","updateDeleteMessages" ->
                        parseChange(saved,row)?.let {changes.tryEmit(it)}
                    "updateConnectionState" -> connection.value=row.optJSONObject("state")?.optString("@type").orEmpty()
                    "updateAuthorizationState" -> {
                        val state=row.getJSONObject("authorization_state")
                        scope.launch { runCatching { auth(state) }.onFailure { error.value=it.message ?: "Error de sesión" } }
                    }
                    "updateMessageSendSucceeded","updateMessageSendFailed" -> {
                        val msg=row.getJSONObject("message")
                        val id=msg.getLong("chat_id") to row.getLong("old_message_id")
                        if(id.first!=owner && id.first!=routing && id.first!=familyChat && id.first!=saved) continue
                        val d=sent.computeIfAbsent(id){CompletableDeferred()}
                        if(row.has("error")) d.completeExceptionally(IllegalStateException("Telegram rechazó el envío"))
                        else d.complete(msg.getLong("id"))
                        scope.launch { delay(900000); sent.remove(id,d) }
                    }
                }
            }
        }
        scope.launch { runCatching { call(obj("getOption","name" to "version")) } }
    }
    @Volatile private var retryAfter=0L
    open suspend fun call(q:JSONObject):JSONObject {
        if(q.optString("@type") in setOf("getMessage","getChatHistory","sendMessage","editMessageMedia","downloadFile","deleteMessages")) {
            val remaining=retryAfter-android.os.SystemClock.elapsedRealtime()
            if(remaining>0) delay(remaining)
        }
        check(client!=0) { "Sesión cerrada" }
        val n=seq.incrementAndGet()
        val d=CompletableDeferred<JSONObject>()
        replies[n]=d
        try {
            JsonClient.send(client,q.put("@extra",n).toString())
            val result=withTimeout(300000){ d.await() }
            if(result.optString("@type")=="error") {
                val code=result.optInt("code")
                if(code==429) {
                    val wait=Regex("(?i)(?:retry after |FLOOD_WAIT_)([0-9]+)").find(result.optString("message"))?.groupValues?.get(1)?.toLongOrNull() ?: 60L
                    retryAfter=android.os.SystemClock.elapsedRealtime()+1000L*wait.coerceIn(1,86400)
                }
                if(q.optString("@type")=="checkChatInviteLink")
                    throw IllegalArgumentException(Invite.failure(code,result.optString("message")))
                if(code==404 && q.optString("@type")=="loadChats") return obj("ok")
                if(code==404 && q.optString("@type")=="getMessage") throw MessageMissing()
                throw TelegramFailure(code,when(code) {
                    429 -> "Demasiados intentos. Espera antes de continuar."
                    401 -> "Sesión no autorizada"
                    else -> "Telegram ($code) · "+result.optString("message").substringBefore(':').take(75)
                })
            }
            return result
        } finally { replies.remove(n) }
    }
    private suspend fun auth(state:JSONObject) {
        val s=state.getString("@type")
        val now=android.os.SystemClock.elapsedRealtime()
        delivery.value=when(s) {
            "authorizationStateWaitCode"->Delivery.parse(state.getJSONObject("code_info"),false,now)
            "authorizationStateWaitEmailCode"->Delivery.parse(state.getJSONObject("code_info"),true,now)
            "authorizationStateWaitPassword"->Delivery(hint=state.optString("password_hint").take(120))
            else->Delivery()
        }
        when(s) {
            "authorizationStateWaitTdlibParameters" -> call(obj("setTdlibParameters",
                "database_directory" to File(ctx.noBackupFilesDir,"td").path,
                "files_directory" to File(ctx.cacheDir,"td").path,
                "database_encryption_key" to cfg.getString("db"),
                "use_file_database" to true,"use_chat_info_database" to true,"use_message_database" to true,
                "api_id" to cfg.getInt("id"),"api_hash" to cfg.getString("hash"),
                "system_language_code" to "es","device_model" to android.os.Build.MODEL,
                "system_version" to android.os.Build.VERSION.RELEASE,"application_version" to BuildConfig.VERSION_NAME))
            "authorizationStateWaitPhoneNumber" -> stage.value="Teléfono"
            "authorizationStateWaitCode" -> stage.value="Código"
            "authorizationStateWaitPassword" -> stage.value="Contraseña 2FA"
            "authorizationStateWaitEmailAddress" -> stage.value="Correo"
            "authorizationStateWaitEmailCode" -> stage.value="Código de correo"
            "authorizationStateReady" -> {
                val uid=call(obj("getMe")).getLong("id")
                saved=call(obj("createPrivateChat","user_id" to uid,"force" to true)).getLong("id")
                val previous=store.read("destination-$saved")?.toLongOrNull()
                owner=Reliability.destination(saved,previous)
                location.value="Mensajes guardados"
                if(owner!=saved) {
                    location.value="Canal pendiente de verificar"
                    try { withTimeout(12000) { verifyDestination() } }
                    catch(e:Exception) {
                        error.value="Canal pendiente. Sincroniza para reintentar o elige otro destino en Ajustes."
                    }
                }
                stage.value="Listo"
            }
            "authorizationStateLoggingOut","authorizationStateClosing" -> stage.value="Cerrando"
            "authorizationStateClosed" -> {
                val wipe=closing || owner!=0L
                owner=0
                if(wipe) {
                    File(ctx.noBackupFilesDir,"td").deleteRecursively()
                    File(ctx.cacheDir,"td").deleteRecursively()
                    (ctx as? Drive)?.vault?.let { v -> v.database.erase();v.blocks.trim() }
                    ctx.noBackupFilesDir.listFiles()?.filter { it.name.startsWith("thumb-") }?.forEach { it.delete() }
                    store.clearSession()
                    saved=0L
                }
                closing=false
                client=0
                stage.value="Configurar API"
            }
            else -> stage.value="Autorización no compatible"
        }
    }
    suspend fun verifyDestination() {
        val current=owner
        check(current!=0L)
        if(current==saved) return
        val group=store.read("group-$saved-$current")?.toLongOrNull()
        val verified=channel(current,group)
        check(owner==current)
        location.value=verified.name
    }
    suspend fun submit(expected:String,value:String,phone:Boolean=false) {
        if(!authBusy.compareAndSet(false,true)) return
        try {
            if(stage.value!=expected) return
            if(phone) {
                require(Delivery.phone(value)==value)
                call(obj("setAuthenticationPhoneNumber","phone_number" to value))
                return
            }
            login(value)
        } catch(e:TelegramFailure) {
            val text=e.message.orEmpty()
            throw IllegalStateException(when {
                e.code==429 -> "Telegram pidió esperar antes de volver a intentarlo."
                "PHONE_NUMBER_INVALID" in text -> "Verifica el número y el prefijo internacional."
                "PHONE_NUMBER_BANNED" in text -> "Telegram ha bloqueado este número."
                "PHONE_CODE_EXPIRED" in text -> "Este código caducó. Solicita uno nuevo."
                "PASSWORD_HASH_INVALID" in text -> "La contraseña de Telegram es incorrecta."
                "CODE_INVALID" in text || "CODE_EMPTY" in text -> "El código no es válido. Revisa el último que recibiste."
                else -> "Telegram no completó el acceso (${e.code}). Revisa tus datos."
            })
        } finally { authBusy.value=false }
    }
    suspend fun resend(expected:Delivery) {
        if(!authBusy.compareAndSet(false,true)) return
        try {
            if(stage.value !in setOf("Código","Código de correo") || delivery.value!=expected ||
                !expected.allowed(android.os.SystemClock.elapsedRealtime())) return
            val waiting=expected.copy(deadline=android.os.SystemClock.elapsedRealtime()+30000L)
            delivery.value=waiting
            call(obj("resendAuthenticationCode","reason" to obj("resendCodeReasonUserRequest")))
        } finally { authBusy.value=false }
    }
    private suspend fun login(value:String) {
        val q=when(stage.value) {
            "Código" -> obj("checkAuthenticationCode","code" to value.trim())
            "Contraseña 2FA" -> obj("checkAuthenticationPassword","password" to value)
            "Correo" -> obj("setAuthenticationEmailAddress","email_address" to value.trim())
            "Código de correo" -> obj("checkAuthenticationEmailCode","code" to obj("emailAddressAuthenticationCode","code" to value.trim()))
            else -> return
        }
        call(q)
    }
    suspend fun logout() {
        closing=true
        try { call(obj(if(owner==0L) "close" else "logOut")) }
        catch(e:Exception) { closing=false;throw e }
    }
    internal suspend fun sendFamily(file:File,tag:String,chat:Long,account:Long):Long {
        check(chat<0 && account==saved && familyChat==0L && tag.startsWith("NF1/"))
        familyChat=chat
        try { return send(file,tag,chat=chat) } finally { familyChat=0L }
    }
    suspend fun send(file:File,tag:String,replace:Long?=null,chat:Long=owner):Long {
        require(chat==owner || chat==saved || (chat<0 && chat==familyChat && tag.startsWith("NF1/")))
        val doc=obj("inputDocument","document" to obj("inputFileLocal","path" to file.path),"disable_content_type_detection" to true)
        val input=obj("inputMessageDocument","document" to doc,"caption" to obj("formattedText","text" to tag))
        if(replace!=null) {
            val edited=call(obj("editMessageMedia","chat_id" to owner,"message_id" to replace,
                "input_message_content" to input))
            check(edited.getLong("id")==replace)
            return replace
        }
        val reply=call(obj("sendMessage","chat_id" to chat,"input_message_content" to input))
        val id=reply.getLong("id")
        if(reply.isNull("sending_state")) return id
        val k=chat to id
        try { return withTimeout(900000) { sent.computeIfAbsent(k){CompletableDeferred()}.await() } }
        finally { sent.remove(k) }
    }
    suspend fun message(id:Long)=call(obj("getMessage","chat_id" to owner,"message_id" to id))
    suspend fun read(msg:JSONObject,tag:String):ByteArray {
        val content=msg.getJSONObject("content")
        require(content.getJSONObject("caption").getString("text")==tag)
        val doc=content.getJSONObject("document").getJSONObject("document")
        require(doc.getLong("size") in 1..17000000)
        val file=call(obj("downloadFile","file_id" to doc.getInt("id"),"priority" to 8,"synchronous" to true))
        val local=file.getJSONObject("local")
        if(!local.getBoolean("is_downloading_completed")) throw java.io.IOException("Descarga incompleta")
        val path=File(local.getString("path"))
        if(!path.isFile || path.length()!=doc.getLong("size")) throw java.io.IOException("Archivo incompleto")
        return path.readBytes().also { if(it.size.toLong()!=doc.getLong("size")) throw java.io.IOException("Descarga truncada") }
    }
}
