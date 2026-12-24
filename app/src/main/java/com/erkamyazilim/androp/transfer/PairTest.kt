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
    data.change { it.copy(started=true,visible=Long.MAX_VALUE,name=if(mode.startsWith("pair-send")) "Gonderen" else "Alan") }
    repo.permitted=true; repo.scan()
    scope.launch { repo.state.map { it.stage to it.connected }.distinctUntilChanged().collect { say("durum ${it.first} bağlı=${it.second} güvende=${repo.current.safe/1000000} MB hız=${(repo.current.speed/1e6).toInt()}") } }
    if(mode.startsWith("pair-take")) {
        repo.state.collect { if(it.stage==Stage.Offer) repo.accept(false); if(it.stage==Stage.Done) { say("ALINDI ${it.total/1000000} MB ${it.seconds} sn"); delay(6000); repo.reset() } }
    }
    var round=0; var fails=0
    while(round<5 && fails<8) {
        say("tur $round arıyor")
        val peer=withTimeoutOrNull(120000) { repo.state.map { it.peers.firstOrNull() }.first { it!=null } } ?: run { say("KALDI cihaz bulunamadı"); say("BİTTİ"); return }
        say("bulundu")
        // İkinci tur küçük dosya: hat beklenmeden Nearby'den gider.
        val big=File(dir,"buyuk.bin"); withContext(Dispatchers.IO) { val r=java.util.Random(); val b=ByteArray(1 shl 20); big.outputStream().use { o -> repeat(if(round==1) 5 else 60) { r.nextBytes(b); o.write(b) } } }
        repo.shared.value=listOf(Item("buyuk$round.bin",big.length(),"file",sources=listOf(Uri.fromFile(big).toString())))
        val t=SystemClock.elapsedRealtime(); repo.choose(peer)
        val ok=withTimeoutOrNull(240000) { repo.state.first { it.stage==Stage.Done || it.stage==Stage.Home && SystemClock.elapsedRealtime()-t>3000 }.stage }
        say("TUR $round ${if(ok==Stage.Done) "GEÇTİ" else "KALDI $ok ${repo.current.stage}"} ${SystemClock.elapsedRealtime()-t} ms")
        if(ok==Stage.Done) round++ else fails++
        delay(9000); repo.reset(); delay(3000); repo.permitted=true; repo.scan()
    }
    say("BİTTİ")
}
