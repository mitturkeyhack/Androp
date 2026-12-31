package com.erkamyazilim.androp.link

import java.io.Closeable
import java.net.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Semaphore
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/** Ağda görünen Androp. [sort]: "phone", "tablet" ya da "pc". */
data class LanFace(val id:String,val name:String,val color:Int,val sort:String,val note:String="")
/** [port]: bağlanılacak kapı (0 ise kapısı yok). [call]: bizi çağırıyor, hemen bağlanmalıyız. */
data class LanSeen(val face:LanFace,val host:InetAddress,val port:Int,val call:Boolean)
class LanLine(val wire:Wire,val binding:ByteArray,val host:InetAddress)

/** Ağ paketi: kısa, sade metin. Bozuk ya da yabancı paket null döner. */
internal class LanPacket(val type:Char,val face:LanFace,val port:Int,val call:String) {
    fun bytes()=listOf(HEAD,type,face.id,clean(face.name,60),face.color,face.sort,port,call,clean(face.note,120)).joinToString("\n").toByteArray()
    companion object {
        private const val HEAD="ANDROP-AG-1"
        private val ID=Regex("[A-Za-z0-9-]{8}")
        private fun clean(s:String,n:Int)=s.filter { it>=' ' && it!='|' }.take(n)
        fun read(b:ByteArray,n:Int):LanPacket? {
            if(n>1200) return null
            val p=String(b,0,n).split("\n")
            if(p.size!=9 || p[0]!=HEAD || p[1].length!=1 || !ID.matches(p[2])) return null
            val port=p[6].toIntOrNull()?.takeIf { it in 0..65535 } ?: return null
            if(p[5] !in setOf("phone","tablet","pc")) return null
            return LanPacket(p[1][0],LanFace(p[2],clean(p[3],60).ifBlank { "Androp" },p[4].toIntOrNull()?.coerceIn(0,5) ?: 0,p[5],clean(p[8],120)),port,p[7])
        }
    }
}

/** Yerel IPv4 arayüzleri: her birinden ayrı seslenilir; sanal ağ kartı olan bilgisayarda doğru karta denk gelmek için. */
internal fun lanFaces()=runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())
    .filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) }
    .flatMap { n -> n.interfaceAddresses.filter { it.address is Inet4Address }.map { Triple(n,it.address as Inet4Address,it.broadcast) } }

object Lan {
    const val PORT=47811
    internal val GROUP:InetAddress=InetAddress.getByAddress(byteArrayOf(239.toByte(),77,65,78))
    /**
     * Tanışılmamış cihazla şifreli hat kurmak için ortak, gizli olmayan başlangıç anahtarı. Kimliği bu değil,
     * hattın [LanLine.binding] değerine bağlı kanıt (tanınan cihaz) ya da iki ekrandaki kod (yeni cihaz) doğrular.
     */
    internal val OPEN=MessageDigest.getInstance("SHA-256").digest("Androp/ag/1".toByteArray())

    private fun mac(key:ByteArray,vararg data:ByteArray)=Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key,"HmacSHA256")); data.forEach(::update); doFinal() }
    fun salt()=ByteArray(16).also(SecureRandom()::nextBytes)
    /** Bağlanan önce tuzunun özetini verir, tuzu ancak karşınınkini görünce açar: kod deneme yanılmayla tutturulamaz. */
    fun commit(salt:ByteArray):ByteArray=MessageDigest.getInstance("SHA-256").run { update("androp-soz".toByteArray()); digest(salt) }
    fun kept(commit:ByteArray,salt:ByteArray)=salt.size==16 && MessageDigest.isEqual(commit,commit(salt))
    /** İki uçta aynı olan bağlantı kodu: güven kanıtı buna bağlanır. */
    fun code(binding:ByteArray,caller:ByteArray,host:ByteArray)=mac(binding,"androp-kod".toByteArray(),caller,host)
    /** İki ekranda karşılaştırılan 6 hane. */
    fun digits(code:ByteArray):String { var n=0L; for(i in 0..5) n=(n shl 8) or (code[i].toLong() and 255); return (n%1000000).toString().padStart(6,'0') }

    internal fun line(pipe:NetPipe,me:Peer,closed:(Throwable)->Unit):LanLine {
        val w=Wire(pipe,me,9000,closed); w.start()
        try { check(w.await(5000)) { "Karşı uygulama yanıt vermedi" } } catch(e:Throwable) { w.fail(e); throw e }
        return LanLine(w,pipe.binding,pipe.host)
    }
}

