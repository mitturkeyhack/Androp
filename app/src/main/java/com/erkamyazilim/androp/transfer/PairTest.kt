package com.erkamyazilim.androp

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.net.*

/** Yalnızca denetim: iki ayrı emülatörün gerçek Nearby ve Wi‑Fi Direct üzerinden konuşması. */
internal suspend fun Androp.pairTest(mode:String) {
    fun say(t:String) { Log.i("CIFT","$mode $t") }
    val dir=File(cacheDir,"cift").apply { mkdirs() }
    if(mode.startsWith("pair-p2p")) {
        val owner=mode.endsWith("own")
        for(band in listOf(5,2)) {
            val p=OwnLine.direct(this); val t=SystemClock.elapsedRealtime()
            try {
                say("grup var mı: ${p.busy()}")
                val ip=withTimeout(40000) { p.open(Message("netGroup",network="DIRECT-ci-androp$band",password="androp-sinama-$band",band=band),owner) }
                say("bant $band kuruldu ${SystemClock.elapsedRealtime()-t} ms")
                withContext(Dispatchers.IO) { withTimeout(60000) { runInterruptible {
                    val buf=ByteArray(1 shl 18)
                    if(owner) ServerSocket(45454,1,InetAddress.getByName(ip)).use { s -> s.soTimeout=50000; s.accept().use { c ->
                        val began=SystemClock.elapsedRealtime(); var n=0L; val i=c.getInputStream(); while(true) { val r=i.read(buf); if(r<0) break; n+=r }
                        say("bant $band ${n/1000000} MB ${SystemClock.elapsedRealtime()-began} ms")
                    } } else {
                        var s:Socket?=null
                        for(k in 0 until 20) { val c=Socket(); try { c.bind(InetSocketAddress(ip,0)); c.connect(InetSocketAddress("192.168.49.1",45454),2000); s=c; break } catch(e:Exception) { c.close(); if(k==19) throw e; Thread.sleep(500) } }
                        s!!.use { c -> repeat(400) { c.getOutputStream().write(buf) } }; say("bant $band gönderildi")
                    }
                } } }
            } catch(e:Exception) { say("bant $band KALDI $e") }
            runCatching { withTimeout(6000) { p.close() } }; delay(8000)
        }
        say("BİTTİ"); return
    }
    OwnLine.lan=!mode.endsWith("direct")
    data.change { it.copy(started=true,visible=Long.MAX_VALUE,ownLine=!mode.endsWith("eski"),name=if(mode.startsWith("pair-send")) "Gonderen" else "Alan") }
    repo.permitted=true; repo.scan()
    scope.launch { repo.state.map { it.stage to it.connected }.distinctUntilChanged().collect { say("durum ${it.first} bağlı=${it.second} güvende=${repo.current.safe/1000000} MB hız=${(repo.current.speed/1e6).toInt()} yol=${repo.meter?.where()}") } }
    if(mode.startsWith("pair-take")) {
        repo.state.collect { if(it.stage==Stage.Offer) { say("teklif ${it.items.size} dosya, tanındı=${it.verified}, kod=${it.code}"); if(it.items.firstOrNull()?.name=="bekle.bin") scope.launch { val asked=it.items; delay(45000); if(repo.current.stage==Stage.Offer && repo.current.items==asked) repo.accept(false) } else repo.accept(false) }; if(it.stage==Stage.Done) { say("ALINDI ${it.total/1000000} MB ${it.seconds} sn"); delay(6000); repo.reset() } }
    }
    var round=0; var fails=0
    while(round<7 && fails<8) {
        say("tur $round arıyor")
        val peer=withTimeoutOrNull(120000) { repo.state.map { it.peers.firstOrNull { p -> !mode.endsWith("-pc") || p.sort=="pc" } }.first { it!=null } } ?: run { say("KALDI cihaz bulunamadı"); say("BİTTİ"); return }
        say("bulundu")
        // Son iki tur: alan 45 sn sonra onaylar; önce gönderen, sonra alan o arada uygulamadan çıkmıştır.
        // İkinci tur küçük dosya: hat beklenmeden Nearby'den gider.
        val big=File(dir,"buyuk.bin"); withContext(Dispatchers.IO) { val r=java.util.Random(); val b=ByteArray(1 shl 20); big.outputStream().use { o -> repeat(if(round==1) 5 else 60) { r.nextBytes(b); o.write(b) } } }
        repo.shared.value=listOf(Item(if(round>=5) "bekle.bin" else "buyuk$round.bin",big.length(),"file",sources=listOf(Uri.fromFile(big).toString())))
        val t=SystemClock.elapsedRealtime()
        // Üçüncü tur: elde bayat adres varken seçilir; ilk istek tutmaz, uygulama kendisi toparlamalı.
        val aim=if(round==2) peer.copy(endpoint="ZZZZ").also { repo.found(it); say("bayat adres verildi") } else peer
        repo.choose(aim)
        val met=withTimeoutOrNull(30000) { repo.state.first { it.connected || it.stage==Stage.Home }.connected }
        say("BAĞLANMA ${if(met==true) "oldu" else "OLMADI"} ${SystemClock.elapsedRealtime()-t} ms")
        val ok=withTimeoutOrNull(240000) { repo.state.first { it.stage==Stage.Done || it.stage==Stage.Home && SystemClock.elapsedRealtime()-t>3000 }.stage }
        say("TUR $round ${if(ok==Stage.Done) "GEÇTİ" else "KALDI $ok ${repo.current.stage}"} ${SystemClock.elapsedRealtime()-t} ms")
        if(ok==Stage.Done) round++ else fails++
        delay(9000); repo.reset(); delay(3000); repo.permitted=true; repo.scan()
    }
    say("BİTTİ")
}
