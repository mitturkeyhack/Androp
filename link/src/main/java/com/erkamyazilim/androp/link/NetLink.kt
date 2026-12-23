package com.erkamyazilim.androp.link

import java.io.Closeable
import java.net.*
import java.util.concurrent.*
import javax.net.SocketFactory
import kotlin.concurrent.thread

/** Tek oturum. serve sonrası accept bekler. close kazanmış hattı da kapatır. */
class NetLink(private val factory:SocketFactory=SocketFactory.getDefault(),
              private val bind:(Socket)->Unit={}):Closeable {
    private val threads=ThreadFactory { Thread(it,"ağ-deneme").apply { isDaemon=true } }
    private val pool=ThreadPoolExecutor(8,8,0L,TimeUnit.MILLISECONDS,LinkedBlockingQueue<Runnable>(),threads)
    private val queued=mutableMapOf<Socket,Runnable>()
    private val timer=ScheduledThreadPoolExecutor(1,threads).apply { removeOnCancelPolicy=true }
    private val pending=linkedSetOf<Socket>()
    private val ready=CountDownLatch(1)
    private val selection=Any()
    private var listener:ServerSocket?=null
    private var started=false
    private var done=false
    private var winner:NetPipe?=null
    private var failure:Exception?=null

    @Synchronized private fun begin(key:ByteArray):ByteArray {
        require(key.size==32); check(!started && !done); started=true
        return key.copyOf()
    }
    @Synchronized private fun stop() {
        if(done) return
        done=true
        runCatching { listener?.close() }
        pending.forEach { runCatching { it.close() } }; pending.clear(); queued.clear()
        timer.shutdownNow(); pool.shutdownNow(); ready.countDown()
    }
    @Synchronized override fun close() { stop(); winner?.close() }
    @Synchronized private fun fail(e:Exception) { if(!done) { failure=e; stop() } }

    @Synchronized fun serve(key:ByteArray):Int {
        val secret=begin(key)
        val server=ServerSocket(0); listener=server
        thread(isDaemon=true,name="ağ-dinle") {
            try {
                while(true) {
                    val socket=server.accept()
                    synchronized(this) {
                        if(done) { socket.close(); return@thread }
                        if(pending.size>=8) discard(pending.first())
                        pending.add(socket)
                        val job=Runnable { attempt(socket,null,secret) }
                        queued[socket]=job
                        pool.execute(job)
                    }
                }
            } catch(e:Exception) { fail(e) }
        }
        return server.localPort
    }
    fun accept():NetPipe {
        try { ready.await() } catch(e:InterruptedException) { close(); throw e }
        return winner ?: throw LinkBroken("Ağ bağlantısı kurulamadı",failure)
    }
    fun connect(addresses:List<InetAddress>,port:Int,key:ByteArray):NetPipe {
        require(port in 1..65535 && addresses.isNotEmpty())
        val targets=addresses.distinct().map { InetSocketAddress(it,port) }
        val remaining=java.util.concurrent.atomic.AtomicInteger(targets.size)
        synchronized(this) {
            val secret=begin(key)
            targets.forEachIndexed { i,target ->
                pool.execute {
                    try {
                        Thread.sleep(100L*minOf(i,7))
                        val socket=factory.createSocket()
                        synchronized(this) {
                            if(done) { socket.close(); return@execute }
                            pending.add(socket)
                        }
                        attempt(socket,target,secret)
                    } catch(e:Exception) {
                        synchronized(this) { if(!done) failure=e }
                    } finally { if(remaining.decrementAndGet()==0) stop() }
                }
            }
        }
        return accept()
    }
    @Synchronized private fun discard(s:Socket) {
        queued.remove(s)?.let { pool.remove(it) }
        if(pending.remove(s)) runCatching { s.close() }
    }
    private fun attempt(s:Socket,target:InetSocketAddress?,key:ByteArray) {
        val deadline=System.nanoTime()+3_000_000_000L
        val alarm=synchronized(this) {
            queued.remove(s)
            if(s !in pending) return
            timer.schedule({ discard(s) },3,TimeUnit.SECONDS)
        }
        try {
            s.tcpNoDelay=true; s.sendBufferSize=512*1024; s.receiveBufferSize=512*1024
            if(target!=null) { bind(s); s.connect(target,1500) }
            val handshake=Handshake(s,key,target==null)
            // Yalnız kazanan sunucu onayı gönderir.
            synchronized(selection) {
                synchronized(this) { if(s !in pending || System.nanoTime()-deadline>=0) return }
                val pipe=handshake.pipe(s)
                handshake.confirm()
                synchronized(this) {
                    if(System.nanoTime()-deadline>=0 || !pending.remove(s)) return
                    winner=pipe; stop()
                }
            }
        } catch(e:Exception) {
            synchronized(this) { if(target!=null && !done) failure=e }
        } finally { alarm.cancel(false); discard(s) }
    }
}
