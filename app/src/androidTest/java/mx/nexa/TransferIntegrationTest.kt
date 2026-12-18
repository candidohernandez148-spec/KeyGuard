package mx.nexa

import android.net.Uri
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.*

class TransferIntegrationTest {
    @get:Rule val screen=createAndroidComposeRule<ComponentActivity>()

    @Test fun encryptedTransferWithInterruptedDownload() {
        val app=screen.activity.application as Drive
        val isolated=object:ContextWrapper(app) {
            override fun getSharedPreferences(name:String,mode:Int)=app.getSharedPreferences("fixture-"+name,mode)
        }
        val secrets=Secure(isolated)
        secrets.clear()
        secrets.put("key",randomKey().b64())
        secrets.put("limit-cache","0")
        val root=File(app.cacheDir,UUID.randomUUID().toString()).apply {mkdirs()}
        val files=java.util.concurrent.ConcurrentHashMap<Long,JSONObject>()
        val counter=AtomicInteger(1000)
        var fail=-1L
        var interruptHistory=false
        var hideHistory=false
        var historyFailures=0
        val reads=java.util.concurrent.ConcurrentHashMap<Long,Int>()
        val gateway=object:Telegram(isolated,secrets,app.scope) {
            override suspend fun call(q:JSONObject):JSONObject {
                return when(q.getString("@type")) {
                    "sendMessage","editMessageMedia" -> {
                        val id=if(q.has("message_id")) q.getLong("message_id") else counter.incrementAndGet().toLong()
                        val data=q.getJSONObject("input_message_content")
                        val source=File(data.getJSONObject("document").getJSONObject("document").getString("path"))
                        val dest=source.copyTo(File(root,"block-$id"),overwrite=true)
                        val content=obj("messageDocument","caption" to data.getJSONObject("caption"),
                            "document" to json("document" to json("size" to dest.length(),"id" to id)))
                        json("id" to id,"content" to content).also { files[id]=it }
                    }
                    "deleteMessages" -> {
                        Assert.assertEquals(owner,q.getLong("chat_id"))
                        val ids=q.getJSONArray("message_ids")
                        repeat(ids.length()) { files.remove(ids.getLong(it)) }
                        obj("ok")
                    }
                    "getChat" -> json("id" to q.getLong("chat_id"),"message_auto_delete_time" to 0)
                    "searchChatMessages" -> json("messages" to org.json.JSONArray(files.values.map { it.put("chat_id",saved).put("sender_id",obj("messageSenderUser","user_id" to saved)) }))
                    "getChatHistory" -> {
                        val cursor=q.getLong("from_message_id")
                        if(interruptHistory && cursor!=0L) throw TelegramFailure(429,"pause")
                        if(historyFailures>0) {historyFailures--;throw IOException("network")}
                        val page=files.toSortedMap(reverseOrder()).filterKeys {cursor==0L || it<cursor}.values.toList()
                        json("messages" to org.json.JSONArray(if(hideHistory) emptyList() else page))
                    }
                    "getMessage" -> files[q.getLong("message_id")] ?: throw MessageMissing()
                    "downloadFile" -> {
                        val id=q.getLong("file_id")
                        if(id==fail) throw IOException("simulated interruption")
                        reads[id]=(reads[id] ?: 0)+1
                        json("local" to json("path" to File(root,"block-$id").path,"is_downloading_completed" to true))
                    }
                    else -> error("Unexpected request")
                }
            }
        }
        gateway.saved=90001
        gateway.owner=90001
        val vault=Vault(isolated,gateway,secrets)
        val token="work-"+UUID.randomUUID().toString()
        try {
            runBlocking(Dispatchers.IO) {
                val input=File(root,"source.bin")
                input.outputStream().use { out->
                    repeat(128){ out.write(ByteArray(65536){it.toByte()}) }
                    out.write(byteArrayOf(10,20,30))
                }
                gateway.stage.value="Listo"
                val id=gateway.saved
                val link=AccountLink(secrets,gateway)
                val originalKey=requireNotNull(secrets.read("key"))
                val config=json("id" to 123,"hash" to "0123456789abcdef0123456789abcdef").toString()
                secrets.put("config",config)
                link.activate(id,originalKey)
                link.remember(id)
                link.publish(isolated,id)
                val encrypted=link.seal(id)
                val damaged=encrypted.clone()
                damaged[damaged.lastIndex]=(damaged.last().toInt() xor 1).toByte()
                Assert.assertTrue(runCatching { link.unseal(id,damaged) }.isFailure)
                secrets.clearSession()
                Assert.assertNull(secrets.read("key"))
                Assert.assertEquals(originalKey,link.local(id)?.getString("key"))
                gateway.saved=id+1
                gateway.owner=id+1
                secrets.put("config",config)
                Assert.assertNull(link.local(id+1))
                Assert.assertTrue(runCatching {link.unseal(id+1,encrypted)}.isFailure)
                gateway.saved=id
                gateway.owner=id
                link.forget(id)
                Assert.assertNull(link.local(id))
                secrets.put("config",config.replace("abcdef","fedcba"))
                Assert.assertTrue(runCatching {link.find(id)}.isFailure)
                secrets.put("config",config)
                link.apply(requireNotNull(link.find(id)),id)
                Assert.assertEquals(originalKey,secrets.read("key"))
                files.clear()
                secrets.put("limit-cache","0")
                val original=Uri.fromFile(input)
                vault.upload(original,"test")
                val item=vault.entries.value.single()
                Assert.assertEquals(2,item.parts.length())
                Assert.assertEquals(3,files.size)
                val first=item.parts.getLong(0)
                val second=item.parts.getLong(1)
                Assert.assertTrue(File(root,"block-$first").length()<input.length())
                val duplicate=File(root,"copy.bin")
                input.copyTo(duplicate)
                vault.upload(Uri.fromFile(duplicate),"test")
                Assert.assertEquals(3,files.size)
                val output=File(root,"output.bin")
                fail=second
                val attempt=runCatching {vault.download(item,Uri.fromFile(output),token)}
                Assert.assertTrue(attempt.exceptionOrNull() is IOException)
                Assert.assertFalse(output.exists())
                Assert.assertEquals(1,reads.getValue(first))
                fail=-1
                vault.download(item,Uri.fromFile(output),token)
                Assert.assertEquals(1,reads.getValue(first))
                Assert.assertEquals(isolated.hashLocal(original),isolated.hashLocal(Uri.fromFile(output)))
                Assert.assertEquals(2,vault.recent().size)
                val settings=File(root,"prefs.nxs")
                secrets.put("interval","12")
                vault.settings(Uri.fromFile(settings),false)
                secrets.put("interval","24")
                vault.settings(Uri.fromFile(settings),true)
                Assert.assertEquals("12",secrets.read("interval"))
                val forged=settings.readBytes()
                forged[forged.lastIndex]=(forged.last().toInt() xor 1).toByte()
                settings.writeBytes(forged)
                Assert.assertTrue(runCatching { vault.settings(Uri.fromFile(settings),true) }.isFailure)
                Assert.assertEquals("12",secrets.read("interval"))
                val mark=vault.resumeKey()
                secrets.put(mark+"-selection",org.json.JSONArray().put(json("id" to item.id,"uid" to item.uid,"hash" to item.hash)).toString())
                secrets.put(mark,json("next" to 0,"dir" to Uri.fromFile(root).toString(),
                    "folders" to json("test" to Uri.fromFile(root).toString()),"output" to Uri.fromFile(output).toString()).toString())
                vault.resumeCopies()
                Assert.assertNull(secrets.read(mark))
                Assert.assertEquals(1,reads.getValue(first))
                vault.star(item)
                vault.save(emptyList())
                Assert.assertTrue(vault.sync(force=true,auto=true))
                Assert.assertEquals(item.uid,vault.entries.value.single().uid)
                Assert.assertTrue(item.uid in vault.stars.value)
                // Interrupted scans keep their verified rows separate and reuse unchanged revisions.
                val remote=files.getValue(item.id).getJSONObject("content").getJSONObject("document").getJSONObject("document")
                remote.put("remote",json("unique_id" to "revision-1"))
                val prior=vault.entries.value.single()
                interruptHistory=true
                val interrupted=runCatching {vault.sync(force=true,auto=true)}
                Assert.assertTrue(interrupted.exceptionOrNull() is TelegramFailure)
                Assert.assertSame(prior,vault.entries.value.single())
                Assert.assertEquals(1,vault.database.staged(id,id,originalKey.bytes()).size)
                Assert.assertTrue(vault.database.staged(id,-123,originalKey.bytes()).isEmpty())
                val beforeResume=reads.getValue(item.id)
                interruptHistory=false
                historyFailures=1
                Assert.assertTrue(vault.sync(auto=true))
                Assert.assertEquals(beforeResume,reads.getValue(item.id))
                Assert.assertTrue(vault.database.staged(id,id,originalKey.bytes()).isEmpty())
                hideHistory=true
                Assert.assertFalse(vault.sync(force=true,auto=true))
                Assert.assertEquals(item.uid,vault.entries.value.single().uid)
                Assert.assertEquals("yes",secrets.read("rebuild-$id-$id"))
                hideHistory=false
                remote.getJSONObject("remote").put("unique_id","revision-2")
                Assert.assertTrue(vault.sync(auto=true))
                Assert.assertEquals(beforeResume+1,reads.getValue(item.id))
                Assert.assertNull(secrets.read("rebuild-$id-$id"))
                vault.snapshot()
                vault.snapshot()
                // Remove the newest part but keep its manifest.
                val newest=files.keys.maxOrNull()!!
                files.remove(newest-1)
                val saved=files.keys.filter { it>item.id }
                vault.save(emptyList())
                vault.fromSnapshot()
                Assert.assertTrue(vault.report.value.contains("copia anterior"))
                Assert.assertEquals(item.uid,vault.entries.value.single().uid)
                Assert.assertTrue(item.uid in vault.stars.value)
                saved.forEach { files.remove(it) }
                files.remove(second)
                val before=vault.entries.value.single()
                Assert.assertTrue(runCatching { vault.repair(before,Uri.fromFile(settings)) }.isFailure)
                vault.repair(before,original)
                val repaired=vault.entries.value.single()
                Assert.assertEquals(first,repaired.parts.getLong(0))
                Assert.assertNotEquals(second,repaired.parts.getLong(1))
                vault.audit()
                Assert.assertTrue(item.uid in vault.verified.value)
                secrets.put("trash-days","60")
                vault.edit(repaired,trash=System.currentTimeMillis())
                vault.local()
                val inTrash=vault.entries.value.single()
                Assert.assertTrue(inTrash.trashed>0)
                Assert.assertEquals(60,inTrash.trashDays)
                Assert.assertTrue(input.exists())
                vault.edit(inTrash,trash=0)
                Assert.assertEquals(0L,vault.entries.value.single().trashed)
                vault.edit(vault.entries.value.single(),trash=System.currentTimeMillis())
                vault.delete(vault.entries.value.single())
                Assert.assertEquals(1,files.size)
                Assert.assertTrue(vault.recent().isEmpty())
                Assert.assertEquals(isolated.hashLocal(original),isolated.hashLocal(Uri.fromFile(output)))
                // Simulate a second installation without local exclusions.
                secrets.remove(CloudRemoval.exclusionKey(gateway.saved,gateway.owner))
                secrets.remove(vault.scopeName("exclusion-cursor"))
                val other=Vault(isolated,gateway,secrets,vault.database)
                Assert.assertTrue(other.sync(force=true,auto=true))
                other.upload(original,"test")
                Assert.assertEquals(1,files.size)
                Assert.assertTrue(other.entries.value.isEmpty())
                Assert.assertFalse(GalleryRules.expired(1L,Long.MAX_VALUE,0))
                Assert.assertFalse(GalleryRules.expired(1L,89L*86400000L,90))
                Assert.assertTrue(GalleryRules.expired(1L,91L*86400000L,90))
                secrets.put("lanes","1")
                val large=File(root,"adaptive.bin")
                large.outputStream().use { out ->
                    val buf=ByteArray(65536) { it.toByte() }
                    repeat(257) { out.write(buf) }
                }
                other.upload(Uri.fromFile(large),"adaptive")
                val adaptive=other.entries.value.single()
                Assert.assertEquals(4194304,adaptive.chunk)
                Assert.assertEquals(5,adaptive.parts.length())
                val source=VaultSource(other,adaptive)
                try {
                    val result=ByteArray(8)
                    Assert.assertEquals(8,source.readAt(4194307L,result,0,8))
                    Assert.assertEquals(3,result[0].toInt())
                } finally {source.close()}
                Assert.assertEquals(8388608,Entry(700,JSONObject(adaptive.meta.toString()).apply {remove("chunk")}).chunk)
                val preview=File(root,"preview")
                other.runTask("Sincronizando") {
                    withTimeout(30000) { other.photoPreview(adaptive,preview,gateway.owner) }
                    Assert.assertEquals("Sincronizando",other.progress.value)
                    Assert.assertEquals(adaptive.hash,isolated.hashLocal(Uri.fromFile(preview)))
                    Assert.assertTrue(runCatching { other.photoPreview(adaptive,preview,-2L) }.isFailure)
                }
                other.edit(adaptive,folder="Viajes/México",archived=true)
                other.save(emptyList())
                Assert.assertTrue(other.sync(force=true,auto=true))
                val archived=other.entries.value.single()
                Assert.assertTrue(archived.archived)
                Assert.assertEquals("Viajes/México",archived.folder)
                Assert.assertEquals(adaptive.hash,archived.hash)
                Assert.assertEquals(adaptive.parts.toString(),archived.parts.toString())
                other.edit(archived,archived=false)
                Assert.assertFalse(other.entries.value.single().archived)
                val initial=files.size
                other.incrementalSnapshot()
                val older=files.keys.maxOrNull()!!
                Assert.assertEquals(initial+2,files.size)
                other.incrementalSnapshot()
                Assert.assertEquals(initial+3,files.size)
                Assert.assertEquals(2,other.versions().count {it.incremental})
                other.save(emptyList())
                other.fromSnapshot(older)
                val restored=other.entries.value.single()
                Assert.assertEquals(adaptive.hash,restored.hash)
                val pausedOutput=File(root,"paused-download")
                val pausedToken="work-"+UUID.randomUUID()
                try {
                    var checks=0
                    val pausedResult=runCatching {
                        other.runTask("Descarga") {
                            other.individualPause={++checks>1}
                            other.download(restored,Uri.fromFile(pausedOutput),pausedToken)
                        }
                    }
                    Assert.assertTrue(pausedResult.exceptionOrNull() is TransferPaused)
                    Assert.assertFalse(pausedOutput.exists())
                    Assert.assertFalse(other.busy.value)
                    Assert.assertNull(other.individualPause)
                    val firstPart=restored.parts.getLong(0)
                    val readCount=reads.getValue(firstPart)
                    other.runTask("Continuar") { other.download(restored,Uri.fromFile(pausedOutput),pausedToken) }
                    Assert.assertEquals(readCount,reads.getValue(firstPart))
                    Assert.assertEquals(adaptive.hash,isolated.hashLocal(Uri.fromFile(pausedOutput)))
                } finally {File(app.cacheDir,pausedToken).deleteRecursively()}
                other.save(emptyList())
            }
        } finally {
            root.deleteRecursively()
            File(app.cacheDir,token).deleteRecursively()
            secrets.clear()
        }
    }
}
