package com.erkamyazilim.androp.link

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Karşı tarafın kendini tanıttığı satırlar. */
class Peer(val name:String,val note:String)

/**
 * Boru üstünde sıralı, denetimli mesaj hattı. Tek okuyan, tek yazan iş parçacığı vardır.
 * Denetim mesajları veri kayıtlarının önüne geçer. Kopma [closed] ile bir kez bildirilir.
 */
class Wire(private val pipe:Pipe,private val me:Peer,private val quiet:Long=6000,private val closed:(Throwable)->Unit) {
    fun interface Inbox { fun take(type:Int,data:ByteArray,from:Int,size:Int) }
    private class Out(val type:Int,val bytes:ByteArray,val flags:Int,val size:Int,val pooled:Boolean)

    private val pool=ArrayBlockingQueue<ByteArray>(64)
    private fun fresh()=pool.poll() ?: ByteArray(RECORD)
    private val lock=Object()
    private val first=ArrayDeque<Out>(); private val bulk=ArrayDeque<Out>()
    private val nonce=SecureRandom().let { r -> var n:Int; do { n=r.nextInt() } while(n==0); n }
    @Volatile private var other=0
    @Volatile private var acked=false
    @Volatile private var ended:Throwable?=null
    @Volatile private var heard=now()
    @Volatile private var inbox:Inbox?=null
    private val ready=CountDownLatch(1); private val listening=CountDownLatch(1)
    @Volatile var peer:Peer?=null; private set
    private val session get()=nonce xor other
    private val open get()=ready.count==0L
    val alive get()=open && ended==null

    private val workers=listOf(thread(start=false,name="kablo-oku",isDaemon=true,priority=Thread.MAX_PRIORITY) { rawLoop() },thread(start=false,name="kablo-ayır",isDaemon=true) { guard(::readLoop) },thread(start=false,name="kablo-yaz",isDaemon=true) { guard(::writeLoop) })
    private val freed=CountDownLatch(1)
    fun start() {
        workers.forEach { it.start() }
        // Yazma sürücüde takılsa bile suskunluk fark edilir.
        thread(name="kablo-nöbet",isDaemon=true) { while(ended==null) { Thread.sleep(300); if(alive && now()-heard>quiet) fail(LinkBroken("Karşı cihaz yanıt vermiyor")) } }
    }
    /** Boru tümüyle bırakıldı mı? Bırakılmadan aynı USB hattı yeniden açılamaz. */
    fun freed(ms:Long)=freed.await(ms,TimeUnit.MILLISECONDS)
    /** El sıkışma bitene dek bekler. */
    fun await(ms:Long):Boolean { ready.await(ms,TimeUnit.MILLISECONDS); ended?.let { throw it }; return open }
    /** Gelenler buraya okuyan iş parçacığından verilir; burada bekletilmemelidir. */
    fun listen(to:Inbox) { inbox=to; listening.countDown() }

    /** Denetim mesajı; gerekirse birkaç kayda bölünür. */
    fun send(type:Int,data:ByteArray=ByteArray(0)) {
        var at=0
        synchronized(lock) {
            do { val n=minOf(ROOM,data.size-at); val b=fresh(); System.arraycopy(data,at,b,HEAD,n); at+=n; first.add(Out(type,b,if(at<data.size) MORE else 0,n,true)) } while(at<data.size)
            lock.notifyAll()
        }
    }
    /** Veri kaydı: [fill] doğrudan kaydın içine yazar, kopya çıkmaz. Kuyruk doluysa bekler. */
    fun stream(type:Int,fill:(ByteBuffer)->Unit) {
        val b=fresh(); val into=ByteBuffer.wrap(b,HEAD,ROOM); fill(into)
        synchronized(lock) {
            while(bulk.size>=DEPTH && ended==null) lock.wait(500)
            ended?.let { throw it }
            bulk.add(Out(type,b,0,into.position()-HEAD,true)); lock.notifyAll()
        }
    }
    fun close() { if(ended==null) runCatching { send(BYE) }; thread(isDaemon=true) { Thread.sleep(250); fail(LinkBroken("Kapatıldı")) } }
    fun fail(why:Throwable) {
        synchronized(lock) { if(ended!=null) return; ended=if(why is LinkBroken) why else LinkBroken(why.message ?: "Kablo bağlantısı koptu",why); lock.notifyAll() }
        ready.countDown(); listening.countDown(); runCatching { pipe.close() }
        thread(name="kablo-bırak",isDaemon=true) { workers.forEach { runCatching { it.join() } }; runCatching { pipe.release() }; freed.countDown() }
        closed(ended!!)
    }
    private fun guard(work:()->Unit) = try { work() } catch(e:Throwable) { fail(e) }

