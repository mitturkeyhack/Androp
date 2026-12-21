package com.erkamyazilim.androp

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class RadarTest {
    private val turn=(2*PI).toFloat()

    @Test fun weaveLoopsWithoutSeam() = repeat(96) { i ->
        assertTrue((weave(i,0f)-weave(i,turn)).getDistance()<.05f)
        for(k in 0..40) assertTrue(weave(i,turn*k/40).getDistance() in 55f..145f)
    }
    @Test fun dropsSpiralIntoTheIcon() = repeat(DROPS) { j ->
        val first=drop(j,0f,0f)
        assertEquals(58f,first.getDistance(),.1f)
        assertTrue(drop(j,1f,0f).getDistance()<.01f)
        // Yarı yolda yön değişmiş olmalı: düz çizgi değil, kıvrım.
        val mid=drop(j,.45f,0f)
        val cross=(first.x*mid.y-first.y*mid.x)/(first.getDistance()*mid.getDistance())
        assertTrue(abs(cross)>.4f)
        for(k in 1..50) assertTrue(drop(j,k/50f,0f).getDistance()<=drop(j,(k-1)/50f,0f).getDistance()+.001f)
    }
    @Test fun curlPullsNearPointsOnly() {
        val near=Offset(40f,0f)
        val pulled=curl(near,Offset.Zero,1f)
        assertTrue(pulled.getDistance()<near.getDistance() && pulled.y>5f)
        assertEquals(Offset(80f,0f),curl(Offset(80f,0f),Offset.Zero,1f))
        assertEquals(near,curl(near,Offset.Zero,0f))
    }
    @Test fun devicesNeverOverlapOrLeaveTheScene() {
        for(k in 0..60) {
            val a=turn*k/60
            val spots=slots.mapIndexed { i,s -> s+drift(i,a) }
            // Her cihaz: 27 yarıçaplı daire + altında en çok 104×22'lik ad.
            val boxes=spots.flatMap { listOf(floatArrayOf(it.x-27,it.y-27,it.x+27,it.y+27),floatArrayOf(it.x-52,it.y+29,it.x+52,it.y+51)) }
            boxes.forEachIndexed { i,p ->
                assertTrue(p[0]>=-165 && p[1]>=-165 && p[2]<=165 && p[3]<=165)
                boxes.forEachIndexed { j,q -> if(i/2!=j/2) assertFalse("$i-$j",p[0]<q[2] && q[0]<p[2] && p[1]<q[3] && q[1]<p[3]) }
            }
            spots.forEach { assertTrue(it.getDistance()>37+27) }
        }
    }
    @Test fun slotsStayFreeWhileLeaving() {
        assertEquals(0,freeSlot(emptyList(),emptyList()))
        assertEquals(2,freeSlot(listOf(0),listOf(1)))
        assertEquals(1,freeSlot(listOf(0,2,3,4,5),listOf(1)))
    }
}
