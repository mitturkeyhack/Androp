package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.shortName
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class PackTest {
    private val row=Item("a",MIB.toLong(),"file",sha256="a".repeat(64))
    @Test fun shortNames() {
        val nfd="g\u0306".repeat(70)
        assertEquals("ğ".repeat(70)+".jpg",shortName("$nfd.jpg"))
        assertEquals("🌊".repeat(49)+".txt",shortName("🌊".repeat(60)+".txt"))
        assertEquals("界".repeat(65)+".jpg",shortName("界".repeat(90)+".jpg"))
        val pdf="a".repeat(120)+".pdf"
        assertEquals(pdf,shortName(pdf))
        assertEquals("baş",shortName("baş. son",6))
        for(n in 254..256) assertEquals("a".repeat(minOf(n,255)),shortName("a".repeat(n),255))
    }
    @Test fun partNames() {
        assertEquals("foto_gpj.exe",partName("foto\u202Egpj.exe"))
        assertEquals("şiir.txt",partName("s\u0327iir.txt"))
        val name="g\u0306 بَ 🌊 & +, (2).txt"
        assertEquals("ğ"+name.drop(2),partName("..$name. "))
        assertEquals("a_________",partName("a\\:*?\"<>|\u0001"))
        assertEquals("ğ"+name.drop(2)+"/"+"界".repeat(66),folderPath("../.$name/"+"界".repeat(90)))

        assertEquals("çığ (1).jpg",partName("../alt/çığ (1).jpg"))
        assertEquals("a".repeat(120)+".txt",partName("a".repeat(120)+".txt"))
        for(name in listOf("",".","..","alt/..","...","   ")) assertTrue(runCatching { partName(name) }.isFailure)
    }
    @Test fun sameNames() {
        fun at(name:String,folder:String="")=row.copy(name=name,folder=folder)
        assertEquals(setOf(0,2,3,5),twins(listOf(at("a.jpg","Okul"),at("a.jpg"),at("A.JPG","Okul"),at("x:y"),at("b.jpg","Okul"),at("x_y"))))
        assertTrue(twins(listOf(at("a"),at("b"))).isEmpty())
    }
    @Test fun limits() {
        val rows=List(300) { row.copy(id="$it") }
        assertEquals(8,packRows(rows,0,MAX_BLOCK).size)
        assertEquals(rows.subList(2,5),packRows(rows,2,3*MIB))
        assertEquals(256,packRows(rows.map { it.copy(size=0) },0,BLOCK).size)
        for(stop in listOf(row.copy(kind="app"),row.copy(note="x"),row.copy(size=MIB+1L))) {
            assertTrue(packRows(listOf(row,stop,row),0,BLOCK).isEmpty())
        }
        assertNotEquals(rows.take(2).slices(),rows.take(2).reversed().slices())
    }
    @Test fun validate() {
        val rows=listOf(row.copy(size=0),row.copy(id="b"))
        val msg=Message("fileMeta",total=row.size,finalPart=true,pack=rows.slices())
        assertEquals(rows,msg.checkedPack(rows,0,BLOCK))
        for(bad in listOf(msg.copy(total=0),msg.copy(finalPart=false),msg.copy(pack=msg.pack.reversed()),
            msg.copy(pack=listOf(msg.pack.first(),Slice("b",0))))) {
            assertTrue(runCatching { bad.checkedPack(rows,0,BLOCK) }.isFailure)
        }
    }
    @Test fun compatibility() {
        val old=codec.decodeFromString<Message>("""{"type":"hello"}""")
        assertEquals(0,old.level)
        assertEquals("""{"type":"hello"}""",codec.encodeToString(old))
        val msg=Message("fileMeta",pack=listOf(Slice("a",0),Slice("b",1)))
        assertEquals(msg,codec.decodeFromString<Message>(codec.encodeToString(msg)))
    }
    @Test fun samples() {
        val offsets=mutableListOf<Long>()
        val mark=fingerprint(100L*MIB,1) { at,_ -> offsets.add(at) }
        assertEquals(listOf(0L,99L*MIB/2,99L*MIB),offsets)
        assertNotEquals(mark,fingerprint(100L*MIB,2) { _,_ -> })
        assertEquals(row.sha256,row.copy(mark=mark).checkpoint)
        assertEquals("m:$mark",row.copy(sha256="",mark=mark).checkpoint)
    }
    /** Seçimden sonra biri değişirse sağlam dosyalar tek tek değil, yine tek pakette gider. */
    @org.junit.Test fun changedFileDoesNotBreakTheRest() {
        val rows=(0 until 20).map { Item("$it",100L+it,"file",sources=listOf("$it")) }; var opened=0
        fun open(bad:Int)={ path:String -> opened++; java.io.ByteArrayInputStream(ByteArray(100+path.toInt()+if(path.toInt()==bad) 1 else 0) { path.toByte() }) as java.io.InputStream }
        combine(rows,open(-1))!!.let { (r,b) -> org.junit.Assert.assertEquals(rows,r); org.junit.Assert.assertEquals(rows.sumOf { it.size }.toInt(),b.size) }
        opened=0
        combine(rows,open(15))!!.let { (r,b) -> org.junit.Assert.assertEquals(rows.take(15),r); org.junit.Assert.assertEquals(rows.take(15).sumOf { it.size }.toInt(),b.size); org.junit.Assert.assertEquals(14.toByte(),b.last()) }
        org.junit.Assert.assertEquals(16,opened)
        org.junit.Assert.assertNull(combine(rows,open(0))); org.junit.Assert.assertNull(combine(rows,open(1)))
    }
}
