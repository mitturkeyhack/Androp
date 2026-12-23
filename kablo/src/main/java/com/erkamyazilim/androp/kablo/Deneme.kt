package com.erkamyazilim.androp.kablo

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import com.erkamyazilim.androp.link.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import kotlin.concurrent.thread

/** Yerinden hesaplanan, sıkıştırılamayan deneme verisi; diskte yer tutmaz ve kopmadan sonra istenen bayttan üretilir. */
class Yapay(override val id:String,override val name:String,override val size:Long):Source {
    override fun open(at:Long)=object:Source.Reader {
        var p=at; val block=ByteArray(8192); var n=-1L
        override fun read(into:ByteBuffer):Int {
            if(p>=size) return -1
            val b=p/8192; if(b!=n) { n=b; var x=(b+1)*-0x61c8864680b583ebL; val v=ByteBuffer.wrap(block); while(v.hasRemaining()) { x=x xor (x shl 13); x=x xor (x ushr 7); x=x xor (x shl 17); v.putLong(x) } }
            val from=(p%8192).toInt(); val k=minOf(into.remaining().toLong(),8192L-from,size-p).toInt(); into.put(block,from,k); p+=k; return k
        }
        override fun close() {}
    }
}
/** Gerçek aktarım gibi depolamaya yazar; bitince siler. */
class Dosya(dir:File,val id:String):Sink {
    private val file=File(dir,"deneme.part"); private val out=RandomAccessFile(file,"rw").apply { setLength(0) }; private val sha=MessageDigest.getInstance("SHA-256")
    override var have=0L; private set
    override fun write(bytes:ByteArray,from:Int,size:Int) { out.write(bytes,from,size); sha.update(bytes,from,size); have+=size }
    override fun digest()=sha.digest()!!
    override fun finish(ok:Boolean) { runCatching { out.close() }; file.delete() }
}

data class Ekran(val faz:Faz=Faz.Bekle,val oran:Float=0f,val gonderen:Boolean=true,val baslik:String="Kabloyu tak",val alt:String="İki cihazda da bu uygulama açık olsun",val sonuc:List<Pair<String,String>> = emptyList(),val bitti:Boolean=false)

/**
 * Denemenin akışı. Hattı yöneten cihaz adımları başlatır, öbürü ona uyar.
 * Kablo çıkarsa adım baştan başlamaz: aynı [Source]/[Sink] yeni hatta sürer.
 */
class Deneme(private val app:Context,private val kablo:CableManager?,private val note:(String)->Unit) {
    val ekran=MutableStateFlow(Ekran())
    private class Adim(val ad:String,val mb:Int,val gidis:Boolean)
    private val adimlar=listOf(Adim("Gidiş",200,true),Adim("Dönüş",200,false),Adim("Kopma denemesi",1000,true))
    private var sira=0; private var sum=Mover.Sum(); private var sink:Dosya?=null; private var kesinti=0; private var kesildi=0L; private var toparlanma=0L
    private var basladi=0L; private var ilk=0L; private val run=java.lang.Long.toString(System.currentTimeMillis(),36); private val sonuc=mutableListOf<Pair<String,String>>()
    @Volatile private var acik=true
    /** Kısa deneme (emülatör ve geliştirme için). */
    var olcek=1f

    private fun put(f:Ekran.()->Ekran) { ekran.value=ekran.value.f() }
    private fun hiz(bytes:Long,ms:Long)=String.format(Locale("tr"),"%.1f MB/sn",bytes/1e6/(ms.coerceAtLeast(1)/1000.0))

