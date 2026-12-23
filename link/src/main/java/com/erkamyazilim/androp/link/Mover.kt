package com.erkamyazilim.androp.link

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Gönderilecek içerik; istenen yerden yeniden okunabilir. */
interface Source { val id:String; val name:String; val size:Long; fun open(at:Long):Reader; interface Reader { fun read(into:ByteBuffer):Int; fun close() } }
/** Alınan içerik. [have] kopmadan sonra da doğru kalır; aktarım oradan sürer. */
interface Sink { val have:Long; fun write(bytes:ByteArray,from:Int,size:Int); fun digest():ByteArray; fun finish(ok:Boolean) }

private const val OFFER=Wire.USER; private const val FROM=Wire.USER+1; private const val DATA=Wire.USER+2; private const val ACK=Wire.USER+3; private const val END=Wire.USER+4; private const val RESULT=Wire.USER+5
/** Onaylanmadan yolda olabilecek en çok bayt; alıcının belleği bununla sınırlı kalır. */
const val WINDOW=8L shl 20
private const val STALL=30_000L

/**
 * Dosya taşıma katmanı. Gönderen, alıcının onayladığı yerden en çok [WINDOW] ileri gider; okuyan iş parçacığı böylece hiç tıkanmaz.
 * Kopunca iki taraf da istisna alır; yeni hat kurulup aynı [Source] yeniden verilince alıcının elindeki bayttan sürer.
 */
class Mover(private val wire:Wire,private val other:(Int,ByteArray)->Unit={ _,_ -> }) {
    private class Piece(val type:Int,val bytes:ByteArray)
    private val coming=LinkedBlockingQueue<Piece>(); private val replies=LinkedBlockingQueue<Piece>()
    @Volatile private var acked=0L
    private val gate=Object()
    init { wire.listen { type,b,from,size -> when(type) {
        ACK -> synchronized(gate) { acked=maxOf(acked,ByteBuffer.wrap(b,from,size).getLong()); gate.notifyAll() }
        FROM,RESULT -> replies.add(Piece(type,b.copyOfRange(from,from+size)))
        OFFER,DATA,END -> coming.add(Piece(type,b.copyOfRange(from,from+size)))
        else -> other(type,b.copyOfRange(from,from+size))
    } } }
    private fun reply(type:Int,ms:Long):ByteBuffer {
        val until=Wire.now()+ms
        while(true) { val p=replies.poll(200,TimeUnit.MILLISECONDS); if(p!=null) { if(p.type==type) return ByteBuffer.wrap(p.bytes) } else { if(!wire.alive) throw LinkBroken("Kablo bağlantısı koptu"); if(Wire.now()>until) throw LinkBroken("Karşı cihaz yanıt vermedi") } }
    }
    /** Aynı kaynak yeniden gönderilirken özet baştan hesaplanmasın diye saklanır. */
    class Sum { internal val sha=MessageDigest.getInstance("SHA-256"); internal var upTo=0L }

    fun send(s:Source,sum:Sum=Sum(),progress:(Long)->Unit):Boolean {
        wire.send(OFFER,ByteBuffer.allocate(8+s.id.toByteArray().size+1+s.name.toByteArray().size).putLong(s.size).put((s.id+"\n"+s.name).toByteArray()).array())
        var at=reply(FROM,30_000).getLong(); if(at<0) return false
        if(at>s.size) throw LinkBroken("Devam yeri geçersiz")
        acked=at; progress(at)
        // Alıcı, bizim özetini aldığımız yerden ilerideyse (uygulama yeniden açıldıysa) aradaki kısım yalnızca özet için okunur.
        if(sum.upTo<at) { val r=s.open(sum.upTo); val b=ByteBuffer.allocate(1 shl 18); try { while(sum.upTo<at) { b.clear(); b.limit(minOf(b.capacity().toLong(),at-sum.upTo).toInt()); if(r.read(b)<=0) error("Dosya kısaldı"); b.flip(); sum.upTo+=b.remaining(); sum.sha.update(b) } } finally { r.close() } }
        val r=s.open(at)
        try {
            while(at<s.size) {
                synchronized(gate) { var seen=acked; var until=Wire.now()+STALL
                    while(at-acked>=WINDOW) { if(!wire.alive) throw LinkBroken("Kablo bağlantısı koptu"); if(acked!=seen) { seen=acked; until=Wire.now()+STALL }; if(Wire.now()>until) throw LinkBroken("Karşı cihaz veriyi işlemiyor"); gate.wait(200) } }
                var n=0; val start=at
                wire.stream(DATA) { b ->
                    b.putLong(start); val body=b.position(); b.limit(minOf(b.limit().toLong(),body+s.size-start).toInt())
                    while(b.hasRemaining()) if(r.read(b)<=0) error("${s.name} okunurken kısaldı")
                    n=b.position()-body
                    val end=start+n
                    if(end>sum.upTo) { val d=b.duplicate(); d.flip(); d.position(body+(sum.upTo-start).toInt()); sum.sha.update(d); sum.upTo=end }
                }
                at+=n; progress(acked)
            }
        } finally { r.close() }
        // Verinin arkasından, aynı sırada gider; denetim kuyruğunda önüne geçerdi.
        wire.stream(END) { it.put((sum.sha.clone() as MessageDigest).digest()) }
        val until=Wire.now()+120_000
        while(true) { try { val ok=reply(RESULT,1000).get().toInt()==1; progress(s.size); return ok } catch(e:LinkBroken) { if(!wire.alive || Wire.now()>until) throw e; progress(acked) } }
    }

    /** Bir içerik alır. [accept] null dönerse karşı tarafa istenmediği bildirilir. */
    fun receive(accept:(id:String,name:String,size:Long)->Sink?,progress:(have:Long,size:Long)->Unit):Boolean {
        var sink:Sink?=null; var size=0L; var told=0L; var until=Wire.now()+STALL
        while(true) {
            val p=coming.poll(200,TimeUnit.MILLISECONDS) ?: if(!wire.alive) throw LinkBroken("Kablo bağlantısı koptu") else if(Wire.now()>until) throw LinkBroken("Karşı cihazdan veri gelmiyor") else continue
            until=Wire.now()+STALL
            val b=ByteBuffer.wrap(p.bytes)
            when(p.type) {
                OFFER -> { size=b.getLong(); val (id,name)=String(p.bytes,8,p.bytes.size-8).split("\n",limit=2); sink=accept(id,name,size); told=sink?.have ?: -1; wire.send(FROM,ByteBuffer.allocate(8).putLong(told).array()); if(sink==null) return false; progress(told,size) }
                DATA -> { val s=sink ?: continue; val at=b.getLong(); if(at!=s.have) throw LinkBroken("Veri sırası bozuldu"); s.write(p.bytes,8,p.bytes.size-8)
                    if(s.have-told>=1 shl 20 || s.have==size) { told=s.have; wire.send(ACK,ByteBuffer.allocate(8).putLong(told).array()); progress(told,size) } }
                END -> { val s=sink ?: continue; val ok=s.have==size && s.digest().contentEquals(p.bytes); s.finish(ok); wire.send(RESULT,byteArrayOf(if(ok) 1 else 0)); return ok }
            }
        }
    }
    fun tell(type:Int,data:ByteArray)=wire.send(type,data)
}
