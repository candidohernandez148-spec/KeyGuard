package mx.nexa

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class FamilyTest {
    @Test fun rotatingAccessAndRecoveringOnAnotherAccount() {
        val a=FamilyKeys.create(1001)
        val b=FamilyKeys.create(2002)
        val root=a.device().signer()
        val records=mutableListOf<Record>()
        fun open(identity:JSONObject)=FamilyLedger(-100123,root,identity).apply {replay(records)}
        val first=FamilyLedger(-100123,root,a)
        records.add(Record(1,ROSTER,first.access(listOf(a.device()),true)))
        fun add(identity:JSONObject,n:Long) {
            val body=json("op" to "add","title" to "photo","uid" to "uid$n","mime" to "image/jpeg","hash" to "hash$n")
            records.add(Record(n,EVENT,open(identity).event(body)))
        }
        add(a,2)
        assertTrue(runCatching {open(b)}.isFailure)
        records.add(Record(3,ROSTER,open(a).access(listOf(a.device(),b.device()),false)))
        assertEquals(1,open(b).files.size)
        add(b,4)
        assertEquals(open(a).files.keys,open(b).files.keys)
        val packed=FamilySnapshots.encode(open(a),records)
        val recovered=FamilySnapshots.decode(open(b),packed,5)
        val rebuilt=FamilyLedger(-100123,root,b).apply { replay(recovered) }
        assertEquals(open(a).files.keys,rebuilt.files.keys)
        assertTrue(runCatching { FamilySnapshots.decode(open(b),packed,3) }.isFailure)
        val forbidden=json("op" to "trash","prev" to 2,"uid" to "uid2","trash" to 100L)
        records.add(Record(5,EVENT,open(b).event(forbidden)))
        assertEquals(0L,open(a).files.getValue("uid2").trash)
        val old=open(b)
        records.add(Record(6,ROSTER,open(a).access(listOf(a.device()),true)))
        add(a,7)
        assertTrue(runCatching {open(b)}.isFailure)
        assertFalse(old.keys.has(open(a).roster.getString("key")))
        assertEquals(3,open(a).files.size)
        fun change(n:Long,op:String,previous:Long,trash:Long) {
            val data=json("op" to op,"uid" to "uid4","prev" to previous,"trash" to trash)
            records.add(Record(n,EVENT,open(a).event(data)))
        }
        change(8,"trash",4,1)
        change(9,"trash",8,0)
        assertEquals(0L,open(a).files.getValue("uid4").trash)
        change(10,"trash",9,2)
        change(11,"purge",10,0)
        change(12,"trash",11,0)
        assertTrue(open(a).files.getValue("uid4").purged)
        val key=randomKey()
        val plain="video fragmentado".toByteArray()
        val block=FamilyKeys.cipher(key,plain,"NF1/file/id/0")
        assertArrayEquals(plain,FamilyKeys.cipher(key,block,"NF1/file/id/0",true))
        assertTrue(runCatching {FamilyKeys.cipher(key,block,"NF1/file/id/1",true)}.isFailure)
        val changed=JSONObject(records.last().bytes.decodeToString()).put("sig","AAAA")
        assertTrue(runCatching {FamilyKeys.verify(changed,root)}.isFailure)
    }
    @Test fun linkAndQrCarryNoPrivateKey() {
        val link="https://t.me/+abcdefghijk"
        val code="ABCD-AAAA-BBBB-CCCC-DDDD"
        val text=FamilyInvite.format(link,code)
        assertEquals(link to code,FamilyInvite.parse("Entra\n$text\n$link"))
        assertEquals(link to "",FamilyInvite.parse(link))
        assertTrue(runCatching {FamilyInvite.parse("https://t.me.invalid/+abcdefghijk")}.isFailure)
        assertEquals(640,FamilyInvite.qr(text).width)
    }
}
