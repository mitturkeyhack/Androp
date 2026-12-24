package com.erkamyazilim.androp.link

import java.io.Closeable
import java.net.*
import java.util.concurrent.*
import javax.net.SocketFactory
import kotlin.concurrent.thread

/**
 * Tek oturum. serve sonrası accept bekler. close kazanmış hattı da kapatır.
 * Anahtar tek kullanımlıktır ve bir uçta yalnızca tek rolle (serve ya da connect) kullanılır; aksi hâlde cihaz kendine yansıtılabilir.
 */
class NetLink(private val factory:SocketFactory=SocketFactory.getDefault(),
              private val bind:(Socket)->Unit={}):Closeable {
    private val threads=ThreadFactory { Thread(it,"ağ-deneme").apply { isDaemon=true } }
    private val pool=ThreadPoolExecutor(CROWD,CROWD,0L,TimeUnit.MILLISECONDS,LinkedBlockingQueue<Runnable>(),threads)
    private val queued=mutableMapOf<Socket,Runnable>()
    private val timer=ScheduledThreadPoolExecutor(1,threads).apply { removeOnCancelPolicy=true }
    private val pending=linkedSetOf<Socket>()
    private val ready=CountDownLatch(1)
    private val selection=Any()
    private var listener:ServerSocket?=null
    private var started=false
    private var done=false
    private var winner:NetPipe?=null
    private var claimed:Socket?=null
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
    @Synchronized override fun close() { stop(); runCatching { claimed?.close() }; winner?.close() }
    @Synchronized private fun fail(e:Exception) { if(!done) { failure=e; stop() } }

    @Synchronized fun serve(key:ByteArray):Int {
        val secret=begin(key)
        val server=try { ServerSocket(0) } catch(e:Exception) { fail(e); throw e }
        listener=server
        thread(isDaemon=true,name="ağ-dinle") {
            while(true) {
                val socket=try { server.accept() } catch(e:Exception) {
                    // Bağlantı selinde gelen geçici hata dinlemeyi bitirmez.
                    if(server.isClosed) return@thread
                    Thread.sleep(50); continue
                }
                synchronized(this) {
                    if(done) { socket.close(); return@thread }
                    crowded(socket)?.let(::discard)
                    pending.add(socket)
                    val job=Runnable { attempt(socket,null,secret) }
                    queued[socket]=job
                    pool.execute(job)
                }
            }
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
    /** Yer açmak için kapatılacak deneme: bir adres yalnızca kendi eski denemelerini düşürür, başkasını dışarıda bırakamaz. */
    private fun crowded(new:Socket):Socket? {
        val same=pending.filter { it.inetAddress==new.inetAddress }
        if(same.size>=CROWD/3) return same.first()
        if(pending.size<CROWD) return null
        return pending.groupBy { it.inetAddress }.values.maxByOrNull { it.size }!!.first()
    }
    @Synchronized private fun discard(s:Socket) {
        queued.remove(s)?.let { pool.remove(it) }
        if(pending.remove(s)) runCatching { s.close() }
    }
    private fun attempt(s:Socket,target:InetSocketAddress?,key:ByteArray) {
        val alarm=synchronized(this) {
            queued.remove(s)
            if(s !in pending) return
            timer.schedule({ discard(s) },3,TimeUnit.SECONDS)
        }
        try {
            // Tampon boyu verilmez: elle verilince Linux pencereyi hatta göre büyütmeyi bırakıyor.
            s.tcpNoDelay=true
            if(target!=null) { bind(s); s.connect(target,1500) }
            val handshake=Handshake(s,key,target==null)
            // Yalnız kazanan sunucu onayı gönderir. Doğrulanan deneme artık süreyle ya da kalabalıkla düşmez: iki uç ayrı karar vermesin.
            synchronized(selection) {
                synchronized(this) { if(done || !pending.remove(s)) return; claimed=s }
                val pipe=try { handshake.pipe(s).also { handshake.confirm() } } catch(e:Exception) { runCatching { s.close() }; throw e } finally { synchronized(this) { claimed=null } }
                synchronized(this) { if(done) pipe.close() else { winner=pipe; stop() } }
            }
        } catch(e:Exception) {
            synchronized(this) { if(target!=null && !done) failure=e }
        } finally { alarm.cancel(false); discard(s) }
    }
    private companion object { const val CROWD=12 }
}
