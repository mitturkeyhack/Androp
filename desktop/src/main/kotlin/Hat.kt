package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.*
import com.erkamyazilim.androp.link.Lan as Ag
import com.erkamyazilim.androp.link.Peer as Kim
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString

private const val TEXT=Wire.USER+30
private const val START=TEXT+1
private const val BODY=TEXT+2
private const val JOIN=TEXT+3
private const val YES=TEXT+4
private const val NO=TEXT+5
private const val LEAVE=TEXT+6
private const val OPEN=TEXT+8
internal class Kopuk:Exception()
internal class Vazgecti:Exception()
private class Paket(val type:Int,val data:ByteArray,val id:Long=0)

internal class Oturum(val line:LanLine,val peer:Peer) {
    val wire=line.wire
    private val queue=Channel<Paket>(64)
    private val memory=AtomicInteger()
    private var body:ByteBuffer?=null
    private var payload=0L
    init {
        wire.listen { type,b,from,n ->
            fun add(p:Paket) { require(queue.trySend(p).isSuccess) }
            when(type) {
                START -> {
                    require(n==12 && body==null)
                    val header=ByteBuffer.wrap(b,from,n)
                    payload=header.long
                    val size=header.int
                    require(size in 0..MAX_BLOCK && memory.addAndGet(size)<=32*MIB)
                    if(size==0) add(Paket(BODY,byteArrayOf(),payload)) else body=ByteBuffer.allocate(size)
                }
                BODY -> {
                    val dst=requireNotNull(body)
                    require(n in 1..dst.remaining())
                    dst.put(b,from,n)
                    if(!dst.hasRemaining()) { add(Paket(BODY,dst.array(),payload)); body=null }
                }
                else -> {
                    require(type in TEXT..OPEN && n<=(if(type==TEXT) 16*MIB else 32) && memory.addAndGet(n)<=32*MIB)
                    add(Paket(type,b.copyOfRange(from,from+n)))
                }
            }
        }
    }
    fun lost() { queue.close(Kopuk()) }
    private suspend fun get(type:Int):Paket {
        val p=queue.receive()
        memory.addAndGet(-p.data.size)
        if(p.type==LEAVE || p.type==NO) throw Vazgecti()
        require(p.type==type)
        return p
    }
    suspend fun join(incoming:Boolean):ByteArray {
        val salt=Ag.salt()
        if(incoming) {
            val commit=get(JOIN).data
            require(commit.size==32)
            wire.send(YES,salt)
            val caller=get(OPEN).data
            require(Ag.kept(commit,caller))
            return Ag.code(line.binding,caller,salt)
        }
        wire.send(JOIN,Ag.commit(salt))
        val other=get(YES).data
        require(other.size==16)
        wire.send(OPEN,salt)
        return Ag.code(line.binding,salt,other)
    }
    fun send(m:Message) {
        val b=codec.encodeToString(m).toByteArray()
        require(b.size<=16*MIB)
        wire.send(TEXT,b)
    }
    suspend fun read()=codec.decodeFromString<Message>(get(TEXT).data.decodeToString())
    suspend fun decision(offer:Deferred<Boolean>):Boolean=kotlinx.coroutines.selects.select {
        offer.onAwait { it }
        queue.onReceive { throw Vazgecti() }
    }
    suspend fun bytes(m:Message,control:(Message)->Unit):ByteArray {
        var p=queue.receive()
        while(p.type==TEXT) {
            memory.addAndGet(-p.data.size)
            control(codec.decodeFromString<Message>(p.data.decodeToString()))
            p=queue.receive()
        }
        memory.addAndGet(-p.data.size)
        if(p.type==LEAVE) throw Vazgecti()
        require(p.type==BODY)
        require(p.id==m.payloadId && p.data.size.toLong()==m.total)
        return p.data
    }
    suspend fun stream(id:Long,b:ByteArray)=withContext(Dispatchers.IO) {
        try {
            wire.stream(START) { it.putLong(id).putInt(b.size) }
            var at=0
            while(at<b.size) {
                ensureActive()
                wire.stream(BODY) {
                    val n=minOf(it.remaining(),b.size-at)
                    it.put(b,at,n)
                    at+=n
                }
            }
        } catch(e:Exception) { ensureActive(); throw Kopuk() }
    }
}

