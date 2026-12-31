package com.erkamyazilim.androp.link

import org.junit.Assert.*
import org.junit.Test
import java.net.*
import java.util.concurrent.*

class LanTest {
    private val phone=LanFace("telefon1","Ece’nin telefonu",3,"phone"); private val pc=LanFace("masa0001","Bilgisayar",0,"pc")

    @Test fun packets() {
        val b=LanPacket('r',phone,4000,"masa0001").bytes(); val p=LanPacket.read(b,b.size)!!
        assertEquals(phone,p.face); assertEquals(4000,p.port); assertEquals("masa0001",p.call)
        val bad=LanPacket('q',LanFace("telefon1","a\nb|c",9,"phone","x\ny"),0,"").bytes(); val q=LanPacket.read(bad,bad.size)!!
        assertEquals("abc",q.face.name); assertEquals(5,q.face.color)
        for(s in listOf("","ANDROP-AG-1\nq","ANDROP-AG-1\nq\n../..\nx\n0\npc\n0\n\n","ANDROP-AG-1\nr\ntelefon1\nx\n0\npc\n99999\n\n")) assertNull(LanPacket.read(s.toByteArray(),s.length))
    }
    @Test fun codeNeedsBothSalts() {
        val bind=ByteArray(32) { 7 }; val a=Lan.salt(); val b=Lan.salt(); val c=Lan.commit(a)
        assertTrue(Lan.kept(c,a)); assertFalse(Lan.kept(c,b)); assertFalse(Lan.kept(c,ByteArray(0)))
        assertArrayEquals(Lan.code(bind,a,b),Lan.code(bind,a,b)); assertFalse(Lan.code(bind,a,b).contentEquals(Lan.code(ByteArray(32),a,b)))
        assertTrue(Lan.digits(Lan.code(bind,a,b)).matches(Regex("\\d{6}")))
    }
    /** Bul, çağır, bağlan, iki uçta aynı bağ değeri, veri geçsin; kapı ikinci konuğa da açık kalsın. */
    @Test fun findCallDial() {
        val port=DatagramSocket(0).use { it.localPort }
        val lines=LinkedBlockingQueue<LanLine>(); val sawPc=LinkedBlockingQueue<LanSeen>(); val sawPhone=LinkedBlockingQueue<LanSeen>()
        LanHost({ phone },{ Peer("telefon","") },port,{ sawPc.offer(it) },{ lines.offer(it) },{ _,_ -> }).use { host ->
            LanSeeker({ pc },port) { sawPhone.offer(it) }.use { seeker ->
                seeker.hosts=setOf(InetAddress.getLoopbackAddress()); seeker.every=200
                if(lanFaces().isEmpty()) return // Ağsız makinede atlanır
                assertEquals(pc,sawPc.poll(8,TimeUnit.SECONDS)?.face)
                var s=sawPhone.poll(8,TimeUnit.SECONDS)!!; assertEquals(phone,s.face); assertFalse(s.call)
                host.call(pc.id)
                val end=System.nanoTime()+8_000_000_000; while(!s.call && System.nanoTime()<end) s=sawPhone.poll(1,TimeUnit.SECONDS) ?: s
                assertTrue(s.call); host.hush()
                repeat(2) {
                    val to=generateSequence { sawPhone.poll(3,TimeUnit.SECONDS) }.let { q -> var last=q.first(); while(sawPhone.isNotEmpty()) last=sawPhone.poll(); Thread.sleep(500); while(sawPhone.isNotEmpty()) last=sawPhone.poll(); last }
                    val mine=LanSeeker.dial(to,Peer("bilgisayar","")) {}; val theirs=lines.poll(8,TimeUnit.SECONDS)!!
                    assertArrayEquals(mine.binding,theirs.binding); assertEquals("telefon",mine.wire.peer?.name)
                    val got=SynchronousQueue<String>(); theirs.wire.listen { _,d,f,n -> got.offer(String(d,f,n),3,TimeUnit.SECONDS) }
                    mine.wire.send(Wire.USER+30,"merhaba".toByteArray()); assertEquals("merhaba",got.poll(5,TimeUnit.SECONDS)); mine.wire.close()
                }
            }
        }
    }
    /** Ağdaki tek cihaz sessiz bağlantılarla tanışma yerlerini doldursa da başka cihaz hemen tanışır. */
    @Test fun silentGuestsCannotBlockOthers() {
        val lines=LinkedBlockingQueue<LanLine>(); val held=mutableListOf<NetPipe>()
        val here=InetAddress.getByName("127.0.0.1"); val other=InetAddress.getByName("127.0.0.2")
        LanHost({ phone },{ Peer("telefon","") },DatagramSocket(0).use { it.localPort },{},{ lines.offer(it) },{ _,_ -> }).use { host ->
            fun door(not:Int):Int { val end=System.nanoTime()+4_000_000_000; while((host.door==0 || host.door==not) && System.nanoTime()<end) Thread.sleep(5); return host.door }
            var last=0
            repeat(12) { last=door(last); runCatching { held+=NetLink { it.bind(InetSocketAddress(other,0)) }.connect(listOf(here),last,Lan.OPEN) } }
            val to=LanSeen(phone,here,door(last),false)
            val t=System.nanoTime(); val mine=LanSeeker.dial(to,Peer("bilgisayar","")) {}
            assertEquals("bilgisayar",lines.poll(3,TimeUnit.SECONDS)?.wire?.peer?.name); assertTrue(System.nanoTime()-t<3_000_000_000)
            mine.wire.close(); held.forEach { it.close() }
        }
    }
    @Test fun lobbyDropsOldest() {
        val out=mutableListOf<Int>(); val l=Lobby<Int>(2) { out+=it }
        l.enter(1); l.enter(2); l.leave(1); l.enter(3); assertEquals(emptyList<Int>(),out); l.enter(4); assertEquals(listOf(2),out); assertEquals(2,l.size)
    }
}
