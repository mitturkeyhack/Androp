package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class PhotoFlowTest {
    @Test fun particlesLeavePhoneAndReachBrowser() = repeat(24) { i ->
        val (x0,y0,u0)=photoParticle(i,0f)
        assertEquals(49f,x0,.01f); assertEquals(75f,y0,.01f); assertEquals(0f,u0,.001f)
        val (x1,_,u1)=photoParticle(i,.86f)
        assertEquals(1f,u1,.001f); assertTrue(x1 in 188f..292f)
        for(k in 0..50) photoParticle(i,k/50f).let { (x,y) -> assertTrue(x in 0f..320f && y in 0f..150f) }
    }
}
