package com.erkamyazilim.androp

import android.net.wifi.WifiManager
import java.io.*
import java.net.*
import kotlin.concurrent.thread

/** Yerel ağda ad sorgularını okuyup yanıtlayan küçük mDNS yardımcıları; yalnızca A kaydı. */
object Dns {
    private fun name(out:DataOutputStream,name:String) { name.split('.').forEach { p -> val b=p.toByteArray(); out.writeByte(b.size); out.write(b) }; out.writeByte(0) }
    fun query(host:String)=ByteArrayOutputStream().also { o -> DataOutputStream(o).run { writeShort(0); writeShort(0); writeShort(1); writeShort(0); writeShort(0); writeShort(0); name(this,host); writeShort(1); writeShort(1) } }.toByteArray()
    fun answer(host:String,ip:ByteArray,ttl:Int=120)=ByteArrayOutputStream().also { o -> DataOutputStream(o).run {
        writeShort(0); writeShort(0x8400); writeShort(0); writeShort(1); writeShort(0); writeShort(0)
        name(this,host); writeShort(1); writeShort(0x8001); writeInt(ttl); writeShort(4); write(ip)
    } }.toByteArray()
    /** Paketteki adları okur: (yanıt mı, adlar). Bozuk pakette null. */
    fun read(data:ByteArray,length:Int):Pair<Boolean,List<String>>? = runCatching {
        fun u16(i:Int)=(data[i].toInt() and 255 shl 8) or (data[i+1].toInt() and 255)
        require(length in 12..data.size)
        val reply=u16(2) and 0x8000!=0
        val count=if(reply) u16(6) else u16(4)
        var at=12
        fun text():String {
            val parts=ArrayList<String>(); var i=at; var jumped=false; var hops=0
            while(true) {
                require(i<length)
                val n=data[i].toInt() and 255
                if(n==0) { if(!jumped) at=i+1; break }
                if(n>=192) { require(++hops<16); if(!jumped) at=i+2; jumped=true; i=u16(i) and 0x3FFF; continue }
                require(i+1+n<=length && parts.size<20)
                parts+=String(data,i+1,n); i+=n+1
            }
            return parts.joinToString(".")
        }
        if(reply && u16(4)>0) return@runCatching null
        val names=ArrayList<String>()
        repeat(minOf(count,20)) {
            val n=text(); val type=u16(at)
            if(type==1 || (!reply && type==255)) names+=n
            at+=if(reply) 10+u16(at+8) else 4
        }
        reply to names
    }.getOrNull()
}

/** "androp.local" adını telefona bağlar; bilgisayar IP değişse bile aynı adresi kullanır. */
class LocalName(app:Androp,private val ip:InetAddress):Closeable {
    private val lock=app.getSystemService(WifiManager::class.java)?.createMulticastLock("androp:name")?.apply { setReferenceCounted(false) }
    private var socket:MulticastSocket?=null
    private var closed=false
    @Volatile private var owned=""
    @Volatile private var taken=emptySet<String>()
    /** Boştaki ilk adı alır. Ağ izin vermezse null döner, uygulama IP adresiyle sürer. */
    fun claim(vararg options:String):String? = try {
        lock?.acquire()
        val s=MulticastSocket(PORT).apply { networkInterface=NetworkInterface.getByInetAddress(ip); timeToLive=255; joinGroup(GROUP) }
        // Ad alınırken paylaşım kapandıysa dinleyici sahipsiz kalıp pil harcamasın.
        if(!synchronized(this) { if(!closed) socket=s; !closed }) { s.close(); throw IOException("Kapandı") }
        thread(isDaemon=true,name="androp-ad") {
            val buf=ByteArray(9000)
            while(!s.isClosed) try {
                val p=DatagramPacket(buf,buf.size); s.receive(p)
                val (reply,names)=Dns.read(buf,p.length) ?: continue
                if(reply) { if(p.address!=ip) taken=(taken+names.map { it.lowercase() }).toList().takeLast(200).toSet() }
                else if(owned.isNotEmpty() && names.any { it.equals(owned,true) }) send(s,Dns.answer(owned,ip.address),if(p.port==PORT) null else p)
            } catch(_:IOException) { if(!s.isClosed) Thread.sleep(200) }
        }
        options.map { "$it.local" }.firstOrNull { host ->
            repeat(2) { send(s,Dns.query(host)); Thread.sleep(250) }
            host.lowercase() !in taken
        }?.also { owned=it; repeat(2) { _ -> send(s,Dns.answer(it,ip.address)) } }
    } catch(_:Exception) { close(); null }
    private fun send(s:MulticastSocket,data:ByteArray,to:DatagramPacket?=null) { s.send(DatagramPacket(data,data.size,to?.address ?: GROUP,to?.port ?: PORT)) }
    override fun close() {
        val s=synchronized(this) { closed=true; socket.also { socket=null } }
        if(s!=null && owned.isNotEmpty()) runCatching { send(s,Dns.answer(owned,ip.address,0)) }
        runCatching { s?.close() }
        runCatching { lock?.release() }
    }
    private companion object { const val PORT=5353; val GROUP:InetAddress=InetAddress.getByName("224.0.0.251") }
}