internal fun NetLink.listenWhile(open:()->Boolean):Int? {
    if(open()) {
        val port=serve(Lan.OPEN)
        if(open()) return port
    }
    close(); return null
}

internal fun MutableSet<String>.renew(now:Set<String>,join:(String)->Unit) {
    retainAll(now)
    for(key in now) if(key !in this && runCatching { join(key) }.isSuccess) add(key)
}

internal fun LinkedHashMap<String,SocketAddress>.remember(id:String,to:SocketAddress,calling:String) {
    if(size>=64 && id !in this) remove(keys.first { it!=calling })
    this[id]=to
}

internal fun Semaphore.greet(drop:()->Unit,meet:()->Unit):Thread? {
    if(!tryAcquire()) { drop(); return null }
    try {
        return thread(isDaemon=true,name="ağ-tanış") {
            try { meet() } catch(_:Throwable) { drop() } finally { release() }
        }
    } catch(e:Throwable) { release(); drop(); throw e }
}

/** Bağlanıp da söz vermemiş konuklar. Yer dolunca en eskisi [out] ile çıkarılır; gerçek konuk sözünü hemen verdiği için beklemez. */
class Lobby<T>(private val max:Int,private val out:(T)->Unit) {
    private val all=ArrayDeque<T>()
    val size get()=synchronized(all) { all.size }
    fun enter(x:T) { synchronized(all) { all.addLast(x); if(all.size>max) all.removeFirst() else null }?.let(out) }
    fun leave(x:T) { synchronized(all) { all.remove(x) } }
}

/**
 * Telefonun tarafı: ağda sorulunca görünür, kapıda bekler. Bilgisayar kapı açmaz; hep o gelir, böylece güvenlik duvarına takılmaz.
 * Geri çağrılar iş parçacıklarından gelir.
 */
class LanHost(private val me:()->LanFace,private val peer:()->Peer,private val port:Int=Lan.PORT,private val seen:(LanSeen)->Unit,private val line:(LanLine)->Unit,private val lost:(Wire,Throwable)->Unit):Closeable {
    @Volatile private var open=true
    @Volatile internal var door=0; private set
    /** Tanışması süren konukların adresleri: biri sessiz kalıp bütün yerleri tutamaz. */
    private val guests=mutableListOf<InetAddress>()
    @Volatile private var link:NetLink?=null
    @Volatile private var calling=""
    private val joined=mutableSetOf<String>()
    private val known=linkedMapOf<String,SocketAddress>()
    private val greetings=Semaphore(8)
    private val udp=MulticastSocket(null as SocketAddress?).apply { reuseAddress=true; soTimeout=3000; bind(InetSocketAddress(this@LanHost.port)) }
    init {
        join()
        thread(isDaemon=true,name="ağ-ses") { listen() }
        thread(isDaemon=true,name="ağ-kapı") { serve() }
    }
    private fun join() {
        val faces=lanFaces().associate { (n,a,_) -> "${n.name}/${a.hostAddress}" to n }
        joined.renew(faces.keys) { udp.joinGroup(InetSocketAddress(Lan.GROUP,port),faces.getValue(it)) }
    }
    private fun listen() {
        val b=ByteArray(1500)
        while(open) try {
            val d=DatagramPacket(b,b.size); udp.receive(d)
            val q=LanPacket.read(b,d.length) ?: continue
            if(q.type!='q' || q.face.id==me().id) continue
            synchronized(known) { known.remember(q.face.id,d.socketAddress,calling) }
            answer(q.face.id,d.socketAddress)
            seen(LanSeen(q.face,d.address,0,false))
        } catch(_:SocketTimeoutException) { join() /* Wi‑Fi değişmiş olabilir */ } catch(_:Exception) { if(open) Thread.sleep(300) }
    }
    private fun answer(id:String,to:SocketAddress?=synchronized(known) { known[id] }) {
        if(to==null) return
        if(door==0) return
        val p=LanPacket('r',me(),door,if(calling==id) id else "").bytes()
        runCatching { udp.send(DatagramPacket(p,p.size,to)) }
    }
    private fun serve() {
        while(open) try {
            val l=NetLink(); link=l; door=l.listenWhile { open } ?: return
            val pipe=l.accept()
            // Tanışma sürerken kapı yeniden açılır: sessiz kalan biri ötekileri bekletemez.
            val who=pipe.host
            if(!synchronized(guests) { guests.count { it==who }<3 && guests.add(who) }) { pipe.close(); continue }
            fun leave() { synchronized(guests) { guests.remove(who) } }
            greetings.greet(pipe::close) {
                try {
                    var w:Wire?=null
                    val made=Lan.line(pipe,peer()) { e -> w?.let { lost(it,e) } }
                    w=made.wire
                    if(open) line(made) else made.wire.close()
                } finally { leave() }
            } ?: leave()
        } catch(_:Exception) { if(open) Thread.sleep(300) }
    }
    /** Bu bilgisayarın bize bağlanmasını ister; bağlanınca [hush] ile bırakılır. */
    fun call(id:String) { calling=id; thread(isDaemon=true) { repeat(3) { if(calling==id) answer(id); Thread.sleep(150) } } }
    fun hush() { calling="" }
    override fun close() { open=false; calling=""; link?.close(); runCatching { udp.close() } }
}

