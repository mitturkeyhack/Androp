package com.erkamyazilim.androp

import java.io.*
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** 1.9 ve sonrası cihazlar arasında tek seferde gidebilecek en büyük parça. */
const val MAX_BLOCK=16777216
/** Bellek küçükse büyük parça istenmez. */
fun blockLimit(heap:Long=Runtime.getRuntime().maxMemory())=(heap/12).coerceIn(BLOCK.toLong(),MAX_BLOCK.toLong()).toInt()
/** Hızlı hatta parça büyür (onay beklemek azalır), yavaş hatta küçülür (kopunca az şey yinelenir). */
fun nextBlock(now:Int,ms:Long,limit:Int)=when { ms<700 -> now*2; ms>4000 -> now/2; else -> now }.coerceIn(1048576,limit)

/** Dosyayı parça parça okur; her parçada baştan açıp ilerlemez. */
class BlockReader(private val open:(String)->InputStream):Closeable {
    private var path=""
    private var at=0L
    private var ahead=-1
    private var input:InputStream?=null
    /** Okunan parça ve dosyanın bitip bitmediği. */
    @Synchronized fun read(source:String,position:Long,size:Int):Pair<ByteArray,Boolean> {
        try {
            if(input==null || path!=source || at!=position) {
                close()
                input=open(source).also { it.seekTo(position) }
                path=source; at=position; ahead=-1
            }
            val from=input!!
            val bytes=ByteArray(size)
            var n=0
            if(ahead>=0) { bytes[0]=ahead.toByte(); n=1 }
            while(n<size) { val k=from.read(bytes,n,size-n); if(k<0) break; n+=k }
            ahead=if(n<size) -1 else from.read()
            at+=n
            val last=ahead<0
            if(last) close()
            return (if(n==size) bytes else bytes.copyOf(n)) to last
        } catch(e:Exception) { close(); throw e }
    }
    @Synchronized override fun close() { runCatching { input?.close() }; input=null; ahead=-1 }
}

/** Hata, telefonda yer kalmadığı için mi? */
fun outOfSpace(e:Throwable?):Boolean=generateSequence(e) { it.cause }.take(8).any { it.message.orEmpty().let { m -> "ENOSPC" in m || "EDQUOT" in m || "No space left" in m } }

/**
 * Güvenilen cihazın kanıtı. Anahtar hiç gönderilmez; yalnızca o bağlantıya özgü koddan türetilen özet gider.
 * Başka bir bağlantıda işe yaramaz, bu yüzden dinleyen ya da kimliği kopyalayan cihaz kullanamaz.
 */
fun proof(key:String,link:ByteArray,sender:String):String {
    if(key.isEmpty() || link.isEmpty()) return ""
    val mac=Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key.toByteArray(),"HmacSHA256")) }
    mac.update(link); mac.update(sender.toByteArray())
    return mac.doFinal().joinToString("") { "%02x".format(it) }
}
fun proven(key:String,link:ByteArray,sender:String,given:String)=proof(key,link,sender).let { it.isNotEmpty() && MessageDigest.isEqual(it.toByteArray(),given.toByteArray()) }
fun newKey()=ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
