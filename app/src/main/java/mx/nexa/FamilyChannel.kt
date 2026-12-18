package mx.nexa

import org.json.JSONObject
import java.io.File

internal class FamilyChannel(val app:Drive,val account:Long,val chat:Long) {
    val td get()=app.td
    fun guard()=check(account>0 && td.saved==account && app.ready.value && td.stage.value=="Listo") { "Cambió la sesión" }
    suspend fun rights():Pair<Boolean,Boolean> {
        guard()
        val c=td.call(obj("getChat","chat_id" to chat))
        val type=c.getJSONObject("type")
        require(type.optBoolean("is_channel") && c.optInt("message_auto_delete_time")==0) { "Elige un canal sin borrado automático" }
        val group=td.call(obj("getSupergroup","supergroup_id" to type.getLong("supergroup_id")))
        require((group.optJSONObject("usernames")?.optJSONArray("active_usernames")?.length() ?: 0)==0 &&
            !group.optBoolean("has_location") && !group.optBoolean("has_linked_chat")) { "El canal debe ser privado y sin grupo vinculado" }
        val status=group.getJSONObject("status")
        val kind=status.getString("@type")
        require(kind in listOf("chatMemberStatusCreator","chatMemberStatusAdministrator","chatMemberStatusMember")) { "Sin acceso al canal" }
        val creator=kind=="chatMemberStatusCreator"
        guard()
        return creator to (creator || status.optJSONObject("rights")?.optBoolean("can_post_messages")==true)
    }
    suspend fun member(user:Long):String {
        guard()
        val status=td.call(obj("getChatMember","chat_id" to chat,"member_id" to obj("messageSenderUser","user_id" to user)))
            .getJSONObject("status").getString("@type")
        require(status in listOf("chatMemberStatusMember","chatMemberStatusAdministrator")) { "El invitado debe entrar primero al canal" }
        val data=td.call(obj("getUser","user_id" to user))
        return data.optString("first_name")+" "+data.optString("last_name")+" · "+user
    }
    suspend fun invite(hours:Int,reusable:Boolean):String {
        require(rights().first && hours in listOf(1,24,168))
        val link=td.call(obj("createChatInviteLink","chat_id" to chat,"name" to "NexaDrive",
            "expiration_date" to (System.currentTimeMillis()/1000+hours*3600),
            "member_limit" to if(reusable) 0 else 1,"creates_join_request" to false))
        return Invite.normalize(link.getString("invite_link"))
    }
    suspend fun revoke(url:String) {
        require(rights().first)
        td.call(obj("revokeChatInviteLink","chat_id" to chat,"invite_link" to Invite.normalize(url)))
    }
    suspend fun post(tag:String,bytes:ByteArray):Long {
        guard()
        val f=File.createTempFile("family-",".bin",app.cacheDir)
        try {
            f.writeBytes(bytes)
            guard()
            return td.sendFamily(f,tag,chat,account)
        } finally { f.delete() }
    }
    suspend fun read(id:Long,tag:String):ByteArray {
        guard()
        val msg=Reliability.read { guard();td.call(obj("getMessage","chat_id" to chat,"message_id" to id)) }
        require(msg.getLong("chat_id")==chat && msg.getLong("id")==id)
        return Reliability.read {guard();td.read(msg,tag)}.also { guard() }
    }
    suspend fun history(after:Long,visit:suspend (Long,String)->Unit) {
        var cursor=0L
        while(true) {
            guard()
            suspend fun page()=Reliability.read { guard();td.call(obj("getChatHistory","chat_id" to chat,"from_message_id" to cursor,
                "offset" to 0,"limit" to 100,"only_local" to false)).getJSONArray("messages") }
            var rows=page()
            if(rows.length()==0) {kotlinx.coroutines.delay(600);rows=page()}
            if(rows.length()==0) {
                if(after>0 && cursor==0L) error("No se pudo comprobar el historial")
                return
            }
            var next=cursor
            for(i in 0 until rows.length()) {
                val row=rows.getJSONObject(i)
                val id=row.getLong("id")
                if(id<=after) return
                if(cursor>0 && id>=cursor) continue
                next=id
                val c=row.optJSONObject("content") ?: continue
                if(c.optString("@type")=="messageDocument" && row.isNull("sending_state"))
                    visit(id,c.optJSONObject("caption")?.optString("text").orEmpty())
            }
            if(next==cursor) return
            cursor=next
        }
    }
}
