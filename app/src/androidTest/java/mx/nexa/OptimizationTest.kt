package mx.nexa

import org.junit.Assert.*
import org.junit.Test

class OptimizationTest {
    @Test fun scanFiftyThousandKeysWithoutSkips() {
        var pages=0
        val rows=IndexPages.read({ cursor->
            pages++
            val top=minOf(cursor-1,50000L)
            List(minOf(top,IndexPages.size.toLong()).toInt()){top-it}
        },{it},{it})
        assertEquals(50000,rows.size)
        assertEquals(261,pages)
        assertTrue(rows.withIndex().all { it.value==50000L-it.index })
        assertTrue(runCatching { IndexPages.read({listOf(3L,3L)},{it},{it}) }.isFailure)
    }
    @Test fun eventRoutingAndConstraints() {
        fun update(tag:String)=obj("updateNewMessage","message" to json("chat_id" to -100L,"content" to json("caption" to json("text" to tag))))
        assertNull(parseChange(1,update("NF1/file/a/1")))
        assertEquals(Change(1,-100,true,false),parseChange(1,update("NF1/event")))
        assertEquals(Change(1,-100,false,false),parseChange(1,update("NX1/index")))
        assertEquals(1,SyncPolicy.lanes(true,512,7000000))
        assertEquals(3,SyncPolicy.lanes(false,512,7000000))
        assertTrue(SyncPolicy.quickMatch(33,33,"abc",null))
        assertFalse(SyncPolicy.quickMatch(33,33,"abc","xyz"))
    }
    @Test fun favoritesDoNotAlterRevisionAndRemovalCanBeDenied() {
        val owner=FamilyKeys.create(11).device()
        val other=FamilyKeys.create(22)
        val ledger=FamilyLedger(-55,owner.signer(),other)
        val author=other.device().put("noRemoval",true)
        ledger.apply(1,author,json("op" to "add","uid" to "file","title" to "foto","hash" to "abc","mime" to "image/jpeg"))
        ledger.apply(2,author,json("op" to "favorite","uid" to "file","prev" to -1L,"value" to true))
        ledger.apply(3,author,json("op" to "trash","uid" to "file","prev" to 1L,"trash" to 123L))
        val item=ledger.files.getValue("file")
        assertTrue(item.meta.getBoolean("favorite"))
        assertEquals(1L,item.revision)
        assertEquals(0L,item.trash)
        assertTrue(FamilyPolicy.mayRemove(true,true,false,false))
    }
    @Test fun verificationRejectsDifferentBytes() {
        val payload=byteArrayOf(1,2,3)
        val expected=Integrity.sha256(payload)
        Integrity.verifyBlock(expected,payload)
        assertTrue(runCatching {Integrity.verifyBlock(expected,byteArrayOf(1,2,4))}.isFailure)
    }
}
