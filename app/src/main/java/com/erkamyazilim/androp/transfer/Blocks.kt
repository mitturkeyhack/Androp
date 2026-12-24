package com.erkamyazilim.androp

import kotlinx.coroutines.*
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
                input=open(source); input!!.seekTo(position)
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

internal class ReadAhead(private val scope:CoroutineScope,open:(String)->InputStream) {
    private val reader=BlockReader(open)
    private class Pending(val path:String,val at:Long,val size:Int,val job:Deferred<Result<Pair<ByteArray,Boolean>>>)
    private var pending:Pending?=null
    private var loading:Job?=null
    suspend fun take(path:String,at:Long,size:Int,limit:Int,time:(Long)->Unit):Pair<ByteArray,Boolean> {
        fun read(pos:Long,n:Int)=scope.async(Dispatchers.IO) {
            runCatching {
                val start=System.nanoTime()
                synchronized(reader) { ensureActive(); reader.read(path,pos,n) }.also { time((System.nanoTime()-start)/1000000) }
            }
        }
        val old=pending
        pending=null
        val job=if(old!=null && old.path==path && old.at==at && old.size<=limit) old.job else {
            if(old!=null) { old.job.cancelAndJoin(); withContext(Dispatchers.IO) { reader.close() } }
            read(at,minOf(size,limit))
        }
        loading=job
        val result=try { job.await().getOrThrow() } finally { loading=null; job.cancel() }
        if(!result.second) {
            val next=at+result.first.size
            val n=minOf(size,limit)
            pending=Pending(path,next,n,read(next,n))
        }
        return result
    }
    fun close() {
        loading?.cancel(); pending?.job?.cancel(); pending=null
        scope.launch(Dispatchers.IO) { reader.close() }
    }
}

// Ana iş parçacığından sıraya alınır. Bekleyenin iptali yazmayı kesmez; biten iş belleği bırakır.
internal class WriteQueue(private val scope:CoroutineScope) {
    private val rows=ArrayDeque<suspend ()->Unit>()
    private var worker:Job?=null
    fun add(run:suspend ()->Unit) {
        rows.addLast(run)
        if(worker!=null) return
        val job=scope.launch(start=CoroutineStart.LAZY) {
            try { while(rows.isNotEmpty()) rows.removeFirst()() } finally { worker=null }
        }
        worker=job
        job.start()
    }
    suspend fun drain() { while(true) (worker ?: return).join() }
}

internal class Written(start:Long) {
    var at=start
        private set
    private var synced=start
    private var digest=if(start==0L) MessageDigest.getInstance("SHA-256") else null
    fun append(position:Long,bytes:ByteArray) {
        check(position==at)
        digest?.update(bytes)
        at+=bytes.size
    }
    fun rewind(position:Long) {
        check(position in 0..at)
        if(position==at) return
        at=position
        synced=minOf(synced,position)
        digest=if(position==0L) MessageDigest.getInstance("SHA-256") else null
    }
    fun flush(force:Boolean,sync:(Long)->Unit) {
        if(at>synced && (force || at-synced>=32L*1024*1024)) { sync(at); synced=at }
    }
    fun hash()=digest?.digest()?.joinToString("") { "%02x".format(it) }
}

internal const val MIB=1048576
internal val Item.checkpoint get()=when {
    kind!="app" -> sha256.ifEmpty { if(mark.isEmpty()) "" else "m:"+mark }
    pkg.isBlank() || versionCode<0 || !mark.matches(shaPattern) || parts.any { it.isBlank() } -> ""
    else -> "apk:"+buildString {
        for(value in listOf(pkg,versionCode.toString(),size.toString(),mark)+parts)
            append(value.length).append(':').append(value)
    }.toByteArray().blockSha()
}

internal fun fingerprint(size:Long,time:Long,read:(Long,ByteArray)->Unit):String {
    val digest=MessageDigest.getInstance("SHA-256")
    fun number(n:Long)=digest.update(java.nio.ByteBuffer.allocate(8).putLong(n).array())
    number(size)
    val buf=ByteArray(MIB)
    for(at in longArrayOf(0,(size-MIB)/2,size-MIB)) {
        read(at,buf)
        digest.update(buf)
    }
    number(time)
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun packRows(rows:List<Item>,index:Int,limit:Int,count:Int=256,late:Boolean=false):List<Item> {
    var left=minOf(8*MIB,limit).toLong()
    val result=rows.subList(index,rows.size).asSequence().take(count.coerceAtMost(256)).takeWhile {
        if(it.kind=="app" || it.note.isNotEmpty() || it.size !in 0L..MIB.toLong() || (it.sha256.isEmpty() && !late)) false
        else { left-=it.size; left>=0 }
    }.toList()
    return if(result.size<2) emptyList() else result
}
internal fun List<Item>.slices()=map { Slice(it.id,it.size) }

internal val shaPattern=Regex("[a-f0-9]{64}")
internal fun ByteArray.blockSha(at:Int=0,length:Int=size):String {
    val md=MessageDigest.getInstance("SHA-256")
    md.update(this,at,length)
    val digits="0123456789abcdef"
    return buildString {
        for(b in md.digest()) {
            append(digits[(b.toInt() and 255) shr 4])
            append(digits[b.toInt() and 15])
        }
    }
}

internal fun Item.metadataMark(length:Long,stamp:String="")=listOf(sources.first(),name,folder,length,time,stamp)
    .joinToString("\u0000").toByteArray().blockSha()

internal fun Message.checkedPack(rows:List<Item>,index:Int,limit:Int,late:Boolean=false):List<Item> {
    require(finalPart && pack.size in 2..256)
    val batch=packRows(rows,index,limit,pack.size,late)
    require(batch.size==pack.size && total==batch.sumOf { it.size })
    return batch.zip(pack) { row,s ->
        require(row.id==s.id && row.size==s.size)
        if(late) {
            require(s.sha.matches(shaPattern) && (row.sha256.isEmpty() || row.sha256==s.sha))
            row.copy(sha256=s.sha)
        } else {
            require(s.sha.isEmpty())
            row
        }
    }
}

internal class HashReply(ids:List<String>) {
    private val left=ids.toMutableSet()
    val values=mutableMapOf<String,String>()
    val signal=kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    fun add(batch:Map<String,String>,late:Boolean=true) {
        require(if(late) batch.size<=200 else batch.size==left.size)
        require(batch.isNotEmpty())
        require(batch.all { (id,sha) -> id in left && sha.matches(shaPattern) })
        left-=batch.keys
        values+=batch
        signal.trySend(Unit)
    }
    suspend fun await():Map<String,String> {
        while(left.isNotEmpty()) withTimeoutOrNull(300000) { signal.receive() } ?: error("özet")
        return values
    }
}

/** Bu boya kadar kendi hattımızın kurulması beklenmez (bayt). */
internal const val SMALL=20_000_000L
