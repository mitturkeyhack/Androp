package com.erkamyazilim.androp

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PipelineTest {
    @Test fun keyedRead()=runBlocking {
        val reader=ReadAhead(this) { it.byteInputStream() }
        suspend fun read(path:String,pos:Long,n:Int,limit:Int=4)=reader.take(path,pos,n,limit) {}.first.decodeToString()
        assertEquals("ab",read("abcdefgh",0,2))
        assertEquals("cd",read("abcdefgh",2,4))
        assertEquals("EFGH",read("ABCDEFGH",4,4))
        assertEquals("abc",read("abcdefgh",0,3))
        assertEquals("bcd",read("abcdefgh",1,3))
        assertEquals("e",read("abcdefgh",4,3,1))
        reader.close()
    }
    @Test fun drainAfterCancellation()=runBlocking {
        val queue=WriteQueue(this)
        val gate=CompletableDeferred<Unit>()
        val written=Written(0)
        val events=mutableListOf<Long>()
        queue.add { gate.await(); written.append(0,byteArrayOf(1,2)) }
        queue.add { written.append(2,byteArrayOf(3)); written.flush(true) { events.add(it) } }
        val waiter=launch { queue.drain() }
        yield(); waiter.cancelAndJoin()
        assertEquals(0L,written.at)
        gate.complete(Unit); queue.drain()
        assertEquals(listOf(3L),events)
        assertEquals(sha(byteArrayOf(1,2,3).inputStream()),written.hash())
    }
    @Test fun checkpointRetriesOnlyAfterSync() {
        val w=Written(9)
        val chunk=ByteArray(1024*1024)
        repeat(31) { w.append(w.at,chunk); w.flush(false) { fail() } }
        assertTrue(runCatching { w.append(0,chunk) }.isFailure)
        w.append(w.at,chunk)
        assertTrue(runCatching { w.flush(false) { error("disk") } }.isFailure)
        var saved=0L
        w.flush(false) { saved=it }
        assertEquals(9L+32*chunk.size,saved)
        w.append(saved,chunk); w.rewind(saved)
        assertEquals(saved,w.at)
        w.flush(true) { fail() }
        assertNull(w.hash())
    }
}
