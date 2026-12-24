package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test

class OwnLineTest {
    private val a=Lan("192.168.2.1",24)
    private val b=Lan("192.168.2.200",24)

    @Test fun hotspotFirst() {
        val spot=a.copy(hotspot=true)
        assertEquals(spot to b,common(listOf(a,spot),listOf(b)))
    }

    @Test fun linkLocal() {
        val x=Lan("fe80::1",64); val y=Lan("fe80::2",64)
        assertTrue(x.shares(y)); assertFalse(x.shares(x)); assertFalse(x.shares(a)); assertFalse(a.shares(x))
    }

    @Test fun subnet() {
        assertTrue(a.shares(b))
        assertFalse(a.shares(a))
        assertFalse(a.shares(b.copy(prefix=25)))
        assertFalse(b.copy(prefix=25).shares(a))
        assertFalse(a.shares(Lan("192.168.3.1",24)))
        assertTrue(Lan("172.16.0.1",12).shares(Lan("172.31.255.1",12)))
        assertTrue(Lan("10.0.0.1",8).shares(Lan("10.1.1.1",8)))
        for(ip in listOf("172.32.0","8.8.8","127.0.0","169.254.1","10.1.999"))
            assertFalse(Lan("$ip.1",24).shares(Lan("$ip.2",24)))
    }
}
