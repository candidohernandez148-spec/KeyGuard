package mx.nexa

import android.net.Uri
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class UpgradeTest {
    @Test fun signedReadOnlyAndIncrementalReplay() {
        val owner=FamilyKeys.create(111)
        val guest=FamilyKeys.create(222)
        val root=owner.device().signer()
        val master=FamilyLedger(-88,root,owner)
        val grant=Record(1,ROSTER,master.access(listOf(owner.device(),guest.device()),true))
        master.replay(listOf(grant))
        val member=FamilyLedger(-88,root,guest).apply { replay(listOf(grant)) }
        val body=json("op" to "add","uid" to "photo","title" to "foto","hash" to "abc","mime" to "image/jpeg")
        val first=Record(2,EVENT,member.event(body))
        val next=master.fork().apply {replay(listOf(first))}
        assertTrue(master.files.isEmpty())
        assertEquals(222L,next.files.getValue("photo").author)
        val limited=JSONObject(guest.device().toString()).put("readOnly",true)
        val update=Record(3,ROSTER,next.access(listOf(owner.device(),limited),false))
        val restricted=member.fork().apply {replay(listOf(first,update))}
        assertFalse(restricted.writable)
        assertTrue(runCatching {restricted.event(body)}.isFailure)
        val rebuilt=FamilyLedger(-88,root,guest).apply {replay(listOf(grant,first,update))}
        assertEquals(rebuilt.files.keys,restricted.files.keys)
        assertEquals(rebuilt.activity.toList(),restricted.activity.toList())
        assertTrue(rebuilt.activity.first().contains("Permiso"))
        assertFalse(rebuilt.writable)
        val incremental=member.fork()
        incremental.replay(listOf(first))
        incremental.replay(listOf(update))
        assertEquals(rebuilt.activity.toList(),incremental.activity.toList())
        assertEquals("Permiso actualizado · 222",incremental.activity.first())
    }
    @Test fun healthSeparatesActiveDuplicatesAndMissingParts() {
        fun item(id:Long,empty:Boolean=false,trash:Long=0L)=Entry(id,json("uid" to "n$id","name" to "file",
            "folder" to "album","size" to 1024L,"sha" to "abc","mime" to "image/jpeg",
            "trash" to trash,"parts" to if(empty) JSONArray() else JSONArray().put(id)))
        val facts=StorageFacts.scan(listOf(item(1),item(2,true),item(3,true,1)))
        assertEquals(StorageFacts(2,0,1024,1),facts)
    }
    @Test fun priorityAndEstimates() {
        val now=1900000000000L
        fun row(name:String,bytes:Long,date:Long)=LocalMedia(Uri.parse("content://sample/$name"),name,"image/jpeg","Test",date,bytes,date,"folder")
        val queue=listOf(row("old",12,now-800000000),row("big",22000000,now),row("recent",512,now-500))
        assertEquals(listOf("recent","big","old"),BackupPolicy.order(queue,now).map {it.name})
        assertEquals("Calculando…",BackupPolicy.remaining(0,100,0))
        assertEquals("≈ 5 s",BackupPolicy.remaining(50,100,10))
        assertEquals("Finalizando",BackupPolicy.remaining(100,100,10))
    }
    @Test fun updateNotesOmitInstallationPayload() {
        val u=ReleaseCheck.Update("v1.2.0",false).withNotes("## Cambios\n- Mejoras de galería\n### Instalación\nSHA-256: demo")
        assertEquals("Cambios\nMejoras de galería",u.notes)
    }
}
