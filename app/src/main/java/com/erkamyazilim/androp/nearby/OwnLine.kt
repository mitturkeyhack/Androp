@file:Suppress("DEPRECATION","MissingPermission","NewApi")
package com.erkamyazilim.androp

import android.net.ConnectivityManager
import android.net.wifi.p2p.*
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import com.erkamyazilim.androp.link.NetLink
import com.erkamyazilim.androp.link.Wire
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import java.net.*
import java.security.SecureRandom

internal interface Direct {
    suspend fun busy():Boolean
    suspend fun open(m:Message,owner:Boolean):String
    suspend fun close()
}

private class P2p(app:Androp):Direct {
    private val manager=app.getSystemService(WifiP2pManager::class.java)!!
    private val channel=manager.initialize(app,Looper.getMainLooper(),null)!!
    private var mine=""
    private var ownerGroup=false
    private var joining=false
    private var started=false

    private suspend fun group():WifiP2pGroup?=withTimeout(1500) {
        val result=CompletableDeferred<WifiP2pGroup?>()
        manager.requestGroupInfo(channel) { result.complete(it) }
        result.await()
    }
    private suspend fun action(starting:Boolean=false,call:(WifiP2pManager.ActionListener)->Unit) {
        repeat(2) { i ->
            val result=CompletableDeferred<Int>()
            call(object:WifiP2pManager.ActionListener {
                override fun onSuccess() { result.complete(-1) }
                override fun onFailure(reason:Int) { result.complete(reason) }
            })
            val code=withTimeout(8000) { result.await() }
            if(code==-1) return
            if(starting) { started=false; joining=false }
            check(code==WifiP2pManager.BUSY && i==0)
            delay(400)
            if(starting && group()!=null) throw ExistingGroup()
            if(!starting && group()?.networkName!=mine) return
        }
    }
    /** Az önce kapanan grubumuzun silinmesi beklenir; başkasının grubuna dokunulmaz. */
    override suspend fun busy():Boolean {
        repeat(8) {
            val g=group() ?: return false
            // İptalden sonra geç oluşmuş kendi grubumuz.
            if(synchronized(ours) { g.networkName in ours }) runCatching { action { manager.removeGroup(channel,it) } }
            delay(300)
        }
        return true
    }
    override suspend fun open(m:Message,owner:Boolean):String {
        if(group()!=null) throw ExistingGroup()
        val config=WifiP2pConfig.Builder().setNetworkName(m.network).setPassphrase(m.password)
            .setGroupOperatingBand(if(m.band==5) WifiP2pConfig.GROUP_OWNER_BAND_5GHZ else WifiP2pConfig.GROUP_OWNER_BAND_2GHZ).build()
        mine=m.network
        synchronized(ours) { ours+=mine }
        ownerGroup=owner
        action(true) {
            started=true
            joining=!owner
            if(owner) manager.createGroup(channel,config,it) else manager.connect(channel,config,it)
        }
        while(true) {
            delay(120)
            val g=group() ?: continue
            if(g.networkName!=mine || g.isGroupOwner!=owner) throw ExistingGroup()
            joining=false
            val ip=withContext(Dispatchers.IO) {
                g.getInterface()?.let(NetworkInterface::getByName)?.inetAddresses?.toList()?.filterIsInstance<Inet4Address>()?.firstOrNull { it.isSiteLocalAddress }
            }
            if(ip!=null) return ip.hostAddress!!
        }
    }
    override suspend fun close() {
        try {
            if(!started) return
            if(joining) runCatching { action { manager.cancelConnect(channel,it) } }
            repeat(25) {
                val g=runCatching { group() }.getOrNull()
                if(g!=null) {
                    if(g.networkName!=mine || g.isGroupOwner!=ownerGroup) return
                    action { manager.removeGroup(channel,it) }
                    return
                }
                delay(100)
            }
        } finally { channel.close() }
    }
    private companion object { val ours=mutableSetOf<String>() }
}
private class ExistingGroup:Exception()