    private fun writeLoop() {
        val size=(pipe.burst/RECORD).coerceIn(1,8); val pack=ByteArray(size*RECORD); val outs=arrayOfNulls<Out>(size); val sess=IntArray(size); val seqs=IntArray(size); var seq=0; var said=0L
        val hello=(me.name+"\n"+me.note).toByteArray().let { ByteBuffer.allocate(5+it.size).put(PROTOCOL).putInt(nonce).put(it).array() }
        while(ended==null) {
            var n=0
            // Kilit altında yalnızca sıra alınır; özet ve kopya dışarıda yapılır, üretici beklemez.
            fun put(o:Out,s:Int,q:Int) { outs[n]=o; sess[n]=s; seqs[n]=q; n++ }
            synchronized(lock) {
                if(!open) {
                    // Karşı uygulama geç açılabilir: selam, yanıt gelene dek yinelenir.
                    if(other!=0 && answer) { answer=false; put(raw(WELCOME,ByteBuffer.allocate(4).putInt(other).array()),0,0) }
                    if(n<size && now()-said>=300) { said=now(); put(raw(HELLO,hello),0,0) }
                    if(n==0) { if(other!=0 && acked) { ready.countDown(); heard=now() } else lock.wait(60) }
                } else {
                    if(answer) { answer=false; put(raw(WELCOME,ByteBuffer.allocate(4).putInt(other).array()),0,0) }
                    if(first.isEmpty() && bulk.isEmpty() && n==0) lock.wait(400)
                    while(n<size) put(first.poll() ?: bulk.poll() ?: break,session,seq++)
                    if(n==0) put(raw(PING,ByteArray(0)),session,seq++)
                    lock.notifyAll()
                }
            }
            for(i in 0 until n) { val o=outs[i]!!; outs[i]=null; Record(o.bytes).seal(sess[i],seqs[i],o.type,o.flags,o.size); System.arraycopy(o.bytes,0,pack,i*RECORD,RECORD); pool.offer(o.bytes) }
            if(n>0) pipe.write(pack,n*RECORD)
        }
    }
    @Volatile private var answer=false
    private fun raw(type:Int,data:ByteArray)=Out(type,fresh().also { System.arraycopy(data,0,it,HEAD,data.size) },0,data.size,true)

    /** Yalnızca okur: sürücü bir seferde 16 KiB verdiğinden iki okuma arasındaki her iş hızı düşürür. */
    private class Raw(val bytes:ByteArray,val size:Int,val end:Throwable?)
    private val raw=ArrayBlockingQueue<Raw>(128); private val rawPool=ArrayBlockingQueue<ByteArray>(128)
    private fun rawLoop() {
        var idle=0
        fun put(r:Raw) { while(ended==null) if(raw.offer(r,300,TimeUnit.MILLISECONDS)) return }
        try { while(ended==null) {
            val b=rawPool.poll() ?: ByteArray(RECORD); val n=pipe.read(b)
            if(n<0) throw LinkBroken("Kablo bağlantısı kapandı")
            if(n==0) { rawPool.offer(b); if(++idle>2000) { idle=0; Thread.sleep(1) }; continue }
            idle=0; put(Raw(b,n,null))
        } } catch(e:Throwable) { put(Raw(ByteArray(0),0,e)) } // önce eldekiler işlensin
    }
    var turbo by object { operator fun getValue(a:Any?,b:Any?)=pipe.turbo; operator fun setValue(a:Any?,b:Any?,v:Boolean) { pipe.turbo=v } }
    internal fun listener(ms:Long):Inbox? {
        val ok=listening.await(ms,TimeUnit.MILLISECONDS)
        if(ended!=null) return null
        return (if(ok) inbox else null) ?: throw LinkBroken("Dinleyici hazır değil")
    }
    private fun readLoop() {
        val framer=Framer(::fresh); var expect=0; var started=false; val parts=ByteArrayOutputStream()
        while(ended==null) {
            val got=raw.poll(300,TimeUnit.MILLISECONDS) ?: continue
            got.end?.let { throw it }
            framer.feed(got.bytes,got.size,{ started }) { r ->
                val at=ByteBuffer.wrap(r.bytes,HEAD,r.size)
                if(r.session==0) when(r.type) {
                    HELLO -> {
                        if(at.get()!=PROTOCOL) throw LinkBroken("Öteki cihazdaki sürüm farklı. İkisini de güncelle.")
                        val n2=at.getInt()
                        if(other!=0 && other!=n2) throw LinkBroken("Karşı uygulama yeniden başladı")
                        val lines=String(r.bytes,HEAD+5,r.size-5).split("\n"); peer=Peer(lines[0],lines.getOrElse(1) { "" }); other=n2; answer=true; synchronized(lock) { lock.notifyAll() }
                    }
                    WELCOME -> if(at.getInt()==nonce) { acked=true; synchronized(lock) { lock.notifyAll() } }
                } else if(other!=0 && r.session==session) {
                    started=true; heard=now()
                    if(r.seq!=expect++) throw LinkBroken("Arada veri kayboldu")
                    when(r.type) {
                        PING -> {}
                        BYE -> { runCatching { send(BYE) }; Thread.sleep(60); throw LinkBroken("Öteki cihaz ayrıldı") }
                        else -> {
                            val box=listener(5000) ?: return@feed
                            if(r.more || parts.size()>0) { parts.write(r.bytes,HEAD,r.size); if(parts.size()>24 shl 20) throw LinkBroken("Mesaj çok büyük"); if(!r.more) { val all=parts.toByteArray(); parts.reset(); box.take(r.type,all,0,all.size) } }
                            else box.take(r.type,r.bytes,HEAD,r.size)
                        }
                    }
                } // başka oturumdan kalan kayıtlar sessizce atılır
                pool.offer(r.bytes)
            }
            rawPool.offer(got.bytes)
        }
    }
    companion object {
        private const val PROTOCOL:Byte=1
        private const val HELLO=1; private const val WELCOME=2; private const val PING=3; private const val BYE=4
        /** Uygulama mesajları bu numaradan başlar. */
        const val USER=16
        private const val DEPTH=32
        internal fun now()=System.nanoTime()/1_000_000
    }
}
