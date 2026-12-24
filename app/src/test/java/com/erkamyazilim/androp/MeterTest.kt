package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class MeterTest {
    @Test fun lateInterface() {
        val t=Traffic()
        t.sample(mapOf("lo" to 100L,"rmnet0" to 10L))
        t.sample(mapOf("lo" to 105L,"rmnet0" to 25L,"p2p0" to 9000L))
        assertEquals("p2p0 Wi-Fi Direct %99",t.route())
        t.sample(mapOf("p2p0" to 9080L))
        assertEquals("p2p0 Wi-Fi Direct %99",t.route())
        assertEquals(mapOf("lo" to 5L,"rmnet0" to 15L,"p2p0" to 9080L),t.bytes)
    }
    @Test fun resetCounter() {
        val t=Traffic()
        for(n in listOf(500L,-1L,10L)) t.sample(mapOf("ap0" to n))
        assertEquals("bilinmiyor",t.route())
        t.sample(mapOf("ap0" to 30L))
        assertEquals("ap0 hotspot %100",t.route())
        assertEquals(20L,t.bytes["ap0"])
    }
    @Test fun bands() {
        assertEquals("2,4 GHz",band(2412))
        assertEquals("5 GHz",band(5180))
        assertEquals("6 GHz",band(5955))
        assertEquals("bilinmiyor",band(0))
    }
    @Test fun resumedCable() {
        val text=Measurement().apply {
            incoming=true; cable=true; total=8000000; bytes=3000000; duration=2000
            count=2; last=1000000; write=31
        }.report("Model","deneme")
        assertTrue(text.contains("Alan\nOrtalama 1,50 MB/s\nYol kablo\nBağlanma bilinmiyor\nDosya 8,00 MB · 2000 ms"))
        assertTrue(text.contains("Ortalama 1,50 MB/s\nYol kablo"))
        assertTrue(text.contains("Tel bilinmiyor · Yazma 31 ms"))
        assertTrue(text.endsWith("Parça 2 · Son 1000000 B"))
        assertFalse(text.contains("Nearby"))
    }
    @Test fun compactReport() {
        val text=Measurement().apply {
            connection="1,8 sn · 2. deneme · son hata: ret"
            repeat(7) { trace+="$it" }
        }.report("Model","1")
        assertEquals("Bağlanma 1,8 sn · 2. deneme · son hata: ret",text.lines()[3])
        assertTrue(text.endsWith("Son anlar: 2 | 3 | 4 | 5 | 6"))
    }
    @Test fun unknown() {
        val text=Measurement().report("Model","1")
        assertTrue(text.contains("Ortalama bilinmiyor\nYol bilinmiyor"))
        assertTrue(text.contains("Nearby bilinmiyor"))
    }
}
