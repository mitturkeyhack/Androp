package com.erkamyazilim.androp

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.nearby.connection.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class TransferRepository(val app:Androp) {
    private fun newMeter()=if("deneme" in BuildConfig.VERSION_NAME) Meter(app) else null
    internal var meter=newMeter()
        private set
    private val awake=Awake(app)
    private var calmUntil=0L
    /** Hızlı kip bu cihazda yakın zamanda hattı düşürdüyse, yarım saat radyoya dokunmayan kip kullanılır. */
    val calm get()=SystemClock.elapsedRealtime()<calmUntil
    private fun resetMeter() {
        runCatching { meter?.cancel() }
        meter=newMeter()
    }
    val engine=NearbyEngine(app,this)
    /** Kabloyla bağlanan cihaz; aynı iletiler ve bloklar USB üzerinden gider. */
    internal val lan by lazy { LanLink(this) }
    val cable by lazy { CableLink(this) }
    /** Yaklaşan Androp'u Bluetooth gücünden anlar. */
    val near by lazy { Near(this) }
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
    private val hashFormat=shaPattern
    private var transfer=""
    /** Bekleyen isteğin kimliği; bildirim düğmeleri bununla eşleşir. */
    internal val ticket get()=transfer
    private var manifest=listOf<Item>()
    private val saved=mutableSetOf<String>()
    private val paths=mutableListOf<String>()
    @Volatile private var active:Long?=null
    private var incomingId:Long?=null
    private var success:Long?=null
    private val received=Received(app)
    private val checkpoints=Checkpoints(app)
    private var reader=ReadAhead(scope) { app.input(it) }
    /** Parçalar art arda aktığından 8 MB yeter; daha büyüğü belleği ve hattı boşuna zorlar. */
    internal var limit=minOf(blockLimit(),8*MIB)
    internal var level=2
    private var late=false
    private var requiresTwo=false
    private var queried=false
    /** Grup gönderiminde eski sürümler için bir kez hesaplanan tam özetler. */
    private var grouped=emptyList<Item>() to emptyList<Item>()
    internal var batches=0
    private var window=-1
    private val jobs=mutableMapOf<String,Deferred<String>>()
    private var hello=CompletableDeferred<Int>()
    private var modern=false
    private var hashing:Job?=null
    private var hashes=emptyMap<String,CompletableDeferred<String>>()
    private var answer:HashReply?=null
    private var pack=emptyList<Item>()
    private val finishedHashes=mutableMapOf<String,String>()
    private var fullSha=""
    internal var packs=0
        private set
    private var theirs=0
    private var block=BLOCK
    private var sentAt=0L
    /** Boş alan; sınamada değiştirilir. */
    var room:()->Long={ freeSpace }
    init { scope.launch(Dispatchers.IO) { runCatching { checkpoints.expire() } } }
    private class Disk {
        var path:String?=null
        var written=Written(0)
        var done=emptyList<String>()
        var sizes=emptyList<Long>()
        var row:Item?=null
        var discard=false
        var failed=false
        var waiting=false
    }
    private var disk=Disk()
    private val writes=WriteQueue(scope)
    @Volatile internal var beforeWrite:(suspend ()->Unit)?=null
    private var readingBlock=false
    private var position=0L
    @Volatile private var expected=0L
    private var endPart=false
    private var remaining=0L
    private var buffer:ByteArray?=null
    private var text=""
    private var step=0
    private var buzz=0L
    /** Paylaş menüsünde doğrudan seçilen cihaz; yakında görününce kendiliğinden gönderilir. */
    val aim=MutableStateFlow<String?>(null)
    val shared=MutableStateFlow<List<Item>>(emptyList())
    /** Ekranda okunan metin. */
    val reading=MutableStateFlow<Record?>(null)
    val group=GroupSend(object:GroupPort {
        override val state get()=this@TransferRepository.current
        override val answeringHashes get()=late && sending?.isActive==true
        override val ready get()=permitted
        override val reason get()=ending
        override fun link(p:Peer) { ending=""; choose(p) }
        override fun drop(id:String) { removePeerId(id) }
        override fun cancel() { if(current.peer!=null) this@TransferRepository.cancel() }
        override fun reset() { if(current.peer!=null) this@TransferRepository.reset() }
        override suspend fun prepare(rows:List<Item>)=rows
        override fun running(on:Boolean) {
            if(on) guard(true) else unguard()
            scan()
        }
    },app.scope)
    private var ending=""
    /** Uygulama kapalıyken yalnızca kanıtlı cihaza açılan bağlantı: kanıt gelmeden hiçbir soru yanıtlanmaz. */
    private var gated=false
    /** Kopan aktarım kanıtlı başladıysa yeniden bağlanan da kanıt göstermelidir. */
    private var proofNeeded=false
    private fun removePeerId(id:String) { if(current.peer==null) current=current.copy(peers=current.peers.filterNot { it.id==id }) }
    val estimate=MutableStateFlow<List<String>?>(null)
    val preparation=MutableStateFlow("")
    fun preparationText(progress:String)=L("Hazırlanıyor…","Preparing…")+progress
    suspend fun preparePreview(items:List<Item>):List<Item> {
        negotiate()
        return prepare(items,fast=late)
    }
    suspend fun prepare(items:List<Item>,quick:Boolean=false,fast:Boolean=false):List<Item> {
        preparation.value=""
        val measurement=meter
        val before=SystemClock.elapsedRealtime()
        val rows=withContext(Dispatchers.IO) {
            if(fast) prepareFast(items,{ preparation.value=" $it/${items.size}" },app::sourceSize,{ config.id+app.sourceStamp(it) },app::input)
            else prepareReadable(items,{ preparation.value=" $it/${items.size}" },{ if(quick) app.sample(it) else null }) { app.input(it) }
        }
        runCatching { measurement?.prepared(SystemClock.elapsedRealtime()-before) }
        val lost=items.size-rows.size
        if(lost>0) {
            haptic.play("error")
            files.notices.tryEmit(if(rows.isEmpty()) L("Seçilen dosyalar okunamadı. Telefondan silinmiş veya yalnızca bulutta olabilir.","Couldn’t read the selected files. They may have been deleted or stored only in the cloud.")
                else L("$lost dosya okunamadı, atlandı","Skipped $lost file${if(lost==1) "" else "s"} that couldn’t be read"))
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
    private var sessionBytes=0L
    private var start=0L
    private var last=0L
    private var previous=0L
    private var retry:Job?=null
    private var sending:Job?=null
    private var timeout:Job?=null
    private val item get()=current.items.getOrNull(index)
    fun warn(id:Int) { messages.tryEmit(id) }
    /** Beklenmeyen hata: inen kısım saklanır, aynı dosya yeniden gönderilince kaldığı yerden sürer. */
    fun fail() { haptic.play("error"); warn(R.string.error); stop(true) }
    private var first:FirstConnection?=null
    private var attemptJob:Job?=null
    private var connecting:FirstConnection?=null
    private var unborn=false

    private fun stopFirst() {
        first?.stop()
        first=null
        attemptJob?.cancel()
        attemptJob=null
    }
    private fun attempt(f:FirstConnection,p:Peer,found:Boolean=false) {
        if(first!==f || !f.begin(p.endpoint,SystemClock.elapsedRealtime(),found)) return
        attemptJob?.cancel()
        current=current.copy(peer=p,peers=current.peers.filterNot { it.id==p.id }+p)
        scan()
        if(first!==f) return
        val number=f.attempts
        attemptJob=scope.launch {
            delay(10000)
            // El sıkışma başladıysa yavaş telefona biraz daha süre tanınır.
            if(engine.greeting) delay(6000)
            if(first===f && f.attempts==number) connectionFailed(p.endpoint,"yanıt yok")
        }
        engine.connect(p.endpoint)
    }
    internal fun connectionFailed(id:String,why:String,rejected:Boolean=false) {
        if(current.connected || current.peer?.endpoint!=id) return
        val f=first ?: return lost(id,why)
        val wait=f.fail(f.attempts,why,rejected) ?: return
        if(wait==0L) { stopFirst(); lost(id,why); return }
        attemptJob?.cancel()
        engine.drop(id)
        scan()
        if(first!==f) return
        attemptJob=scope.launch {
            delay(if(rejected && config.id>current.peer!!.id) 2000L else wait)
            current.peer?.let { attempt(f,it) }
        }
    }
    fun scan() {
        val pending=connecting
        if(pending!=null && pending.attempts>0 && !radios.state.value.bt) { reset(); return }
        // Androp Web açıkken arama durur: ikisi aynı Wi‑Fi radyosunu paylaşır.
        val home=current.stage==Stage.Home && current.peer==null && !app.web.running
        if(!home) nearbyPeers.clear()
        val retrying=(current.stage==Stage.Lost || switching) && !current.connected
        val open=permitted && home && config.enabled && !group.active
        // Uygulama kapalıyken ya da süreli görünürlük bitince: yalnızca izin verilenler için, az güçle.
        val quiet=!open && app.standby && config.waiting() && home && !group.active && radios.state.value.ready
        // Kopan aktarım ekrana bağlı değildir: uygulama önde de arkada da olsa aramayı sürdürür.
        val back=retrying && (permitted || radios.state.value.bt && app.granted())
        val ag=network(current.peer?.endpoint)
        lan.sync(engine.loop==null && !app.web.running && !cable.room.value.open &&
            (open && foreground || ag && !current.connected && (retrying || current.stage==Stage.Pick && foreground && config.enabled)))
        if(ag && retrying) { engine.scan(false,false); near.sync(false); return }
        engine.scan(first!=null && config.enabled || open || quiet || (back && current.incoming),
            first?.waiting==true || permitted && home && (config.enabled && foreground || group.active) || back && !current.incoming,quiet)
        if(engine.loop==null) near.sync(open && foreground && config.near && !cable.room.value.open)
    }
    private val nearbyPeers=mutableMapOf<String,Peer>()
    fun found(p:Peer) {
        if(!wired(p.endpoint) && current.stage==Stage.Home) nearbyPeers[p.id]=p
        if(network(p.endpoint) && current.stage==Stage.Lost && !network(current.peer?.endpoint)) return
        if(!network(p.endpoint) && (current.peers.any { it.id==p.id && network(it.endpoint) } ||
            current.peer?.id==p.id && network(current.peer?.endpoint))) return
        first?.let { if(p.id==current.peer?.id && !wired(p.endpoint)) attempt(it,p,true); return }
        if(current.stage==Stage.Home && current.peers.none { it.id==p.id }) haptic.play("found")
        if((current.stage==Stage.Lost || switching) && p.id==current.peer?.id) {
            // Kablo yeniden takıldıysa öncelik ondadır.
            if(current.connected || current.peer?.endpoint==CABLE && cable.room.value.ready) return
            val wired=current.peer?.endpoint==CABLE
            current=current.copy(peer=p)
            // Kablo çıktı, cihaz hâlâ yakında: beklemeden kablosuz sürer.
            if(wired && !current.incoming && !current.connected) { engine.connect(p.endpoint); return }
            // Denemeler bittikten sonra cihaz yeniden yaklaşırsa kendiliğinden bağlan.
            if(!current.incoming && !current.connected && engine.loop==null) engine.connect(p.endpoint)
        }
        else if(current.stage==Stage.Home) current=current.copy(peers=current.peers.filterNot { it.id==p.id }+p)
    }
    fun removePeer(id:String) {
        nearbyPeers.entries.removeAll { it.value.endpoint==id }
        val old=current.peers.find { it.endpoint==id } ?: return
        val fallback=if(network(id) && current.stage==Stage.Home && current.peer==null) nearbyPeers[old.id] else null
        current=current.copy(peers=current.peers.filterNot { it.endpoint==id }+listOfNotNull(fallback))
    }
    fun choose(p:Peer) {
        if(current.peer!=null || !permitted) return
        val latest=if(p.endpoint==CABLE) p else current.peers.firstOrNull { it.id==p.id && it.endpoint!=CABLE } ?: p
        val wireless=!group.active && engine.loop==null && !wired(latest.endpoint)
        current=State(Stage.Pick,latest,peers=listOf(latest)+current.peers.filterNot { it.id==p.id })
        if(wireless) {
            val f=FirstConnection(SystemClock.elapsedRealtime())
            connecting=f
            first=f
            timeout=scope.launch {
                delay(f.deadline-SystemClock.elapsedRealtime())
                if(first===f && f.expire(SystemClock.elapsedRealtime())) {
                    warn(R.string.connection_failed)
                    ending=L("Bağlanılamadı","Couldn’t connect")
                    reset()
                }
            }
            attempt(f,latest)
            return
        }
        scan()
        engine.connect(latest.endpoint)
        timeout=scope.launch { delay(20000); if(!current.connected) { ending=L("Bağlanılamadı","Couldn’t connect"); warn(R.string.connection_failed); reset() } }
    }
    /** Kabloyla bağlanan cihazı seçer; radyoya ve görünürlüğe bakılmaz. */
    fun chooseCable(p:Peer) {
        if(current.peer!=null || current.stage!=Stage.Home) return
        current=State(Stage.Pick,p)
        scan()
        engine.connect(CABLE)
        timeout=scope.launch { delay(20000); if(!current.connected) { ending=L("Bağlanılamadı","Couldn’t connect"); warn(R.string.connection_failed); reset() } }
    }
    /** Kablo hattı kuruldu. Yarım kalan aktarım bu cihazlaysa hemen kablodan sürer. */
    fun cableReady(p:Peer) {
        if(current.stage!=Stage.Lost || current.connected || network(current.peer?.endpoint) || current.peer?.id!=p.id) return
        current=current.copy(peer=p)
        if(!current.incoming) engine.connect(CABLE)
    }
    /** Karşı taraf kabloyu onayladı; o sırada kablosuz da denenmiş olabilir. */
    fun adopt(p:Peer) { if(current.stage==Stage.Lost && !current.connected && !network(current.peer?.endpoint) && current.peer?.id==p.id) current=current.copy(peer=p) }
    fun allow(p:Peer,inbound:Boolean):Boolean {
        if(inbound && current.stage==Stage.Pick && !current.connected && current.peer?.id==p.id &&
            !wired(p.endpoint) && !group.active && permitted && config.enabled && first?.receives(config.id,p.id)==true) {
            stopFirst()
            timeout?.cancel()
            engine.yieldTo(p.endpoint)
            gated=false
            current=State(peer=p,incoming=true)
            scan()
            val remaining=(connecting?.deadline ?: SystemClock.elapsedRealtime())-SystemClock.elapsedRealtime()
            timeout=scope.launch { delay(remaining.coerceIn(1L,8000L)); if(!current.connected) lost(p.endpoint) }
            return true
        }
        // Kabloyu takan zaten bu ekranı açmıştır; dosya yine ayrıca onaylanır.
        if(p.endpoint==CABLE && inbound && (current.stage==Stage.Home && current.peer==null || current.stage==Stage.Done && current.peer?.endpoint==CABLE) && !group.active) {
            if(current.stage==Stage.Done) reset()
            gated=false
            current=State(peer=p,incoming=true)
            scan()
            return true
        }
        if(inbound && network(p.endpoint) && (app.web.running || cable.room.value.open || current.stage!=Stage.Lost && (!foreground || !permitted || !config.enabled))) return false
        if(current.stage==Stage.Home && inbound && current.peer==null && !group.active && (permitted && config.enabled || app.standby && config.admits(p.id))) {
            if(!wired(p.endpoint) && engine.loop==null) connecting=FirstConnection(SystemClock.elapsedRealtime())
            gated=!(permitted && config.enabled) && config.back!=BACK_ALL
            current=State(peer=p,incoming=true)
            scan()
            return true
        }
        return current.peer==p && !inbound && current.stage==Stage.Pick ||
            current.stage==Stage.Lost && network(p.endpoint)==network(current.peer?.endpoint) && p.id==current.peer?.id && inbound==current.incoming &&
                !current.connected && run { current=current.copy(peer=p); true }
    }
    internal var line:OwnLine?=null
        private set
    private var breaks=0
    private var net=0
    private var switching=false
    private var slowPeer=false
    private var route=CompletableDeferred<Unit>()
    private val pending=mutableListOf<Message>()
    private var routeTimeout:Job?=null
    private var fallbackNote=""
    private fun calmForHalfHour(reason:String) {
        fallbackNote=" · $reason"
        calmUntil=SystemClock.elapsedRealtime()+1800000
    }
    internal fun queue(m:Message):Boolean {
        if(net==0 || route.isCompleted || m.type=="cancel" || m.type=="reject") return false
        pending.add(m)
        return true
    }
    internal fun routeReady() {
        routeTimeout?.cancel()
        if(network(current.peer?.endpoint)) meter?.path("ağ · kendi hattımız")
        else if(line==null && !wired(current.peer?.endpoint)) meter?.path("Nearby"+if(calm) fallbackNote else "")
        net=0
        pending.toList().also { pending.clear() }.forEach(engine::send)
        route.complete(Unit)
    }
    private fun closeLine() {
        routeTimeout?.cancel()
        line?.close()
        line=null
    }
    internal fun radioLost(id:String,why:String="Nearby bağlantıyı kapattı") {
        if(line?.wire!=null || switching && !current.connected || id!=current.peer?.endpoint) return
        if(first!=null) return connectionFailed(id,why)
        if(net>0) fallback("pazarlık kesildi")
        else lost(id,why)
    }
    /** Kendi hattımız gerekmedi ya da kurulmadı ama Nearby zaten hızlı: bağlantı bozulmadan sürer. */
    internal fun stay() { closeLine(); routeReady() }
    /** Küçük gönderimde hat beklenmez; kurulmuşsa yine kullanılır. */
    private fun hurry(rows:List<Item>) {
        if(net<=0 || line==null || line?.wire!=null || line?.joining==true || rows.sumOf { it.size }>SMALL) return
        engine.radio(Message("netSkip")); stay()
    }
    internal fun fallback(reason:String) {
        val id=current.peer?.endpoint ?: return
        closeLine()
        calmForHalfHour(reason)
        if(engine.loop!=null) { routeReady(); return }
        if(current.stage==Stage.Lost) { lost(id,"hat kurulamadı"); return }
        if(current.incoming) { reset(); fallbackNote=" · $reason"; return }
        // Seçim ve hazırlanmakta olan dosyalar aynı kalır.
        switching=true
        if(route.isCompleted) route=CompletableDeferred()
        hello=CompletableDeferred()
        current=current.copy(connected=false)
        engine.drop(id)
        scan()
        timeout?.cancel()
        timeout=scope.launch {
            delay(850)
            repeat(7) {
                if(!current.connected) engine.connect(current.peer?.endpoint ?: return@launch)
                delay(3500)
            }
            if(!current.connected) reset()
        }
    }
    fun connected(id:String) {
        if(id!=current.peer?.endpoint || current.connected) return
        connecting?.let { meter?.connection(SystemClock.elapsedRealtime()-it.start,it.attempts.coerceAtLeast(1),it.error) }
        connecting=null
        stopFirst()
        timeout?.cancel()
        retry?.cancel()
        current=current.copy(connected=true,code=if(network(id)) com.erkamyazilim.androp.link.Lan.digits(engine.link).chunked(3).joinToString(" ") else "")
        val resumed=switching
        switching=false
        scan()
        net=when {
            wired(id) || engine.loop!=null && engine.loopLine==null -> 0
            group.active -> -1
            calm || resumed -> -2
            config.ownLine -> 1
            else -> 0
        }
        if(net>0) routeTimeout=scope.launch {
            delay(20000)
            if(!route.isCompleted) fallback("süre doldu")
        }
        engine.radio(Message("hello",net=net,level=level,name=config.name,color=config.color,deviceId=config.id,block=limit,
            proof=if(current.incoming) "" else proof(config.keys[current.peer?.id].orEmpty(),engine.link,config.id)))
        if(resumed) {
            val greeting=hello
            routeTimeout=scope.launch {
                val level=withTimeoutOrNull(20000) { greeting.await() }
                if(hello===greeting) {
                    if(level==null) reset() else routeReady()
                }
            }
            return
        }
        if(net<=0) routeReady()
        if(network(id)) {
            val greeting=hello
            scope.launch { delay(10000); if(hello===greeting && !greeting.isCompleted) lost(id,"selam gelmedi") }
        }
        // Bağlantı döndü ama teklif gelmediyse askıda kalınmaz.
        if(current.stage==Stage.Lost && current.incoming) hello.let { greeting -> timeout=scope.launch {
            delay(75000)
            if(hello===greeting && current.stage==Stage.Lost && current.connected && !current.full) lost(id,"teklif gelmedi")
        } }
        if(current.stage==Stage.Lost && !current.incoming) sending=scope.launch {
            // Özeti sonradan gidecek dosya varsa karşı ucun sürümü bilinmeden sürdürülmez.
            negotiate(if(hashes.isEmpty() && !requiresTwo) 1500 else 20000)
            if(requiresTwo && !late || !modern && hashes.isNotEmpty()) fail() else offer()
        }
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
    private suspend fun negotiate(ms:Long=1500) {
        val remote=withTimeoutOrNull(ms) { hello.await() } ?: 0
        modern=level>=1 && remote>=1
        late=level>=2 && remote>=2
    }
    private fun hashJob(row:Item)=jobs.getOrPut(row.id) {
        scope.async(Dispatchers.IO) {
            digest(row,ByteArray(65536),app::input).sha256
        }
    }
    private fun startWindow(row:Item) {
        if(window==index) return
        window=index
        hashJob(row)
        current.items.subList(index+1,current.items.size).firstOrNull {
            it.kind!="app" && it.mark.isNotEmpty() && it.size>minOf(limit,theirs)
        }?.let { hashJob(it) }
    }
    private suspend fun respond(ids:List<String>) {
        val rows=manifest.associateBy { it.id }
        val batch=linkedMapOf<String,String>()
        var start=0L
        fun flush() {
            engine.send(Message("hashInfo",transfer,hashes=batch.toMap()))
            batch.clear()
        }
        for(id in ids) {
            val job=if(late) hashJob(rows.getValue(id)) else hashes.getValue(id)
            if(late && batch.isNotEmpty()) {
                val left=5000-(SystemClock.elapsedRealtime()-start)
                if(withTimeoutOrNull(left) { job.await() }==null) flush()
            }
            val sha=job.await()
            if(batch.isEmpty()) start=SystemClock.elapsedRealtime()
            batch[id]=sha
            if(late && batch.size==200) flush()
        }
        if(batch.isNotEmpty()) flush()
    }
    private fun startHashes(rows:List<Item>) {
        if(rows.isEmpty()) return
        val pending=rows.associate { it.id to CompletableDeferred<String>() }
        hashes=pending
        hashing=scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val buf=ByteArray(65536)
                    for(row in rows) pending.getValue(row.id).complete(digest(row,buf) { app.input(it) }.sha256)
                }
            } catch(e:CancellationException) { throw e } catch(_:Exception) { fail() }
        }
    }
    private suspend fun duplicates(rows:List<Item>):List<Item> {
        val ids=withContext(Dispatchers.IO) {
            received.candidates(rows)
        }
        val info=if(ids.isEmpty()) emptyMap() else {
            val reply=HashReply(ids)
            answer=reply
            engine.send(Message("hashQuery",transfer,skip=ids))
            reply.await()
        }
        return withContext(Dispatchers.IO) {
            rows.filter { row ->
                val checked=info[row.id]?.let { row.copy(sha256=it) } ?: row
                (checked.kind=="app" || checked.sha256.isNotEmpty()) && received.has(checked)
            }
        }
    }
    fun send(items:List<Item>) {
        if(!current.connected || items.isEmpty()) return
        if(current.preparing) return
        current=current.copy(preparing=true)
        sending=scope.launch {
            try {
                negotiate()
                hurry(items)
                route.await()
                val quick=modern && !group.active
                val clean=items.map { it.copy(mark="") }
                val rows=if(!late && clean.all { it.kind=="app" || it.sha256.isNotEmpty() }) clean
                    else if(!late && group.active) { if(grouped.first!=clean) grouped=clean to prepare(clean); grouped.second }
                    else prepare(clean,quick,late)
                if(rows.isEmpty()) {
                    if(group.active) { cancel(); return@launch }
                    shared.value=emptyList()
                    current=current.copy(preparing=false)
                    return@launch
                }
                // Sırası gelene kadar silinen dosya varsa bu kişi eksik aldığı hâlde "gönderildi" görünmesin.
                if(group.active && rows.size!=items.size) { ending=L("Bazı dosyalar artık okunamıyor","Some files can no longer be read"); cancel(); return@launch }
                transfer=uuid()
                manifest=withContext(Dispatchers.IO) { rows.map { it.copy(id=uuid(),mark=if(it.kind=="app") app.apkMark(it) else it.mark) } }
                shared.value=emptyList()
                current=current.copy(stage=Stage.Waiting,items=manifest,preparing=false)
                requiresTwo=late && manifest.any { it.kind!="app" && it.mark.isNotEmpty() }
                offer()
                if(!late) startHashes(manifest.filter { it.kind!="app" && it.mark.isNotEmpty() })
            } catch(e:CancellationException) { throw e } catch(e:Exception) { fail() }
        }
    }
    private suspend fun offer() {
        route.await()
        engine.send(Message("offer",transfer,items=manifest,total=manifest.sumOf { it.size }))
    }
    fun receive(m:Message) {
        val peer=current.peer ?: return
        if(network(peer.endpoint)) {
            if(!current.connected) return
            if((m.type=="hello")==hello.isCompleted || m.net!=0 || m.block !in 0..MAX_BLOCK) return fail()
            if((m.type=="offer" || m.type=="preview") && !m.items.safeManifest()) return fail()
        }
        if(m.type!="hello" && current.incoming && !current.verified && (gated || proofNeeded && current.stage==Stage.Lost)) { if(current.stage==Stage.Lost) reset(true) else cancel(); return }
        if(m.type=="netSkip") { if(current.incoming && net>0 && line?.wire==null) stay(); return }
        if(m.type.startsWith("net")) { line?.take(m); return }
        when(m.type) {
            "hello" -> if(m.deviceId!=peer.id) reset() else {
                if(hello.isCompleted) return
                if(current.incoming) {
                    modern=level>=1 && m.level>=1
                    late=level>=2 && m.level>=2
                }
                theirs=m.block
                if(current.incoming) current=current.copy(verified=proven(config.trusted[peer.id]?.key.orEmpty(),engine.link,peer.id,m.proof))
                if(current.verified) current=current.copy(code="")
                val greeting=hello
                if(net>0) when {
                    current.incoming && (gated || proofNeeded) && !current.verified -> cancel()
                    m.net>=1 -> {
                        routeTimeout?.cancel()
                        line=OwnLine(this)
                        line!!.start()
                    }
                    m.net==-1 -> routeReady()
                    current.incoming -> {
                        // Eski gönderen seçimlerini yeniden bağlanınca kaybeder.
                        calmForHalfHour(if(m.net==0) "karşı uç desteklemiyor" else "karşı uç sakin kipte")
                        slowPeer=true
                        routeReady()
                    }
                    else -> fallback("karşı uç desteklemiyor")
                }
                greeting.complete(m.level)
            }
            "hashQuery" -> if(modern && !current.incoming && current.stage==Stage.Waiting && transfer==m.transferId) {
                if(queried) return fail()
                queried=true
                val allowed=if(late) manifest.filter { it.kind!="app" && it.mark.isNotEmpty() }.map { it.id }.toSet() else hashes.keys
                if(sending?.isActive==true || m.skip.toSet().size!=m.skip.size || !allowed.containsAll(m.skip)) return fail()
                sending=scope.launch {
                    try { respond(m.skip) }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { fail() }
                }
            }
            "hashInfo" -> if(modern && current.incoming && transfer==m.transferId) {
                val reply=answer ?: return fail()
                try {
                    reply.add(m.hashes,late)
                    batches++
                } catch(_:Exception) { fail() }
            }
            "pkgQuery" -> if(current.incoming && current.stage==Stage.Home && m.packages.size<=80)
                engine.send(Message("pkgInfo",pkg=m.packages.associateWith { app.version(it) }))
            "pkgInfo" -> if(current.stage==Stage.Pick) current=current.copy(versions=current.versions+m.pkg)
            "preview" -> if(current.incoming && current.stage==Stage.Home) {
                sending=scope.launch {
                    val skip=withContext(Dispatchers.IO) { received.estimate(m.items,late) }
                    engine.send(Message("estimate",skip=skip))
                }
            }
            "estimate" -> if(!current.incoming && current.stage==Stage.Pick) estimate.value=m.skip
            "offer" -> {
                if(!current.incoming) return
                if(current.stage==Stage.Lost && transfer==m.transferId && manifest==m.items) {
                    sending=scope.launch {
                        // Teklif, karşı ucun selamından önce ulaşmış olabilir.
                        if(!hello.isCompleted) withTimeoutOrNull(if(requiresTwo) 20000 else 1500) { hello.await() }
                        if(requiresTwo && !late) return@launch fail()
                        writes.drain()
                        if(current.connected && current.stage==Stage.Lost) accept(false)
                    }
                    return
                }
                // Gönderen vazgeçip baştan gönderdi: eski aktarımın inen kısmı saklanır, yeni istek karşılanır.
                if(current.stage==Stage.Lost && current.connected && transfer!=m.transferId) renew()
                if(current.stage!=Stage.Home || manifest.isNotEmpty() || m.items.isEmpty() || m.items.any {
                    it.size<0 || it.kind !in kinds || (it.kind!="app" && !it.sha256.matches(hashFormat) && !(modern && it.sha256.isEmpty() && it.mark.matches(hashFormat) && (!late || it.note.isEmpty()))) || (it.kind!="app" && it.apkParts.isNotEmpty())
                } || m.items.distinctBy { it.id }.size!=m.items.size) return fail()
                timeout?.cancel()
                transfer=m.transferId
                manifest=m.items
                requiresTwo=late && manifest.any { it.kind!="app" && it.mark.isNotEmpty() }
                if(manifest.any { it.note.isNotEmpty() && (it.kind!="file" || it.size>NOTE_LIMIT || it.note.length>200) }) return fail()
                sending=scope.launch {
                    writes.drain()
                    val skip=try { duplicates(manifest) }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { fail(); return@launch }
                    answer=null
                    current=current.copy(stage=Stage.Offer,items=manifest-skip.toSet(),skipped=skip)
                    val held=withContext(Dispatchers.IO) { checkpoints.held(current.items) }
                    if(current.total-held>room()) { warn(R.string.space); cancel(); return@launch }
                    if(config.auto && current.verified && config.trusted[peer.id]?.auto==true) accept(false)
                    else {
                        haptic.play("offer")
                        if(!foreground) {
                            // Bildirim gösterilemiyorsa istek görünmez kalır; gönderen boşuna beklemesin.
                            if(!app.canAsk()) { cancel(); return@launch }
                            app.notifyOffer(current,transfer)
                        }
                        timeout=scope.launch { delay(180000); if(current.stage==Stage.Offer) cancel() }
                    }
                }
            }
            "accept" -> if(!current.incoming && transfer==m.transferId && current.stage in listOf(Stage.Waiting,Stage.Lost)) {
                val skipped=m.skip.toSet()
                if(late && (m.completed.size!=m.completed.toSet().size || skipped.size!=m.skip.size ||
                    !manifest.map { it.id }.toSet().containsAll(skipped) ||
                    current.stage==Stage.Lost && skipped!=current.skipped.map { it.id }.toSet())) return fail()
                if(current.stage==Stage.Waiting) sending?.cancel()
                current=current.copy(paused=m.paused,items=manifest.filterNot { it.id in skipped },skipped=manifest.filter { it.id in skipped })
                val completed=m.completed.toSet()
                if(completed.isNotEmpty() && current.stage==Stage.Waiting) return fail()
                if(current.items.take(completed.size).map { it.id }.toSet()!=completed || !completed.containsAll(saved)) return fail()
                val recovered=current.items.take(completed.size).filterNot { it.id in saved }
                if(recovered.any { it.kind!="app" && it.sha256.isEmpty() && it.id !in finishedHashes }) return fail()
                if(recovered.isNotEmpty()) data.record(recovered.map {
                    Record(it.copy(sha256=finishedHashes[it.id] ?: it.sha256),emptyList(),peer.name,direction="sent",sources=it.sources)
                })
                saved.addAll(m.completed)
                if(m.key.length==64) data.change { it.copy(keys=it.keys+(peer.id to m.key)) }
                begin()
            }
            "reject","cancel" -> if(transfer==m.transferId) { ending=if(m.type=="reject") L("Kabul etmedi","Declined") else L("Aktarımı durdurdu","Stopped the transfer"); warn(R.string.rejected); reset(m.name=="keep") }
            "pause","continue" -> if(current.stage==Stage.Active && transfer==m.transferId) { pause(m.type=="pause",false); if(m.name=="full") current=current.copy(full=true) }
            "resume" -> if(!current.incoming && current.stage==Stage.Active && transfer==m.transferId && active==null && !readingBlock) {
                if(item==null) { engine.send(Message("done",transfer)); return }
                if(m.total !in 0..current.total || m.itemId!=item?.id || m.part !in item!!.parts.indices || m.offset !in 0..item!!.size) return fail()
                part=m.part
                position=m.offset
                offset=m.total
                current=current.copy(safe=offset,bytes=offset)
                next()
            }
            "fileMeta" -> if(current.stage==Stage.Active && transfer==m.transferId && current.incoming && requested && active==null) {
                if(m.itemId!=item?.id || m.partName!=item?.parts?.getOrNull(part) || incomingId!=null && incomingId!=m.payloadId) return fail()
                val row=item ?: return
                pack=emptyList()
                fullSha=""
                if(m.pack.isNotEmpty()) {
                    if(!modern || part!=0 || position!=0L) return fail()
                    pack=runCatching { m.checkedPack(current.items,index,minOf(limit,theirs),late) }.getOrElse { return fail() }
                    packs++
                } else if(m.finalPart && row.kind!="app" && row.sha256.isEmpty()) {
                    if(!modern || !m.sha.matches(hashFormat)) return fail()
                    fullSha=m.sha
                }
                if(pack.isNotEmpty()) remaining=m.total else if(part==0) remaining=row.size-position
                if(m.total !in 0..MAX_BLOCK.toLong() || m.total>remaining || (!m.finalPart && m.total==0L) ||
                    (m.finalPart && part==row.parts.lastIndex && m.total!=remaining)) return fail()
                expected=m.total
                endPart=m.finalPart
                active=m.payloadId
                saveReady()
            }
            "ack" -> if(!current.incoming && current.stage==Stage.Active && transfer==m.transferId && active==m.payloadId && m.total==expected) {
                runCatching { meter?.part(m.total) }
                if(theirs>0 && !endPart) block=nextBlock(block,SystemClock.elapsedRealtime()-sentAt,minOf(limit,theirs))
                if(pack.isEmpty()) advance(m.total) else {
                    data.record(pack.map { Record(it,emptyList(),peer.name,direction="sent",sources=it.sources) })
                    advancePack(pack)
                }
            }
            "done" -> if(current.incoming && current.stage==Stage.Active && transfer==m.transferId && item==null) {
                engine.send(Message("finished",transfer))
                finish()
            }
            "finished" -> if(!current.incoming && current.stage==Stage.Active && transfer==m.transferId && item==null) finish()
        }
    }
    fun accept(trust:Boolean) {
        if(!current.incoming || current.stage !in listOf(Stage.Offer,Stage.Lost)) return
        // Kopan aktarım, yer kalmadı diye silinmez; yer açılana kadar bekler.
        val short=current.total-current.safe-(if(current.stage==Stage.Offer) checkpoints.held(current.items) else 0L)>room()
        if(short && current.stage==Stage.Offer) { warn(R.string.space); cancel(); return }
        if(short) current=current.copy(paused=true,full=true)
        val p=current.peer ?: return
        val key=if(trust) newKey() else ""
        if(trust) data.change { it.copy(trusted=it.trusted+(p.id to TrustedDevice(p.name,key=key))) }
        app.clearOffer()
        timeout?.cancel()
        engine.send(Message("accept",transfer,paused=current.paused,completed=saved.toList(),skip=current.skipped.map { it.id },key=key))
        begin()
    }
    /** Hizmet hâlâ isteniyor mu? İstenmiyorsa geç açılan hizmet kendini kapatır. */
    var guarded=false; private set
    /** Hizmet bildirimini gösterdi mi? Göstermeden durdurulan hizmet Android'de uygulamayı çökertir. */
    var serving=false
    private var left:Job?=null
    /**
     * Android 15, ön plan hizmeti olmayan uygulamanın ağ bağlantılarını ekrandan çıkınca 5 saniyede koparır, sonra süreci dondurur.
     * Aktarım sürerken ya da karşı cihaz bağlıyken ekrandan çıkılırsa hizmet açık olmalıdır.
     */
    fun guard(always:Boolean=false) {
        if(current.stage!=Stage.Lost) awake.hold()
        if(app.standby && !always) return
        guarded=true
        runCatching { ContextCompat.startForegroundService(app,Intent(app,TransferService::class.java)) }.onFailure { guarded=false }
    }
    private fun unguard() {
        left?.cancel(); left=null
        awake.free()
        guarded=false
        if(serving) { serving=false; app.stopService(Intent(app,TransferService::class.java)) }
    }
    /** Ekrandan çıkılıyor: bağlı cihaz onay beklerken ya da dosya seçilirken kopmasın. */
    fun leaving() {
        if(group.active || !current.connected || current.stage in listOf(Stage.Active,Stage.Lost,Stage.Done)) return
        guard()
        left?.cancel()
        // Unutulan bağlantı pili tüketmesin. Alan 3 dakikada yanıtlamazsa kendisi reddeder; hiç ses çıkmazsa istek 10 dakikada bırakılır.
        left=scope.launch {
            delay(180000); while(current.preparing) delay(5000)
            if(current.stage==Stage.Pick || current.stage==Stage.Home) unguard()
            else if(current.stage==Stage.Waiting) { delay(420000); if(current.stage==Stage.Waiting) cancel() }
        }
    }
    fun back() {
        if(group.active) return
        if(current.stage==Stage.Active || current.stage==Stage.Lost) guard()
        else if(guarded || left!=null) unguard()
    }
    private fun begin() {
        disk.failed=false; disk.waiting=false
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
        runCatching { meter?.begin(current.incoming,current.peer?.endpoint==CABLE,current.total) }
        // Eski sürümlü gönderen Bluetooth'ta kaldıysa hat bir kez Wi‑Fi'ye izin veren kiple yeniden kurulur; aktarım kaldığı yerden sürer.
        if(slowPeer) {
            slowPeer=false
            val id=current.peer?.endpoint
            scope.launch { delay(8000); if(engine.loop==null && !engine.fast && current.speed<4e6 && current.stage==Stage.Active && current.peer?.endpoint==id && current.total-current.bytes>10_000_000) lost(id!!,"yavaş hattan hızlıya geçiş") }
        }
        haptic.play("start")
        // Arkada izin çıkmazsa ekrana dönünce yeniden denenir.
        guard()
        if(current.incoming) request()
    }
    fun pause(on:Boolean=!current.paused,notify:Boolean=true) {
        if(current.stage!=Stage.Active || current.paused==on) return
        current=current.copy(paused=on,speed=0.0,full=false)
        if(on && current.incoming) flushLater()
        if(notify) engine.send(Message(if(on) "pause" else "continue",transfer))
        if(!on && current.incoming && !requested && !disk.waiting) request()
    }
    private var requested=false
    private fun request() {
        if((current.paused && item!=null) || requested) return
        requested=true
        val row=item
        sending=scope.launch {
            if(position==0L && part==0 && row!=null) {
                withContext(Dispatchers.IO) { checkpoints.restore(row) }?.let { half ->
                    disk.path=half.path.ifEmpty { null }
                    disk.written=Written(half.offset)
                    disk.row=row
                    disk.done=half.done
                    disk.sizes=half.sizes
                    paths.addAll(half.done)
                    part=half.done.size
                    position=half.offset
                    remaining=row.size-half.total
                    offset+=half.total
                    previous=offset
                    current=current.copy(safe=offset,bytes=offset)
                }
            }
            if(current.paused && row!=null) { requested=false; return@launch }
            engine.send(Message("resume",transfer,itemId=row?.id.orEmpty(),part=part,offset=position,total=offset))
        }
    }
    private suspend fun flush(d:Disk,force:Boolean=true)=withContext(Dispatchers.IO) {
        val path=d.path ?: return@withContext
        val row=d.row ?: return@withContext
        d.written.flush(force) { at ->
            app.contentResolver.openFileDescriptor(Uri.parse(path),"rw")!!.use { it.fileDescriptor.sync() }
            checkpoints.mark(row,path,at,d.done,d.sizes)
        }
    }
    private fun flushLater() {
        val d=disk
        writes.add {
            try { if(!d.discard && !d.failed) flush(d) } catch(e:Exception) { if(d===disk && !outOfSpace(e)) fail() }
        }
    }
    private suspend fun <T> whenRoom(d:Disk,bytes:Int,write:suspend ()->T)=whenRoom(d,{ bytes },write)
    private suspend fun <T> whenRoom(d:Disk,bytes:()->Int,write:suspend ()->T):T {
        while(true) {
            try {
                if(room()<bytes()) throw java.io.IOException("ENOSPC")
                val result=write()
                d.waiting=false
                return result
            } catch(e:Exception) {
                if(!outOfSpace(e) || d!==disk || current.stage!=Stage.Active) throw e
                d.waiting=true
                haptic.play("error")
                current=current.copy(paused=true,full=true,speed=0.0)
                engine.send(Message("pause",transfer,name="full"))
                runCatching { flush(d) }
                state.first { !it.paused || it.stage!=Stage.Active || d!==disk }
                if(d!==disk || current.stage!=Stage.Active) throw e
            }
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
        readingBlock=true
        sending=scope.launch {
            try {
                cool()
                // Eski sürüm yalnızca 4 MiB'lık parça kabul eder.
                val source=reader; val size=if(theirs>0) block.coerceAtMost(minOf(limit,theirs)) else BLOCK
                val measurement=meter
                pack=if(modern && part==0 && at==0L) packRows(current.items,index,minOf(limit,theirs),late=late) else emptyList()
                val joined=if(pack.isEmpty()) null else withContext(Dispatchers.IO) { combine(pack,app::input) }
                val body=joined?.second
                pack=joined?.first.orEmpty()
                if(body!=null) packs++
                if(late && body==null && row.kind!="app" && row.mark.isNotEmpty() && (at>0 || row.size>size)) startWindow(row)
                val (bytes,final)=if(body!=null) body to true else source.take(path,at,size,if(theirs>0) minOf(limit,theirs) else BLOCK) {
                    runCatching { measurement?.read(it) }
                }
                if(late && body!=null) {
                    pack=withContext(Dispatchers.Default) {
                        var pos=0
                        pack.map {
                            val sha=body.blockSha(pos,it.size.toInt())
                            pos+=it.size.toInt()
                            check(it.sha256.isEmpty() || it.sha256==sha)
                            it.copy(sha256=sha)
                        }
                    }
                    for(entry in pack) finishedHashes[entry.id]=entry.sha256
                }
                fullSha=when {
                    !late -> if(final) hashes[row.id]?.await().orEmpty() else ""
                    body!=null || row.kind=="app" || row.sha256.isNotEmpty() -> ""
                    final && at==0L -> withContext(Dispatchers.Default) { bytes.blockSha() }
                    final -> hashJob(row).await()
                    else -> ""
                }
                if(fullSha.isNotEmpty()) finishedHashes[row.id]=fullSha
                readingBlock=false
                val length=bytes.size
                sentAt=SystemClock.elapsedRealtime()
                endPart=final
                expected=length.toLong()
                val payload=Payload.fromStream(java.io.ByteArrayInputStream(bytes))
                active=payload.id
                engine.send(Message("fileMeta",transfer,payloadId=payload.id,itemId=row.id,partName=row.parts[part],
                    total=length.toLong(),finalPart=endPart,sha=fullSha,pack=if(late) pack.map { Slice(it.id,it.size,it.sha256) } else pack.slices()))
                runCatching { measurement?.sending() }
                val wire=if(network(endpoint)) lan.wire ?: return@launch else line?.wire
                if(wired(endpoint) || wire!=null) cable.send(payload.id,bytes,wire) else engine.sendFile(endpoint,payload,bytes.size)
            } catch(e:CancellationException) { throw e } catch(e:Exception) { fail() }
        }
    }
    /** Hattan eksiksiz gelen blok. */
    internal fun expects(id:Long,size:Int)=current.connected && current.incoming && current.stage==Stage.Active &&
        requested && incomingId==null && item!=null && active==id && expected==size.toLong() && size in 0..limit
    fun block(id:Long,bytes:ByteArray) {
        if((!wired(current.peer?.endpoint) && line?.wire==null) || !current.connected || !current.incoming || current.stage!=Stage.Active || !requested || incomingId!=null || item==null) return
        incomingId=id; buffer=bytes; success=id
        saveReady()
    }
    /** Okunmakta olan gövde; kopunca kapatılır, yoksa okuyan iş parçacığı askıda kalır. */
    private var feed:java.io.InputStream?=null
    private fun dropFeed() {
        val f=feed ?: return; feed=null
        incomingId?.let { runCatching { engine.client.cancelPayload(it) } }
        scope.launch(Dispatchers.IO) { runCatching { f.close() } }
    }
    fun file(p:Payload) {
        if(!current.incoming || current.stage!=Stage.Active || !requested || incomingId!=null || item==null) {
            meter?.note("parça alınmadan iptal: istek=$requested gelen=${incomingId!=null} öğe=${item!=null} ${current.stage}")
            engine.client.cancelPayload(p.id)
            return
        }
        incomingId=p.id
        sending=scope.launch {
            try {
                // Boyu bildiren ileti gövdenin arkasında kalabilir. Gövde beklemeden okunur: okunmazsa hat dolar, ileti hiç gelemez.
                val body=p.asStream()!!.asInputStream(); feed=body
                buffer=withContext(Dispatchers.IO) { body.use { input -> gather(input,maxOf(limit,BLOCK),{ if(active==p.id) expected.toInt() else -1 }) {
                    withTimeoutOrNull(15000) { while(active!=p.id) delay(2) } ?: error("boy")
                } } }
                saveReady()
            } catch(e:CancellationException) { throw e } catch(e:Exception) { current.peer?.let { lost(it.endpoint,"parça okunamadı: $e") } }
        }
    }
    fun update(u:PayloadTransferUpdate) {
        if(u.status!=PayloadTransferUpdate.Status.IN_PROGRESS) engine.landed(u.payloadId)
        if(current.stage!=Stage.Active || (active!=u.payloadId && incomingId!=u.payloadId)) return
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
            else -> lost(current.peer!!.endpoint,if(u.status==PayloadTransferUpdate.Status.CANCELED) "parça iptal edildi" else "parça aktarımı başarısız (${u.bytesTransferred}/${u.totalBytes})")
        }
    }
    private fun saveReady() {
        val id=incomingId ?: return
        if(active!=id || success!=id) return
        val bytes=buffer ?: return
        buffer=null
        success=null
        if(bytes.size.toLong()!=expected) {
            if(pack.isNotEmpty()) return fail()
            return lost(current.peer!!.endpoint,"parça boyu farklı: ${bytes.size}/$expected")
        }
        if(pack.isNotEmpty()) return savePack(pack,bytes,id)
        val offered=item!!
        val row=resolved(offered)
        val lastPart=part==row.parts.lastIndex
        val name=row.parts[part]
        val d=disk
        val at=position
        val base=offset
        val final=endPart
        val size=bytes.size.toLong()
        val measurement=meter
        writes.add {
            if(d.discard || d.failed) return@add
            fun live()=d===disk && current.stage==Stage.Active
            fun ack() {
                if(live()) engine.send(Message("ack",transfer,total=size,payloadId=id))
                advance(size,!final)
                requested=false
                if(live()) request()
            }
            try {
                if(live()) cool()
                if(d.discard) return@add
                d.row=offered
                val path=d.path ?: whenRoom(d,bytes.size) {
                    withContext(Dispatchers.IO) { app.createPart(uuid()+".part") }
                }.also { d.path=it }
                if(d.discard) return@add
                var acknowledged=false
                var written=false
                var elapsed=0L
                var hashing=0L
                var note=""
                var verified=false
                val published=whenRoom(d,{ if(written) 0 else bytes.size }) {
                    if(!final && !acknowledged && !d.waiting && d===disk) { acknowledged=true; ack() }
                    val start=SystemClock.elapsedRealtime()
                    if(!written) withContext(Dispatchers.IO) {
                        app.contentResolver.openFileDescriptor(Uri.parse(path),"rw")!!.let { fd ->
                            android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd).use { out ->
                                check(d.written.at==at && out.channel.size()>=at)
                                out.channel.truncate(at).position(at)
                                beforeWrite?.invoke()
                                out.write(bytes)
                                if(final) out.fd.sync()
                            }
                        }
                        val began=SystemClock.elapsedRealtime()
                        d.written.append(at,bytes)
                        hashing=SystemClock.elapsedRealtime()-began
                        written=true
                    }
                    if(!final) flush(d,current.paused || !live())
                    elapsed+=SystemClock.elapsedRealtime()-start
                    if(final && !verified && row.kind!="app") {
                        val check=SystemClock.elapsedRealtime()
                        val same=withContext(Dispatchers.IO) {
                            (d.written.hash() ?: app.input(path).use(::sha))==row.sha256
                        }
                        runCatching { measurement?.verified(SystemClock.elapsedRealtime()-check) }
                        if(!same) {
                            d.discard=true
                            withContext(Dispatchers.IO) { checkpoints.clear(path) }
                            throw IllegalStateException("özet tutmadı")
                        }
                        verified=true
                    }
                    if(final && d===disk) withContext(Dispatchers.IO) {
                        if(row.note.isNotEmpty()) {
                            note=app.input(path).use { it.readBytes().decodeToString() }
                            app.erase(path)
                            "text:"+uuid()
                        } else app.publish(path,name,row.folder,row.time)
                    } else null
                }
                if(published!=null) {
                    if(!lastPart) {
                        d.done=d.done+published
                        d.sizes=d.sizes+d.written.at
                    }
                    d.path=null
                    d.written=Written(0)
                    withContext(Dispatchers.IO) {
                        if(lastPart) {
                            checkpoints.clear(d.done.firstOrNull() ?: path)
                            d.done=emptyList()
                            d.sizes=emptyList()
                        } else checkpoints.mark(row,"",0,d.done,d.sizes)
                    }
                    if(row.kind!="app" && row.note.isEmpty()) withContext(Dispatchers.IO) { runCatching { received.add(row,published) } }
                }
                if(d!==disk) return@add
                runCatching { measurement?.verified(hashing); measurement?.part(size,elapsed-hashing) }
                if(published!=null) {
                    paths.add(published)
                    text=note
                    ack()
                } else {
                    if(!acknowledged) ack()
                    current=current.copy(safe=base+size,bytes=maxOf(current.bytes,base+size))
                    if(live() && !requested) request()
                }
            } catch(e:Exception) {
                d.failed=true
                if(d===disk) {
                    val rollback=offset-base
                    remaining+=rollback
                    position=at
                    offset=base
                    current=current.copy(bytes=base,safe=base)
                    if(current.stage==Stage.Lost && !d.discard) {
                        d.written.rewind(at)
                    } else fail()
                }
            }
        }
    }
    private fun resolved(row:Item)=if(fullSha.isEmpty()) row else row.copy(sha256=fullSha)
    private fun advancePack(rows:List<Item>) {
        active=null
        incomingId=null
        pack=emptyList()
        for(row in rows) {
            saved.add(row.id)
            sessionBytes+=row.size
            offset+=row.size
            index++
        }
        current=current.copy(bytes=offset,safe=offset)
        speed()
        haptic.play("file")
    }
    private fun savePack(rows:List<Item>,bytes:ByteArray,id:Long) {
        val d=disk
        val peer=current.peer!!.name
        writes.add {
            if(d!==disk) return@add
            val measure="deneme" in BuildConfig.VERSION_NAME
            val start=if(measure) SystemClock.elapsedRealtime() else 0L
            var last=start
            val times=LongArray(4) // özet, yazma, yayımlama, indeks
            var phase=0
            fun mark(next:Int) {
                if(!measure) return
                val now=SystemClock.elapsedRealtime()
                times[phase]+=now-last
                last=now
                phase=next
            }
            val records=mutableListOf<Record>()
            val starts=rows.runningFold(0) { pos,row -> pos+row.size.toInt() }
            val temp=arrayOfNulls<String>(rows.size)
            val out=arrayOfNulls<String>(rows.size)
            val scans=arrayOfNulls<String>(rows.size)
            // Aynı klasöre aynı adla düşecekler birbirinin üstüne yazılmasın diye koşut değil, tek tek yayımlanır.
            var twins=emptySet<Int>()
            fun finish(i:Int):String {
                val row=rows[i]
                val path=temp[i]!!
                val target=if(sdk>=29 && i !in twins) app.publishPart(path,row.time) { scans[i]=it }
                    else app.publish(path,row.name,row.folder,row.time)
                out[i]=target
                temp[i]=null
                return target
            }
            val result=runCatching {
                withContext(Dispatchers.IO) {
                    for((i,row) in rows.withIndex()) {
                        check(bytes.blockSha(starts[i],row.size.toInt())==row.sha256)
                    }
                    twins=twins(rows)
                }
                for(batch in rows.indices.chunked(4)) {
                    mark(1)
                    check(d===disk)
                    whenRoom(d,starts[batch.last()+1]-starts[batch.first()]) {
                        coroutineScope {
                            batch.map { i -> async(Dispatchers.IO) {
                                val path=temp[i] ?: (if(sdk>=29 && i !in twins) app.createPart(rows[i].name,rows[i].folder) else app.createPart(uuid()+".part")).also { temp[i]=it }
                                app.contentResolver.openFileDescriptor(Uri.parse(path),"rwt")!!.let { fd ->
                                    android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd).use { out ->
                                        beforeWrite?.invoke()
                                        out.write(bytes,starts[i],rows[i].size.toInt())
                                        out.fd.sync()
                                    }
                                }
                            } }.awaitAll()
                        }
                    }
                    mark(2)
                    // Android 10 öncesinde aynı adlı dosyalar çakışmasın diye tek tek yayımlanır.
                    if(sdk>=29) coroutineScope {
                        check(d===disk)
                        batch.filter { it !in twins }.map { i -> async(Dispatchers.IO) { runCatching { finish(i) } } }.awaitAll()
                    }
                    // Kopmada tamamlananlar listenin başında kalsın.
                    for(i in batch) {
                        check(d===disk)
                        val row=rows[i]
                        val path=out[i] ?: whenRoom(d,0) {
                            withContext(Dispatchers.IO) { finish(i) }
                        }
                        records.add(Record(row,listOf(path),peer,direction="received"))
                    }
                }
            }
            mark(2)
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    (temp.filterNotNull()+out.drop(records.size).filterNotNull()).forEach { app.erase(it) }
                    val files=scans.take(records.size).filterNotNull()
                    if(files.isNotEmpty()) runCatching { android.media.MediaScannerConnection.scanFile(app,files.toTypedArray(),null,null) }
                }
            }
            mark(3)
            if(records.isNotEmpty()) {
                runCatching {
                    whenRoom(d,0) { withContext(Dispatchers.IO) { received.addAll(records) } }
                }
                data.record(records)
            }
            if(measure) {
                mark(3)
                android.util.Log.d("AndropPaket","dosya=${rows.size} bayt=${bytes.size} özet=${times[0]} yazma=${times[1]} yayımlama=${times[2]} indeks=${times[3]} toplam=${last-start} ms")
            }
            currentCoroutineContext().ensureActive()
            if(d!==disk) return@add
            if(records.isNotEmpty()) advancePack(rows.take(records.size))
            requested=false
            if(result.isFailure) {
                if(current.stage!=Stage.Lost || !outOfSpace(result.exceptionOrNull())) fail()
            } else if(current.stage==Stage.Active) {
                engine.send(Message("ack",transfer,total=bytes.size.toLong(),payloadId=id))
                request()
            }
        }
    }
    private fun advance(size:Long,pending:Boolean=false) {
        val row=resolved(item ?: return)
        active=null
        incomingId=null
        if(current.incoming) remaining-=size
        sessionBytes+=size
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
        current=current.copy(bytes=offset,safe=if(pending) current.safe else offset)
        speed()
        val pct=(current.progress*10).toInt()
        val now=SystemClock.elapsedRealtime()
        if(pct>step && now-buzz>=400) { haptic.play("progress"); buzz=now }
        step=pct
    }
    private fun speed() {
        val now=SystemClock.elapsedRealtime()
        if(now-last>=250 && offset>=previous) {
            current=current.copy(speed=(offset-previous)*1000.0/(now-last),seconds=(now-start)/1000)
            previous=offset
            last=now
        }
    }
    private fun finish() {
        // Son onay yolda olabilir: alan uç hattı hemen kapatmaz, gönderen bitince kapanır.
        val last=line
        if(current.incoming && last!=null) scope.launch { delay(4000); if(line===last) closeLine() } else closeLine()
        breaks=0
        awake.free()
        current=current.copy(stage=Stage.Done,sessionBytes=sessionBytes,bytes=current.total,seconds=((SystemClock.elapsedRealtime()-start)/1000).coerceAtLeast(1))
        runCatching { meter?.note(if(calm) "sakin kip" else "hızlı kip"); meter?.finish() }
        meter=newMeter()
        haptic.play("done")
        if(!current.incoming) current.peer?.let { app.suggest(it) }
        if(!group.active) unguard()
    }
    /** [why]: yalnızca deneme sürümünün kopma raporunda görünür. */
    fun lost(id:String,why:String="bilinmiyor") {
        if(current.peer?.endpoint!=id || current.stage==Stage.Done || switching && !current.connected) return
        if(current.stage==Stage.Lost && !current.connected) return
        // Her dosya kaydedilip onaylandı, yalnızca son selam yolda kayboldu: iki uçta da aktarım bitmiştir.
        if(current.stage==Stage.Active && current.items.isNotEmpty() && item==null) { finish(); return }
        if(current.stage==Stage.Active) { runCatching { meter?.broke("$why · ${current.safe/1000000} MB güvende · dosya ${index+1}/${current.items.size}, ${if(calm) "sakin" else "hızlı"} kip, parça ${part+1}/${item?.parts?.size ?: 0}, konum $position") }; meter=newMeter() } else resetMeter()
        val own=line?.wire!=null
        closeLine()
        route=CompletableDeferred()
        pending.clear()
        net=0
        if(current.stage==Stage.Active && !wired(id)) {
            if(!own) calmForHalfHour("Nearby koptu")
            else if(++breaks>=2) calmForHalfHour("hat iki kez koptu")
        }
        hello=CompletableDeferred()
        modern=false
        late=false
        if(current.incoming && current.stage==Stage.Active) flushLater()
        // Alıcıda hiç kurulmamış bağlantı: gönderen kendisi yeniden dener, burada uyarı gösterilmez.
        if(current.stage==Stage.Home && current.incoming && !current.connected && id!=CABLE) { unborn=true; reset(); unborn=false; return }
        if(current.stage !in listOf(Stage.Active,Stage.Lost)) { ending=L("Bağlanılamadı","Couldn’t connect"); warn(if(current.stage==Stage.Pick && !current.connected) R.string.connection_failed else R.string.disconnected); reset(); return }
        engine.fragments.clear()
        sending?.cancel()
        dropFeed()
        active=null
        incomingId=null
        success=null
        requested=false
        buffer=null
        freshReader()
        // Uygulama arkadayken de yeniden bağlanabilsin; bildirim zaten açık.
        if(!permitted && !foreground) permitted=radios.state.value.ready
        proofNeeded=proofNeeded || current.verified
        current=current.copy(stage=Stage.Lost,connected=false,verified=false,code="",bytes=current.safe,attempt=0)
        engine.drop(id)
        haptic.play("error")
        scan()
        retry()
        // Kablosuz koptu ama kablo takılı: oradan sürer.
        if(id!=CABLE) cable.room.value.let { if(it.ready) it.peer?.let(::cableReady) }
    }
    /** Yeniden bağlanırken çıkan sorun, sıradaki kopma raporunda görünür. */
    fun trouble(text:String) { if(current.stage==Stage.Lost) meter?.note(text) }
    fun retry() {
        retry?.cancel()
        retry=scope.launch {
            val until=SystemClock.elapsedRealtime()+600000
            var n=0
            while(SystemClock.elapsedRealtime()<until) {
                delay(if(n==0) 1500 else if(n<3) 7000 else 12000)
                if(current.stage!=Stage.Lost || current.connected) return@launch
                n++
                current=current.copy(attempt=minOf(n,3))
                // İki uçta da: başlayamamış arama ya da görünürlük burada yeniden başlar.
                scan()
                if(network(current.peer?.endpoint) || engine.loop!=null || current.peer?.endpoint==CABLE && cable.room.value.ready) { if(!current.incoming) engine.connect(current.peer!!.endpoint); continue }
                // Cihaz yeniden bulununca istek kendiliğinden gider.
                if(n%3==0) engine.again() else if(!current.incoming) engine.connect(current.peer!!.endpoint)
            }
            // Kimse dönmezse bildirim sonsuza dek açık kalmasın; inen kısım yine saklanır.
            if(current.stage==Stage.Lost && !current.connected && !group.active) { warn(R.string.disconnected); reset(true) }
        }
    }
    private fun freshReader() { readingBlock=false; val old=reader; reader=ReadAhead(scope) { app.input(it) }; old.close() }
    fun cancel()=stop(false)
    private fun stop(keep:Boolean) {
        if(current.connected) engine.send(Message(if(current.stage==Stage.Offer) "reject" else "cancel",transfer,name=if(keep) "keep" else ""))
        reset(keep)
    }
    /** Bağlantı ve hat dururken yalnızca aktarımın kendisi sıfırlanır. */
    private fun renew() {
        val s=current
        reset(true,true)
        current=State(peer=s.peer,peers=s.peers,incoming=true,connected=true,verified=s.verified,code=s.code)
        scan()
    }
    fun reset(keep:Boolean=false,hold:Boolean=false) {
        stopFirst()
        connecting=null
        sessionBytes=0
        if(!hold) {
            closeLine()
            pending.clear()
            route=CompletableDeferred()
            net=0
        }
        breaks=0
        switching=false
        slowPeer=false
        fallbackNote=""
        awake.free()
        resetMeter()
        if(!foreground && !group.active && current.stage in listOf(Stage.Active,Stage.Lost)) permitted=false
        freshReader()
        hashing?.cancel()
        hashes.values.forEach { it.cancel() }
        hashes=emptyMap()
        finishedHashes.clear()
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        window=-1
        requiresTwo=false
        if(!hold) late=false
        batches=0
        answer=null
        if(!hold) { hello=CompletableDeferred(); modern=false }
        pack=emptyList()
        fullSha=""
        packs=0
        queried=false
        if(!hold) theirs=0
        block=BLOCK
        gated=false; proofNeeded=false
        val id=current.peer?.endpoint
        if(engine.loop==null && near.state.value.met && !unborn) near.dismiss()
        val old=disk
        disk=Disk()
        if(!keep) old.discard=true
        // Çoklu gönderimde sıradaki kişiler hâlâ yakında; listeyi koru ki yeniden aranmasınlar.
        current=State(peers=if(group.active) current.peers.filterNot { it.endpoint==id } else emptyList())
        timeout?.cancel()
        retry?.cancel()
        engine.fragments.clear()
        sending?.cancel()
        dropFeed()
        if(!wired(id)) active?.let { engine.client.cancelPayload(it) }
        active=null
        incomingId=null
        success=null
        writes.add {
            if(!old.discard) runCatching { flush(old) }
            withContext(Dispatchers.IO) {
                for(path in old.done+listOfNotNull(old.path)) {
                    if(old.discard || !checkpoints.holds(path)) { checkpoints.clear(path); app.erase(path) }
                }
            }
        }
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
        if(!group.active) unguard()
        if(hold) return
        if(id!=null) engine.drop(id)
        scan()
    }
}