    /** Hat her kurulduğunda çağrılır; hat kapanana dek çalışır. */
    fun oyna(w:Wire,yoneten:Boolean) {
        val komut=java.util.concurrent.LinkedBlockingQueue<String>(); val m=Mover(w) { t,d -> if(t==KOMUT) komut.add(String(d)) }
        fun de(s:String)=m.tell(KOMUT,s.toByteArray())
        fun bekle():String { while(w.alive) komut.poll(200,java.util.concurrent.TimeUnit.MILLISECONDS)?.let { return it }; throw LinkBroken("Kablo bağlantısı koptu") }
        if(kesildi>0) { toparlanma=System.currentTimeMillis()-kesildi; note("yeniden bağlandı, ${toparlanma} ms sonra"); kesildi=0 }
        try {
            put { copy(faz=if(faz==Faz.Bitti) faz else Faz.Hazir,baslik=if(bitti) baslik else "Kabloyla bağlandı",alt=w.peer?.name ?: "") }
            if(ekran.value.bitti) { while(w.alive) Thread.sleep(300); return }
            if(yoneten) {
                de("yer"); val other=bekle().toLong(); if(sira==0) Thread.sleep(1400)
                val free=minOf(other,app.cacheDir.usableSpace)
                while(sira<adimlar.size) {
                    val a=adimlar[sira]; val size=(minOf(a.mb*1_000_000L,(free/3).coerceAtLeast(20_000_000)) * olcek).toLong(); val id="$run-$sira"
                    de("adim $sira $size $id"); tasi(m,a,size,id,a.gidis)
                    sira++; sum=Mover.Sum(); sink=null; Thread.sleep(500)
                }
                de("son"); bitir()
            } else while(true) {
                val k=bekle().split(" ")
                when(k[0]) { "yer" -> de(app.cacheDir.usableSpace.toString()); "adim" -> { val s=k[1].toInt(); if(s!=sira) { sira=s; sum=Mover.Sum(); sink=null }; tasi(m,adimlar[s],k[2].toLong(),k[3],!adimlar[s].gidis); sum=Mover.Sum(); sink=null; sira=s+1 }; "son" -> { bitir(); return } }
            }
            while(w.alive) Thread.sleep(300)
        } catch(e:LinkBroken) { koptu(e) } catch(e:Exception) { note("HATA ${e.javaClass.simpleName}: ${e.message}"); w.fail(e); koptu(e) }
    }
    private fun koptu(e:Throwable) {
        if(ekran.value.bitti) return
        kesildi=System.currentTimeMillis(); val oran=ekran.value.oran
        if(ekran.value.faz==Faz.Tasiyor) { kesinti++; note("aktarım %${(oran*100).toInt()} iken kesildi: ${e.message}"); put { copy(faz=Faz.Koptu,baslik="Kablo çıktı",alt="İlerleme duruyor. Kabloyu geri tak, kaldığı yerden sürecek.") } }
    }
    private fun tasi(m:Mover,a:Adim,size:Long,id:String,gonder:Boolean) {
        val devam=basladi>0 && ilk>0 && ekran.value.oran>0 && ekran.value.faz!=Faz.Bitti
        if(!devam) { ilk=0; kesinti=0; basladi=System.currentTimeMillis() }
        val bas=System.currentTimeMillis(); var from=-1L; var onceki=0L; var enuzun=0L; var son=bas; var pencere=bas; var pb=0L; var anlik=""
        fun p(have:Long) {
            val t=System.currentTimeMillis(); if(from<0) { from=have; pb=have; if(have>0) note("kaldığı yer: ${have/1_000_000} MB") }
            if(have>onceki) { enuzun=maxOf(enuzun,t-son); son=t; onceki=have }
            if(t-pencere>700) { anlik=hiz(have-pb,t-pencere); pencere=t; pb=have }
            ilk=1; val o=have.toFloat()/size
            put { copy(faz=Faz.Tasiyor,oran=o,gonderen=gonder,baslik=if(gonder) "Gönderiliyor" else "Alınıyor",alt=if(a.mb==1000 && kesinti==0 && o in .2f.. .9f) "Şimdi kabloyu çek, birkaç saniye sonra geri tak\n$anlik" else "${a.ad} · ${size/1_000_000} MB\n$anlik") }
        }
        val ok=if(gonder) m.send(Yapay(id,a.ad,size),sum) { p(it) } else m.receive({ i,_,_ -> sink?.takeIf { it.id==i } ?: Dosya(app.cacheDir,i).also { sink=it } },{ h,_ -> p(h) })
        val ms=System.currentTimeMillis()-bas; val h=hiz(size-from.coerceAtLeast(0),ms); ilk=0; basladi=0
        val ek=if(kesinti>0) " · $kesinti kopma, ${toparlanma/1000.0} sn'de toparladı" else ""
        note("${a.ad} ${if(gonder) "gönderildi" else "alındı"}: ${size/1_000_000} MB, $h, en uzun duraklama ${enuzun} ms, bütünlük=${if(ok) "TAM" else "BOZUK"}$ek")
        sonuc+=(if(gonder) "Gönderme" else "Alma")+(if(a.mb==1000) " (${size/1_000_000} MB)" else "") to (if(ok) h+ek else "BOZUK GELDİ")
        put { copy(oran=0f,faz=Faz.Hazir) }
    }
    private fun bitir() { note("DENEME BİTTİ"); put { copy(faz=Faz.Bitti,oran=1f,bitti=true,baslik="Deneme bitti",alt="Raporu kopyalayıp bana gönder",sonuc=this@Deneme.sonuc.toList()) } }
    companion object { const val KOMUT=Wire.USER+20
        fun ben(c:Context):Peer { val b=c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val ad=runCatching { android.provider.Settings.Global.getString(c.contentResolver,"device_name") }.getOrNull() ?: Build.MODEL
            return Peer(ad,"${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, pil %${b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}") } }
}
