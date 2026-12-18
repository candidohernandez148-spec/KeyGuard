package mx.nexa

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.*
import org.json.*

internal data class FamilyView(val account:Long=0,val chat:Long=0,val owner:Boolean=false,val write:Boolean=false,
    val fingerprint:String="",val members:List<JSONObject> = emptyList(),val items:List<SharedItem> = emptyList(),
    val request:String="",val link:String="",val activity:List<String> = emptyList(),val newDevices:Int=0,val noRemoval:Boolean=false,val version:Long=0L,val ready:Boolean=false)

internal class FamilyLibrary(val app:Drive) {
    val view=MutableStateFlow(FamilyView())
    val status=MutableStateFlow("")
    val busy=MutableStateFlow(false)
    private val lock=Mutex()
    private val db=FamilyCache(app)
    private var warm:FamilyLedger?=null
    private var lastId=0L
    val store get()=app.secrets
    val account get()=app.td.saved
    private fun profile(user:Long)="family-v1-$user"
    private fun config()=JSONObject(requireNotNull(store.read(profile(account))) { "Configura el almacenamiento compartido" })
    private fun save(c:JSONObject) {
        check(account>0 && c.getJSONObject("identity").device().user()==account)
        store.put(profile(account),c.toString())
    }
    fun exists()=account>0 && store.read(profile(account))!=null
    fun clear() { warm=null;lastId=0L;view.value=FamilyView();status.value="" }
    suspend fun run(action:suspend FamilyLibrary.()->Unit) {
        val user=account
        lock.withLock {
            check(user==account && user>0 && app.ready.value)
            busy.value=true
            status.value="Comprobando biblioteca…"
            try {
                action.invoke(this)
                if(user==account && status.value.endsWith("…")) status.value="Actualizado"
            } catch(e:Exception) {
                if(user==account) status.value=if(e is CancellationException) "Operación interrumpida" else e.message?.take(120) ?: "No se pudo completar"
                throw e
            } finally { busy.value=false }
        }
    }
    fun launch(action:suspend FamilyLibrary.()->Unit)=app.act { run(action) }
    suspend fun create() {
        require(!exists())
        val channel=FamilyChannel(app,account,app.td.owner)
        require(channel.chat<0 && channel.rights().first)
        channel.history(0) { _,tag-> check(tag!=ROSTER) { "Ya existe una biblioteca. Recupera la identidad original." } }
        val identity=FamilyKeys.create(account)
        val ledger=FamilyLedger(channel.chat,identity.device().signer(),identity)
        val packet=ledger.access(listOf(ledger.self),true)
        val cfg=json("identity" to identity,"chat" to channel.chat,"root" to ledger.root,"initial" to packet.b64())
        channel.guard()
        save(cfg)
        channel.post(ROSTER,packet)
        sync()
    }
    suspend fun join(raw:String,fingerprint:String) {
        require(!exists())
        val user=account
        val td=app.td
        val code=fingerprint.trim().uppercase()
        require(code.matches(Regex("[A-F0-9]{4}(-[A-F0-9]{4}){4}"))) { "Comprueba el código del propietario" }
        val url=Invite.normalize(raw)
        val info=td.call(obj("checkChatInviteLink","invite_link" to url))
        require(info.optJSONObject("type")?.optString("@type")=="inviteLinkChatTypeChannel" && !info.optBoolean("is_public")) { "El enlace debe ser de un canal privado" }
        val id=info.optLong("chat_id").takeIf { it<0 } ?: td.call(obj("joinChatByInviteLink","invite_link" to url)).getLong("id")
        if(info.optInt("accessible_for")>0 && info.optLong("chat_id")<0)
            require(td.call(obj("joinChatByInviteLink","invite_link" to url)).getLong("id")==id)
        val channel=FamilyChannel(app,user,id)
        require(!channel.rights().first) { "Usa Crear o Recuperar como propietario" }
        var root=""
        channel.history(0) { n,tag->
            if(tag==ROSTER && root.isEmpty()) {
                val packet=JSONObject(channel.read(n,tag).decodeToString())
                val key=FamilyKeys.inspect(packet).getJSONArray("devices").getJSONObject(0).signer()
                if(FamilyKeys.fingerprint(key)==code) {
                    FamilyKeys.verify(packet,key)
                    root=key
                }
            }
        }
        require(root.isNotEmpty()) { "El código no corresponde a este canal" }
        val identity=FamilyKeys.create(user)
        val body=json("scope" to FamilyLedger(id,root,identity).scope,"device" to identity.device(),
            "until" to System.currentTimeMillis()+86400000L,"nonce" to randomKey().b64())
        val request="NXREQ."+Base64.encodeToString(FamilyKeys.sign(identity,body).toString().toByteArray(),Base64.NO_WRAP or Base64.URL_SAFE)
        channel.guard()
        save(json("identity" to identity,"chat" to id,"root" to root,"request" to request))
        view.value=FamilyView(user,id,fingerprint=code,request=request)
        status.value="Envía tu solicitud al propietario"
    }
    private fun cacheId(ledger:FamilyLedger)=ledger.scope+"/"+ledger.self.user()+"/"+FamilyKeys.fingerprint(ledger.self.signer())
    suspend fun snapshot(automatic:Boolean=false) {
        val (channel,ledger)=sync()
        require(ledger.owner)
        val savedKey="family-index-"+cacheId(ledger)
        val since=if(automatic) store.read(savedKey)?.toLongOrNull() ?: 0L else 0L
        if(automatic && lastId<=since) return
        var size=0
        val batch=mutableListOf<Record>()
        suspend fun flush() {
            if(batch.isEmpty()) return
            val packed=FamilySnapshots.encode(ledger,batch)
            val id=channel.post(FAMILY_SNAPSHOT,packed)
            check(channel.read(id,FAMILY_SNAPSHOT).contentEquals(packed))
            batch.clear()
            size=0
        }
        for(row in db.load(cacheId(ledger))) {
            if(row.id<=since) continue
            if(size+row.bytes.size>700000 || batch.size==200) flush()
            batch.add(row)
            size+=row.bytes.size
        }
        flush()
        store.put(savedKey,lastId.toString())
        store.put(savedKey+"-at",System.currentTimeMillis().toString())
        status.value="Copia del catálogo verificada"
    }
    suspend fun sync(reset:Boolean=false):Pair<FamilyChannel,FamilyLedger> {
        val c=config()
        val identity=c.getJSONObject("identity")
        val channel=FamilyChannel(app,identity.device().user(),c.getLong("chat"))
        var ledger=FamilyLedger(channel.chat,c.getString("root"),identity)
        val fingerprint=FamilyKeys.fingerprint(ledger.root)
        val scope=cacheId(ledger)
        val base=FamilyView(channel.account,channel.chat,ledger.owner,fingerprint=fingerprint,request=c.optString("request"),link=c.optString("link"))
        if(view.value.account!=account) view.value=base
        try {
            val rights=channel.rights()
            check(rights.first==ledger.owner) { "Cambió el propietario del canal" }
            val cached=warm?.takeIf { !reset && it.scope==ledger.scope && it.self.signer()==ledger.self.signer() && it.version==c.optLong("version") }
            val old=if(reset || cached!=null) emptyList() else db.load(scope)
            val changes=linkedMapOf<Long,Record>()
            val cursor=if(cached!=null) lastId else old.lastOrNull()?.id ?: 0L
            channel.history(cursor) { id,tag->
                if(tag==FAMILY_SNAPSHOT && cursor==0L) {
                    try {
                        val rows=FamilySnapshots.decode(ledger,channel.read(id,tag),id)
                        rows.forEach {changes.putIfAbsent(it.id,it)}
                    } catch(e:CancellationException) {throw e}
                    catch(e:TelegramFailure) {if(e.code==429) throw e}
                    catch(_:Exception) { /* Continue with earlier backups and original messages. */ }
                }
                if((tag==ROSTER || tag==EVENT) && id !in changes) changes[id]=Record(id,tag,channel.read(id,tag))
            }
            val fresh=changes.values.toMutableList()
            if(cached!=null && fresh.isEmpty() && view.value.ready) {
                channel.guard()
                view.value=view.value.copy(write=rights.second && cached.writable)
                return channel to cached
            }
            if(old.isEmpty() && fresh.isEmpty() && c.has("initial") && ledger.owner) {
                val packet=c.getString("initial").bytes()
                fresh.add(Record(channel.post(ROSTER,packet),ROSTER,packet))
            }
            if(reset) check(db.load(scope).all { oldRow->oldRow.id in changes }) { "Faltan registros. Se conserva el índice anterior." }
            val all=old+fresh.sortedBy {it.id}
            if(cached!=null) ledger=cached.fork()
            try {
                ledger.replay(all)
            } catch(e:Exception) {
                if(e is CancellationException || reset || (old.isEmpty() && cached==null)) throw e
                // Rebuild into a separate ledger before replacing any local records.
                return sync(true)
            }
            check(all.last().id>=c.optLong("high")) { "Faltan registros. Se conserva el catálogo anterior." }
            check(ledger.version>=c.optLong("version")) { "Historial de permisos incompleto" }
            channel.guard()
            db.persist(scope,fresh,reset)
            c.remove("initial")
            c.remove("request")
            c.put("version",ledger.version).put("high",all.last().id)
            val list=ledger.files.values.distinctBy { it.hash }.filterNot { it.purged }.sortedByDescending { it.meta.optLong("date") }
            val previousId=c.optLong("lastMedia")
            val mediaAdded=list.count {FamilyPolicy.recent(it.author,account,it.trash>0,it.id,previousId)}
            c.put("lastMedia",maxOf(previousId,list.maxOfOrNull { it.id } ?: 0L))
            val fingerprints=ledger.devices.map {FamilyKeys.fingerprint(it.signer())}.toSet()
            val previous=c.optJSONArray("knownDevices")
            if(previous!=null) {
                val known=List(previous.length()){ previous.getString(it) }.toSet()
                val added=fingerprints-known
                if(added.isNotEmpty()) {
                    c.put("deviceAlert",added.size)
                    runCatching { app.familyNotice(added.size,true) }
                }
            }
            c.put("knownDevices",JSONArray(fingerprints.toList()))
            save(c)
            runCatching {app.familyNotice(mediaAdded,false)}
            lastId=all.last().id
            warm=ledger
            view.value=base.copy(write=rights.second && ledger.writable,members=ledger.devices,items=list,ready=true,
                activity=ledger.activity.toList(),version=ledger.version,noRemoval=ledger.noRemoval,request="",newDevices=c.optInt("deviceAlert"))
            return channel to ledger
        } catch(e:Exception) {
            if(account==channel.account && e !is CancellationException) {
                warm=null
                val oldView=view.value
                val transient=e is java.io.IOException || (e is TelegramFailure && (e.code==429 || e.code>=500))
                view.value=if(transient && oldView.account==channel.account && oldView.chat==channel.chat)
                    oldView.copy(write=false) else base
            }
            throw e
        }
    }
    suspend fun invite(hours:Int,reusable:Boolean) {
        val (channel,ledger)=sync()
        require(ledger.owner)
        val url=channel.invite(hours,reusable)
        val c=config()
        val links=c.optJSONArray("links") ?: JSONArray()
        save(c.put("link",url).put("links",links.put(url)))
        view.value=view.value.copy(link=url)
    }
    suspend fun revokeLinks() {
        val (channel,ledger)=sync()
        require(ledger.owner)
        val c=config()
        val links=c.getJSONArray("links")
        while(links.length()>0) {
            channel.revoke(links.getString(0))
            links.remove(0)
            save(c)
        }
        save(c.put("link",""))
        view.value=view.value.copy(link="")
    }
    private fun parse(token:String,ledger:FamilyLedger):JSONObject {
        require(token.startsWith("NXREQ.") && token.length<8192)
        val packet=JSONObject(Base64.decode(token.substring(6),Base64.URL_SAFE).decodeToString())
        val body=FamilyKeys.verify(packet,FamilyKeys.inspect(packet).device().signer())
        require(ledger.owner && body.getString("scope")==ledger.scope &&
            body.getLong("until") in System.currentTimeMillis()..(System.currentTimeMillis()+90000000)) { "Solicitud vencida o de otra biblioteca" }
        return body.device()
    }
    suspend fun review(token:String):String {
        val (channel,ledger)=sync()
        val d=parse(token,ledger)
        return channel.member(d.user())+"\n"+FamilyKeys.fingerprint(d.signer())
    }
    suspend fun approve(token:String) {
        val (channel,ledger)=sync()
        val d=parse(token,ledger)
        channel.member(d.user())
        val key="family-used-"+ledger.scope+FamilyKeys.fingerprint(d.signer())
        check(store.read(key)==null && ledger.devices.none { it.signer()==d.signer() }) { "Solicitud ya utilizada" }
        channel.post(ROSTER,ledger.access(ledger.devices+d,false))
        store.put(key,"1")
        sync()
    }
    suspend fun setFavorite(item:SharedItem,enabled:Boolean) {
        val (channel,ledger)=sync()
        val current=requireNotNull(ledger.files[item.uid])
        require(view.value.write && current.trash==0L && !current.purged && current.hash==item.hash)
        channel.post(EVENT,ledger.event(json("op" to "favorite","prev" to -1L,"uid" to item.uid,"value" to enabled)))
        sync()
    }
    fun acknowledgeDevices() {
        val c=config()
        save(c.put("deviceAlert",0))
        view.value=view.value.copy(newDevices=0)
    }
    suspend fun deviceAccess(signer:String,readOnly:Boolean?,expectedVersion:Long,noRemoval:Boolean?=null) {
        val (channel,ledger)=sync()
        require(ledger.owner && signer!=ledger.root && ledger.devices.any {it.signer()==signer})
        check(ledger.version==expectedVersion) { "Cambiaron los permisos. Revisa los dispositivos." }
        val changed=ledger.devices.mapNotNull { d->
            when {
                d.signer()!=signer->d
                readOnly==null->null
                else->JSONObject(d.toString()).put("readOnly",readOnly).apply { if(noRemoval!=null) put("noRemoval",noRemoval) }
            }
        }
        channel.post(ROSTER,ledger.access(changed,readOnly==null))
        sync()
        status.value=if(readOnly==null) "Dispositivo retirado. Clave renovada." else "Permiso actualizado en NexaDrive"
    }
    suspend fun remove(user:Long) {
        val (channel,ledger)=sync()
        require(ledger.owner && user!=account && ledger.devices.any { it.user()==user })
        channel.post(ROSTER,ledger.access(ledger.devices.filterNot { it.user()==user },true))
        sync()
        status.value="Claves rotadas. Retira también al integrante desde Telegram."
    }
    internal suspend fun exclusive(block:suspend ()->Unit)=lock.withLock { block() }
    internal fun activeChannel():Long?=store.read(profile(account))?.let {JSONObject(it).getLong("chat")}
    fun parked()=store.keys("family-v1-$account/saved/").mapNotNull {it.substringAfterLast('/').toLongOrNull()}
    fun park() {
        val c=config()
        val chat=c.getLong("chat")
        require(c.getJSONObject("identity").device().signer()==c.getString("root"))
        require(view.value.account==account && view.value.chat==chat)
        androidx.work.WorkManager.getInstance(app).cancelUniqueWork("family-folders-$account-$chat")
        store.remove("family-folders-$account-$chat")
        store.remove(maintenanceKey(chat))
        androidx.work.WorkManager.getInstance(app).cancelUniqueWork(maintenanceKey(chat))
        store.put(profile(account)+"/saved/"+chat,c.toString())
        store.remove(profile(account))
        clear()
    }
    suspend fun reopen(chat:Long) {
        val user=account
        require(!exists() && chat in parked())
        val slot=profile(user)+"/saved/"+chat
        val c=JSONObject(requireNotNull(store.read(slot)))
        val owner=c.getJSONObject("identity").device().signer()==c.getString("root")
        check(c.getLong("chat")==chat && FamilyChannel(app,user,chat).rights().first==owner)
        save(c)
        sync()
        store.remove(slot)
    }
    fun leave() {
        val c=config()
        check(c.getJSONObject("identity").device().signer()!=c.getString("root"))
        val key=maintenanceKey(c.getLong("chat"))
        store.remove(key)
        androidx.work.WorkManager.getInstance(app).cancelUniqueWork(key)
        store.remove(profile(account))
        clear()
    }
}