fun TransferRepository.demo(mode:String) {
    if(!BuildConfig.DEBUG) return
    scope.launch {
        data.ready.first { it }
        val peer=Peer("demo","Demo cihaz",0,"demo")
        if(mode=="back") {
            // Uygulama kapalıyken görünme: güvenilen bir cihaz varmış gibi dinlemeyi açar.
            data.change { it.copy(back=BACK_TRUSTED,trusted=it.trusted+("deneme01" to TrustedDevice("Ece",key=newKey()))) }
            app.suggest(Peer("x","Ece",3,"deneme01")); app.suggest(Peer("x","Sadullah",0,"deneme02"))
            return@launch
        }
        if(mode.startsWith("near")) {
            val p=Peer("demo","Galaxy Tab S10 FE",2,"demo"); val rows=listOf(Item("Tatil.jpg",48000000,"image"),Item("Köy.mp4",310000000,"video"),Item("Notlar.pdf",6000000,"file"))
            demoTab.send(0)
            when(mode) {
                "near" -> { state.value=State(peers=listOf(p)); for(i in 0..34) { near.demo("demo",i/34f,false); delay(70) }; near.demo("demo",1f,true) }
                "near-met" -> { state.value=State(peers=listOf(p)); near.demo("demo",1f,true) }
                "near-done" -> { near.demo("demo",1f,true); state.value=State(Stage.Done,p,items=rows,incoming=true,bytes=364000000,seconds=9) }
                "near-pick" -> { near.demo("demo",1f,true); state.value=State(peer=p,incoming=true,connected=true) }
                else -> { near.demo("demo",1f,true); val total=rows.sumOf { it.size }; for(i in 0..60) { state.value=State(Stage.Active,p,items=rows,incoming=mode=="near-in",connected=true,bytes=total*i/60,speed=41e6); delay(130) }; state.value=State(Stage.Done,p,items=rows,incoming=mode=="near-in",bytes=total,seconds=9) }
            }
            return@launch
        }
        if(mode=="move-pick") { cable.demo(true,true); state.value=State(Stage.Pick,Peer(CABLE,"Galaxy Tab S10 FE",2,"demo"),connected=true); demoTab.send(5); return@launch }
        if(mode.startsWith("cable")) {
            val p=Peer(CABLE,"Galaxy Tab S10 FE",2,"demo"); val rows=listOf(Item("Tatil.jpg",48000000,"image"),Item("Köy.mp4",310000000,"video"),Item("Notlar.pdf",6000000,"file")); val total=rows.sumOf { it.size }
            demoTab.send(5)
            cable.demo(true,when(mode) { "cable"->null; "cable-in"->false; else->true })
            when(mode) {
                "cable" -> state.value=State()
                "cable-wait" -> state.value=State(peer=p,incoming=true,connected=true)
                else -> { for(i in 0..60) { state.value=if(i in 30..42) State(Stage.Lost,p,items=rows,incoming=mode=="cable-in",safe=total/2,bytes=total/2) else State(Stage.Active,p,items=rows,incoming=mode=="cable-in",connected=true,bytes=total*(if(i>42) i-12 else i)/48,speed=41e6); delay(130) }; state.value=State(Stage.Done,p,items=rows,incoming=mode=="cable-in",bytes=total,seconds=9) }
            }
            return@launch
        }
        if(mode=="intro") { demoTab.send(8); return@launch }
        if(mode.startsWith("update")) {
            app.updater.demo(when(mode) { "update-offer"->0f; "update-half"->.55f; "update-ready"->1f; else->2f })
            demoTab.send(0); return@launch
        }
        if(mode.startsWith("cok-")) {
            // Çok dosyalı ekranların akıcılığı: cok-inbox-2000 gibi.
            val (kind,count)=mode.removePrefix("cok-").split("-").let { it[0] to it[1].toInt() }
            val rows=List(count) { Item("IMG_%04d.jpg".format(it),2_400_000L+it*1000,"image",sources=listOf("content://yok/$it")) }
            state.value=State(); data.history.value=if(kind=="inbox" || kind=="done") rows.mapIndexed { i,r -> Record(r,listOf("content://yok/$i"),peer.name,System.currentTimeMillis()-if(i<5) 0 else 200_000_000L) } else emptyList()
            when(kind) {
                "inbox" -> demoTab.send(1)
                "offer" -> state.value=State(Stage.Offer,peer,items=rows,incoming=true,connected=true)
                "done" -> state.value=State(Stage.Done,peer,items=rows,incoming=true,seconds=60,bytes=rows.sumOf { it.size })
                else -> { val total=rows.sumOf { it.size }; for(i in 0..80) { state.value=State(Stage.Active,peer,items=rows,incoming=true,connected=true,bytes=total*i/100,safe=total*i/100,speed=22e6,seconds=i.toLong()); delay(250) } }
            }
            return@launch
        }
        if(mode.startsWith("pair-")) { app.pairTest(mode); return@launch }
        if(mode=="self") {
            val out=java.io.File(app.getExternalFilesDir(null),"sinama.txt"); out.delete()
            val text=runCatching { app.selfTest() }.getOrElse { "KALDI $it" }
            withContext(Dispatchers.IO) { out.writeText(text+"\nBİTTİ\n") }
            return@launch
        }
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
        if(mode in listOf("active","paused","lost","full")) {
            state.value=State(stage=if(mode=="lost") Stage.Lost else Stage.Active,peer=peer,incoming=mode=="full",full=mode=="full",bytes=64000000,safe=64000000,speed=18e6,
                paused=mode=="paused" || mode=="full",connected=mode!="lost",items=listOf(Item("Demo uygulama",102700000,"app","demo")))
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
