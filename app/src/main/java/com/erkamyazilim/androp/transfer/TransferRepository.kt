package com.erkamyazilim.androp

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.nearby.connection.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class TransferRepository(val app:Androp) {
    val engine=NearbyEngine(app,this)
    val state=MutableStateFlow(State())
    var current:State
        get()=state.value
        private set(value) { state.value=value }
    val messages=MutableSharedFlow<Int>(extraBufferCapacity=1,onBufferOverflow=kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val data get()=app.data
    val config get()=data.settings.value
    val scope get()=app.scope
    val haptic=Haptics(app)
    val files=FileActions(this)
    val demoTab=kotlinx.coroutines.channels.Channel<Int>(kotlinx.coroutines.channels.Channel.CONFLATED)
    val radios=Radios(app)
    var permitted=false
    var foreground=false
    private val hashFormat=Regex("[a-f0-9]{64}")
    private var transfer=""
    private var manifest=listOf<Item>()
    private val saved=mutableSetOf<String>()
    private val paths=mutableListOf<String>()
    private var active:Long?=null
    private var incomingFile:Payload?=null
    private var success:Long?=null
    private val received=Received(app)
    private val checkpoints=Checkpoints(app)
    private var partial:String?=null
    private var position=0L
    private var expected=0L
    private var endPart=false
    private var remaining=0L
    private var buffer:ByteArray?=null
    private var text=""
    private var step=0
    private var buzz=0L
    val shared=MutableStateFlow<List<Item>>(emptyList())
    /** Ekranda okunan metin. */
    val reading=MutableStateFlow<Record?>(null)
    val group=GroupSend(object:GroupPort {
        override val state get()=this@TransferRepository.current
        override val ready get()=permitted
        override val reason get()=ending
        override fun link(p:Peer) { ending=""; choose(p) }
        override fun drop(id:String) { removePeerId(id) }
        override fun cancel() { if(current.peer!=null) this@TransferRepository.cancel() }
        override fun reset() { if(current.peer!=null) this@TransferRepository.reset() }
        override suspend fun prepare(rows:List<Item>)=this@TransferRepository.prepare(rows)
        override fun running(on:Boolean) {
            if(on) runCatching { ContextCompat.startForegroundService(app,Intent(app,TransferService::class.java)) }
            else app.stopService(Intent(app,TransferService::class.java))
            scan()
        }
    },app.scope)
    private var ending=""
    private fun removePeerId(id:String) { if(current.peer==null) current=current.copy(peers=current.peers.filterNot { it.id==id }) }
    val estimate=MutableStateFlow<List<String>?>(null)
    val preparation=MutableStateFlow("Hazırlanıyor…")
    suspend fun prepare(items:List<Item>):List<Item> {
        preparation.value="Hazırlanıyor…"
        val rows=app.prepare(items) { preparation.value="Hazırlanıyor… $it/${items.size}" }
        val lost=items.size-rows.size
        if(lost>0) {
            haptic.play("error")
            files.notices.tryEmit(if(rows.isEmpty()) "Seçilen dosyalar okunamadı. Telefondan silinmiş veya yalnızca bulutta olabilir."
                else "$lost dosya okunamadı, atlandı")
        }
        return rows
    }
    fun preview(rows:List<Item>) {
        estimate.value=null
        engine.send(Message("preview",items=rows))
    }
    private var index=0
    private var part=0
    private var offset=0L
    private var start=0L
    private var last=0L
    private var previous=0L
    private var retry:Job?=null
    private var sending:Job?=null
    private var timeout:Job?=null
    private val item get()=current.items.getOrNull(index)
    fun warn(id:Int) { messages.tryEmit(id) }
    fun fail() { haptic.play("error"); warn(R.string.error); cancel() }
    fun scan() {
        // Androp Web açıkken arama durur: ikisi aynı Wi‑Fi radyosunu paylaşır.
        val home=current.stage==Stage.Home && current.peer==null && !app.web.running
        val retrying=current.stage==Stage.Lost && !current.connected
        engine.scan(permitted && ((home && config.enabled && !group.active) || (retrying && current.incoming)),
            permitted && ((home && (config.enabled || group.active)) || (retrying && !current.incoming)))
    }
    fun found(p:Peer) {
        if(current.stage==Stage.Home && current.peers.none { it.id==p.id }) haptic.play("found")
        if(current.stage==Stage.Lost && p.id==current.peer?.id) current=current.copy(peer=p)
        else if(current.stage==Stage.Home) current=current.copy(peers=current.peers.filterNot { it.id==p.id }+p)
    }
    fun removePeer(id:String) { current=current.copy(peers=current.peers.filterNot { it.endpoint==id }) }
    fun choose(p:Peer) {
        if(current.peer!=null || !permitted) return
        current=State(Stage.Pick,p,peers=listOf(p)+current.peers.filterNot { it.id==p.id })
        scan()
        engine.connect(p.endpoint)
        timeout=scope.launch { delay(20000); if(!current.connected) { ending="Bağlanılamadı"; warn(R.string.connection_failed); reset() } }
    }
    fun allow(p:Peer,inbound:Boolean):Boolean {
        if(current.stage==Stage.Home && inbound && config.enabled && current.peer==null && !group.active) {
            current=State(peer=p,incoming=true)
            scan()
            return true
        }
        return current.peer==p && !inbound && current.stage==Stage.Pick ||
            current.stage==Stage.Lost && p.id==current.peer?.id && inbound==current.incoming &&
                !current.connected && run { current=current.copy(peer=p); true }
    }
    fun connected(id:String) {
        if(id!=current.peer?.endpoint) return
        timeout?.cancel()
        retry?.cancel()
        current=current.copy(connected=true)
        scan()
        engine.send(Message("hello",name=config.name,color=config.color,deviceId=config.id))
        if(current.stage==Stage.Lost && !current.incoming) offer()
        else if(current.stage==Stage.Pick) {
            val rows=group.rows.ifEmpty { shared.value }
            if(rows.isEmpty()) query() else send(rows)
        }
        else if(current.stage==Stage.Home) timeout=scope.launch { delay(1800000); if(current.stage==Stage.Home) reset() }
    }
    private var packages=listOf<String>()
    fun query(names:List<String> = packages) {
        packages=names
        if(current.connected && current.stage==Stage.Pick)
            names.chunked(80).forEach { engine.send(Message("pkgQuery",packages=it)) }
    }
    fun send(items:List<Item>) {
        if(!current.connected || items.isEmpty()) return
        if(current.preparing) return
        current=current.copy(preparing=true)
        sending=scope.launch {
            try {
                val rows=if(items.all { it.kind=="app" || it.sha256.isNotEmpty() }) items else prepare(items)
                if(rows.isEmpty()) {
                    shared.value=emptyList()
                    current=current.copy(preparing=false)
                    return@launch
                }
                transfer=uuid()
                manifest=rows.map { it.copy(id=uuid()) }
                shared.value=emptyList()
                current=current.copy(stage=Stage.Waiting,items=manifest,preparing=false)
                offer()
            } catch(e:CancellationException) { throw e } catch(e:Exception) { fail() }
        }
    }
    private fun offer() {
        engine.send(Message("offer",transfer,items=manifest,total=manifest.sumOf { it.size }))
    }
    fun receive(m:Message) {
        val peer=current.peer ?: return
        when(m.type) {
            "hello" -> if(m.deviceId!=peer.id) reset()
            "pkgQuery" -> if(current.incoming && current.stage==Stage.Home && m.packages.size<=80)
                engine.send(Message("pkgInfo",pkg=m.packages.associateWith { app.version(it) }))
            "pkgInfo" -> if(current.stage==Stage.Pick) current=current.copy(versions=current.versions+m.pkg)
            "preview" -> if(current.incoming && current.stage==Stage.Home) {
                sending=scope.launch {
                    val skip=withContext(Dispatchers.IO) { m.items.filter(received::has).map { it.id } }
                    engine.send(Message("estimate",skip=skip))
                }
            }
            "estimate" -> if(!current.incoming && current.stage==Stage.Pick) estimate.value=m.skip
            "offer" -> {
                if(!current.incoming) return
                if(current.stage==Stage.Lost && transfer==m.transferId && manifest==m.items) {
                    accept(false)
                    return
                }
                if(current.stage!=Stage.Home || m.items.isEmpty() || m.items.any {
                    it.size<0 || it.kind !in kinds || (it.kind!="app" && !it.sha256.matches(hashFormat)) || (it.kind!="app" && it.apkParts.isNotEmpty())
                } || m.items.distinctBy { it.id }.size!=m.items.size) return fail()
                timeout?.cancel()
                transfer=m.transferId
                manifest=m.items
                if(manifest.any { it.note.isNotEmpty() && (it.kind!="file" || it.size>NOTE_LIMIT || it.note.length>200) }) return fail()
                sending=scope.launch {
                    val skip=withContext(Dispatchers.IO) { manifest.filter(received::has) }
                    current=current.copy(stage=Stage.Offer,items=manifest-skip.toSet(),skipped=skip)
                    if(current.total>freeSpace) { warn(R.string.space); cancel(); return@launch }
                    if(config.auto && config.trusted[peer.id]?.auto==true) accept(false)
                    else {
                        haptic.play("offer")
                        if(!foreground) app.notifyOffer(current)
                    }
                }
            }
            "accept" -> if(!current.incoming && transfer==m.transferId && current.stage in listOf(Stage.Waiting,Stage.Lost)) {
                val skipped=m.skip.toSet()
                current=current.copy(paused=m.paused,items=manifest.filterNot { it.id in skipped },skipped=manifest.filter { it.id in skipped })
                saved.addAll(m.completed)
                begin()
            }
            "reject","cancel" -> if(transfer==m.transferId) { ending=if(m.type=="reject") "Kabul etmedi" else "Aktarımı durdurdu"; warn(R.string.rejected); reset() }
            "pause","continue" -> if(current.stage==Stage.Active && transfer==m.transferId) pause(m.type=="pause",false)
            "resume" -> if(!current.incoming && current.stage==Stage.Active && transfer==m.transferId && active==null) {
                if(item==null) { engine.send(Message("done",transfer)); return }
                if(m.total !in 0..current.total || m.itemId!=item?.id || m.part !in item!!.parts.indices || m.offset !in 0..item!!.size) return fail()
                part=m.part
                position=m.offset
                offset=m.total
                current=current.copy(safe=offset,bytes=offset)
                next()
            }
            "fileMeta" -> if(current.stage==Stage.Active && transfer==m.transferId && current.incoming && requested && active==null &&
                m.itemId==item?.id && m.partName==item?.parts?.getOrNull(part)) {
                val row=item ?: return
                if(part==0) remaining=row.size-position
                if(m.total !in 0..BLOCK.toLong() || m.total>remaining || (!m.finalPart && m.total!=BLOCK.toLong()) ||
                    (m.finalPart && part==row.parts.lastIndex && m.total!=remaining)) return fail()
                expected=m.total
                endPart=m.finalPart
                active=m.payloadId
                saveReady()
            }
            "ack" -> if(!current.incoming && current.stage==Stage.Active && transfer==m.transferId && active==m.payloadId && m.total==expected) advance(m.total)
            "done" -> if(current.incoming && current.stage==Stage.Active && transfer==m.transferId && item==null) {
                engine.send(Message("finished",transfer))
                finish()
            }
            "finished" -> if(!current.incoming && current.stage==Stage.Active && transfer==m.transferId && item==null) finish()
        }
    }
    fun accept(trust:Boolean) {
        if(!current.incoming || current.stage !in listOf(Stage.Offer,Stage.Lost)) return
        if(current.total-current.safe>freeSpace) { warn(R.string.space); cancel(); return }
        val p=current.peer ?: return
        if(trust) data.change { it.copy(trusted=it.trusted+(p.id to TrustedDevice(p.name))) }
        app.clearOffer()
        engine.send(Message("accept",transfer,paused=current.paused,completed=saved.toList(),skip=current.skipped.map { it.id }))
        begin()
    }
    private fun begin() {
        if(current.stage!=Stage.Lost || !current.incoming) {
            index=0
            part=0
            paths.clear()
            offset=current.items.filter { it.id in saved }.sumOf { it.size }
            while(item?.id?.let { it in saved }==true) index++
        }
        last=SystemClock.elapsedRealtime()
        previous=offset
        if(start==0L) start=last
        current=current.copy(stage=Stage.Active,safe=offset,bytes=offset,speed=0.0)
        haptic.play("start")
        runCatching { ContextCompat.startForegroundService(app,Intent(app,TransferService::class.java)) }
            .onFailure { fail(); return }
        if(current.incoming) request()
    }
    fun pause(on:Boolean=!current.paused,notify:Boolean=true) {
        if(current.stage!=Stage.Active || current.paused==on) return
        current=current.copy(paused=on,speed=0.0)
        if(notify) engine.send(Message(if(on) "pause" else "continue",transfer))
        if(!on && current.incoming && !requested) request()
    }
    private var requested=false
    private fun request() {
        if((current.paused && item!=null) || requested) return
        requested=true
        val row=item
        sending=scope.launch {
            if(position==0L && row!=null && row.kind!="app") {
                withContext(Dispatchers.IO) { checkpoints.restore(row) }?.let { (path,at) ->
                    partial=path
                    position=at
                    offset+=at
                    previous=offset
                    current=current.copy(safe=offset,bytes=offset)
                }
            }
            engine.send(Message("resume",transfer,itemId=row?.id.orEmpty(),part=part,offset=position,total=offset))
        }
    }
    private suspend fun cool() {
        val hot=config.cool && sdk>=29 && app.getSystemService(android.os.PowerManager::class.java)!!.currentThermalStatus>=3
        current=current.copy(hot=hot)
        if(hot) delay(300)
    }
    private fun next() {
        val row=item ?: return
        val endpoint=current.peer!!.endpoint
        val path=row.sources[part]
        val at=position
        sending=scope.launch {
            try {
                cool()
                val bytes=ByteArray(BLOCK)
                val (length,final)=withContext(Dispatchers.IO) {
                    app.input(path).use { input ->
                        input.seekTo(at)
                        var n=0
                        while(n<BLOCK) {
                            val count=input.read(bytes,n,BLOCK-n)
                            if(count<0) break
                            n+=count
                        }
                        n to (n<BLOCK || input.read()<0)
                    }
                }
                endPart=final
                expected=length.toLong()
                val payload=Payload.fromStream(java.io.ByteArrayInputStream(bytes,0,length))
                active=payload.id
                engine.send(Message("fileMeta",transfer,payloadId=payload.id,itemId=row.id,partName=row.parts[part],
                    total=length.toLong(),finalPart=endPart))
                engine.sendFile(endpoint,payload)
            } catch(e:CancellationException) { throw e } catch(e:Exception) { fail() }
        }
    }
    fun file(p:Payload) {
        if(!current.incoming || current.stage!=Stage.Active || incomingFile!=null || item==null) {
            engine.client.cancelPayload(p.id)
            return
        }
        incomingFile=p
        sending=scope.launch {
            try {
                buffer=withContext(Dispatchers.IO) {
                    p.asStream()!!.asInputStream().use { input ->
                        val out=java.io.ByteArrayOutputStream()
                        val bytes=ByteArray(65536)
                        while(true) {
                            val n=input.read(bytes)
                            if(n<0) break
                            check(out.size()+n<=BLOCK)
                            out.write(bytes,0,n)
                        }
                        out.toByteArray()
                    }
                }
                saveReady()
            } catch(e:CancellationException) { throw e } catch(e:Exception) { current.peer?.let { lost(it.endpoint) } }
        }
    }
    fun update(u:PayloadTransferUpdate) {
        if(current.stage!=Stage.Active || (active!=u.payloadId && incomingFile?.id!=u.payloadId)) return
        when(u.status) {
            PayloadTransferUpdate.Status.SUCCESS -> if(current.incoming) {
                success=u.payloadId
                saveReady()
            }
            PayloadTransferUpdate.Status.IN_PROGRESS -> {
                val now=SystemClock.elapsedRealtime()
                val bytes=offset+u.bytesTransferred
                if(now-last>=250 && bytes>=previous) {
                    val rate=(bytes-previous)*1000.0/(now-last)
                    current=current.copy(bytes=bytes,speed=if(current.speed==0.0) rate else current.speed*.7+rate*.3,
                        seconds=(now-start)/1000)
                    last=now
                    previous=bytes
                }
            }
            else -> lost(current.peer!!.endpoint)
        }
    }
    private fun saveReady() {
        val p=incomingFile ?: return
        if(active!=p.id || success!=p.id) return
        val bytes=buffer ?: return
        buffer=null
        success=null
        if(bytes.size.toLong()!=expected) return lost(current.peer!!.endpoint)
        val row=item!!
        val name=row.parts[part]
        sending=scope.launch {
            try {
                cool()
                val path=partial ?: app.createPart(uuid()+".part").also { partial=it }
                val at=position
                val final=endPart
                val partIndex=part
                val published=withContext(Dispatchers.IO) {
                    app.contentResolver.openFileDescriptor(Uri.parse(path),"rw")!!.let { fd ->
                        android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd).use { out ->
                            out.channel.truncate(at).position(at)
                            out.write(bytes)
                            out.fd.sync()
                        }
                    }
                    if(final && row.sha256.isNotEmpty() && row.kind!="app") {
                        check(app.prepare(listOf(row.copy(sources=listOf(path)))).single().sha256==row.sha256)
                    }
                    ensureActive()
                    if(final) {
                        checkpoints.clear()
                        if(row.note.isNotEmpty()) {
                            text=app.input(path).use { it.readBytes().decodeToString() }
                            app.erase(path)
                            "text:"+uuid()
                        } else app.publish(path,name,row.folder)
                    } else {
                        checkpoints.mark(row,partIndex,path,at+bytes.size)
                        null
                    }
                }
                if(published!=null) {
                    paths.add(published)
                    partial=null
                    if(row.kind!="app" && row.note.isEmpty()) scope.launch(Dispatchers.IO) { runCatching { received.add(row,published) } }
                }
                engine.send(Message("ack",transfer,total=expected,payloadId=p.id))
                advance(expected)
                requested=false
                request()
            } catch(e:CancellationException) { throw e } catch(e:Exception) { fail() }
        }
    }
    private fun advance(size:Long) {
        val row=item ?: return
        active=null
        incomingFile=null
        if(current.incoming) remaining-=size
        offset+=size
        position+=size
        if(endPart) { part++; position=0 }
        if(part==row.parts.size) {
            data.record(Record(row,paths.toList(),current.peer!!.name,
                direction=if(current.incoming) "received" else "sent",
                sources=if(current.incoming || row.note.isNotEmpty()) emptyList() else row.sources,
                text=if(row.note.isEmpty()) "" else if(current.incoming) text else runCatching { app.input(row.sources.first()).use { it.readBytes().decodeToString() } }.getOrDefault(row.note)))
            text=""
            saved.add(row.id)
            paths.clear()
            index++
            part=0
            haptic.play("file")
        }
        current=current.copy(bytes=offset,safe=offset)
        val now=SystemClock.elapsedRealtime()
        if(now-last>=250 && offset>=previous) {
            current=current.copy(speed=(offset-previous)*1000.0/(now-last),seconds=(now-start)/1000)
            previous=offset
            last=now
        }
        val pct=(current.progress*10).toInt()
        if(pct>step && now-buzz>=400) { haptic.play("progress"); buzz=now }
        step=pct
    }
    private fun finish() {
        current=current.copy(stage=Stage.Done,bytes=current.total,seconds=((SystemClock.elapsedRealtime()-start)/1000).coerceAtLeast(1))
        haptic.play("done")
        if(!group.active) app.stopService(Intent(app,TransferService::class.java))
    }
    fun lost(id:String) {
        if(current.peer?.endpoint!=id || current.stage==Stage.Done) return
        if(current.stage==Stage.Lost && !current.connected) return
        if(current.stage !in listOf(Stage.Active,Stage.Lost)) { ending="Bağlanılamadı"; warn(if(current.stage==Stage.Pick && !current.connected) R.string.connection_failed else R.string.disconnected); reset(); return }
        engine.fragments.clear()
        sending?.cancel()
        active=null
        incomingFile=null
        success=null
        requested=false
        buffer=null
        current=current.copy(stage=Stage.Lost,connected=false,bytes=current.safe,attempt=0)
        engine.client.disconnectFromEndpoint(id)
        haptic.play("error")
        scan()
        retry()
    }
    fun retry() {
        retry?.cancel()
        retry=scope.launch {
            repeat(3) {
                delay(if(it==0) 1500 else 8000)
                if(current.stage!=Stage.Lost || current.connected) return@launch
                current=current.copy(attempt=it+1)
                if(!current.incoming) engine.connect(current.peer!!.endpoint)
                else scan()
            }
        }
    }
    fun cancel() {
        if(current.connected) engine.send(Message(if(current.stage==Stage.Offer) "reject" else "cancel",transfer))
        reset()
    }
    fun reset() {
        val id=current.peer?.endpoint
        // Çoklu gönderimde sıradaki kişiler hâlâ yakında; listeyi koru ki yeniden aranmasınlar.
        current=State(peers=if(group.active) current.peers.filterNot { it.endpoint==id } else emptyList())
        timeout?.cancel()
        retry?.cancel()
        engine.fragments.clear()
        sending?.cancel()
        active?.let { engine.client.cancelPayload(it) }
        active=null
        incomingFile=null
        success=null
        partial?.let { checkpoints.clear(); app.erase(it) }
        partial=null
        position=0
        offset=0
        requested=false
        estimate.value=null
        buffer=null
        step=0
        start=0
        transfer=""
        manifest=emptyList()
        saved.clear()
        paths.clear()
        text=""
        app.clearOffer()
        if(!group.active) app.stopService(Intent(app,TransferService::class.java))
        if(id!=null) engine.client.disconnectFromEndpoint(id)
        scan()
    }
}

