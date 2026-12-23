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
    // Sonuç mesajı kaybolursa aynı dosya yeniden teklif edilir: özet ve bitmişlik hatırlanır.
    private val ozet by lazy { sha.digest()!! }
    override fun digest()=ozet
    override fun finish(ok:Boolean) { runCatching { out.close() }; file.delete() }
}

data class Ekran(val faz:Faz=Faz.Bekle,val oran:Float=0f,val gonderen:Boolean=true,val baslik:String="Kabloyu tak",val alt:String="İki cihazda da bu uygulama açık olsun",val hiz:String="",val sonuc:List<Pair<String,String>> = emptyList(),val bitti:Boolean=false)

/**
 * Denemenin akışı. Hattı yöneten cihaz adımları başlatır, öbürü ona uyar.
 * Kablo çıkarsa adım baştan başlamaz: aynı [Source]/[Sink] yeni hatta sürer.
 */
class Deneme(private val app:Context,private val kablo:CableManager?,private val note:(String)->Unit) {
    val ekran=MutableStateFlow(Ekran())
    private class Adim(val ad:String,val mb:Int,val gidis:Boolean)
    private val adimlar=listOf(Adim("Gidiş, düz",150,true),Adim("Gidiş, hızlı",150,true),Adim("Dönüş",150,false),Adim("Kopma denemesi",700,true))
    private var sira=0; private var sum=Mover.Sum(); private var run=java.lang.Long.toString(System.currentTimeMillis(),36)
    private var yonetici:Boolean?=null; private val boylar=mutableMapOf<Int,Long>(); private val alinan=mutableMapOf<String,Dosya>(); private val bitenler=mutableSetOf<Int>()
    private val sonuc=mutableListOf<Pair<String,String>>(); private val hizlar=DoubleArray(8); private var bozdu=false
    /** Süren adımın ölçümleri; kopmalar arasında birikir. */
    private var surende=-1; private var kesinti=0; private var kesildi=0L; private var toparlanma=0L; private var sure=0L; private var tasinan=0L; private var enuzun=0L
    /** Kısa deneme (emülatör ve geliştirme için). */
    var olcek=1f

    private fun put(f:Ekran.()->Ekran) { ekran.value=ekran.value.f() }
    private fun hiz(bytes:Long,ms:Long)=String.format(Locale("tr"),"%.1f MB/sn",bytes/1e6/(ms.coerceAtLeast(1)/1000.0))
    private fun bastan() { sira=0; sum=Mover.Sum(); boylar.clear(); alinan.clear(); bitenler.clear(); sonuc.clear(); surende=-1; bozdu=false; hizlar.fill(0.0); ekran.value=Ekran(Faz.Hazir) }

