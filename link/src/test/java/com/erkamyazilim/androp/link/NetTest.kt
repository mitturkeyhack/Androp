package com.erkamyazilim.androp.link

import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.net.*
import java.security.MessageDigest
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class NetTest {
    private val local=InetAddress.getLoopbackAddress()
    private val key=ByteArray(32) { it.toByte() }
    private fun <T> async(f:()->T)=FutureTask<T> { f() }.also { thread(isDaemon=true,block=it::run) }
    private fun broken(f:()->Unit):LinkBroken {
        try { f() } catch(e:LinkBroken) { return e }
        error("Kopmadı")
    }
    private fun pair(f:(NetPipe,NetPipe)->Unit) {
        NetLink().use { server -> NetLink().use { client ->
            val a=client.connect(listOf(local),server.serve(key),key)
            f(a,server.accept())
        } }
    }
    @Test(timeout=15000) fun admission() {
        NetLink().use { server ->
            val port=server.serve(key)
            NetLink().use { bad -> broken { bad.connect(listOf(local),port,ByteArray(32)) } }
            val slow=List(10) { Socket(local,port) }
            try {
                NetLink().use { good ->
                    val a=good.connect(listOf(InetAddress.getByName("127.0.0.2"),local),port,key)
                    a.write(key,32)
                    val b=server.accept()
                    for(v in key) {
                        val one=ByteArray(1); assertEquals(1,b.read(one)); assertEquals(v,one[0])
                    }
                }
            } finally { slow.forEach { it.close() } }
        }
    }
    @Test(timeout=5000) fun cancel() {
        val link=NetLink(); val port=link.serve(key)
        Socket(local,port).use {
            val wait=async { broken { link.accept() } }
            link.close(); wait.get(2,TimeUnit.SECONDS)
        }
    }
    private fun Socket.take(n:Int)=ByteArray(n).also { DataInputStream(getInputStream()).readFully(it) }
    private fun Socket.send(b:ByteArray) { getOutputStream().write(b) }
    private fun ByteArray.flip(i:Int) { if(i in indices) this[i]=(this[i].toInt() xor 1).toByte() }
    private fun sockets(listener:ServerSocket,f:(Socket,Socket)->Unit) {
        Socket(local,listener.localPort).use { a -> listener.accept().use { b ->
            a.soTimeout=3000; b.soTimeout=3000; a.tcpNoDelay=true; b.tcpNoDelay=true
            f(a,b)
        } }
    }
    @Test(timeout=90000) fun handshakeBytes() {
        ServerSocket(0,10,local).use { listener ->
            for(server in listOf(false,true)) for(i in -1 until 131) {
                sockets(listener) { a,x -> sockets(listener) { b,y ->
                    val client=async { runCatching { Handshake(a,key,false) }.onFailure { a.shutdownOutput() } }
                    val host=async { runCatching { Handshake(b,key,true).also { it.confirm() } } }
                    val c=x.take(99); val s=y.take(99)
                    fun rejected(task:FutureTask<Result<Handshake>>) {
                        assertTrue(task.get(3,TimeUnit.SECONDS).exceptionOrNull() is LinkBroken)
                    }
                    when {
                        i<0 -> {
                            x.send(c); y.send(s)
                            rejected(client); rejected(host)
                        }
                        server && i in listOf(0,1,34) -> {
                            s.flip(i); x.send(s); rejected(client)
                        }
                        else -> {
                            (if(server) s else c).flip(i)
                            x.send(s); y.send(c)
                            val proof=try { x.take(32) } catch(e:EOFException) {
                                check(server && i<99)
                                rejected(client)
                                null
                            }
                            if(proof!=null) {
                                if(!server) proof.flip(i-99)
                                y.send(proof)
                                if(server && i>=99) {
                                    x.send(y.take(32).also { it.flip(i-99) })
                                    rejected(client)
                                } else rejected(host)
                            }
                        }
                    }
                    x.shutdownOutput()
                    y.shutdownOutput()
                } }
            }
        }
    }
    @Test(timeout=15000) fun frames() {
        ServerSocket(0,10,local).use { listener ->
            for(i in -3 until 52) sockets(listener) { a,x -> sockets(listener) { b,y ->
                val session=key.copyOf().also { it[0]=i.toByte() }
                val sender=NetPipe(a,session,ByteArray(32))
                val receiver=NetPipe(b,ByteArray(32),session)
                sender.write(key,32)
                val frame=x.take(52)
                val out=ByteArray(32)
                if(i==-3) {
                    y.send(frame); assertEquals(32,receiver.read(out)); assertArrayEquals(key,out)
                    out.fill(0)
                }
                frame.flip(i)
                y.send(frame.copyOf(when(i) { -2 -> 0; -1 -> 51; else -> 52 }))
                y.shutdownOutput()
                val e=broken { receiver.read(out) }
                if(i==-2 || i==-1) assertTrue(e.cause is EOFException)
                if(i>=4 || i==-3) assertTrue(e.message!!.contains("doğrulama"))
                assertArrayEquals(ByteArray(32),out)
            } }
        }
    }
    @Test(timeout=120000) fun resumeAndSpeed() {
        val source=Memory(105L shl 20)
        val sum=Mover.Sum()
        val sha=MessageDigest.getInstance("SHA-256")
        val sink=object:Sink {
            override var have=0L
            override fun write(bytes:ByteArray,from:Int,size:Int) { sha.update(bytes,from,size); have+=size }
            override fun digest()=sha.digest()
            override fun finish(ok:Boolean) { assertTrue(ok) }
        }
        for(cut in listOf(true,false)) pair { a,b ->
            val left=Wire(a,Peer("A","")) {}
            val right=Wire(b,Peer("B","")) {}
            left.start(); right.start()
            try {
                assertTrue(left.await(5000)); assertTrue(right.await(5000))
                val m=Mover(left); val n=Mover(right)
                val start=sink.have; val time=System.nanoTime()
                val receive=async { runCatching {
                    n.receive({ _,_,_ -> sink }) { have,_ -> if(cut && have>2L.shl(20)) b.close() }
                } }
                val reverse=Memory(2_000_000); val bin=Bin()
                val back=if(cut) null else async { m.receive({ _,_,_ -> bin }) { _,_ -> } }
                val send=if(cut) null else async { n.send(reverse) {} }
                if(cut) {
                    broken { m.send(source,sum) {} }
                    assertTrue(receive.get().exceptionOrNull() is LinkBroken)
                    assertTrue(sink.have in 1L until source.size)
                } else {
                    assertTrue(m.send(source,sum) {})
                    assertTrue(receive.get().getOrThrow())
                    println("${(source.size-start)*1000.0/(System.nanoTime()-time)} MB/s")
                    assertTrue(send!!.get()); assertTrue(back!!.get())
                    assertArrayEquals(reverse.all,bin.out.toByteArray())
                }
            } finally { left.fail(LinkBroken("son")); right.fail(LinkBroken("son")) }
        }
    }
}
