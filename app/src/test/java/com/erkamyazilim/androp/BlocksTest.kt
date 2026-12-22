package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test
import java.io.*

class BlocksTest {
    @Test fun readsEveryByteOnceWithoutReopening() {
        for(size in listOf(0,1,99,100,101,1000)) {
            val all=ByteArray(size) { it.toByte() }; var opened=0
            // Her seferinde az bayt veren kaynak.
            val r=BlockReader { opened++; object:FilterInputStream(all.inputStream()) { override fun read(b:ByteArray,o:Int,n:Int)=super.read(b,o,minOf(n,7)) } }
            val out=ByteArrayOutputStream(); var last=false; var step=100
            while(!last) { val (b,end)=r.read("a",out.size().toLong(),step); assertTrue(b.isNotEmpty() || size==0); out.write(b); last=end; step+=30 }
            assertArrayEquals(all,out.toByteArray()); assertEquals(1,opened)
        }
    }
    @Test fun jumpsWhenAskedAgain() {
        val all=ByteArray(500) { it.toByte() }; val r=BlockReader { all.inputStream() }
        r.read("a",0,100); assertArrayEquals(all.copyOfRange(50,150),r.read("a",50,100).first); assertTrue(r.read("a",400,100).second)
    }
    @Test fun blockFollowsSpeed() {
        assertEquals(8388608,nextBlock(BLOCK,100,MAX_BLOCK)); assertEquals(MAX_BLOCK,nextBlock(MAX_BLOCK,100,MAX_BLOCK))
        assertEquals(BLOCK,nextBlock(BLOCK,1500,MAX_BLOCK)); assertEquals(1048576,nextBlock(1048576,9000,MAX_BLOCK))
        assertEquals(BLOCK,blockLimit(20_000_000)); assertEquals(MAX_BLOCK,blockLimit(512_000_000))
    }
    @Test fun proofBelongsToOneLink() {
        val key=newKey(); val link=byteArrayOf(1,2,3); val p=proof(key,link,"abcdefgh")
        assertTrue(proven(key,link,"abcdefgh",p))
        assertFalse(proven(key,byteArrayOf(1,2,4),"abcdefgh",p)); assertFalse(proven(key,link,"baskabir",p)); assertFalse(proven(newKey(),link,"abcdefgh",p))
        assertFalse(proven("",link,"abcdefgh","")); assertFalse(proven(key,ByteArray(0),"abcdefgh",""))
    }
    @Test fun recognisesFullStorage() {
        assertTrue(outOfSpace(IOException("write failed",Exception("write failed: ENOSPC (No space left on device)")))); assertFalse(outOfSpace(IOException("EPIPE"))); assertFalse(outOfSpace(null))
    }
    @Test fun deadConnectionCannotKeepWriting() {
        val parts=UploadParts<StringBuilder>(); val pipe=PipedInputStream(65536); val feed=PipedOutputStream(pipe)
        fun out(b:StringBuilder,at:Long)=object:OutputStream() { init { b.setLength(at.toInt()) }; override fun write(c:Int) { b.append(c.toChar()) } }
        var failure:Throwable?=null
        val old=Thread { try { parts.fill("k",0,10,pipe,{ StringBuilder() },::out) { } } catch(e:Throwable) { failure=e } }.apply { start() }
        feed.write("abc".toByteArray()); feed.flush(); Thread.sleep(300)
        assertEquals(3L,parts.have("k"))
        feed.write("XYZ".toByteArray()); feed.flush(); old.join(3000)
        assertTrue(failure is StalePart)
        assertEquals("abcdefghij",parts.fill("k",3,10,"defghij".byteInputStream(),{ error("yeni") },::out) { }.toString())
    }
    @Test fun oldVersionsUnderstandNewMessages() {
        val m=codec.decodeFromString<Message>("""{"type":"hello","deviceId":"abcdefgh"}"""); assertEquals(0,m.block); assertEquals("",m.proof)
        val t=codec.decodeFromString<Settings>("""{"id":"abcdefgh","trusted":{"x":{"name":"A"}}}"""); assertEquals("",t.trusted["x"]!!.key)
    }
}
