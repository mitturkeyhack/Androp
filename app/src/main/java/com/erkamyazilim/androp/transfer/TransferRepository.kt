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
    val messages=MutableSharedFlow<Int>(extraBufferCapacity=8)
    val data get()=app.data
    val config get()=data.settings.value
    val scope get()=app.scope
    val haptic=Haptics(app)
    var radar=false
    var permitted=false
    var foreground=false
    private var transfer=""
    private var manifest=listOf<Item>()
    private val saved=mutableSetOf<String>()
    private val paths=mutableListOf<String>()
    private var active:Long?=null
    private var incomingFile:Payload?=null
    private var success:Long?=null
    private var receivedSize=0L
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
        val home=current.stage==Stage.Home && current.peer==null
        val retrying=current.stage==Stage.Lost && !current.connected
        engine.scan(permitted && ((home && config.enabled) || (retrying && current.incoming)),
            permitted && ((home && radar) || (retrying && !current.incoming)))
    }
    fun found(p:Peer) {
        if(current.stage==Stage.Lost && p.id==current.peer?.id) current=current.copy(peer=p)
        else if(current.stage==Stage.Home) current=current.copy(peers=current.peers.filterNot { it.id==p.id }+p)
    }
    fun removePeer(id:String) { current=current.copy(peers=current.peers.filterNot { it.endpoint==id }) }
    fun choose(p:Peer) {
        if(current.peer!=null || !permitted) return
        haptic.play("select")
        current=State(Stage.Pick,p)
        scan()
        engine.connect(p.endpoint)
        timeout=scope.launch { delay(20000); if(!current.connected) fail() }
    }
    fun allow(p:Peer,inbound:Boolean):Boolean {
        if(current.stage==Stage.Home && inbound && config.enabled && current.peer==null) {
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
        else if(current.stage==Stage.Pick) query()
        else if(current.stage==Stage.Home) timeout=scope.launch { delay(180000); if(current.stage==Stage.Home) reset() }
    }
    private var packages=listOf<String>()
    fun query(names:List<String> = packages) {
        packages=names
        if(current.connected && current.stage==Stage.Pick)
            names.chunked(80).forEach { engine.send(Message("pkgQuery",packages=it)) }
    }
    fun send(items:List<Item>) {
        if(!current.connected || items.isEmpty()) return
        transfer=uuid()
        manifest=items.map { it.copy(id=uuid()) }
        current=current.copy(stage=Stage.Waiting,items=manifest)
        offer()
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
            "offer" -> {
                if(!current.incoming) return
                if(current.stage==Stage.Lost && transfer==m.transferId && manifest==m.items) {
                    accept(false)
                    return
                }
                if(current.stage!=Stage.Home || m.items.isEmpty() || m.items.any {
                    it.size<0 || it.kind !in kinds || (it.kind!="app" && it.apkParts.isNotEmpty())
                } || m.items.distinctBy { it.id }.size!=m.items.size) return fail()
                timeout?.cancel()
                transfer=m.transferId
                manifest=m.items
                current=current.copy(stage=Stage.Offer,items=manifest)
                if(current.total>freeSpace) { warn(R.string.space); cancel(); return }
                if(config.auto && config.trusted[peer.id]?.auto==true) accept(false)
                else {
                    haptic.play("offer")
                    if(!foreground) app.notifyOffer(current)
                }
            }
            "accept" -> if(!current.incoming && transfer==m.transferId && current.stage in listOf(Stage.Waiting,Stage.Lost)) {
                saved.addAll(m.completed)
                begin()
            }
            "reject","cancel" -> if(transfer==m.transferId) { warn(R.string.rejected); reset() }
            "fileMeta" -> if(current.stage==Stage.Active && current.incoming && active==null &&
                m.itemId==item?.id && m.partName==item?.parts?.getOrNull(part)) {
                active=m.payloadId
                saveReady()
            }
            "ack" -> if(!current.incoming && current.stage==Stage.Active && active==m.payloadId) advance(m.total)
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
        engine.send(Message("accept",transfer,completed=saved.toList()))
        begin()
    }
    private fun begin() {
        index=0
        part=0
        paths.clear()
        offset=manifest.filter { it.id in saved }.sumOf { it.size }
        while(item?.id?.let { it in saved }==true) index++
        last=SystemClock.elapsedRealtime()
        previous=offset
        if(start==0L) start=last
        current=current.copy(stage=Stage.Active,safe=offset,bytes=offset,speed=0.0)
        haptic.play("start")
        runCatching { ContextCompat.startForegroundService(app,Intent(app,TransferService::class.java)) }
            .onFailure { fail(); return }
        if(!current.incoming) next()
    }
    private fun next() {
        val row=item
        if(row==null) { engine.send(Message("done",transfer)); return }
        val endpoint=current.peer!!.endpoint
        sending=scope.launch {
            try {
                val fd=withContext(Dispatchers.IO) {
                    app.contentResolver.openFileDescriptor(Uri.parse(row.sources[part]),"r")!!
                }
                val payload=Payload.fromFile(fd)
                active=payload.id
                engine.send(Message("fileMeta",transfer,payloadId=payload.id,itemId=row.id,partName=row.parts[part]))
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
        saveReady()
    }
    fun update(u:PayloadTransferUpdate) {
        if(current.stage!=Stage.Active || (active!=u.payloadId && incomingFile?.id!=u.payloadId)) return
        when(u.status) {
            PayloadTransferUpdate.Status.SUCCESS -> if(current.incoming) {
                receivedSize=u.totalBytes
                success=u.payloadId
                saveReady()
            }
            PayloadTransferUpdate.Status.IN_PROGRESS -> {
                val now=SystemClock.elapsedRealtime()
                val bytes=offset+u.bytesTransferred
                if(now-last>=250) {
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
        success=null
        val name=item!!.parts[part]
        sending=scope.launch {
            try {
                val size=receivedSize
                val path=withContext(Dispatchers.IO) { app.savePart(engine.uri(p),name) }
                paths.add(path)
                advance(size)
                engine.send(Message("ack",transfer,total=size,payloadId=p.id))
            } catch(e:CancellationException) { throw e } catch(e:Exception) { fail() }
        }
    }
    private fun advance(size:Long) {
        val row=item ?: return
        active=null
        incomingFile=null
        offset+=size.coerceAtLeast(0)
        part++
        if(part==row.parts.size) {
            data.record(Record(row,paths.toList(),current.peer!!.name))
            saved.add(row.id)
            paths.clear()
            index++
            part=0
            offset=current.safe+row.size
            current=current.copy(safe=offset)
        }
        current=current.copy(bytes=offset)
        if(!current.incoming) next()
    }
    private fun finish() {
        current=current.copy(stage=Stage.Done,bytes=current.total,seconds=((SystemClock.elapsedRealtime()-start)/1000).coerceAtLeast(1))
        haptic.play("done")
        app.stopService(Intent(app,TransferService::class.java))
    }
    fun lost(id:String) {
        if(current.peer?.endpoint!=id || current.stage==Stage.Done) return
        if(current.stage==Stage.Lost && !current.connected) return
        if(current.stage !in listOf(Stage.Active,Stage.Lost)) { warn(R.string.disconnected); reset(); return }
        engine.fragments.clear()
        sending?.cancel()
        active=null
        incomingFile=null
        success=null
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
        current=State()
        timeout?.cancel()
        retry?.cancel()
        engine.fragments.clear()
        sending?.cancel()
        active?.let { engine.client.cancelPayload(it) }
        active=null
        incomingFile=null
        success=null
        start=0
        transfer=""
        manifest=emptyList()
        saved.clear()
        paths.clear()
        app.clearOffer()
        app.stopService(Intent(app,TransferService::class.java))
        if(id!=null) engine.client.disconnectFromEndpoint(id)
        scan()
    }
}
