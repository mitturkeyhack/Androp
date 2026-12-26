@file:Suppress("DEPRECATION","MissingPermission")
package com.erkamyazilim.androp

import kotlinx.coroutines.*
import android.util.Base64
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import kotlinx.serialization.*
import kotlinx.coroutines.tasks.await

class NearbyEngine(val app:Androp,val repo:TransferRepository) {
    val client=Nearby.getConnectionsClient(app)
    private val strategy=Strategy.P2P_POINT_TO_POINT
    private val name get()=app.data.settings.value.endpoint
    private var advertising:String?=null
    private var discovering=false
    val fragments=Fragments()
    /** Bu bağlantıya özgü, iki uçta aynı olan şifreleme kodu. */
    var link=ByteArray(0)
    /** Yalnızca sınamada: iletiler radyo yerine aynı telefondaki ikinci motora gider. */
    var loop:TransferRepository?=null
    internal var loopLine:Boolean?=null
    internal var mute:String?=null
    internal var directFactory:()->Direct={ OwnLine.direct(app) }
    private fun mode(low:Boolean=false)=when {
        repo.calm || repo.group.active -> ConnectionType.BALANCED
        repo.config.ownLine && sdk>=29 -> ConnectionType.NON_DISRUPTIVE
        low -> ConnectionType.BALANCED
        else -> ConnectionType.DISRUPTIVE
    }
    /** Sınama hızı ve gecikmesi. */
    var rate=0L
    var lag=0L
    private fun decode(bytes:ByteArray) {
        val text=bytes.decodeToString()
        val m=codec.decodeFromString<Message>(text)
        if(m.type=="chunk") {
            val chunk=codec.decodeFromString<Chunk>(text)
            val full=fragments.add(chunk,Base64.decode(chunk.data,Base64.NO_WRAP)) ?: return
            repo.receive(codec.decodeFromString<Message>(full.decodeToString()))
        } else repo.receive(m)
    }
    private val payloads=object:PayloadCallback() {
        override fun onPayloadReceived(id:String,p:Payload) {
            if(id!=repo.current.peer?.endpoint || repo.line?.wire!=null || !repo.current.connected) return
            when(p.type) {
                Payload.Type.BYTES -> runCatching {
                    decode(p.asBytes()!!)
                }.onFailure { repo.fail() }
                Payload.Type.STREAM -> repo.file(p)
            }
        }
        override fun onPayloadTransferUpdate(id:String,u:PayloadTransferUpdate) {
            if(id==repo.current.peer?.endpoint && repo.line?.wire==null) repo.update(u)
        }
    }
    internal fun peer(id:String,text:String):Peer? {
        val parts=text.split('|')
        if(parts.size!=3 || parts[2].length!=8) return null
        return Peer(id,parts[0],parts[1].toIntOrNull()?.coerceIn(0,5) ?: 0,parts[2])
    }
    private var owner:ConnectionLifecycleCallback?=null
    private var outgoing:ConnectionLifecycleCallback?=null
    fun yieldTo(id:String) {
        val old=asking?.first
        asking=null
        outgoing=null
        owner=null
        shaking=0
        if(old!=null && old!=id) client.disconnectFromEndpoint(old)
    }
    private fun lifecycle(ad:Int?=null)=object:ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id:String,info:ConnectionInfo) {
            if(ad==null && outgoing!==this) return
            if(ad!=null && (ad!=adGeneration || advertising==null)) { client.rejectConnection(id); return }
            val other=peer(id,info.endpointName)
            if(other==null || !repo.allow(other,info.isIncomingConnection)) {
                client.rejectConnection(id)
                return
            }
            owner=this
            shaking=android.os.SystemClock.elapsedRealtime()
            link=info.rawAuthenticationToken
            client.acceptConnection(id,payloads).addOnFailureListener {
                if(owner===this && !repo.current.connected) repo.connectionFailed(id,it.message ?: "kabul",
                    (it as? com.google.android.gms.common.api.ApiException)?.statusCode==ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED)
            }
        }
        override fun onConnectionResult(id:String,result:ConnectionResolution) {
            if(owner!==this && (owner!=null || outgoing!==this || result.status.isSuccess)) return
            if(id!=repo.current.peer?.endpoint || repo.current.connected) return
            shaking=0; fast=false
            if(asking?.first==id) asking=null
            if(result.status.isSuccess) repo.connected(id) else repo.connectionFailed(id,result.status.toString(),
                result.status.statusCode==ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED)
        }
        override fun onBandwidthChanged(id:String,info:BandwidthInfo) {
            if(owner===this && id==repo.current.peer?.endpoint) { fast=info.quality==BandwidthInfo.Quality.HIGH; runCatching { repo.meter?.quality(info.quality) } }
        }
        override fun onDisconnected(id:String) { if(owner===this || owner==null && outgoing===this) repo.radioLost(id) }
    }
    private val losses=mutableMapOf<String,Job>()
    private var watchdog:Job?=null
    private var adGeneration=0
    private var generation=0
    private fun lostLater(id:String) {
        if(wired(id)) return
        losses.getOrPut(id) {
            app.scope.launch {
                delay(8000)
                losses.remove(id)
                repo.removePeer(id)
            }
        }
    }
    fun refreshDiscovery() {
        if(watchdog==null || busy || repo.current.peer!=null) return
        if(discovering) client.stopDiscovery()
        discovering=false
        app.scope.launch { delay(500); repo.scan() }
    }
    fun restartAdvertising() {
        if(advertising!=null) client.stopAdvertising()
        advertising=null
        repo.scan()
    }
    private fun discovery(token:Int)=object:EndpointDiscoveryCallback() {
        override fun onEndpointFound(id:String,info:DiscoveredEndpointInfo) {
            if(token!=generation || !discovering) return
            losses.remove(id)?.cancel()
            peer(id,info.endpointName)?.let { repo.found(it) }
        }
        override fun onEndpointLost(id:String) { if(token==generation && discovering) lostLater(id) }
    }
    private var flying:Pair<Long,CompletableDeferred<Unit>>?=null
    /** Gönderilen parça Nearby'de tümüyle kapandı mı? Kapanmadan yenisi başlatılmaz. */
    fun landed(id:Long) { flying?.let { if(it.first==id) it.second.complete(Unit) } }
    /** [low]: uygulama kapalıyken yalnızca düşük güçlü Bluetooth ile görünür. */
    fun scan(show:Boolean,find:Boolean,low:Boolean=false) {
        val sign=(if(low) "$name|az" else name)+"|"+mode(low)
        if(!find) {
            watchdog?.cancel()
            watchdog=null
            if(discovering && repo.current.stage==Stage.Home) repo.current.peers.forEach { lostLater(it.endpoint) }
        } else if(watchdog==null) {
            watchdog=app.scope.launch {
                var emptySince=android.os.SystemClock.elapsedRealtime()
                while(isActive) {
                    delay(1000)
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(advertising==null && repo.config.enabled && repo.current.stage==Stage.Home) repo.scan()
                    if(repo.current.peers.isNotEmpty()) emptySince=now
                    else if(now-emptySince>=25000 && repo.current.stage==Stage.Home) {
                        client.stopDiscovery()
                        discovering=false
                        delay(600)
                        repo.scan()
                        emptySince=android.os.SystemClock.elapsedRealtime()
                    }
                }
            }
        }
        if(advertising!=null && (!show || advertising!=sign)) {
            client.stopAdvertising()
            advertising=null
        }
        if(!find && discovering) {
            client.stopDiscovery()
            discovering=false
        }
        if(show && advertising==null) {
            val token=++adGeneration
            advertising=sign
            client.startAdvertising(name,app.packageName,lifecycle(token),AdvertisingOptions.Builder().setStrategy(strategy).setLowPower(low)
                .setConnectionType(mode(low)).build())
                .addOnFailureListener { if(token==adGeneration) advertising=null; repo.trouble("görünme başlamadı: ${it.message}") }
        }
        if(find && !discovering) startDiscovery()
    }
    private fun startDiscovery() {
        val token=++generation
        discovering=true
        client.startDiscovery(app.packageName,discovery(token),DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { if(token==generation) discovering=false; repo.trouble("arama başlamadı: ${it.message}") }
    }
    /** Sonucu beklenen bağlantı isteği (cihaz, zaman) ve başlamış el sıkışmanın zamanı. */
    private var asking:Pair<String,Long>?=null
    private var shaking=0L
    val greeting get()=shaking>0
    /** Nearby Wi‑Fi'ye geçti mi? */
    var fast=false
        private set
    private val busy get():Boolean { val now=android.os.SystemClock.elapsedRealtime(); return shaking>0 && now-shaking<15000 || asking?.let { now-it.second<15000 }==true }
    /** Kopuk hatta sonuç gelmiyorsa arama ya da görünürlük sıfırdan başlatılır; süren el sıkışma bölünmez. */
    suspend fun again() {
        if(busy) return
        if(advertising!=null) { restartAdvertising(); return }
        if(!discovering) return
        client.stopDiscovery(); discovering=false
        delay(600)
        repo.scan()
    }
    fun connect(id:String) {
        if(network(id)) return repo.lan.join(id)
        if(id==CABLE) { repo.cable.join(); return }
        // Hız için Wi-Fi serbestçe kullanılır; grup gönderiminde her cihazda yeniden kurulmasın diye dokunulmaz.
        if(asking?.first==id && busy) return
        val ask=id to android.os.SystemClock.elapsedRealtime()
        asking=ask
        val callback=lifecycle()
        outgoing=callback
        client.requestConnection(name,id,callback,ConnectionOptions.Builder().setConnectionType(mode()).build()).addOnFailureListener {
            // Eskimiş ya da kurulmuş hattın üstüne gelen isteğin hatası sağlam bağlantıyı düşürmesin.
            if(asking!==ask || outgoing!==callback || owner!=null && owner!==callback) return@addOnFailureListener
            asking=null
            repo.trouble("istek: ${it.message}")
            if(!repo.current.connected) repo.connectionFailed(id,it.message ?: "istek",
                (it as? com.google.android.gms.common.api.ApiException)?.statusCode==ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED)
        }
    }
    fun send(msg:Message) {
        val wire=repo.line?.wire ?: repo.lan.wire
        if(wire!=null) {
            val bytes=codec.encodeToString(msg).encodeToByteArray()
            if(bytes.size>512*22000) { repo.warn(R.string.large); repo.reset(); return }
            wire.send(CableLink.TEXT,bytes)
        }
        else if(!repo.queue(msg)) radio(msg)
    }
    internal fun radio(msg:Message) {
        val id=repo.current.peer?.endpoint ?: return
        if(network(id)) { repo.lan.wire?.send(CableLink.TEXT,codec.encodeToString(msg).encodeToByteArray()); return }
        if(id==CABLE) { repo.cable.text(codec.encodeToString(msg)); return }
        if(loop!=null && msg.type==mute) return
        loop?.let { other -> val text=codec.encodeToString(msg); app.scope.launch { if(lag>0) delay(lag) else yield(); if(other.current.peer!=null) other.receive(codec.decodeFromString(text)) }; return }
        val bytes=codec.encodeToString(msg).encodeToByteArray()
        val session=link
        fun write(frame:ByteArray) {
            client.sendPayload(id,Payload.fromBytes(frame)).addOnFailureListener { if(session===link && repo.line?.wire==null) repo.radioLost(id,"ileti gitmedi") }
        }
        if(bytes.size<=32768) return write(bytes)
        val count=(bytes.size+21999)/22000
        if(count>512) { repo.warn(R.string.large); repo.reset(); return }
        val token=uuid()
        repeat(count) { i ->
            val offset=i*22000
            val data=Base64.encodeToString(bytes,offset,minOf(22000,bytes.size-offset),Base64.NO_WRAP)
            write(codec.encodeToString(Chunk(type="chunk",id=token,index=i,count=count,data=data)).encodeToByteArray())
        }
    }
    fun drop(id:String) { owner=null; outgoing=null; flying=null; asking=null; shaking=0; if(network(id)) repo.lan.leave() else if(id==CABLE) repo.cable.leave() else client.disconnectFromEndpoint(id) }
    suspend fun sendFile(id:String,p:Payload,size:Int=0) {
        loop?.let { if(rate>0) delay(lag+size*1000L/rate); it.file(p); it.update(PayloadTransferUpdate.Builder().setPayloadId(p.id).setStatus(PayloadTransferUpdate.Status.SUCCESS).build()); return }
        flying?.let { if(withTimeoutOrNull(3000) { it.second.await() }==null) repo.meter?.note("önceki parça 3 sn'de kapanmadı") }
        flying=p.id to CompletableDeferred()
        client.sendPayload(id,p).await()
    }
}