/** Bilgisayarın tarafı: seslenir, yanıt verenleri görür, onlara bağlanır. */
class LanSeeker(private val me:()->LanFace,private val port:Int=Lan.PORT,private val seen:(LanSeen)->Unit):Closeable {
    @Volatile private var open=true
    /** Arka plandayken daha seyrek seslenir. */
    @Volatile var every=1000L
    /** Daha önce bulunan adresler: yayını engelleyen ağlarda doğrudan sorulur. */
    @Volatile var hosts:Set<InetAddress> = emptySet()
    private val sockets=mutableMapOf<InetAddress,DatagramSocket>()
    init { thread(isDaemon=true,name="ağ-seslen") { while(open) { runCatching(::ask); Thread.sleep(every) } } }
    @Synchronized private fun ask() {
        if(!open) return
        val faces=lanFaces(); val now=faces.map { it.second as InetAddress }.toSet()
        synchronized(sockets) { sockets.keys.filter { it !in now }.mapNotNull { sockets.remove(it) } }.forEach { it.close() }
        val p=LanPacket('q',me(),0,"").bytes()
        for((n,a,cast) in faces) {
            val s=synchronized(sockets) { sockets[a] } ?: runCatching {
                val socket=MulticastSocket(InetSocketAddress(a,0))
                try {
                    socket.broadcast=true; socket.timeToLive=1; socket.networkInterface=n
                    if(!register(a,socket)) return
                    socket
                } catch(e:Exception) { socket.close(); throw e }
            }.getOrNull() ?: continue
            (listOfNotNull(cast,Lan.GROUP,InetAddress.getByName("255.255.255.255"))+hosts).distinct().forEach { to -> runCatching { s.send(DatagramPacket(p,p.size,to,port)) } }
        }
    }
    /** Hemen bir kez daha seslenir (pencere öne gelince, sürükleme başlayınca). */
    fun now() { thread(isDaemon=true) { runCatching(::ask) } }
    private fun hear(s:DatagramSocket) = thread(isDaemon=true,name="ağ-duy") {
        val b=ByteArray(1500)
        while(open && !s.isClosed) try {
            val d=DatagramPacket(b,b.size); s.receive(d)
            val r=LanPacket.read(b,d.length) ?: continue
            if(r.type!='r' || r.port==0 || r.face.id==me().id) continue
            seen(LanSeen(r.face,d.address,r.port,r.call==me().id))
        } catch(_:Exception) { if(!s.isClosed) Thread.sleep(200) }
    }
    // Kapatma, arayüz taramasını ya da gönderimi beklemez.
    internal fun register(a:InetAddress,s:DatagramSocket):Boolean=synchronized(sockets) {
        if(!open || a in sockets) { s.close(); return false }
        hear(s); sockets[a]=s; true
    }
    override fun close() {
        val old=synchronized(sockets) { open=false; sockets.values.toList().also { sockets.clear() } }
        old.forEach { it.close() }
    }
    companion object {
        /** Engelleyici; [closed] hat kapanınca bir kez çağrılır. */
        fun dial(to:LanSeen,peer:Peer,closed:(Throwable)->Unit):LanLine=Lan.line(NetLink().connect(listOf(to.host),to.port,Lan.OPEN),peer,closed)
    }
}
