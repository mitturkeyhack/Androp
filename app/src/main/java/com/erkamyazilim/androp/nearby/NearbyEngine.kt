@file:Suppress("DEPRECATION","MissingPermission")
package com.erkamyazilim.androp

import android.net.Uri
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
            if(id!=repo.current.peer?.endpoint) return
            when(p.type) {
                Payload.Type.BYTES -> runCatching {
                    decode(p.asBytes()!!)
                }.onFailure { repo.fail() }
                Payload.Type.FILE -> repo.file(p)
            }
        }
        override fun onPayloadTransferUpdate(id:String,u:PayloadTransferUpdate) {
            if(id==repo.current.peer?.endpoint) repo.update(u)
        }
    }
    private fun peer(id:String,text:String):Peer? {
        val parts=text.split('|')
        if(parts.size!=3 || parts[2].length!=8) return null
        return Peer(id,parts[0],parts[1].toIntOrNull()?.coerceIn(0,5) ?: 0,parts[2])
    }
    private val lifecycle=object:ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id:String,info:ConnectionInfo) {
            val other=peer(id,info.endpointName)
            if(other==null || !repo.allow(other,info.isIncomingConnection)) {
                client.rejectConnection(id)
                return
            }
            client.acceptConnection(id,payloads).addOnFailureListener { repo.lost(id) }
        }
        override fun onConnectionResult(id:String,result:ConnectionResolution) {
            if(result.status.isSuccess) repo.connected(id) else repo.lost(id)
        }
        override fun onDisconnected(id:String) { repo.lost(id) }
    }
    private val discovery=object:EndpointDiscoveryCallback() {
        override fun onEndpointFound(id:String,info:DiscoveredEndpointInfo) {
            peer(id,info.endpointName)?.let { repo.found(it) }
        }
        override fun onEndpointLost(id:String) { repo.removePeer(id) }
    }
    fun scan(show:Boolean,find:Boolean) {
        if(advertising!=null && (!show || advertising!=name)) {
            client.stopAdvertising()
            advertising=null
        }
        if(!find && discovering) {
            client.stopDiscovery()
            discovering=false
        }
        if(show && advertising==null) {
            advertising=name
            client.startAdvertising(name,app.packageName,lifecycle,AdvertisingOptions.Builder().setStrategy(strategy).build())
                .addOnFailureListener { advertising=null; repo.warn(R.string.radio) }
        }
        if(find && !discovering) {
            discovering=true
            client.startDiscovery(app.packageName,discovery,DiscoveryOptions.Builder().setStrategy(strategy).build())
                .addOnFailureListener { discovering=false; repo.warn(R.string.radio) }
        }
    }
    fun connect(id:String) {
        client.requestConnection(name,id,lifecycle).addOnFailureListener { repo.lost(id) }
    }
    fun send(msg:Message) {
        val id=repo.current.peer?.endpoint ?: return
        val bytes=codec.encodeToString(msg).encodeToByteArray()
        fun write(frame:ByteArray) {
            client.sendPayload(id,Payload.fromBytes(frame)).addOnFailureListener { repo.lost(id) }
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
    suspend fun sendFile(id:String,p:Payload) { client.sendPayload(id,p).await() }
    fun uri(payload:Payload):Uri {
        val file=payload.asFile()!!
        return if(sdk>=29) file.asUri()!! else Uri.fromFile(file.asJavaFile()!!)
    }
}
