package com.erkamyazilim.androp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LateHashTest {
    private val row=Item("a",1,"file",sources=listOf("source"))
    private val hash=byteArrayOf(1).blockSha()

    @Test fun metadata()=runBlocking {
        val rows=listOf(row,row.copy(name="b"),row.copy(folder="c"),row.copy(time=1),row.copy(sources=listOf("other")))
        val ready=prepareFast(rows,{}, { 2L }) { error("read") }
        assertEquals(rows.map { it.name },ready.map { it.name })
        assertTrue(ready.all { it.size==2L && it.sha256.isEmpty() && it.checkpoint=="m:"+it.mark })
        assertEquals(rows.size,ready.distinctBy { it.mark }.size)
        assertNotEquals(row.metadataMark(1),ready.first().mark)
    }

    @Test fun fallback()=runBlocking {
        val ready=prepareFast(listOf(row,row.copy(sources=listOf("gone"))),{}, { -1L }) {
            if(it=="gone") error("gone")
            byteArrayOf(1).inputStream()
        }
        assertEquals(hash,ready.single().sha256)
    }

    @Test fun slices() {
        val rows=listOf(row,row.copy(id="b"))
        val msg=Message("fileMeta",finalPart=true,total=2,pack=rows.map { Slice(it.id,1,hash) })
        assertTrue(runCatching { msg.checkedPack(rows,0,BLOCK) }.isFailure)
        assertEquals(rows.map { it.copy(sha256=hash) },msg.checkedPack(rows,0,BLOCK,true))
        assertTrue(runCatching { msg.copy(pack=rows.slices()).checkedPack(rows,0,BLOCK,true) }.isFailure)
    }

    @Test fun replies()=runBlocking {
        val reply=HashReply(listOf("a","b"))
        reply.add(mapOf("b" to hash))
        for(bad in listOf("b" to hash,"c" to hash,"a" to "bad"))
            assertTrue(runCatching { reply.add(mapOf(bad)) }.isFailure)
        reply.add(mapOf("a" to hash))
        assertEquals(2,reply.await().size)
    }
}
