package com.erkamyazilim.androp.link

import java.net.*
import java.util.concurrent.*
import org.junit.Assert.*
import org.junit.Test

class LanRaceTest {
    @Test fun closedDoor() {
        for(limit in 0..1) NetLink().use { link ->
            var checks=0
            assertNull(link.listenWhile { checks++<limit })
            assertEquals(limit+1,checks)
            assertTrue(runCatching { link.serve(Lan.OPEN) }.isFailure)
        }
    }
    @Test fun lateSocket() {
        val entered=CountDownLatch(1); val resume=CountDownLatch(1)
        val a=InetAddress.getLoopbackAddress()
        val seeker=LanSeeker({ entered.countDown(); resume.await(5,TimeUnit.SECONDS); LanFace("masa0001","Masa",0,"pc") }) {}
        try {
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            DatagramSocket(0,a).use { first ->
                assertTrue(seeker.register(a,first))
                DatagramSocket(0,a).use {
                    assertFalse(seeker.register(a,it)); assertTrue(it.isClosed)
                }
                seeker.close(); assertTrue(first.isClosed)
            }
            DatagramSocket(null as SocketAddress?).use {
                assertFalse(seeker.register(a,it)); assertTrue(it.isClosed)
            }
        } finally { resume.countDown(); seeker.close() }
    }
    @Test fun closedAtOnce() {
        // Açılır açılmaz kapanan dinleyici uygulamayı çökertmesin.
        val old=Thread.getDefaultUncaughtExceptionHandler(); val seen=CopyOnWriteArrayList<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _,e -> seen+=e }
        try {
            repeat(60) { LanHost({ LanFace("tel00001","Tel",0,"phone") },{ Peer("Tel|0|tel00001","") },0,{},{},{ _,_ -> }).close() }
            Thread.sleep(300)
        } finally { Thread.setDefaultUncaughtExceptionHandler(old) }
        assertTrue(seen.toString(),seen.isEmpty())
    }
    @Test fun rejoin() {
        val joined=mutableSetOf<String>(); val now=setOf("wifi")
        joined.renew(now) { error("yok") }
        assertTrue(joined.isEmpty())
        var count=0
        repeat(2) { joined.renew(now) { count++ } }
        joined.renew(emptySet()) {}
        joined.renew(now) { count++ }
        assertEquals(2,count)
    }
    @Test fun fullBook() {
        val book=linkedMapOf<String,SocketAddress>()
        repeat(65) { book.remember("$it",InetSocketAddress(it),"0") }
        assertEquals(64,book.size); assertTrue("0" in book); assertFalse("1" in book)
        assertEquals(InetSocketAddress(64),book["64"])
    }
    @Test fun busyDoor() {
        val slots=Semaphore(8)
        slots.acquire(8)
        var closed=0
        assertNull(slots.greet({ closed++ }) { fail() })
        assertEquals(1,closed)
        slots.release()
        for(bad in listOf(true,false)) {
            val worker=slots.greet({ closed++ }) { if(bad) error("koptu") }!!
            worker.join(2000)
            assertEquals(1,slots.availablePermits())
        }
        assertEquals(2,closed)
    }
    @Test fun missingListener() {
        val wire=Wire(Cable().a,Peer("Ece","")) {}
        assertTrue(runCatching { wire.listener(0) }.exceptionOrNull() is LinkBroken)
        wire.fail(LinkBroken("kapandı"))
        assertNull(wire.listener(0))
    }
}
