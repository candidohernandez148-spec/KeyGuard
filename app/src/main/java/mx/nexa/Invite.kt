package mx.nexa

/** Parse locally. Only TDLib receives the canonical invitation, never the title search. */
object Invite {
    private val format=Regex("""(?i:(?:https://)?t[.]me/(?:[+]|joinchat/))([A-Za-z0-9_-]{8,128})/?""")
    fun normalize(raw:String):String {
        val match=requireNotNull(format.matchEntire(raw.trim())) {
            "Pega la invitación privada completa de Telegram (https://t.me/+…)."
        }
        return "https://t.me/+"+match.groupValues[1]
    }

    fun channelId(id:Long,type:String,publicChat:Boolean):Long {
        require(type=="inviteLinkChatTypeChannel") { "La invitación no corresponde a un canal." }
        require(!publicChat) { "Selecciona un canal privado." }
        require(id<0L) { "Abre el canal en Telegram y comprueba que usas la cuenta que lo creó." }
        return id
    }

    fun failure(code:Int,reason:String)=when {
        code==429 -> "Telegram pide esperar. Vuelve a intentarlo más tarde."
        code==401 -> "Inicia sesión de nuevo en Telegram."
        reason.contains("INVITE_HASH_EXPIRED") -> "La invitación caducó o se revocó. Genera otra en Telegram."
        reason.contains("INVITE_HASH_INVALID") -> "Telegram no reconoce la invitación. Copia el enlace completo."
        else -> "No se pudo verificar la invitación. Revisa la conexión y el acceso al canal."
    }
}
