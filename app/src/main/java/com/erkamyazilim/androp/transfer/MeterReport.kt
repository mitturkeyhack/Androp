package com.erkamyazilim.androp

import java.util.Locale

private const val UNKNOWN_VALUE="bilinmiyor"

internal class Traffic {
    private val previous=mutableMapOf<String,Long>()
    val bytes=mutableMapOf<String,Long>()
    private var first=true
    /** İlk ölçüm tabandır; sonradan doğan arayüzün bütün trafiği bu aktarıma aittir. */
    fun sample(values:Map<String,Long>) {
        for((name,value) in values) {
            if(value<0) continue
            val old=previous.put(name,value) ?: if(first) continue else 0L
            if(value>=old) bytes[name]=(bytes[name] ?: 0L)+value-old
        }
        first=false
    }
    fun route():String {
        val total=bytes.values.sum()
        val top=bytes.maxByOrNull { it.value }?.key ?: return UNKNOWN_VALUE
        if(total<=0) return UNKNOWN_VALUE
        val kind=when {
            top.startsWith("p2p")->" Wi-Fi Direct"
            top=="swlan0" || top=="ap0"->" hotspot"
            top=="wlan0"->" Wi-Fi"
            else->""
        }
        return "$top$kind %${bytes.getValue(top)*100/total}"
    }
}

internal fun band(mhz:Int)=when(mhz) {
    in 2400..2500->"2,4 GHz"
    in 4900..5924->"5 GHz"
    in 5925..7125->"6 GHz"
    in 58320..70200->"60 GHz"
    else->UNKNOWN_VALUE
}

internal class Measurement {
    val traffic=Traffic()
    var incoming=false
    var cable=false
    var total=0L
    var bytes=0L
    var duration=0L
    var prepare:Long?=null
    var read=0L
    var wire=0L
    var write=0L
    var verify=0L
    var count=0
    var last=0L
    var wifi:Int?=null
    var speed:Int?=null
    @Volatile var direct:Int?=null
    var quality:String?=null
    var changed=0L
    var connection=UNKNOWN_VALUE
    var broke=""
    var path=""
    val trace=java.util.Collections.synchronizedList(ArrayList<String>())

    fun report(phone:String,version:String)=buildString {
        fun number(n:Double)=String.format(Locale.forLanguageTag("tr"),"%.2f",n)
        fun frequency(f:Int?)=f?.let { "$it MHz (${band(it)})" } ?: UNKNOWN_VALUE
        fun ms(n:Long?)=n?.let { "$it ms" } ?: UNKNOWN_VALUE
        appendLine("$phone · Androp $version · ${if(incoming) "Alan" else "Gönderen"}")
        appendLine("Ortalama "+if(duration>0) "${number(bytes/1000.0/duration)} MB/s" else UNKNOWN_VALUE)
        appendLine("Yol "+(if(cable) "kablo" else traffic.route())+if(path.isEmpty()) "" else " · $path")
        appendLine("Bağlanma $connection")
        if(broke.isNotEmpty()) { appendLine("KOPTU: $broke") }
        appendLine("Dosya ${number(total/1e6)} MB · ${ms(duration)}")
        if(bytes!=total) appendLine("Bu oturum ${number(bytes/1e6)} MB")
        if(!cable) {
            if(traffic.bytes.isNotEmpty()) appendLine(traffic.bytes.entries.joinToString { "${it.key} ${it.value} B" })
            appendLine("Wi-Fi ${frequency(wifi)} · ${speed?.let { "$it Mb/s" } ?: UNKNOWN_VALUE}")
            appendLine("Wi-Fi Direct ${frequency(direct)}")
            appendLine("Nearby "+(quality?.let { "$it (başlangıca göre ${ms(changed)})" } ?: UNKNOWN_VALUE))
        }
        appendLine("Hazırlık ${ms(prepare)} · Okuma ${ms(read.takeUnless { incoming })}")
        appendLine("Tel ${ms(wire.takeUnless { incoming })} · Yazma ${ms(write.takeIf { incoming })} · Doğrulama ${ms(verify.takeIf { incoming })}")
        append("Parça $count · Son ${if(count>0) "$last B" else UNKNOWN_VALUE}")
        if(trace.isNotEmpty()) { append("\nSon anlar: "+synchronized(trace) { trace.takeLast(5).joinToString(" | ") }) }
    }
}
