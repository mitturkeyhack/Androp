package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class FirstConnectionTest {
    private val f=FirstConnection(0)

    @Test fun retry() {
        assertTrue(f.begin("a",0))
        assertFalse(f.begin("b",1,true))
        assertEquals(600L,f.fail(1,"hata",false))
        assertTrue(f.begin("a",601))
        assertEquals(1200L,f.fail(2,"hata",false))
    }
    @Test fun freshEndpoint() {
        f.begin("a",0)
        f.fail(1,"hata",false)
        assertFalse(f.begin("a",10,true))
        assertTrue(f.begin("b",11,true))
    }
    @Test fun deadlineOnce() {
        assertFalse(f.begin("a",25000))
        assertFalse(f.expire(24999))
        assertTrue(f.expire(25000))
        assertFalse(f.expire(25001))
    }
    @Test fun cancel() {
        f.begin("a",0)
        f.stop()
        assertNull(f.fail(1,"hata",false))
        assertFalse(f.begin("b",10,true))
    }
    @Test fun oneSender() {
        assertTrue(f.receives("b","a"))
        assertFalse(FirstConnection(0).receives("a","b"))
    }
    @Test fun staleFailure() {
        f.begin("a",0)
        f.fail(1,"ilk",false)
        f.begin("a",600)
        assertNull(f.fail(1,"geç",false))
        assertFalse(f.waiting)
        assertEquals("ilk",f.error)
    }
    @Test fun rejectionLimit() {
        repeat(3) {
            assertTrue(f.begin("a",it*2000L))
            assertEquals(it==2,f.fail(it+1,"ret",true)==0L)
        }
        assertFalse(f.begin("a",7000))
    }
}