fun TransferRepository.demo(mode:String) {
    if(!BuildConfig.DEBUG) return
    scope.launch {
        data.ready.first { it }
        val peer=Peer("demo","Demo cihaz",0,"demo")
        if(mode.startsWith("web")) {
            val rows=withContext(Dispatchers.IO) { app.webMedia("photo") }
            when(mode) {
                "web-stop" -> app.web.stop()
                "web-move" -> { app.web.stop(); demoTab.send(5) }
                "web-to" -> { app.web.start("to",rows,listOf(Item("WhatsApp",1,"app",pkg="com.whatsapp"),Item("Spotify",1,"app",pkg="com.spotify.music"))); demoTab.send(5) }
                "web-from" -> { app.web.start("from",emptyList()); demoTab.send(5) }
                else -> { app.web.start("web",rows); demoTab.send(6) }
            }
            return@launch
        }
        if(mode.startsWith("search")) {
            val peers=listOf("Sadullah","SM-X520","Redmi Note 8","Huawei Y7","Galaxy A35","Sadullah'ın Galaxy Tab S10 FE").mapIndexed { i,name -> Peer("demo$i",name,i,"demo$i") }
            state.value=when(mode) {
                "search-3" -> State(peers=peers.take(3))
                "search-connect" -> State(peers=peers.take(3),peer=peers[0])
                "search-empty" -> State()
                else -> State(peers=peers)
            }
            demoTab.send(0)
            return@launch
        }
        val words="Akşam için tarif:\nhttps://androp.app/tarif adresine bak"
        if(mode=="note" || mode=="note-done") {
            val item=app.noteItem(words)
            if(mode=="note-done") data.record(Record(item,listOf("text:demo"),peer.name,direction="received",text=words))
            state.value=State(stage=if(mode=="note") Stage.Active else Stage.Done,peer=peer,items=listOf(item),incoming=true,bytes=20,speed=1e6,seconds=1,connected=true)
            demoTab.send(0)
            return@launch
        }
        val school=(1..12).map { Item("not$it.pdf",900000,"file",folder="Okul/Notlar") }+(1..34).map { Item("foto$it.jpg",2500000,"file",folder="Okul/Fotoğraflar") }+Item("Sınav.pdf",700000,"file",folder="Okul")
        if(mode=="folder" || mode=="folder-offer") {
            state.value=State(stage=if(mode=="folder") Stage.Active else Stage.Offer,peer=peer,items=school,incoming=true,bytes=41000000,speed=22e6,connected=true)
            demoTab.send(0)
            return@launch
        }
        if(mode.startsWith("group")) {
            val names=listOf("Ayşe","Mehmet","Zeynep","Tablet")
            state.value=State()
            group.state.value=if(mode=="group-close") null else Group(school,names.mapIndexed { i,name -> Target(Peer("d$i",name,i,"d$i"),
                if(mode=="group-end") (if(i==2) Leg.Failed else Leg.Done) else listOf(Leg.Done,Leg.Sending,Leg.Queued,Leg.Queued)[i],
                if(mode=="group-end") (if(i==2) .3f else 1f) else listOf(1f,.64f,0f,0f)[i],if(mode=="group-end" && i==2) "Kabul etmedi" else "") },mode=="group")
            return@launch
        }
        if(mode=="store") {
            // Alınan klasörün diske doğru düzende yazıldığını sınar: aynı klasör iki kez gelir.
            withContext(Dispatchers.IO) {
                val log=(1..2).flatMap { n -> listOf("Okul/Notlar" to "ders.txt","Okul" to "Sınav.pdf","../../kaçak/./a:b" to "x.txt").map { (dir,name) ->
                    runCatching {
                        val path=app.createPart(uuid()+".part")
                        app.contentResolver.openOutputStream(Uri.parse(path))!!.use { it.write("$dir/$name $n".toByteArray()) }
                        app.input(app.publish(path,name,dir)).use { it.readBytes().decodeToString() }
                    }.getOrElse { "HATA $it" }
                } }
                java.io.File(app.getExternalFilesDir(null),"klasor.txt").writeText(log.joinToString("\n"))
            }
            return@launch
        }
        if(mode in listOf("active","paused","lost")) {
            state.value=State(stage=if(mode=="lost") Stage.Lost else Stage.Active,peer=peer,bytes=64000000,safe=64000000,speed=18e6,
                paused=mode=="paused",connected=mode!="lost",items=listOf(Item("Demo uygulama",102700000,"app","demo")))
            demoTab.send(0)
            return@launch
        }
        if(current.peer?.id?.startsWith("demo")==true) state.value=State()
        if(current.stage !in listOf(Stage.Home,Stage.Done)) return@launch
        try {
            val records=withContext(Dispatchers.IO) {
                val png=java.io.ByteArrayOutputStream().apply {
                    val bitmap=android.graphics.Bitmap.createBitmap(64,64,android.graphics.Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(0xff4da3ff.toInt())
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,this)
                }.toByteArray()
                listOf("Demo.txt" to "Androp".toByteArray(),"Demo.png" to png,"Demo.pdf" to "%PDF-1.4\n%%EOF".toByteArray()).map { (name,bytes) ->
                    val path=app.createPart(name)
                    try {
                        app.contentResolver.openOutputStream(Uri.parse(path))!!.use { it.write(bytes) }
                        Record(Item(name,bytes.size.toLong(),if(name.endsWith(".png")) "image" else "file"),listOf(app.publish(path,name)),peer.name)
                    } catch(e:Exception) { app.erase(path); throw e }
                }
            }
            records.forEach(data::record)
            if(current.stage !in listOf(Stage.Home,Stage.Done)) return@launch
            files.sheet=emptyList()
            state.value=if(mode=="done") State(stage=Stage.Done,peer=peer,items=records.map { it.item },incoming=true,seconds=1,bytes=records.sumOf { it.item.size }) else State()
            demoTab.send(if(mode=="done") 0 else 1)
        } catch(_:Exception) { warn(R.string.error) }
    }
}
