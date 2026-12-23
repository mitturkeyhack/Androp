package com.erkamyazilim.androp.link

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Random
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** USB gibi davranan sahte kablo: rastgele parçalar, 0 baytlık paketler, istenen yerde kopma. */
class Cable(private val cutAfter:Long=Long.MAX_VALUE,private val flip:Long=-1,private val seed:Long=7) {
    private val ab=LinkedBlockingQueue<ByteArray>(24); private val ba=LinkedBlockingQueue<ByteArray>(24)
    @Volatile var cut=false; @Volatile var passed=0L
    val a=End(ba,ab,4); val b=End(ab,ba,1)
    fun stale(bytes:ByteArray) { ab.add(bytes); ba.add(bytes) }
    inner class End(private val from:LinkedBlockingQueue<ByteArray>,private val to:LinkedBlockingQueue<ByteArray>,n:Int):Pipe {
        override val burst=n*RECORD; private var rest=ByteArray(0); private var at=0; private val random=Random(seed)
        override fun read(into:ByteArray):Int {
            if(random.nextInt(9)==0) return 0
            while(at==rest.size) { if(cut) throw LinkBroken("kesildi"); rest=from.poll(20,TimeUnit.MILLISECONDS) ?: continue; at=0 }
            val n=minOf(into.size,rest.size-at,if(random.nextInt(4)==0) 1+random.nextInt(RECORD) else RECORD); System.arraycopy(rest,at,into,0,n); at+=n; return n
        }
        override fun write(from:ByteArray,bytes:Int) {
            assertEquals(0,bytes%RECORD); if(cut) throw LinkBroken("kesildi")
            val copy=from.copyOf(bytes); passed+=bytes; if(flip in passed-bytes until passed) copy[(flip-(passed-bytes)).toInt()]=(copy[(flip-(passed-bytes)).toInt()]+1).toByte()
            if(passed>cutAfter) { cut=true; throw LinkBroken("kesildi") }
            while(!to.offer(copy,50,TimeUnit.MILLISECONDS)) if(cut) throw LinkBroken("kesildi")
        }
        override fun close() { cut=true }
    }
}
class Memory(override val size:Long,override val name:String="deneme"):Source {
    override val id="id-$size"; val all=ByteArray(size.toInt()).also { Random(size).nextBytes(it) }
    override fun open(at:Long)=object:Source.Reader { var p=at.toInt(); override fun read(into:ByteBuffer):Int { val n=minOf(into.remaining(),all.size-p,9000); into.put(all,p,n); p+=n; return n }; override fun close() {} }
}
class Bin:Sink { val out=java.io.ByteArrayOutputStream(); var ok:Boolean?=null; val sha=MessageDigest.getInstance("SHA-256")
    override val have get()=out.size().toLong(); override fun write(bytes:ByteArray,from:Int,size:Int) { out.write(bytes,from,size); sha.update(bytes,from,size) }
    override fun digest()=sha.digest()!!; override fun finish(ok:Boolean) { this.ok=ok } }

class LinkTest {
    private fun pair(c:Cable):Pair<Wire,Wire> { val a=Wire(c.a,Peer("Telefon","a")){}; val b=Wire(c.b,Peer("Tablet","b")){}; a.start(); b.start(); assertTrue(a.await(5000)); assertTrue(b.await(5000)); return a to b }
    private fun move(c:Cable,s:Memory,sum:Mover.Sum,bin:Bin):Result<Boolean> {
        val (a,b)=pair(c); assertEquals("Tablet",a.peer!!.name); val ma=Mover(a); val mb=Mover(b)
        val t=thread { runCatching { mb.receive({ _,_,_ -> bin },{ _,_ -> }) } }
        return runCatching { ma.send(s,sum) {} }.also { t.join(8000); a.fail(LinkBroken("son")); b.fail(LinkBroken("son")) }
    }
    @Test fun sizes() { for(n in listOf(0L,1,15,511,512,513,ROOM-9L,ROOM-8L,ROOM-7L,16383,16384,16385,1 shl 20,5_000_001)) { val s=Memory(n); val bin=Bin(); assertTrue("$n",move(Cable(),s,Mover.Sum(),bin).getOrThrow()); assertArrayEquals(s.all,bin.out.toByteArray()); assertEquals(true,bin.ok) } }
    @Test fun resumesAfterEveryCut() {
        val s=Memory(12_000_000); val bin=Bin(); var sum=Mover.Sum(); var tries=0; var moved=0L
        while(true) { val c=Cable(cutAfter=3_000_000,seed=tries.toLong()); val r=move(c,s,sum,bin); if(r.isSuccess) { assertTrue(r.getOrThrow()); break }; assertTrue(r.exceptionOrNull() is LinkBroken); if(++tries==2) sum=Mover.Sum(); assertTrue("takıldı",tries<30); assertTrue(bin.have>=moved); moved=bin.have }
        assertTrue(tries>=3); assertArrayEquals(s.all,bin.out.toByteArray())
    }
    @Test fun corruptionNeverArrives() { val s=Memory(6_000_000); val bin=Bin(); val sum=Mover.Sum(); assertTrue(move(Cable(flip=2_500_123),s,sum,bin).exceptionOrNull() is LinkBroken); assertTrue(bin.have<s.size); assertTrue(move(Cable(),s,sum,bin).getOrThrow()); assertArrayEquals(s.all,bin.out.toByteArray()) }
    @Test fun leftoversAreSkipped() { val c=Cable(); c.stale(ByteArray(5000) { (it*31).toByte() }); val old=ByteArray(RECORD); Record(old).seal(99,5,20,0,100); c.stale(old); c.stale(ByteArray(777) { 0x41 }); val s=Memory(3_000_000); val bin=Bin(); assertTrue(move(c,s,Mover.Sum(),bin).getOrThrow()); assertArrayEquals(s.all,bin.out.toByteArray()) }
    @Test fun lateStart() { val c=Cable(); val a=Wire(c.a,Peer("A","")){}; a.start(); assertFalse(a.await(900)); val b=Wire(c.b,Peer("B","")){}; b.start(); assertTrue(a.await(4000)); assertTrue(b.await(4000)) }
    @Test fun silentPeerIsNoticed() { val c=Cable(); var why:Throwable?=null; val a=Wire(c.a,Peer("A",""),1200) { why=it }; val b=Wire(c.b,Peer("B",""),60_000){}; a.start(); b.start(); assertTrue(a.await(4000)); b.await(4000); c.a.let { }; Thread.sleep(1500); assertNull(why); b.fail(LinkBroken("dondu")); Thread.sleep(300); assertNotNull(why) }
    @Test fun bigMessage() { val (a,b)=pair(Cable()); val big=ByteArray(100_000) { it.toByte() }; val got=LinkedBlockingQueue<ByteArray>(); Mover(b) { _,d -> got.add(d) }; Mover(a).tell(40,big); assertArrayEquals(big,got.poll(5,TimeUnit.SECONDS)) }
    @Test fun bothWays() { val (a,b)=pair(Cable()); val ma=Mover(a); val mb=Mover(b); val x=Memory(2_000_000); val y=Memory(3_000_000); val p=Bin(); val q=Bin()
        val t=listOf(thread { mb.receive({ _,_,_ -> p },{ _,_ -> }) },thread { ma.receive({ _,_,_ -> q },{ _,_ -> }) },thread { ma.send(x){} },thread { mb.send(y){} }); t.forEach { it.join(15000) }; assertArrayEquals(x.all,p.out.toByteArray()); assertArrayEquals(y.all,q.out.toByteArray()) }
}
