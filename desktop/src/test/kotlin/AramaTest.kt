package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.LanFace
import com.erkamyazilim.androp.link.LanSeen
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class AramaTest {
    @Test fun eskiDeneme() {
        val old=Arama("telefon1")
        var closed=0
        for(next in listOf(Arama(),Arama("telefon2"),Arama(old.id)))
            old.finish(next,{ closed++ }) { fail() }
        assertEquals(3,closed)
        val incoming=Arama()
        val s=LanSeen(LanFace(old.id,"Ece",0,"phone"),InetAddress.getLoopbackAddress(),1,true)
        assertTrue(incoming.accepts(s,true))
        assertFalse(incoming.accepts(s,false))
        var attached=false
        incoming.finish(incoming,{ fail() }) { attached=true }
        assertTrue(attached)
    }
}
