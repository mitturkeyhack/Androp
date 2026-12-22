package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class SpinTest {
    @Test fun turnEndsExactlyWhereItStarted() {
        assertEquals(0f,spinAngle(0f),.001f); assertEquals(360f,spinAngle(1f),.001f)
        assertEquals(1f,spinSize(0f),.001f); assertEquals(1f,spinSize(1f),.001f)
        val all=(0..200).map { spinAngle(it/200f) }
        assertTrue(all.min() < -5f && all.max() in 361f..364f)
        // Açı değiştiği sürece oklar küçük olmalı.
        for(i in 20..180) assertEquals(.93f,spinSize(i/200f),.002f)
    }
    private fun starts(seconds:Int,busy:Boolean,active:Boolean=true):Int {
        val spin=Spin(); var n=0; var was=true
        repeat(seconds*60) { spin.step(1000/60f,active,busy); if(was && !spin.idle) n++; was=spin.idle }
        return n
    }
    @Test fun spinsAtIntervals() {
        assertEquals(5,starts(20,false))
        assertTrue(starts(20,true) in 8..10)
        assertEquals(0,starts(20,false,active=false))
    }
    @Test fun finishesTurnAfterTurningOff() {
        val spin=Spin()
        while(spin.idle) spin.step(16f,true,false)
        repeat(20) { spin.step(16f,true,false) }
        assertFalse(spin.idle)
        repeat(100) { spin.step(16f,false,false) }
        assertTrue(spin.idle)
    }
}
