package com.erkamyazilim.androp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import kotlin.concurrent.thread

class GatherTest {
    private val data=ByteArray(3_000_001) { (it*31).toByte() }

    /** Sahadaki kilitlenme: boy iletisi, gövdenin tamamı okunmadan gelemez. */
    @Test(timeout=10000) fun metaBehindBody() = runBlocking {
        val out=PipedOutputStream(); val input=PipedInputStream(out,65536)
        var size=-1
        thread { out.write(data); size=data.size; out.close() }
        assertArrayEquals(data,gather(input,MAX_BLOCK,{ size }) { while(size<0) Thread.sleep(1) })
    }
    @Test fun metaFirstOrMiddle() = runBlocking {
        assertArrayEquals(data,gather(ByteArrayInputStream(data),MAX_BLOCK,{ data.size }) { fail() })
        var asked=0
        assertArrayEquals(data,gather(ByteArrayInputStream(data),MAX_BLOCK,{ if(++asked>20) data.size else -1 }) {})
        assertEquals(0,gather(ByteArrayInputStream(ByteArray(0)),MAX_BLOCK,{ 0 }) {}.size)
    }
    @Test fun wrongSize() = runBlocking {
        for(n in listOf(data.size-1,data.size+1)) for(late in listOf(false,true)) {
            var asked=0
            assertTrue(runCatching { gather(ByteArrayInputStream(data),MAX_BLOCK,{ if(late && ++asked<9) -1 else n }) {} }.isFailure)
        }
        assertTrue(runCatching { gather(ByteArrayInputStream(data),1_000_000,{ -1 }) {} }.isFailure)
    }
}
