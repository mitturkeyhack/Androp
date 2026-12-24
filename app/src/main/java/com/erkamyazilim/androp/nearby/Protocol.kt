package com.erkamyazilim.androp

import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import java.util.UUID

val codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }
fun uuid() = UUID.randomUUID().toString()
val kinds = listOf("app","image","video","file")

@Serializable
data class Item(
    val name:String, val size:Long, val kind:String, val id:String = uuid(),
    val pkg:String="", val versionCode:Long=0, val versionName:String="",
    val apkParts:List<String> = emptyList(),
    @Transient val sources:List<String> = emptyList(), val sha256:String="",
    // Eski sürümler bu iki alanı yok sayar: metin .txt dosyası, klasör düz dosya listesi olarak iner.
    val folder:String="", val note:String="",
    /** Dosyanın özgün tarihi (ms); bilinmiyorsa 0. */
    val time:Long=0,val mark:String=""
) {
    val parts get() = apkParts.ifEmpty { listOf(name) }
}

@Serializable
data class Slice(val id:String="",val size:Long=0,val sha:String="")

@Serializable
data class Message(
    val type:String, val transferId:String="", val name:String="", val color:Int=0,
    val deviceId:String="", val packages:List<String> = emptyList(),
    val pkg:Map<String,Long> = emptyMap(), val items:List<Item> = emptyList(),
    val total:Long=0, val payloadId:Long=0, val itemId:String="", val partName:String="",
    val part:Int=0,val offset:Long=0,val finalPart:Boolean=false,val paused:Boolean=false,val skip:List<String> = emptyList(),val completed:List<String> = emptyList(),
    /** Alabildiği en büyük parça; 0 ise eski sürüm. */
    val block:Int=0,
    /** Güven kanıtı ve güvenilince verilen anahtar. */
    val proof:String="",val key:String="",val level:Int=0,val sha:String="",
    val net:Int=0,val addresses:List<Lan> = emptyList(),val network:String="",val password:String="",
    val port:Int=0,val secret:String="",val band:Int=0,
    val hashes:Map<String,String> = emptyMap(),val pack:List<Slice> = emptyList()
)

data class Peer(val endpoint:String,val name:String,val color:Int,val id:String,val sort:String="phone")
enum class Stage { Home, Pick, Waiting, Offer, Active, Lost, Done }
data class State(
    val stage:Stage=Stage.Home, val peer:Peer?=null, val peers:List<Peer> = emptyList(),
    val items:List<Item> = emptyList(), val versions:Map<String,Long> = emptyMap(),
    val incoming:Boolean=false, val bytes:Long=0, val safe:Long=0, val speed:Double=0.0,
    val paused:Boolean=false,val hot:Boolean=false,val preparing:Boolean=false,val skipped:List<Item> = emptyList(),val seconds:Long=0, val attempt:Int=0, val connected:Boolean=false,
    /** Yer bittiği için beklemede. */
    val full:Boolean=false,
    /** Karşı cihaz, güvenilen cihaz olduğunu kanıtladı. */
    val verified:Boolean=false, val sessionBytes:Long?=null,val code:String=""
) {
    val total get()=items.sumOf { it.size }
    val progress get()=if(stage==Stage.Done) 1f else (bytes.toFloat()/total.coerceAtLeast(1)).coerceIn(0f,1f)
}

// Nearby BYTES is limited to 32 KiB. Small messages stay plain JSON.
// Large manifests use numbered envelopes so delivery order is immaterial.
@Serializable
data class Chunk(val type:String,val id:String,val index:Int,val count:Int,val data:String)

class Fragments {
    private var id=""
    private var parts=arrayOfNulls<ByteArray>(0)
    private var received=0
    fun clear() {
        parts=arrayOfNulls(0)
        id=""
        received=0
    }
    fun add(chunk:Chunk,bytes:ByteArray):ByteArray? {
        require(chunk.count in 1..512 && chunk.index in 0 until chunk.count && bytes.size<=22000)
        if(parts.isEmpty()) {
            id=chunk.id
            parts=arrayOfNulls(chunk.count)
        }
        require(id==chunk.id && parts.size==chunk.count)
        if(parts[chunk.index]==null) received++
        parts[chunk.index]=bytes
        if(received!=parts.size) return null
        val stream=java.io.ByteArrayOutputStream()
        parts.forEach { stream.write(requireNotNull(it)) }
        clear()
        return stream.toByteArray()
    }
}

@Serializable
data class Lan(val ip:String,val prefix:Int,val hotspot:Boolean=false) {
    private fun number():Int? {
        val parts=ip.split('.')
        if(parts.size!=4 || prefix !in 1..32) return null
        var n=0
        for(p in parts) {
            val b=p.toIntOrNull() ?: return null
            if(b !in 0..255 || p!=b.toString()) return null
            n=(n shl 8) or b
        }
        return n.takeIf { n ushr 24==10 || n ushr 20==0xac1 || n ushr 16==0xc0a8 }
    }
    /** Nearby'nin Direct ağında yalnızca bağlantı-yerel IPv6 bulunur. */
    val six get()=ip.startsWith("fe80:")
    fun shares(other:Lan):Boolean {
        if(six || other.six) return six && other.six && ip!=other.ip
        val a=number() ?: return false
        val b=other.number() ?: return false
        return a!=b && (a xor b).countLeadingZeroBits()>=maxOf(prefix,other.prefix)
    }
}

internal fun common(receiver:List<Lan>,sender:List<Lan>)=
    receiver.flatMap { r -> sender.filter(r::shares).map { r to it } }
        .maxByOrNull { (r,s) -> r.hotspot || s.hotspot }
