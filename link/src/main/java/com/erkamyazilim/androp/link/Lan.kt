package com.erkamyazilim.androp.link

import java.io.Closeable
import java.net.*
import java.security.MessageDigest
import java.security.SecureRandom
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

/**
 * Telefonun tarafı: ağda sorulunca görünür, kapıda bekler. Bilgisayar kapı açmaz; hep o gelir, böylece güvenlik duvarına takılmaz.
 * Geri çağrılar iş parçacıklarından gelir.
 */
class LanHost(private val me:()->LanFace,private val peer:()->Peer,private val port:Int=Lan.PORT,private val seen:(LanSeen)->Unit,private val line:(LanLine)->Unit,private val lost:(Wire,Throwable)->Unit):Closeable {
    @Volatile private var open=true
    @Volatile private var door=0
    @Volatile private var link:NetLink?=null
    @Volatile private var calling=""
    private val joined=mutableSetOf<String>()
    private val known=java.util.concurrent.ConcurrentHashMap<String,SocketAddress>()
    private val udp=MulticastSocket(null as SocketAddress?).apply { reuseAddress=true; bind(InetSocketAddress(this@LanHost.port)) }
    init {
        join()
        thread(isDaemon=true,name="ağ-ses") { listen() }
        thread(isDaemon=true,name="ağ-kapı") { serve() }
    }
    private fun join() { for((n,a,_) in lanFaces()) if(joined.add("${n.name}${a.hostAddress}")) runCatching { udp.joinGroup(InetSocketAddress(Lan.GROUP,port),n) } }
    private fun listen() {
        val b=ByteArray(1500); udp.soTimeout=3000
        while(open) try {
            val d=DatagramPacket(b,b.size); udp.receive(d)
            val q=LanPacket.read(b,d.length) ?: continue
            if(q.type!='q' || q.face.id==me().id) continue
            if(known.size<64 || known.containsKey(q.face.id)) known[q.face.id]=d.socketAddress
            answer(q.face.id)
            seen(LanSeen(q.face,d.address,0,false))
        } catch(_:SocketTimeoutException) { join() /* Wi‑Fi değişmiş olabilir */ } catch(_:Exception) { if(open) Thread.sleep(300) }
    }
    private fun answer(id:String) {
        val to=known[id] ?: return
        if(door==0) return
        val p=LanPacket('r',me(),door,if(calling==id) id else "").bytes()
        runCatching { udp.send(DatagramPacket(p,p.size,to)) }
    }
    private fun serve() {
        while(open) try {
            val l=NetLink(); link=l; door=l.serve(Lan.OPEN)
            val pipe=l.accept()
            // Tanışma sürerken kapı yeniden açılır: sessiz kalan biri ötekileri bekletemez.
            thread(isDaemon=true,name="ağ-tanış") { runCatching {
                var w:Wire?=null
                val made=Lan.line(pipe,peer()) { e -> w?.let { lost(it,e) } }
                w=made.wire
                if(open) line(made) else made.wire.close()
            } }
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
    private val sockets=java.util.concurrent.ConcurrentHashMap<InetAddress,DatagramSocket>()
    init { thread(isDaemon=true,name="ağ-seslen") { while(open) { runCatching(::ask); Thread.sleep(every) } } }
    private fun ask() {
        val faces=lanFaces(); val now=faces.map { it.second as InetAddress }.toSet()
        sockets.keys.filter { it !in now }.forEach { sockets.remove(it)?.close() }
        val p=LanPacket('q',me(),0,"").bytes()
        for((n,a,cast) in faces) {
            val s=sockets[a] ?: runCatching { MulticastSocket(InetSocketAddress(a,0)).apply { broadcast=true; timeToLive=1; networkInterface=n } }.getOrNull()?.also { sockets[a]=it; hear(it) } ?: continue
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
    override fun close() { open=false; sockets.values.forEach { it.close() } }
    companion object {
        /** Engelleyici; [closed] hat kapanınca bir kez çağrılır. */
        fun dial(to:LanSeen,peer:Peer,closed:(Throwable)->Unit):LanLine=Lan.line(NetLink().connect(listOf(to.host),to.port,Lan.OPEN),peer,closed)
    }
}
