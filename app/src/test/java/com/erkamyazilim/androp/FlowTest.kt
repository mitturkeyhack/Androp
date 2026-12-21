package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class FlowTest {
    @Test fun loopIsSeamlessAndInsideBounds() = repeat(82) { i ->
        val (a,ya)=particle(i,0f); val (b,yb)=particle(i,4f)
        assertEquals(a,b,.001f); assertEquals(ya,yb,.05f)
        for(k in 0..40) particle(i,k/10f).let { (u,y) -> assertTrue(u in 0f..1f && y in -20f..20f) }
    }
    @Test fun fasterTransferFlowsFaster() {
        assertEquals(.5f,flowTempo(0.0),.001f)
        assertTrue(flowTempo(3e5)<flowTempo(1e7))
        assertEquals(2.5f,flowTempo(1e9),.001f)
    }
}