    /** Hat her kurulduğunda çağrılır; hat kapanana dek çalışır. */
    fun oyna(w:Wire,host:Boolean) {
        val komut=java.util.concurrent.LinkedBlockingQueue<String>(); val m=Mover(w) { t,d -> if(t==KOMUT) komut.add(String(d)) }
        fun de(s:String)=m.tell(KOMUT,s.toByteArray())
        fun bekle(ms:Long=40_000):String { val son=System.currentTimeMillis()+ms; while(w.alive) { komut.poll(200,java.util.concurrent.TimeUnit.MILLISECONDS)?.let { return it }; if(System.currentTimeMillis()>son) throw LinkBroken("Öteki cihaz yanıt vermedi") }; throw LinkBroken("Kablo bağlantısı koptu") }
        if(kesildi>0) { toparlanma=System.currentTimeMillis()-kesildi; note("yeniden bağlandı, $toparlanma ms sonra"); kesildi=0 }
        try {
            // Kablo yeniden takılınca USB rolleri değişebilir; denemeyi yöneten ise baştaki cihaz kalır.
            de("rol "+when(yonetici) { true->"1"; false->"0"; null->"-" })
            val oteki=bekle().substringAfter(' '); val ben=yonetici
            if(ben==null) yonetici=when(oteki) { "1"->false; "0"->true; else->host }
            else if(oteki==(if(ben) "1" else "0") || oteki=="-" && !ben) { note("öteki uygulama yeniden başlamış, deneme baştan"); bastan(); yonetici=if(oteki=="-") true else host }
            val lider=yonetici==true
            if(!ekran.value.bitti) put { copy(faz=Faz.Hazir,baslik="Kabloyla bağlandı",alt=w.peer?.name ?: "") }
            if(lider) {
                de("yer"); val yer=minOf(bekle().substringAfter(' ').toLong(),app.cacheDir.usableSpace); if(surende<0) Thread.sleep(1400)
                while(sira<adimlar.size) {
                    val a=adimlar[sira]; val size=boylar.getOrPut(sira) { (minOf(a.mb*1_000_000L,(yer/3).coerceAtLeast(20_000_000))*olcek).toLong() }; val id="$run-$sira"
                    val hizli=!bozdu && (sira==1 || sira>1 && hizlar[1]>hizlar[0]); w.turbo=hizli; if(sira>1) note("yazma yolu: ${if(hizli) "hızlı" else "düz"}")
                    de("adim $sira $size $id ${if(hizli) 1 else 0}"); tasi(m,sira,size,id,a.gidis)
                    sira++; sum=Mover.Sum(); Thread.sleep(500)
                }
                de("son"); if(bekle()!="tamam") throw LinkBroken("Bitiş onayı gelmedi"); if(!ekran.value.bitti) bitir()
                while(w.alive) Thread.sleep(300)
            } else while(true) {
                val k=(if(ekran.value.bitti) bekle(Long.MAX_VALUE/4) else bekle()).split(" ")
                when(k[0]) {
                    "yer" -> de("yer "+app.cacheDir.usableSpace)
                    "adim" -> { val s=k[1].toInt(); w.turbo=k.getOrNull(4)=="1"; val r=k[3].substringBefore('-'); if(r!=run) { if(alinan.isNotEmpty() || bitenler.isNotEmpty()) bastan(); run=r }; if(s!=sira) { sira=s; sum=Mover.Sum() }; tasi(m,s,k[2].toLong(),k[3],!adimlar[s].gidis) }
                    "son" -> { if(!ekran.value.bitti) bitir(); de("tamam") }
                }
            }
        } catch(e:LinkBroken) { w.fail(e); koptu(e) } catch(e:java.io.IOException) { note("DEPOLAMA HATASI ${e.message}"); w.fail(e); koptu(e); put { copy(baslik="Depolama hatası",alt=e.message ?: "") } } catch(e:Exception) { note("HATA ${e.javaClass.simpleName}: ${e.message}"); w.fail(e); koptu(e) }
    }
    private fun koptu(e:Throwable) {
        if(ekran.value.bitti) return
        kesildi=System.currentTimeMillis()
        if(ekran.value.faz==Faz.Tasiyor) { if(sira==1) bozdu=true; kesinti++; note("aktarım %${(ekran.value.oran*100).toInt()} iken kesildi: ${e.message}"); put { copy(faz=Faz.Koptu,hiz="",baslik="Kablo çıktı",alt="Geri takınca kaldığı yerden sürecek") } }
        else put { copy(faz=Faz.Bekle,baslik="Bağlantı kesildi",alt="Kabloyu geri tak") }
    }
    private fun tasi(m:Mover,no:Int,size:Long,id:String,gonder:Boolean) {
        val a=adimlar[no]; val buyuk=no==adimlar.lastIndex
        if(surende!=no) { surende=no; kesinti=0; sure=0; tasinan=0; enuzun=0 }
        val bas=System.currentTimeMillis(); var from=-1L; var son=0L; var sonAn=bas; var pencere=bas; var pb=0L; var anlik=""
        put { copy(faz=Faz.Tasiyor,oran=if(kesinti>0) oran else 0f,gonderen=gonder,baslik=if(gonder) "Gönderiliyor" else "Alınıyor",alt=a.ad) }
        fun p(have:Long) {
            val t=System.currentTimeMillis(); if(from<0) { from=have; pb=have; son=have; if(have>0) note("kaldığı yer: ${have/1_000_000} MB") }
            if(have>son) { enuzun=maxOf(enuzun,t-sonAn); sonAn=t; son=have }
            if(t-pencere>700) { anlik=hiz(have-pb,t-pencere); pencere=t; pb=have }
            val o=if(size>0) have.toFloat()/size else 1f
            put { copy(oran=o,hiz=anlik,alt=if(buyuk && kesinti==0 && o in 0.2f..0.9f) "Kabloyu çek, 5 saniye sonra tak" else "${a.ad} · ${size/1_000_000} MB") }
        }
        val ok=try { if(gonder) m.send(Yapay(id,a.ad,size),sum) { p(it) } else m.receive({ i,_,_ -> alinan.getOrPut(i) { Dosya(app.cacheDir,i) } },{ h,_ -> p(h) }) } finally { sure+=System.currentTimeMillis()-bas; if(from>=0) tasinan+=son-from }
        if(bitenler.add(no)) {
            hizlar[no]=tasinan.toDouble()/sure.coerceAtLeast(1)
            val h=hiz(tasinan,sure); val ek=if(kesinti>0) " · $kesinti kopma, ${String.format(Locale("tr"),"%.1f",toparlanma/1000.0)} sn'de toparladı" else ""
            note("${a.ad} ${if(gonder) "gönderildi" else "alındı"}: ${size/1_000_000} MB, $h, en uzun duraklama $enuzun ms, bütünlük=${if(ok) "TAM" else "BOZUK"}$ek")
            sonuc+=(if(buyuk) "Kopma" else if(gonder) "Gönderme ${no+1}" else "Alma ${no+1}") to (if(ok) h+ek else "BOZUK GELDİ")
        }
        put { copy(oran=0f,hiz="",faz=Faz.Hazir,baslik="Tamam",alt="Sıradaki adım hazırlanıyor") }
    }
    private fun bitir() { note("DENEME BİTTİ"); put { copy(faz=Faz.Bitti,oran=1f,bitti=true,baslik="Deneme bitti",alt="Raporu kopyalayıp Claude'a gönder",sonuc=this@Deneme.sonuc.toList()) } }
    companion object { const val KOMUT=Wire.USER+20
        fun ben(c:Context):Peer { val b=c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val ad=runCatching { android.provider.Settings.Global.getString(c.contentResolver,"device_name") }.getOrNull() ?: Build.MODEL
            return Peer(ad,"${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, pil %${b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}") } }
}
