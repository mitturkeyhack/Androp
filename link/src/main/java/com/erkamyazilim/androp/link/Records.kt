package com.erkamyazilim.androp.link

import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.CRC32

/*
 * Kablodaki her yazma tam 16 KiB'dir. Nedeni: accessory sürücüsü bir okumayı ancak tampon dolunca ya da kısa paketle
 * bitirir; 512'nin katı uzunluklar "daha gelecek" sanılıp takılır, 0 baytlık paketler de bağlantı bitti sanılır.
 * Sabit boyda ikisi de yaşanmaz.
 *
 * imza(4) oturum(4) sıra(4) tür(1) bayrak(1) uzunluk(2) crc32(4) | veri
 */
const val RECORD=16384
const val HEAD=20
const val ROOM=RECORD-HEAD
internal const val MAGIC=0x414E444B
internal const val MORE=1

/** Bağlantı güvenilmez hâle geldi: kapatılır, yeniden kurulur, aktarım doğrulanmış yerden sürer. */
class LinkBroken(message:String,cause:Throwable?=null):IOException(message,cause)

/** İki uçlu ham boru. Okuma 0 dönerse yalnızca boş pakettir; kopma her zaman istisnadır. */
interface Pipe {
    fun read(into:ByteArray):Int
    /** [bytes] her zaman [RECORD]'un katıdır. */
    fun write(from:ByteArray,bytes:Int)
    /** Tek seferde yazılabilecek en çok bayt. */
    val burst:Int get()=RECORD
    /** Destekliyorsa yazmalar art arda sıraya konur; hat iki parça arasında boş kalmaz. */
    var turbo:Boolean get()=false; set(_) {}
    /** Yeni işlem başlatma, bekleyenleri uyandır. */
    fun close()
    /** Okuyan ve yazan iş parçacıkları çıktıktan sonra kaynakları bırakır. */
    fun release() {}
}

internal class Record(val bytes:ByteArray) {
    private val view=ByteBuffer.wrap(bytes)
    val session get()=view.getInt(4)
    val seq get()=view.getInt(8)
    val type get()=bytes[12].toInt()
    val more get()=bytes[13].toInt() and MORE!=0
    val size get()=view.getShort(14).toInt() and 0xFFFF
    fun seal(session:Int,seq:Int,type:Int,flags:Int,size:Int) {
        view.putInt(0,MAGIC); view.putInt(4,session); view.putInt(8,seq); bytes[12]=type.toByte(); bytes[13]=flags.toByte(); view.putShort(14,size.toShort())
        view.putInt(16,sum())
    }
    fun intact()=view.getInt(0)==MAGIC && size<=ROOM && view.getInt(16)==sum()
    /** Başlık (crc dışında) ve veri birlikte denetlenir. */
    private fun sum()=CRC32().run { update(bytes,0,16); update(bytes,HEAD,size.coerceAtMost(ROOM)); value.toInt() }
}

/** Parça parça gelen baytlardan kayıt çıkarır. Açılışta eski oturumdan kalan yarım baytları atlayıp hizalanır. */
internal class Framer(private val fresh:()->ByteArray) {
    private var hold=fresh(); private var have=0
    var skipped=0L; private set
    /** [aligned] ise bozuk kayıt kopma sayılır; değilse imza aranır. */
    fun feed(from:ByteArray,count:Int,aligned:()->Boolean,out:(Record)->Unit) {
        var at=0
        while(at<count) {
            val n=minOf(count-at,RECORD-have); System.arraycopy(from,at,hold,have,n); have+=n; at+=n
            while(have==RECORD) {
                val r=Record(hold)
                if(r.intact()) { hold=fresh(); have=0; out(r); break }
                if(aligned()) throw LinkBroken("Bozuk veri geldi")
                val next=seek(); skipped+=next
                System.arraycopy(hold,next,hold,0,RECORD-next); have=RECORD-next
            }
        }
    }
    private fun seek():Int {
        for(i in 1..RECORD-4) if(hold[i]==0x41.toByte() && hold[i+1]==0x4E.toByte() && hold[i+2]==0x44.toByte() && hold[i+3]==0x4B.toByte()) return i
        return RECORD-3
    }
}
