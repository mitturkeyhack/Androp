package com.erkamyazilim.androp

import java.io.*
import java.nio.*
import java.util.*
import java.util.zip.CRC32

/** Zip'e girecek dosya. [size] gerçek boyuttur; toplam boyut önceden bilinsin diye kesin olmalı. */
class ZipEntryPlan(val index:Int,val name:String,val size:Long,val time:Long)

/**
 * Sıkıştırmadan, akıtarak zip yazar. Fotoğraf ve video zaten sıkışık olduğu için zaman kaybettirmez;
 * toplam boyutu baştan hesaplayabildiğimizden tarayıcı gerçek ilerlemeyi gösterir.
 */
class WebZip(entries:List<ZipEntryPlan>) {
    private class Row(val plan:ZipEntryPlan,val name:ByteArray)
    private val rows:List<Row>
    val length:Long
    init {
        val used=HashSet<String>()
        rows=entries.map { e ->
            var name=e.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"),"_").ifBlank { "dosya" }
            val stem=name.substringBeforeLast('.',name); val end=name.removePrefix(stem)
            var n=2
            while(!used.add(name.lowercase(Locale.ROOT))) name="$stem ($n)$end".also { n++ }
            Row(e,name.toByteArray())
        }
        length=rows.sumOf { 30L+it.name.size+packed(it.plan.size)+16+46+it.name.size }+22
        require(rows.size<65535 && length<0xFFFFFFFFL)
    }
    private fun packed(size:Long)=size+5*maxOf(1,(size+BLOCK_MAX-1)/BLOCK_MAX)
    private fun bytes(n:Int,f:ByteBuffer.()->Unit)=ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(f).array()
    private fun dos(time:Long):Int {
        val c=Calendar.getInstance().apply { timeInMillis=time }
        val y=c[Calendar.YEAR]
        if(y !in 1980..2107) return 0x00210000
        return (y-1980 shl 25) or (c[Calendar.MONTH]+1 shl 21) or (c[Calendar.DAY_OF_MONTH] shl 16) or
            (c[Calendar.HOUR_OF_DAY] shl 11) or (c[Calendar.MINUTE] shl 5) or c[Calendar.SECOND]/2
    }
    fun write(out:OutputStream,open:(Int)->InputStream) {
        var at=0L
        val central=ByteArrayOutputStream()
        val buf=ByteArray(BLOCK_MAX)
        rows.forEach { row ->
            val e=row.plan; val size=e.size.toInt(); val zip=packed(e.size).toInt(); val time=dos(e.time)
            out.write(bytes(30) { putInt(0x04034b50); putShort(20); putShort(0x0808); putShort(8); putInt(time); putInt(0); putInt(0); putInt(0); putShort(row.name.size.toShort()); putShort(0) })
            out.write(row.name)
            val crc=CRC32()
            var left=e.size
            open(e.index).use { input ->
                do {
                    val n=minOf(left,BLOCK_MAX.toLong()).toInt()
                    var got=0
                    while(got<n) { val r=input.read(buf,got,n-got); if(r<0) throw EOFException(e.name); got+=r }
                    left-=n
                    crc.update(buf,0,n)
                    out.write(bytes(5) { put(if(left==0L) 1 else 0); putShort(n.toShort()); putShort(n.inv().toShort()) })
                    out.write(buf,0,n)
                } while(left>0)
            }
            val sum=crc.value.toInt()
            out.write(bytes(16) { putInt(0x08074b50); putInt(sum); putInt(zip); putInt(size) })
            central.write(bytes(46) { putInt(0x02014b50); putShort(20); putShort(20); putShort(0x0808); putShort(8); putInt(time); putInt(sum); putInt(zip); putInt(size)
                putShort(row.name.size.toShort()); putShort(0); putShort(0); putShort(0); putShort(0); putInt(0); putInt(at.toInt()) })
            central.write(row.name)
            at+=30+row.name.size+zip+16
        }
        out.write(central.toByteArray())
        out.write(bytes(22) { putInt(0x06054b50); putInt(0); putShort(rows.size.toShort()); putShort(rows.size.toShort()); putInt(central.size()); putInt(at.toInt()); putShort(0) })
    }
    private companion object { const val BLOCK_MAX=65535 }
}
