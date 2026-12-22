package com.erkamyazilim.androp

import java.io.*
import java.util.concurrent.ConcurrentHashMap

/** Tarayıcı ile telefonun bildiği konum uyuşmuyor; tarayıcı konumu yeniden sorar. */
class StalePart:IOException("Aktarım konumu değişti")

/** Yarım kalan yüklemeleri tutar. [T] dosyanın telefondaki yeridir. */
class UploadParts<T:Any> {
    private class Part<T>(val target:T) { var size=0L; var turn=0 }
    private val parts=ConcurrentHashMap<String,Part<T>>()
    /** Telefonda güvenle duran bayt sayısı. Eski, ölmüş bağlantının yazmayı sürdürmesini de keser. */
    fun have(key:String):Long { val p=parts[key] ?: return 0; synchronized(p) { p.turn++; return p.size } }
    fun fill(key:String,at:Long,total:Long,input:InputStream,create:()->T,open:(T,Long)->OutputStream,drop:(T)->Unit):T {
        var part=parts[key]
        if(at==0L && part!=null) { synchronized(part) { part!!.turn++ }; parts.remove(key,part); drop(part.target); part=null }
        if(part==null) {
            if(at!=0L) throw StalePart()
            part=Part(create())
            if(key.isNotEmpty()) parts[key]=part
        }
        val p=part
        val mine=synchronized(p) { if(p.size!=at) throw StalePart(); ++p.turn }
        try {
            synchronized(p) { if(p.turn!=mine) throw StalePart(); open(p.target,at) }.use { out ->
                val buf=ByteArray(262144)
                var left=total-at
                while(left>0) {
                    val n=input.read(buf,0,minOf(left,buf.size.toLong()).toInt())
                    if(n<0) throw EOFException()
                    synchronized(p) { if(p.turn!=mine) throw StalePart(); out.write(buf,0,n); p.size+=n }
                    left-=n
                }
            }
        } catch(e:Exception) {
            val dead=synchronized(p) { p.turn==mine && p.size==0L }
            if(key.isEmpty() || dead) { parts.remove(key,p); drop(p.target) }
            throw e
        }
        parts.remove(key,p)
        return p.target
    }
    fun clear(drop:(T)->Unit) { parts.keys.toList().forEach { k -> parts.remove(k)?.let { p -> synchronized(p) { p.turn++ }; drop(p.target) } } }
}
