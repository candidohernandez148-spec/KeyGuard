package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class InviteTest {
    @Test fun preservesCaseAndPlus() {
        val expected="https://t.me/+Test_Only-AbCd12"
        for(value in listOf(expected,"t.me/+Test_Only-AbCd12","  https://t.me/joinchat/Test_Only-AbCd12  "))
            assertEquals(expected,Invite.normalize(value))
    }
    @Test fun rejectsLookalikesAndPublicNames() {
        for(value in listOf("https://t.me.fake/+Test_Only-AbCd12","https://t.me/publicname",
            "https://example.org/t.me/+Test_Only-AbCd12","https://t.me/+","t.me/+Test_Only-AbCd12?other")) {
            val error=assertThrows(IllegalArgumentException::class.java){ Invite.normalize(value) }
            assertFalse(error.message.orEmpty().contains("Test_Only"))
        }
    }
    @Test fun onlyAccessiblePrivateChannels() {
        val channel="inviteLinkChatTypeChannel"
        assertEquals(-1001234567890L,Invite.channelId(-1001234567890L,channel,false))
        assertThrows(IllegalArgumentException::class.java) { Invite.channelId(0,channel,false) }
        assertThrows(IllegalArgumentException::class.java) { Invite.channelId(-1,channel,true) }
        assertThrows(IllegalArgumentException::class.java) { Invite.channelId(-1,"inviteLinkChatTypeSupergroup",false) }
    }
    @Test fun telegramErrorsNeverEchoInput() {
        assertFalse(Invite.failure(400,"INVITE_HASH_INVALID Test_Only").contains("Test_Only"))
        assertTrue(Invite.failure(400,"INVITE_HASH_EXPIRED").contains("caducó"))
    }
}
