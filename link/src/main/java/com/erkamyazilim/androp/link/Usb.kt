package com.erkamyazilim.androp.link

import android.app.PendingIntent
import android.content.*
import android.hardware.usb.*
import android.os.*
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/** Kabloyla bağlanan (USB aksesuar) taraf. FileInputStream kullanılmaz: 0 baytlık paketi dosya sonu sanıyor. */
class AccessoryPipe(private val file:ParcelFileDescriptor):Pipe {
    private val fd=file.fileDescriptor
    override fun read(into:ByteArray):Int { while(true) try { return Os.read(fd,into,0,into.size) } catch(e:ErrnoException) { if(e.errno!=OsConstants.EINTR) throw LinkBroken("Kablo bağlantısı koptu (${e.message})",e) } }
    override fun write(from:ByteArray,bytes:Int) { var at=0; while(at<bytes) try { val n=Os.write(fd,from,at,minOf(RECORD,bytes-at)); if(n<=0) throw LinkBroken("Kabloya yazılamadı"); at+=n } catch(e:ErrnoException) { if(e.errno!=OsConstants.EINTR) throw LinkBroken("Kablo bağlantısı koptu (${e.message})",e) } }
    // Dosya açık kaldıkça Android karşı tarafın yeni aksesuar isteğini başlatamaz; bu yüzden hemen kapatılır.
    // ParcelFileDescriptor.close, Os.read/write içinde bekleyen iş parçacıklarını da uyandırır.
    override fun close() { runCatching { file.close() } }
}

/** Hattı yöneten (USB ana) taraf. Okuma için sürekli sırada bekleyen istekler olduğundan iki paket arasında boşluk kalmaz. */
class HostPipe(private val line:UsbDeviceConnection,private val face:UsbInterface):Pipe {
    override val burst=if(Build.VERSION.SDK_INT>=28) 4*RECORD else RECORD // eski Android 16 KiB üstünü kırpar
    private val out:UsbEndpoint; private val asks:List<UsbRequest>; @Volatile private var shut=false
    private class Slot(val room:ByteBuffer) { var size=0 }
    private val unit=burst; private val gate=Any()
    private val sends:List<UsbRequest>; private val idle=java.util.concurrent.LinkedBlockingQueue<UsbRequest>()
    @Volatile override var turbo=false
    init {
        check(line.claimInterface(face,true)) { "USB arayüzü alınamadı" }
        val all=(0 until face.endpointCount).map(face::getEndpoint).filter { it.type==UsbConstants.USB_ENDPOINT_XFER_BULK }
        out=all.first { it.direction==UsbConstants.USB_DIR_OUT }; val input=all.first { it.direction==UsbConstants.USB_DIR_IN }
        asks=List(8) { UsbRequest().also { r -> check(r.initialize(line,input)); r.clientData=ByteBuffer.allocateDirect(RECORD); check(ask(r)) { "USB okuma başlatılamadı" } } }
        sends=List(SLOTS) { UsbRequest().also { r -> check(r.initialize(line,out)); r.clientData=Slot(ByteBuffer.allocateDirect(unit)) } }; idle.addAll(sends)
    }
    @Suppress("DEPRECATION") private fun ask(r:UsbRequest):Boolean { val b=r.clientData as ByteBuffer; b.clear(); return if(Build.VERSION.SDK_INT>=26) r.queue(b) else r.queue(b,RECORD) }
    override fun read(into:ByteArray):Int {
        val r=(if(Build.VERSION.SDK_INT>=26) try { line.requestWait(1000) } catch(e:TimeoutException) { if(shut) throw LinkBroken("Kapatıldı"); return 0 } else line.requestWait()) ?: throw LinkBroken("Kablo çıktı")
        (r.clientData as? Slot)?.let { if(shut || it.room.position()!=it.size) throw LinkBroken("Kabloya yazılamadı (${it.room.position()}/${it.size})"); idle.add(r); return 0 }
        val b=r.clientData as ByteBuffer; val n=b.position(); b.flip(); b.get(into,0,n)
        synchronized(gate) { if(shut || !ask(r)) throw LinkBroken("Kablo çıktı") }
        return n
    }
    @Suppress("DEPRECATION") override fun write(from:ByteArray,bytes:Int) {
        if(shut) throw LinkBroken("Kapatıldı")
        if(turbo) {
            var at=0
            while(at<bytes) {
                val q=idle.poll(4,java.util.concurrent.TimeUnit.SECONDS) ?: throw LinkBroken("Kablo yanıt vermiyor"); if(shut) throw LinkBroken("Kapatıldı")
                val s=q.clientData as Slot; val n=minOf(unit,bytes-at); s.room.clear(); s.room.put(from,at,n); s.room.flip(); s.size=n
                synchronized(gate) { if(shut || !(if(Build.VERSION.SDK_INT>=26) q.queue(s.room) else q.queue(s.room,n))) throw LinkBroken("Kablo çıktı") }
                at+=n
            }
            return
        }
        // Sıradaki yazmalar bitmeden düz yazmaya geçilmez.
        val until=Wire.now()+4000; while(idle.size<SLOTS) { if(shut || Wire.now()>until) throw LinkBroken("Kablo yanıt vermiyor"); Thread.sleep(1) }
        val n=line.bulkTransfer(out,from,0,bytes,4000); if(n!=bytes) throw LinkBroken("Kabloya yazılamadı ($n/$bytes)")
    }
    override fun close() { synchronized(gate) { shut=true; (asks+sends).forEach { runCatching { it.cancel() } } } }
    override fun release() { (asks+sends).forEach { runCatching { it.close() } }; runCatching { line.releaseInterface(face) }; line.close() }
    private companion object { const val SLOTS=4 }
}

