package com.erkamyazilim.androp

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class PackTest {
    private val row=Item("a",MIB.toLong(),"file",sha256="a".repeat(64))
    @Test fun partNames() {
        assertEquals("çığ _1_.jpg",partName("../alt/çığ (1).jpg"))
        assertEquals("a".repeat(96)+".txt",partName("a".repeat(120)+".txt"))
        for(name in listOf("",".","..","alt/..","   ")) assertTrue(runCatching { partName(name) }.isFailure)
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
}
