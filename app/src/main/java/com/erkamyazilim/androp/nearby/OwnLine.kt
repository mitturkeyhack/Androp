@file:Suppress("DEPRECATION","MissingPermission","NewApi")
package com.erkamyazilim.androp

import android.net.ConnectivityManager
import android.net.wifi.p2p.*
import android.os.Looper
import android.util.Base64
import com.erkamyazilim.androp.link.NetLink
import com.erkamyazilim.androp.link.Wire
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.net.*
import java.security.SecureRandom

private fun interfaces()=NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp }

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
            val code=withTimeout(2500) { result.await() }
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
            if(g.networkName in ours) runCatching { action { manager.removeGroup(channel,it) } }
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
private class PeerFailed:Exception()

internal class OwnLine(private val repo:TransferRepository) {
    private val receiver=repo.current.incoming
    private val endpoint=repo.current.peer!!.endpoint
    private val random=SecureRandom()
    private val inbox=Channel<Message>(16)
    private var job:Job?=null
    private var direct:Direct?=null
    private var link:NetLink?=null
    var wire:Wire?=null
        private set
    private var reason="ortak ağ yok"
    private fun send(m:Message)=repo.engine.radio(m)
    private var attempt=0
    fun take(m:Message) {
        inbox.trySend(m)
        if(wire==null && (m.type=="netFail" || m.type=="netMiss" && m.band==attempt)) link?.close()
    }
    /** Öbür uç sıradaki denemeye önce geçtiyse iletisi saklanır. */
    private val early=ArrayDeque<Message>()
    private suspend fun read(type:String,band:Int=0):Message {
        val order=listOf(0,5,2)
        while(true) {
            val m=early.firstOrNull { it.band==band }?.also { early.remove(it) } ?: inbox.receive()
            if(m.type=="netFail") {
                if(m.band==-1) reason="mevcut Direct grubu"
                throw PeerFailed()
            }
            if(m.band!=band) { if(order.indexOf(m.band)>order.indexOf(band)) early.add(m); continue }
            if(m.type=="netMiss") error("deneme")
            if(m.type==type) return m
        }
    }
    private fun addresses():List<Lan> {
        if(repo.engine.loop!=null) return emptyList()
        val cm=repo.app.getSystemService(ConnectivityManager::class.java)!!
        val known=cm.allNetworks.flatMap { cm.getLinkProperties(it)?.linkAddresses.orEmpty() }.map { it.address }
        return interfaces().filter { it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan") }
            .flatMap { it.interfaceAddresses }.filter { it.address is Inet4Address && it.address.isSiteLocalAddress }
            .map { Lan(it.address.hostAddress!!,it.networkPrefixLength.toInt(),it.address !in known) }.take(12)
    }
    fun start() {
        job=repo.scope.launch {
            val ok=try { withTimeoutOrNull(24000) { negotiate() }==true }
            catch(_:Exception) { ensureActive(); false }
            if(!ok && repo.line===this@OwnLine) {
                send(Message("netFail",band=if(reason=="mevcut Direct grubu") -1 else 0))
                repo.fallback(reason)
            }
        }
    }
    private suspend fun negotiate():Boolean {
        val local=withContext(Dispatchers.IO) { runCatching { addresses() }.getOrDefault(emptyList()) }
        send(Message("netLan",addresses=local,net=if(sdk>=29) 1 else 0))
        val peer=read("netLan")
        val remote=peer.addresses.take(12)
        val loop=repo.engine.loop!=null
        val pair=if(receiver) common(local,remote) else common(remote,local)
        val bands=buildList {
            if(pair!=null || loop) add(0)
            if(!loop && sdk>=29 && peer.net>=1) { add(5); add(2) }
        }
        for(band in bands) {
            attempt=band
            val serve=band!=0 || pair==null || receiverServes(pair)
            val server=receiver==serve
            val path=when(band) {
                5 -> "Direct 5 GHz"
                2 -> "Direct 2,4 GHz"
                else -> if(pair?.first?.hotspot==true || pair?.second?.hotspot==true) "hotspot" else "aynı ağ"
            }
            reason="$path kurulamadı"
            try {
                val ok=withTimeoutOrNull(if(band==0) 4000L else 10000L) {
                    var ip=if(loop) "127.0.0.1" else (if(receiver) pair?.first else pair?.second)?.ip
                    if(band!=0) {
                        val p=repo.engine.directFactory()
                        direct=p
                        if(p.busy()) throw ExistingGroup()
                        if(receiver) read("netFree",band) else send(Message("netFree",band=band))
                        val config=if(receiver) {
                            val token=uuid().replace("-","")
                            Message("netGroup",network="DIRECT-"+token.take(2)+"-"+token.takeLast(10),password=uuid().take(20),band=band)
                        } else read("netGroup",band)
                        ip=p.open(config,receiver)
                        if(receiver) send(config)
                    }
                    val localIp=requireNotNull(ip)
                    val net=NetLink { it.bind(InetSocketAddress(localIp,0)) }
                    link=net
                    val pipe=if(server) {
                        val key=ByteArray(32).also(random::nextBytes)
                        val port=withContext(Dispatchers.IO) { net.serve(key) }
                        send(Message("netPort",band=band,port=port,secret=Base64.encodeToString(key,Base64.NO_WRAP),addresses=listOf(Lan(localIp,32))))
                        runInterruptible(Dispatchers.IO) { net.accept() }
                    } else {
                        val m=read("netPort",band)
                        val target=m.addresses.single().ip
                        if(loop) check(target=="127.0.0.1" && repo.engine.loopLine==true)
                        else if(band==0) check(target==(if(receiver) pair!!.second else pair!!.first).ip)
                        else check(Lan(localIp,24).shares(Lan(target,24)))
                        runInterruptible(Dispatchers.IO) {
                            net.connect(listOf(InetAddress.getByName(target)),m.port,Base64.decode(m.secret,Base64.NO_WRAP))
                        }
                    }
                    val w=Wire(pipe,com.erkamyazilim.androp.link.Peer("","")) { cause ->
                        repo.scope.launch(Dispatchers.Main) {
                            if(repo.line===this@OwnLine && link===net && wire!=null)
                                // Henüz bir şey gönderilmediyse seçimler korunarak Nearby'ye dönülür.
                                if(repo.current.stage==Stage.Pick || repo.current.incoming && repo.current.stage==Stage.Home) repo.fallback("hat hemen koptu")
                                else repo.lost(endpoint,"kendi hattımız: "+when(cause.message) {
                                    "Karşı cihaz yanıt vermiyor" -> "karşı cihaz yanıt vermiyor"
                                    "Ağ doğrulaması başarısız" -> "doğrulama başarısız"
                                    else -> "bağlantı kesildi"
                                })
                        }
                    }
                    w.start()
                    check(runInterruptible(Dispatchers.IO) { w.await(2500) })
                    // Son söz hattın kendisinden: iki uç da karşıyı buradan duymadan geçiş yapmaz.
                    val met=CompletableDeferred<Unit>()
                    val inner=repo.cable.Inbox(w)
                    w.listen { type,data,from,size ->
                        if(type==READY) repo.scope.launch(Dispatchers.Main) { if(link===net && repo.line===this@OwnLine) { wire=w; met.complete(Unit) } }
                        else inner.take(type,data,from,size)
                    }
                    w.send(READY)
                    met.await()
                    check(w.alive)
                    repo.meter?.path("kendi hattımız · $path")
                    repo.routeReady()
                    true
                }
                if(ok==true) return true
            } catch(_:ExistingGroup) { reason="mevcut Direct grubu"; return false }
            catch(_:PeerFailed) { return false }
            catch(_:Exception) { currentCoroutineContext().ensureActive() }
            repo.meter?.note(reason)
            wire=null
            send(Message("netMiss",band=band))
            release()
        }
        return false
    }
    private suspend fun release() {
        link?.close(); link=null
        val p=direct ?: return
        direct=null
        withContext(NonCancellable) { runCatching { withTimeout(4000) { p.close() } } }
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
    companion object { private const val READY=Wire.USER+40; fun direct(app:Androp):Direct=P2p(app) }
}