/**
 * İki Androp'u kabloyla buluşturur. Hangi cihazın hattı yöneteceğini Android seçer; ikisi de aynı kodu çalıştırır.
 * Yöneten taraf öbürünü aksesuar kipine alır, cihaz bir an düşüp geri gelir: bu kopma sayılmaz.
 */
class CableManager(context:Context,private val me:Peer) {
    enum class Step { Off, Waiting, Plugged, Asking, Denied, Switching, Greeting, Ready }
    data class State(val step:Step=Step.Off,val host:Boolean?=null,val peer:Peer?=null,val hint:String="")
    private val app=context.applicationContext; private val usb=app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val now=MutableStateFlow(State()); val state:StateFlow<State> =now
    private val main=Handler(Looper.getMainLooper())
    @Volatile var wire:Wire?=null; private set
    @Volatile private var running=false; @Volatile private var denied:String?=null; @Volatile private var asked:String?=null; @Volatile private var askedAt=0L
    /** Ekranımız önde ve odakta mı? Sistem penceresi açıkken ikinci pencere istenmez. */
    @Volatile var focused=false
    val journal=StringBuffer(); private val born=Wire.now(); private var last=""
    fun note(text:String) { if(text==last) return; last=text; journal.append(String.format(Locale.ROOT,"%6.1f  %s\n",(Wire.now()-born)/1000.0,text)) }
    private val wake=Object(); private fun poke() = synchronized(wake) { wake.notifyAll() }
    private fun nap(ms:Long) = synchronized(wake) { wake.wait(ms) }
    private val ear=object:BroadcastReceiver() { override fun onReceive(c:Context,i:Intent) {
        when(i.action) {
            PERMIT -> { val ok=i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false); note(if(ok) "izin verildi" else "izin verilmedi"); if(!ok && asked!=null) denied=asked; asked=null }
            UsbManager.ACTION_USB_DEVICE_DETACHED,UsbManager.ACTION_USB_ACCESSORY_DETACHED -> { note("USB ayrıldı"); asked=null; if(i.action==UsbManager.ACTION_USB_ACCESSORY_DETACHED) gone=0 }
            STATE -> { val on=i.getBooleanExtra("connected",false); link=on; if(!on) denied=null; if(!on || !i.getBooleanExtra("accessory",false)) gone=0; note("USB durumu: bağlı=$on hazır=${i.getBooleanExtra("configured",false)} aksesuar=${i.getBooleanExtra("accessory",false)} mtp=${i.getBooleanExtra("mtp",false)}") }
        }
        poke()
    } }
    @Volatile private var link=false
    /** Hat donanım hatasıyla koptuysa Android bunu birkaç saniye geç bildirir; o arada listedeki aksesuar ölüdür ve açılırsa sürücü kilitlenir. */
    @Volatile private var gone=0L

    fun start() {
        if(running) return; running=true
        val f=IntentFilter().apply { addAction(PERMIT); addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED); addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED); addAction(STATE) }
        if(Build.VERSION.SDK_INT>=33) app.registerReceiver(ear,f,Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(ear,f)
        note("${me.name} · ${me.note}"); note("USB ana desteği=${app.packageManager.hasSystemFeature("android.hardware.usb.host")} aksesuar desteği=${app.packageManager.hasSystemFeature("android.hardware.usb.accessory")}")
        thread(name="kablo",isDaemon=true) { while(running) { try { round() } catch(e:Exception) { note("sorun: ${e.message}"); nap(600) } }; now.value=State() }
    }
    fun stop() { if(!running) return; running=false; runCatching { app.unregisterReceiver(ear) }; active?.close(); poke() }
    @Volatile private var active:Wire?=null
    /** Kullanıcı yeniden denemek isteyince. */
    fun retry() { denied=null; asked=null; poke() }

    private fun step(s:Step,host:Boolean?=null,hint:String="") { now.value=State(s,host,if(s==Step.Ready) wire?.peer else null,hint) }
    private var pluggedAt=0L; @Volatile private var own=false
    private fun round() {
        @Suppress("USELESS_ELVIS") val guest=(usb.accessoryList ?: emptyArray()).firstOrNull { it.manufacturer==MAKER && it.model==MODEL }
        if(guest!=null) {
            pluggedAt=0
            if(gone>Wire.now()) { step(Step.Waiting); nap(200); return }
            if(!usb.hasPermission(guest)) {
                // Sistem "Androp ile aç" penceresini kendisi gösterir; gelmezse biz isteriz.
                if(denied=="g") { step(Step.Denied,false); nap(700); return }
                step(Step.Asking,false,"Açılan pencereden izin ver"); if(asked!="g") { asked="g"; own=false; askedAt=Wire.now(); note("aksesuar görüldü, izin bekleniyor") }
                else if(!focused) askedAt=Wire.now() else if(!own && Wire.now()-askedAt>4000 && denied==null) { own=true; note("izin penceresi biz istedik"); main.post { if(!focused || usb.hasPermission(guest)) own=false else runCatching { usb.requestPermission(guest,permit()) }.onFailure { denied="g"; note("izin istenemedi: ${it.message}"); poke() } } }
                nap(400); return
            }
            asked=null; val file=usb.openAccessory(guest) ?: run { note("aksesuar açılamadı"); nap(700); return }
            run(AccessoryPipe(file),false); return
        }
        gone=0
        val all=usb.deviceList.values
        val ours=all.firstOrNull { it.vendorId==0x18D1 && it.productId in 0x2D00..0x2D05 }
        val other=ours ?: all.firstOrNull(::phone)
        if(other==null) {
            if(link) { if(pluggedAt==0L) pluggedAt=Wire.now(); step(Step.Plugged,false,if(Wire.now()-pluggedAt>9000) "Öteki cihazda da bu uygulamayı aç ve izin ver" else "") }
            else { pluggedAt=0; denied=null; step(Step.Waiting) }
            nap(400); return
        }
        pluggedAt=0
        val key=if(ours!=null) "o" else "d"
        if(!usb.hasPermission(other)) {
            if(denied==key) { step(Step.Denied,true); nap(700); return }
            step(Step.Asking,true,"Açılan pencereden izin ver")
            // Uygulama bu cihaza kayıtlıysa pencereyi sistem açar ("her zaman" denirse bir daha sormaz); açmazsa biz isteriz.
            if(asked!=key) { asked=key; own=false; askedAt=Wire.now(); note("cihaz görüldü: ${other.manufacturerName ?: ""} ${other.productName ?: ""} ${"%04x:%04x".format(other.vendorId,other.productId)} arayüz=${(0 until other.interfaceCount).map { other.getInterface(it).interfaceClass }}") }
            else if(!focused) askedAt=Wire.now()
            else if(!own && Wire.now()-askedAt>1200) { own=true; main.post { if(!focused || usb.hasPermission(other)) own=false else runCatching { usb.requestPermission(other,permit()) }.onFailure { denied=key; note("izin istenemedi: ${it.message}"); poke() } } }
            nap(300); return
        }
        asked=null
        val line=usb.openDevice(other) ?: run { note("cihaz açılamadı"); nap(700); return }
        if(ours==null) { switch(line); return }
        val face=(0 until other.interfaceCount).map(other::getInterface).firstOrNull { it.interfaceClass==255 && it.endpointCount>=2 } ?: run { line.close(); error("aksesuar arayüzü yok") }
        val pipe=try { HostPipe(line,face) } catch(e:Exception) { line.close(); throw e }
        run(pipe,true)
    }
    private var misses=0
    /** Karşı cihazı aksesuar kipine alır. */
    private fun switch(line:UsbDeviceConnection) {
        step(Step.Switching,true,if(misses>=2) "Öteki cihazda uygulamayı kapatıp yeniden aç" else "")
        try {
            val v=ByteArray(2); val n=line.controlTransfer(0xC0,51,0,0,v,2,2000); val version=if(n==2) (v[0].toInt() and 255) or (v[1].toInt() shl 8) else 0
            note("aksesuar sürümü=$version (yanıt $n)")
            if(version<1) { step(Step.Switching,true,"Öteki cihaz kabloyla konuşmayı reddetti"); nap(3000); return }
            listOf(MAKER,MODEL,"Androp kablo bağlantısı","1","https://androp.app","1").forEachIndexed { i,s -> val b=(s+"\u0000").toByteArray(); check(line.controlTransfer(0x40,52,0,i,b,b.size,2000)==b.size) { "kimlik gönderilemedi" } }
            check(line.controlTransfer(0x40,53,0,0,null,0,2000)>=0) { "aksesuar kipi başlatılamadı" }
            note("aksesuar kipine geçiliyor")
        } finally { line.close() }
        val until=Wire.now()+12_000; Thread.sleep(700)
        while(running && Wire.now()<until) { if(usb.deviceList.values.any { it.vendorId==0x18D1 && it.productId in 0x2D00..0x2D05 }) { note("cihaz aksesuar olarak döndü"); misses=0; return }; nap(200) }
        note("cihaz aksesuar olarak dönmedi"); if(++misses>=2) step(Step.Switching,true,"Öteki cihazda uygulamayı kapatıp yeniden aç")
    }
    private fun run(pipe:Pipe,host:Boolean) {
        step(Step.Greeting,host); note("hat açıldı, ${if(host) "yöneten" else "bağlanan"} taraf")
        val end=java.util.concurrent.CountDownLatch(1); val w=Wire(pipe,me) { if(!host && it.cause!=null) gone=Wire.now()+8000; note("hat kapandı: ${it.message}"); end.countDown() }
        active=w; w.start()
        try {
            // Öteki cihazda izin penceresi hâlâ açık olabilir; hat acele kapatılmaz, yalnızca ne yapılacağı söylenir.
            var n=0; while(running && !w.await(1000)) if(++n==7) step(Step.Greeting,host,"Öteki cihazda açılan pencereye izin ver") else if(n==45) step(Step.Greeting,host,"Kabloyu çıkarıp yeniden tak")
            if(running) { wire=w; note("bağlandı: ${w.peer?.name} (${w.peer?.note})"); step(Step.Ready,host); end.await() }
        } catch(_:LinkBroken) {} finally {
            wire=null; active=null; if(!running) w.close(); step(Step.Plugged,host)
            var n=0; while(running && !w.freed(500)) if(++n==8) { note("hat bırakılamadı"); step(Step.Plugged,host,"Kabloyu çıkarıp yeniden tak") }
        }
        nap(400)
    }
    /** Depolama, klavye, ses gibi aygıtlar değil, telefon ya da tablet mi? */
    private fun phone(d:UsbDevice):Boolean { val c=(0 until d.interfaceCount).map { d.getInterface(it).interfaceClass }; return d.deviceClass!=UsbConstants.USB_CLASS_HUB && (c.isEmpty() || c.any { it !in setOf(UsbConstants.USB_CLASS_MASS_STORAGE,UsbConstants.USB_CLASS_HID,UsbConstants.USB_CLASS_AUDIO,UsbConstants.USB_CLASS_HUB,UsbConstants.USB_CLASS_VIDEO,UsbConstants.USB_CLASS_PRINTER) }) }
    private fun permit()=PendingIntent.getBroadcast(app,7,Intent(PERMIT).setPackage(app.packageName),PendingIntent.FLAG_UPDATE_CURRENT or if(Build.VERSION.SDK_INT>=31) PendingIntent.FLAG_MUTABLE else 0)
    companion object {
        const val MAKER="Erkam Yazilim"; const val MODEL="Androp"
        private const val PERMIT="com.erkamyazilim.androp.link.PERMIT"; private const val STATE="android.hardware.usb.action.USB_STATE"
    }
}