// Aynı cihaz yeniden çağrılsa bile önceki deneme geçersizdir.
internal class Arama(val id:String="") {
    fun accepts(s:LanSeen,visible:Boolean)=id==s.face.id || id.isEmpty() && s.call && visible
    fun finish(current:Arama,close:()->Unit,attach:()->Unit) {
        if(this===current) attach() else close()
    }
}

class Hat(scope:CoroutineScope,private val ayar:Ayar,host:Boolean=false,port:Int=Ag.PORT,
          hosts:Set<InetAddress> = emptySet()):AutoCloseable {
    private val work=CoroutineScope(scope.coroutineContext+Dispatchers.IO.limitedParallelism(1))
    private val devices=mutableMapOf<String,Pair<LanSeen,Long>>()
    private val list=MutableStateFlow<List<Peer>>(emptyList())
    val peers=list.asStateFlow()
    @Volatile internal var ready:(Oturum)->Unit={ it.wire.close() }
    @Volatile internal var active:Oturum?=null
    @Volatile private var request=Arama()
    private val wanted get()=request.id
    private var dialing=false
    @Volatile private var closed=false
    private fun face()=ayar.current.run { LanFace(id,name.filter { it>=' ' && it!='|' }.take(60),color,"pc") }
    private fun me()=face().run { Kim("$name|$color|$id","") }
    private fun lost(w:Wire) { active?.takeIf { it.wire===w }?.lost() }
    private fun attach(l:LanLine,id:String?=null) {
        val w=l.wire
        if(closed || !w.alive || active!=null || wanted.isEmpty() && !ayar.current.visible) {
            w.send(NO); w.close(); return
        }
        runCatching {
            val (name,color,key)=w.peer!!.name.split('|').also { require(it.size==3) }
            require(name.isNotBlank() && name.length<=60 && name.none { it<' ' })
            require(key.matches(idFormat) && key!=ayar.current.id && (id==null || key==id))
            require(wanted.isEmpty() || wanted==key)
            val s=Oturum(l,Peer("ag:$key",name.take(60),color.toInt().coerceIn(0,5),key))
            active=s
            door?.hush()
            if(!w.alive) s.lost()
            ready(s)
        }.onFailure { w.close() }
    }
    /** Yalnızca sınama: sanal telefonun kapısı adb ile bu makineye taşınır. */
    private val adb=System.getenv("ANDROP_ADB")
    private var kapi=0
    private fun seen(at:LanSeen) {
        val s=if(adb==null) at else at.copy(host=InetAddress.getLoopbackAddress())
        if(adb!=null && s.port>0 && s.port!=kapi) { ProcessBuilder(adb,"forward","tcp:${s.port}","tcp:${s.port}").start().waitFor(); kapi=s.port }
        work.launch {
            if(devices.size<128 || s.face.id in devices) devices[s.face.id]=s to System.nanoTime()
            refresh()
            if(s.port>0) dial(s,request)
        }
    }
    private fun refresh() {
        devices.values.removeIf { System.nanoTime()-it.second>5_000_000_000L }
        list.value=devices.values.map { it.first.face.run { Peer("ag:$id",name,color,id,sort) } }
    }
    private fun dial(s:LanSeen,attempt:Arama) {
        if(attempt!==request || !attempt.accepts(s,ayar.current.visible)) return
        if(dialing || active!=null || closed) return
        dialing=true
        work.launch {
            try {
                var w:Wire?=null
                val line=withContext(Dispatchers.IO) { LanSeeker.dial(s,me()) { w?.let(::lost) } }
                w=line.wire
                synchronized(this@Hat) { attempt.finish(request,line.wire::close) { attach(line,s.face.id) } }
            } catch(_:Exception) {} finally { dialing=false }
        }
    }
    private val door=if(host) LanHost(::face,::me,port,::seen,{ work.launch { attach(it) } },{ w,_ -> lost(w) }) else null
    private val seeker=if(host) null else LanSeeker(::face,port,::seen).also { it.hosts=hosts }
    private val timer=work.launch { while(isActive) { delay(500); refresh() } }
    @Synchronized internal fun call(id:String) {
        val attempt=Arama(id); request=attempt
        door?.call(id)
        work.launch { devices[id]?.first?.takeIf { it.port>0 }?.let { dial(it,attempt) } }
    }
    @Synchronized internal fun release(s:Oturum?) {
        request=Arama()
        door?.hush()
        s?.wire?.close()
        if(active===s) active=null
    }
    override fun close() {
        closed=true
        timer.cancel()
        seeker?.close()
        door?.close()
        release(active)
    }
}