/**
 * Kendi hattımızın pazarlığı. Kararı alan uç verir, gönderen uyar; böylece iki uç ayrı yola sapmaz.
 * Sıra: hazır ağ (ortak Wi‑Fi, hotspot ya da Nearby'nin kurduğu Wi‑Fi Direct) → kendi Direct'imiz 5 GHz → 2,4 GHz → Nearby.
 */
internal class OwnLine(private val repo:TransferRepository) {
    private val receiver=repo.current.incoming
    private val endpoint=repo.current.peer!!.endpoint
    private val loop=repo.engine.loop!=null
    private val inbox=Channel<Message>(64)
    private var job:Job?=null
    private var direct:Direct?=null
    private var link:NetLink?=null
    var wire:Wire?=null
        private set
    /** Gönderen şu an bir hatta giriyor; bu sırada vazgeçilmez. */
    var joining=false
        private set
    private fun send(m:Message)=repo.engine.radio(m)
    fun take(m:Message) { inbox.trySend(m) }
    private suspend fun addresses():List<Lan> = withContext(Dispatchers.IO) { runCatching {
        if(loop) return@runCatching listOf(Lan("127.0.0.1",8))
        val cm=repo.app.getSystemService(ConnectivityManager::class.java)!!
        val known=cm.allNetworks.flatMap { cm.getLinkProperties(it)?.linkAddresses.orEmpty() }.map { it.address }
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && NAMES.any(it.name::startsWith) && (lan || it.name.startsWith("p2p")) }
            .sortedBy { it.name=="p2p0" || it.name.startsWith("p2p-dev") }
            .flatMap { net -> net.interfaceAddresses.filter { it.address is Inet4Address && it.address.isSiteLocalAddress }
                .map { Lan(it.address.hostAddress!!,it.networkPrefixLength.toInt(),it.address !in known) }+
                if(net.name.startsWith("p2p")) net.interfaceAddresses.filter { it.address is Inet6Address && it.address.isLinkLocalAddress }.map { Lan(it.address.hostAddress!!.substringBefore('%'),64) } else emptyList() }.take(12)
    }.getOrDefault(emptyList()) }
    fun start() {
        job=repo.scope.launch {
            val stay=try { withTimeoutOrNull(70000) { if(receiver) lead() else follow() } ?: 0 }
            catch(e:Exception) { ensureActive(); 0 }
            if(repo.line!==this@OwnLine || stay==DONE) return@launch
            if(receiver) send(Message("netFail",band=stay))
            if(stay==STAY) repo.stay() else repo.fallback("kendi hattımız kurulamadı")
        }
    }
    private suspend fun lead():Int {
        var remote=emptyList<Lan>(); var able=false; var heard=false; val tried=mutableSetOf<Pair<Lan,Lan>>()
        var k=0
        val until=SystemClock.elapsedRealtime()+if(loop) 1500 else 8000
        var quick=0L
        while(SystemClock.elapsedRealtime()<until) {
            while(true) { val m=inbox.tryReceive().getOrNull() ?: break; if(m.type=="netLan") { remote=m.addresses.take(12); able=m.net>=1; heard=true } }
            val mine=addresses()
            val pair=if(loop) (if(heard) mine[0] to mine[0] else null) else common(mine.filter { a -> tried.none { it.first==a } && (!a.six || repo.engine.fast) },remote)
            // Nearby Wi‑Fi'ye geçti ama ağına girilemiyor: beklemenin yararı yok.
            if(repo.engine.fast && pair==null && !loop) { if(quick==0L) quick=SystemClock.elapsedRealtime() else if(SystemClock.elapsedRealtime()-quick>2500) return STAY }
            if(pair!=null && tried.add(pair)) {
                if(serve(++k,0,pair)) return DONE
            }
            delay(300)
        }
        // Nearby Wi‑Fi'ye çoktan geçtiyse hattı bozup yeniden kurmak kaybettirir.
        if(repo.engine.fast) return STAY
        if(loop || !able || sdk<29) return 0
        for(band in listOf(5,2)) {
            val t=SystemClock.elapsedRealtime()
            try { if(serve(++k,band,null)) return DONE } catch(_:ExistingGroup) { return if(repo.engine.fast) STAY else 0 }
            repo.meter?.note("Direct $band GHz olmadı ${(SystemClock.elapsedRealtime()-t)/1000} sn")
        }
        return if(repo.engine.fast) STAY else 0
    }
    /** Alan uç: gerekirse ağı kurar, kapıyı açar, planı gönderir ve göndereni bekler. */
    private suspend fun serve(k:Int,band:Int,pair:Pair<Lan,Lan>?):Boolean {
        var ok=false
        try {
            var plan=Message("netPlan",part=k,band=band)
            var ip=pair?.first?.ip
            if(band!=0) {
                val p=repo.engine.directFactory(); direct=p
                if(p.busy()) throw ExistingGroup()
                val token=uuid().replace("-","")
                plan=plan.copy(network="DIRECT-"+token.take(2)+"-"+token.takeLast(10),password=uuid().take(20))
                ip=withTimeout(9000) { p.open(plan,true) }
            }
            val net=NetLink(); link=net
            val key=ByteArray(32).also(SecureRandom()::nextBytes)
            val port=withContext(Dispatchers.IO) { net.serve(key) }
            send(plan.copy(port=port,secret=Base64.encodeToString(key,Base64.NO_WRAP),addresses=listOfNotNull(Lan(ip!!,32),pair?.second)))
            ok=withTimeoutOrNull(if(band==0) 5000 else 13000) {
                val door=async { runInterruptible(Dispatchers.IO) { net.accept() } }
                val miss=async { while(true) { val m=inbox.receive(); if(m.type=="netMiss" && m.part==k) break } }
                val pipe=select { door.onAwait { it }; miss.onAwait { null } }
                miss.cancel(); if(pipe==null) { net.close(); door.cancel(); return@withTimeoutOrNull false }
                ready(net,pipe,name(band,pair)); true
            }==true
        } catch(e:ExistingGroup) { throw e } catch(e:Exception) { currentCoroutineContext().ensureActive() }
        finally { if(!ok) { wire=null; release() } }
        return ok
    }
    private fun name(band:Int,pair:Pair<Lan,Lan>?)=when {
        band==5 -> "Direct 5 GHz"
        band==2 -> "Direct 2,4 GHz"
        pair!!.first.six || pair.first.ip.startsWith("192.168.49.") -> "Nearby Direct"
        pair.first.hotspot || pair.second.hotspot -> "hotspot"
        else -> "aynı ağ"
    }
    private suspend fun follow():Int = coroutineScope {
        val teller=launch {
            var last:List<Lan>?=null
            while(true) { val now=addresses(); if(now!=last) { last=now; send(Message("netLan",addresses=now,net=if(sdk>=29) 1 else 0)) }; delay(300) }
        }
        try {
            while(true) {
                val m=inbox.receive()
                if(m.type=="netFail") return@coroutineScope if(m.band==STAY) STAY else 0
                if(m.type!="netPlan") continue
                if(join(m)) return@coroutineScope DONE
                send(Message("netMiss",part=m.part))
            }
            @Suppress("UNREACHABLE_CODE") 0
        } finally { teller.cancel() }
    }
    private suspend fun join(m:Message):Boolean {
        var ok=false
        joining=true
        try {
            if(loop) check(repo.engine.loopLine==true)
            ok=withTimeoutOrNull(if(m.band==0) 5000 else 12500) {
                val target=m.addresses[0].ip
                val own=if(m.band==0) m.addresses[1].ip else {
                    val p=repo.engine.directFactory(); direct=p
                    if(p.busy()) throw ExistingGroup()
                    p.open(m,false)
                }
                check(loop || Lan(own,24).shares(Lan(target,24)) || m.band==0 && Lan(own,16).shares(Lan(target,16)))
                // IPv6'da hangi arayüzden çıkılacağı da söylenmeli.
                val from=if(!Lan(own,64).six) InetAddress.getByName(own) else withContext(Dispatchers.IO) {
                    NetworkInterface.getNetworkInterfaces().toList().filter { it.name.startsWith("p2p") }.flatMap { it.inetAddresses.toList() }.first { it.hostAddress!!.substringBefore('%')==own }
                }
                val to=InetAddress.getByName(target).let { if(from is Inet6Address) Inet6Address.getByAddress(null,it.address,from.scopeId) else it }
                val net=NetLink { it.bind(InetSocketAddress(from,0)) }; link=net
                val pipe=runInterruptible(Dispatchers.IO) { net.connect(listOf(to),m.port,Base64.decode(m.secret,Base64.NO_WRAP)) }
                ready(net,pipe,name(m.band,m.addresses.takeIf { it.size==2 }?.let { it[0] to it[1] })); true
            }==true
        } catch(e:Exception) { currentCoroutineContext().ensureActive() }
        finally { if(!ok) { wire=null; release() }; joining=false }
        return ok
    }
    /** Son söz hattın kendisinden: iki uç da karşıyı buradan duymadan geçiş yapmaz. */
    private suspend fun ready(net:NetLink,pipe:com.erkamyazilim.androp.link.Pipe,path:String) {
        val w=Wire(pipe,com.erkamyazilim.androp.link.Peer("",""),12000) { cause ->
            repo.scope.launch(Dispatchers.Main) {
                if(repo.line===this@OwnLine && link===net && wire!=null)
                    // Henüz bir şey gönderilmediyse seçimler korunarak Nearby'ye dönülür.
                    if(repo.current.stage==Stage.Pick || repo.current.incoming && repo.current.stage==Stage.Home) repo.fallback("hat hemen koptu")
                    else repo.lost(endpoint,"kendi hattımız ($path): "+when(cause.message) {
                        "Karşı cihaz yanıt vermiyor" -> "karşı cihaz yanıt vermiyor"
                        "Ağ doğrulaması başarısız" -> "doğrulama başarısız"
                        else -> "bağlantı kesildi"
                    })
            }
        }
        w.start()
        check(runInterruptible(Dispatchers.IO) { w.await(3000) })
        val met=CompletableDeferred<Unit>(); val inner=repo.cable.Inbox(w)
        w.listen { type,data,from,size ->
            if(type==READY) repo.scope.launch(Dispatchers.Main) { if(link===net && repo.line===this@OwnLine && wire==null) { wire=w; if(receiver) w.send(READY); met.complete(Unit) } }
            else inner.take(type,data,from,size)
        }
        // Önce gönderen seslenir, alan geçip yanıtlar: gönderen geçtiyse alan kesin geçmiştir.
        if(!receiver) w.send(READY)
        met.await(); check(w.alive)
        repo.meter?.path("kendi hattımız · $path")
        repo.routeReady()
        // Başka bir ağdaysak Nearby bırakılır: boşuna ikinci Wi‑Fi hattı kurup radyoyu bölmesin. Kendi kurduğu Direct'teyken ağı o ayakta tutar.
        if(!loop && !receiver && path!="Nearby Direct") repo.scope.launch { delay(1500); if(repo.line===this@OwnLine && wire===w && w.alive) repo.engine.client.disconnectFromEndpoint(endpoint) }
    }
    private suspend fun release() {
        withContext(NonCancellable) {
            link?.close(); link=null
            val p=direct; direct=null
            if(p!=null) runCatching { withTimeout(4000) { p.close() } }
        }
    }
    fun close() {
        job?.cancel()
        val w=wire
        wire=null
        w?.close()
        repo.scope.launch {
            if(w!=null) delay(300)
            release()
        }
    }
    fun cut() { link?.close() }
    companion object {
        private const val READY=Wire.USER+40
        private const val DONE=9
        private const val STAY=1
        private val NAMES=listOf("wlan","swlan","ap","softap","p2p")
        /** Yalnızca denetimde kapatılır: ortak ağ yokmuş gibi davranılır. */
        var lan=true
        fun direct(app:Androp):Direct=P2p(app)
    }
}
