NO: denet6
DAL: codex/kopma
MOD: plan
MODEL: gemini-4-neon-high

Android Kotlin (Nearby Connections, P2P_POINT_TO_POINT) dosya aktarım uygulaması. Araç kullanma, komut çalıştırma, dosya okuma; yalnızca bu metinden çalış.
KANIT: Samsung A35 + Tab S10 FE. Uygulama ekrandayken aktarım kopuyor; uygulamadan çıkınca yeniden bağlanıp sürüyor; dönünce biraz çalışıp yine kopuyor.
DÜZELTME (aşağıdaki fark): Wi-Fi kilidi kaldırıldı (API 34+ ön planda LOW_LATENCY'ye dönüşüyor), ölçümün 2 sn'de bir WifiP2pManager sorgusu kaldırıldı, Lost sırasında arama/görünürlük her denemede yeniden başlatılıyor, izin ekrana bağlı değil, bulunan cihaza hemen bağlanılıyor.
İSTENEN: 1) Farktaki gerçek hatalar, yarışlar (en fazla 5, kesin adımlarla, en küçük düzeltme). 2) Ön planda koparıp arka planda düzelten başka sebep var mı (en fazla 3, kanıtla). Kısa yaz, övgü yazma.

diff --git a/app/src/main/java/com/erkamyazilim/androp/MainActivity.kt b/app/src/main/java/com/erkamyazilim/androp/MainActivity.kt
index cb28c6a..8d544ba 100644
--- a/app/src/main/java/com/erkamyazilim/androp/MainActivity.kt
+++ b/app/src/main/java/com/erkamyazilim/androp/MainActivity.kt
@@ -74,6 +74,7 @@ class MainActivity:ComponentActivity() {
     override fun onResume() {
         super.onResume()
         model.repo.foreground=true
+        model.repo.meter?.note("ekrana dönüldü")
         model.repo.haptic.view=window.decorView
         app.syncStandby()
         app.manager.cancel(3)
@@ -83,6 +84,7 @@ class MainActivity:ComponentActivity() {
     override fun onStop() { if(!isChangingConfigurations) app.repo.cable.hidden(true); super.onStop() }
     override fun onPause() {
         model.repo.foreground=false
+        model.repo.meter?.note("ekrandan çıkıldı")
         // İstek ekrandayken çıkılırsa bildirimde kalsın.
         if(!isChangingConfigurations && model.repo.current.stage==Stage.Offer) app.notifyOffer(model.repo.current)
         if(!model.repo.group.active && model.repo.current.stage!=Stage.Lost) model.repo.permitted=false
diff --git a/app/src/main/java/com/erkamyazilim/androp/near/Near.kt b/app/src/main/java/com/erkamyazilim/androp/near/Near.kt
index 2f23baa..2a681ba 100644
--- a/app/src/main/java/com/erkamyazilim/androp/near/Near.kt
+++ b/app/src/main/java/com/erkamyazilim/androp/near/Near.kt
@@ -26,7 +26,7 @@ class Near(private val repo:TransferRepository) {
     fun sync(on:Boolean) {
         if(on) { stopping?.cancel(); stopping=null; if(!running) start() }
         // Kısa ekran değişimlerinde tarama kapanıp açılmaz; Android sık başlatmayı engelliyor.
-        else if(running && stopping==null) stopping=repo.scope.launch { delay(if(repo.foreground) 2500 else 0); stop() }
+        else if(running && stopping==null) stopping=repo.scope.launch { delay(if(repo.foreground && repo.current.peer==null) 2500 else 0); stop() }
     }
     private fun start() {
         val b=bluetooth ?: return
diff --git a/app/src/main/java/com/erkamyazilim/androp/nearby/NearbyEngine.kt b/app/src/main/java/com/erkamyazilim/androp/nearby/NearbyEngine.kt
index 57a993a..c6486f7 100644
--- a/app/src/main/java/com/erkamyazilim/androp/nearby/NearbyEngine.kt
+++ b/app/src/main/java/com/erkamyazilim/androp/nearby/NearbyEngine.kt
@@ -135,15 +135,22 @@ class NearbyEngine(val app:Androp,val repo:TransferRepository) {
             advertising=sign
             client.startAdvertising(name,app.packageName,lifecycle,AdvertisingOptions.Builder().setStrategy(strategy).setLowPower(low)
                 .setConnectionType(if(low || repo.calm) ConnectionType.BALANCED else ConnectionType.DISRUPTIVE).build())
-                .addOnFailureListener { if(token==adGeneration) advertising=null }
+                .addOnFailureListener { if(token==adGeneration) advertising=null; repo.trouble("görünme başlamadı: ${it.message}") }
         }
         if(find && !discovering) {
             val token=++generation
             discovering=true
             client.startDiscovery(app.packageName,discovery(token),DiscoveryOptions.Builder().setStrategy(strategy).build())
-                .addOnFailureListener { if(token==generation) discovering=false }
+                .addOnFailureListener { if(token==generation) discovering=false; repo.trouble("arama başlamadı: ${it.message}") }
         }
     }
+    /** Kopuk hatta arama sonuç vermiyorsa sıfırdan başlatılır. */
+    suspend fun searchAgain() {
+        if(!discovering) return
+        client.stopDiscovery(); discovering=false
+        delay(600)
+        repo.scan()
+    }
     fun connect(id:String) {
         if(id==CABLE) { repo.cable.join(); return }
         // Hız için Wi-Fi serbestçe kullanılır; grup gönderiminde her cihazda yeniden kurulmasın diye dokunulmaz.
diff --git a/app/src/main/java/com/erkamyazilim/androp/transfer/Awake.kt b/app/src/main/java/com/erkamyazilim/androp/transfer/Awake.kt
index 586f300..8e25a68 100644
--- a/app/src/main/java/com/erkamyazilim/androp/transfer/Awake.kt
+++ b/app/src/main/java/com/erkamyazilim/androp/transfer/Awake.kt
@@ -1,14 +1,15 @@
 package com.erkamyazilim.androp
 
 import android.content.Context
-import android.net.wifi.WifiManager
 import android.os.PowerManager
 
-/** Aktarım sürerken işlemci ve Wi‑Fi güç tasarrufuna geçmez; geçerse hat yavaşlar ya da kopar. */
+/**
+ * Aktarım sürerken işlemci uyumaz. Wi‑Fi kilidi bilerek yok: Android 14'ten beri yalnızca uygulama ekrandayken
+ * çalışan düşük gecikme kipine dönüşüyor, yani ekrana her giriş çıkışta radyonun ayarını değiştiriyor.
+ */
 internal class Awake(private val app:Context) {
     private val cpu by lazy { app.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"androp:aktarim")?.apply { setReferenceCounted(false) } }
-    @Suppress("DEPRECATION") private val radio by lazy { app.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"androp:aktarim")?.apply { setReferenceCounted(false) } }
     private var held=false
-    fun hold() { held=true; runCatching { cpu?.acquire(6*3600*1000L) }; runCatching { radio?.acquire() } }
-    fun free() { if(!held) return; held=false; runCatching { if(cpu?.isHeld==true) cpu?.release() }; runCatching { if(radio?.isHeld==true) radio?.release() } }
+    fun hold() { held=true; runCatching { cpu?.acquire(6*3600*1000L) } }
+    fun free() { if(!held) return; held=false; runCatching { if(cpu?.isHeld==true) cpu?.release() } }
 }
diff --git a/app/src/main/java/com/erkamyazilim/androp/transfer/Meter.kt b/app/src/main/java/com/erkamyazilim/androp/transfer/Meter.kt
index a4c9985..89d9d86 100644
--- a/app/src/main/java/com/erkamyazilim/androp/transfer/Meter.kt
+++ b/app/src/main/java/com/erkamyazilim/androp/transfer/Meter.kt
@@ -3,7 +3,6 @@ package com.erkamyazilim.androp
 
 import android.net.TrafficStats
 import android.net.wifi.WifiManager
-import android.net.wifi.p2p.WifiP2pManager
 import android.os.Build
 import android.os.SystemClock.elapsedRealtime
 import androidx.core.app.NotificationCompat
@@ -17,7 +16,7 @@ class Meter(private val app:Androp) {
     private var job:Job?=null
     private var start=0L
     private var sent=0L
-    private var channel:WifiP2pManager.Channel?=null
+    private var stall=0L
 
     fun quality(value:Int) {
         if(done.isCompleted) return
@@ -63,13 +62,7 @@ class Meter(private val app:Androp) {
             if(info.frequency>0) data.wifi=info.frequency
             if(info.linkSpeed>0) data.speed=info.linkSpeed
         }
-        if(Build.VERSION.SDK_INT>=29) runCatching {
-            val manager=app.getSystemService(WifiP2pManager::class.java)!!
-            val c=channel ?: manager.initialize(app,app.mainLooper,null)?.also { channel=it } ?: return
-            manager.requestGroupInfo(c) { group ->
-                runCatching { if(!done.isCompleted && group!=null && group.frequency>0) data.direct=group.frequency }
-            }
-        }
+        // Wi‑Fi Direct'e soru sorulmaz: ölçüm, ölçtüğü hatta dokunmamalı.
     }
     fun begin(incoming:Boolean,cable:Boolean,total:Long) {
         if(job!=null) return
@@ -78,20 +71,20 @@ class Meter(private val app:Androp) {
         data.cable=cable
         start=elapsedRealtime()
         data.changed-=start
+        // Ekran çizimi aktarımı bekletiyor mu? Ana iş parçacığının en uzun gecikmesi.
+        app.scope.launch { while(!done.isCompleted && job?.isCancelled!=true) { val t=elapsedRealtime(); delay(100); stall=maxOf(stall,elapsedRealtime()-t-100) } }
         job=app.scope.launch(Dispatchers.IO) {
             runCatching {
-                try {
+                run {
                     if(!cable) {
                         counters()
                         do {
                             frequencies()
                             withTimeoutOrNull(2000) { done.await() }
                             counters()
-                            data.trace+="${(elapsedRealtime()-start)/1000}sn ${data.bytes/1000000}MB ${data.wifi ?: 0}/${data.direct ?: 0}"
+                            data.trace+="${(elapsedRealtime()-start)/1000}sn ${data.bytes/1000000}MB takılma ${stall}ms".also { stall=0 }
                         } while(isActive && !done.isCompleted)
                     }
-                } finally {
-                    if(Build.VERSION.SDK_INT>=27) runCatching { channel?.close() }
                 }
                 done.await()
                 ensureActive()
diff --git a/app/src/main/java/com/erkamyazilim/androp/transfer/MeterReport.kt b/app/src/main/java/com/erkamyazilim/androp/transfer/MeterReport.kt
index cc81d65..699171a 100644
--- a/app/src/main/java/com/erkamyazilim/androp/transfer/MeterReport.kt
+++ b/app/src/main/java/com/erkamyazilim/androp/transfer/MeterReport.kt
@@ -67,7 +67,7 @@ internal class Measurement {
         fun ms(n:Long?)=n?.let { "$it ms" } ?: UNKNOWN_VALUE
         appendLine("$phone · Androp $version · ${if(incoming) "Alan" else "Gönderen"}")
         if(broke.isNotEmpty()) { appendLine("KOPTU: $broke") }
-        if(trace.isNotEmpty()) { appendLine("Son anlar: "+synchronized(trace) { trace.takeLast(6).joinToString(" | ") }) }
+        if(trace.isNotEmpty()) { appendLine("Son anlar: "+synchronized(trace) { trace.takeLast(8).joinToString(" | ") }) }
         appendLine("Dosya ${number(total/1e6)} MB · ${ms(duration)}")
         if(bytes!=total) appendLine("Bu oturum ${number(bytes/1e6)} MB")
         appendLine("Ortalama "+if(duration>0) "${number(bytes/1000.0/duration)} MB/s" else UNKNOWN_VALUE)
diff --git a/app/src/main/java/com/erkamyazilim/androp/transfer/TransferRepository.kt b/app/src/main/java/com/erkamyazilim/androp/transfer/TransferRepository.kt
index 8488e9c..a313ba9 100644
--- a/app/src/main/java/com/erkamyazilim/androp/transfer/TransferRepository.kt
+++ b/app/src/main/java/com/erkamyazilim/androp/transfer/TransferRepository.kt
@@ -172,8 +172,10 @@ class TransferRepository(val app:Androp) {
         val open=permitted && home && config.enabled && !group.active
         // Uygulama kapalıyken ya da süreli görünürlük bitince: yalnızca izin verilenler için, az güçle.
         val quiet=!open && app.standby && config.waiting() && home && !group.active && radios.state.value.ready
-        engine.scan(open || quiet || (permitted && retrying && current.incoming),
-            permitted && ((home && (config.enabled || group.active)) || (retrying && !current.incoming)),quiet)
+        // Kopan aktarım ekrana bağlı değildir: uygulama önde de arkada da olsa aramayı sürdürür.
+        val back=retrying && (permitted || radios.state.value.bt)
+        engine.scan(open || quiet || (back && current.incoming),
+            permitted && home && (config.enabled || group.active) || back && !current.incoming,quiet)
         if(engine.loop==null) near.sync(open && foreground && config.near && !cable.room.value.open)
     }
     fun found(p:Peer) {
@@ -186,7 +188,7 @@ class TransferRepository(val app:Androp) {
             // Kablo çıktı, cihaz hâlâ yakında: beklemeden kablosuz sürer.
             if(wired && !current.incoming && !current.connected) { engine.connect(p.endpoint); return }
             // Denemeler bittikten sonra cihaz yeniden yaklaşırsa kendiliğinden bağlan.
-            if(!current.incoming && !current.connected && current.attempt>=3) { current=current.copy(attempt=1); retry() }
+            if(!current.incoming && !current.connected && engine.loop==null) reach(p.endpoint)
         }
         else if(current.stage==Stage.Home) current=current.copy(peers=current.peers.filterNot { it.id==p.id }+p)
     }
@@ -978,18 +980,34 @@ class TransferRepository(val app:Androp) {
         // Kablosuz koptu ama kablo takılı: oradan sürer.
         if(id!=CABLE) cable.room.value.let { if(it.ready) it.peer?.let(::cableReady) }
     }
+    /** Son yeniden bağlanma isteği; aynı cihaza üst üste istek gitmez. */
+    private var reached="" to 0L
+    private fun reach(id:String) {
+        val now=SystemClock.elapsedRealtime()
+        if(reached.first==id && now-reached.second<6000) return
+        reached=id to now
+        engine.connect(id)
+    }
+    /** Yeniden bağlanırken çıkan sorun, sıradaki kopma raporunda görünür. */
+    fun trouble(text:String) { if(current.stage==Stage.Lost) meter?.note(text) }
     fun retry() {
         retry?.cancel()
         retry=scope.launch {
-            repeat(3) {
-                delay(if(it==0) 1500 else 8000)
+            val until=SystemClock.elapsedRealtime()+600000
+            var n=0
+            while(SystemClock.elapsedRealtime()<until) {
+                delay(if(n==0) 1500 else if(n<3) 7000 else 12000)
                 if(current.stage!=Stage.Lost || current.connected) return@launch
-                current=current.copy(attempt=it+1)
-                if(!current.incoming) engine.connect(current.peer!!.endpoint)
-                else scan()
+                n++
+                current=current.copy(attempt=minOf(n,3))
+                // İki uçta da: başlayamamış arama ya da görünürlük burada yeniden başlar.
+                scan()
+                if(!current.incoming) {
+                    if(n%3==0) { engine.searchAgain(); if(current.stage!=Stage.Lost || current.connected) return@launch }
+                    if(engine.loop==null) reach(current.peer!!.endpoint)
+                }
             }
             // Kimse dönmezse bildirim sonsuza dek açık kalmasın; inen kısım yine saklanır.
-            delay(600000)
             if(current.stage==Stage.Lost && !current.connected && !group.active) { warn(R.string.disconnected); reset(true) }
         }
     }

=== NearbyEngine.kt (son hali)
    internal fun peer(id:String,text:String):Peer? {
        val parts=text.split('|')
        if(parts.size!=3 || parts[2].length!=8) return null
        return Peer(id,parts[0],parts[1].toIntOrNull()?.coerceIn(0,5) ?: 0,parts[2])
    }
    private val lifecycle=object:ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id:String,info:ConnectionInfo) {
            val other=peer(id,info.endpointName)
            if(other==null || !repo.allow(other,info.isIncomingConnection)) {
                client.rejectConnection(id)
                return
            }
            link=info.rawAuthenticationToken
            client.acceptConnection(id,payloads).addOnFailureListener { repo.lost(id) }
        }
        override fun onConnectionResult(id:String,result:ConnectionResolution) {
            if(result.status.isSuccess) repo.connected(id) else repo.lost(id)
        }
        override fun onBandwidthChanged(id:String,info:BandwidthInfo) {
            if(id==repo.current.peer?.endpoint) runCatching { repo.meter?.quality(info.quality) }
        }
        override fun onDisconnected(id:String) { repo.lost(id,"Nearby bağlantıyı kapattı") }
    }
    private val losses=mutableMapOf<String,Job>()
    private var watchdog:Job?=null
    private var adGeneration=0
    private var generation=0
    private fun lostLater(id:String) {
        losses.getOrPut(id) {
            app.scope.launch {
                delay(8000)
                losses.remove(id)
                repo.removePeer(id)
            }
        }
    }
    fun restartAdvertising() {
        if(advertising!=null) client.stopAdvertising()
        advertising=null
        repo.scan()
    }
    private fun discovery(token:Int)=object:EndpointDiscoveryCallback() {
        override fun onEndpointFound(id:String,info:DiscoveredEndpointInfo) {
            if(token!=generation || !discovering) return
            losses.remove(id)?.cancel()
            peer(id,info.endpointName)?.let { repo.found(it) }
        }
        override fun onEndpointLost(id:String) { if(token==generation && discovering) lostLater(id) }
    }
    private var flying:Pair<Long,CompletableDeferred<Unit>>?=null
    /** Gönderilen parça Nearby'de tümüyle kapandı mı? Kapanmadan yenisi başlatılmaz. */
    fun landed(id:Long) { flying?.let { if(it.first==id) it.second.complete(Unit) } }
    /** [low]: uygulama kapalıyken yalnızca düşük güçlü Bluetooth ile görünür. */
    fun scan(show:Boolean,find:Boolean,low:Boolean=false) {
        val sign=(if(low) "$name|az" else name)+if(repo.calm) "|sakin" else ""
        if(!find) {
            watchdog?.cancel()
            watchdog=null
            if(discovering && repo.current.stage==Stage.Home) repo.current.peers.forEach { lostLater(it.endpoint) }
        } else if(watchdog==null) {
            watchdog=app.scope.launch {
                var emptySince=android.os.SystemClock.elapsedRealtime()
                while(isActive) {
                    delay(1000)
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(advertising==null && repo.config.enabled && repo.current.stage==Stage.Home) repo.scan()
                    if(repo.current.peers.isNotEmpty()) emptySince=now
                    else if(now-emptySince>=25000 && repo.current.stage==Stage.Home) {
                        client.stopDiscovery()
                        discovering=false
                        delay(600)
                        repo.scan()
                        emptySince=android.os.SystemClock.elapsedRealtime()
                    }
                }
            }
        }
        if(advertising!=null && (!show || advertising!=sign)) {
            client.stopAdvertising()
            advertising=null
        }
        if(!find && discovering) {
            client.stopDiscovery()
            discovering=false
        }
        if(show && advertising==null) {
            val token=++adGeneration
            advertising=sign
            client.startAdvertising(name,app.packageName,lifecycle,AdvertisingOptions.Builder().setStrategy(strategy).setLowPower(low)
                .setConnectionType(if(low || repo.calm) ConnectionType.BALANCED else ConnectionType.DISRUPTIVE).build())
                .addOnFailureListener { if(token==adGeneration) advertising=null; repo.trouble("görünme başlamadı: ${it.message}") }
        }
        if(find && !discovering) {
            val token=++generation
            discovering=true
            client.startDiscovery(app.packageName,discovery(token),DiscoveryOptions.Builder().setStrategy(strategy).build())
                .addOnFailureListener { if(token==generation) discovering=false; repo.trouble("arama başlamadı: ${it.message}") }
        }
    }
    /** Kopuk hatta arama sonuç vermiyorsa sıfırdan başlatılır. */
    suspend fun searchAgain() {
        if(!discovering) return
        client.stopDiscovery(); discovering=false
        delay(600)
        repo.scan()
    }
    fun connect(id:String) {
        if(id==CABLE) { repo.cable.join(); return }
        // Hız için Wi-Fi serbestçe kullanılır; grup gönderiminde her cihazda yeniden kurulmasın diye dokunulmaz.
        client.requestConnection(name,id,lifecycle,ConnectionOptions.Builder().setConnectionType(if(repo.group.active || repo.calm) ConnectionType.BALANCED else ConnectionType.DISRUPTIVE).build()).addOnFailureListener { repo.lost(id) }
    }
    fun send(msg:Message) {
        val id=repo.current.peer?.endpoint ?: return
        if(id==CABLE) { repo.cable.text(codec.encodeToString(msg)); return }
        loop?.let { other -> val text=codec.encodeToString(msg); app.scope.launch { if(lag>0) delay(lag) else yield(); if(other.current.peer!=null) other.receive(codec.decodeFromString(text)) }; return }
        val bytes=codec.encodeToString(msg).encodeToByteArray()
        fun write(frame:ByteArray) {
            client.sendPayload(id,Payload.fromBytes(frame)).addOnFailureListener { repo.lost(id,"ileti gitmedi: $it") }
        }
        if(bytes.size<=32768) return write(bytes)
        val count=(bytes.size+21999)/22000
        if(count>512) { repo.warn(R.string.large); repo.reset(); return }
        val token=uuid()
        repeat(count) { i ->
            val offset=i*22000
            val data=Base64.encodeToString(bytes,offset,minOf(22000,bytes.size-offset),Base64.NO_WRAP)
            write(codec.encodeToString(Chunk(type="chunk",id=token,index=i,count=count,data=data)).encodeToByteArray())
        }
=== TransferRepository.kt parçaları
    fun scan() {
        // Androp Web açıkken arama durur: ikisi aynı Wi‑Fi radyosunu paylaşır.
        val home=current.stage==Stage.Home && current.peer==null && !app.web.running
        val retrying=current.stage==Stage.Lost && !current.connected
        val open=permitted && home && config.enabled && !group.active
        // Uygulama kapalıyken ya da süreli görünürlük bitince: yalnızca izin verilenler için, az güçle.
        val quiet=!open && app.standby && config.waiting() && home && !group.active && radios.state.value.ready
        // Kopan aktarım ekrana bağlı değildir: uygulama önde de arkada da olsa aramayı sürdürür.
        val back=retrying && (permitted || radios.state.value.bt)
        engine.scan(open || quiet || (back && current.incoming),
            permitted && home && (config.enabled || group.active) || back && !current.incoming,quiet)
        if(engine.loop==null) near.sync(open && foreground && config.near && !cable.room.value.open)
    }
    fun found(p:Peer) {
        if(current.stage==Stage.Home && current.peers.none { it.id==p.id }) haptic.play("found")
        if(current.stage==Stage.Lost && p.id==current.peer?.id) {
            // Kablo yeniden takıldıysa öncelik ondadır.
            if(current.connected || current.peer?.endpoint==CABLE && cable.room.value.ready) return
            val wired=current.peer?.endpoint==CABLE
            current=current.copy(peer=p)
            // Kablo çıktı, cihaz hâlâ yakında: beklemeden kablosuz sürer.
            if(wired && !current.incoming && !current.connected) { engine.connect(p.endpoint); return }
            // Denemeler bittikten sonra cihaz yeniden yaklaşırsa kendiliğinden bağlan.
            if(!current.incoming && !current.connected && engine.loop==null) reach(p.endpoint)
        }
        else if(current.stage==Stage.Home) current=current.copy(peers=current.peers.filterNot { it.id==p.id }+p)
    }
    fun removePeer(id:String) { current=current.copy(peers=current.peers.filterNot { it.endpoint==id }) }
    fun choose(p:Peer) {
        if(current.peer!=null || !permitted) return
        current=State(Stage.Pick,p,peers=listOf(p)+current.peers.filterNot { it.id==p.id })
        scan()
        engine.connect(p.endpoint)
        timeout=scope.launch { delay(20000); if(!current.connected) { ending=L("Bağlanılamadı","Couldn’t connect"); warn(R.string.connection_failed); reset() } }
    }
    /** Kabloyla bağlanan cihazı seçer; radyoya ve görünürlüğe bakılmaz. */
    fun chooseCable(p:Peer) {
        if(current.peer!=null || current.stage!=Stage.Home) return
        current=State(Stage.Pick,p)
        scan()
        engine.connect(CABLE)
        timeout=scope.launch { delay(20000); if(!current.connected) { ending=L("Bağlanılamadı","Couldn’t connect"); warn(R.string.connection_failed); reset() } }
    }
    /** Kablo hattı kuruldu. Yarım kalan aktarım bu cihazlaysa hemen kablodan sürer. */
    fun cableReady(p:Peer) {
        if(current.stage!=Stage.Lost || current.connected || current.peer?.id!=p.id) return
        current=current.copy(peer=p)
        if(!current.incoming) engine.connect(CABLE)
    }
    /** Karşı taraf kabloyu onayladı; o sırada kablosuz da denenmiş olabilir. */
    fun adopt(p:Peer) { if(current.stage==Stage.Lost && !current.connected && current.peer?.id==p.id) current=current.copy(peer=p) }
    fun allow(p:Peer,inbound:Boolean):Boolean {
        // Kabloyu takan zaten bu ekranı açmıştır; dosya yine ayrıca onaylanır.
        if(p.endpoint==CABLE && inbound && (current.stage==Stage.Home && current.peer==null || current.stage==Stage.Done && current.peer?.endpoint==CABLE) && !group.active) {
            if(current.stage==Stage.Done) reset()
            gated=false
            current=State(peer=p,incoming=true)
            scan()
            return true
        }
        if(current.stage==Stage.Home && inbound && current.peer==null && !group.active && (permitted && config.enabled || app.standby && config.admits(p.id))) {
            gated=!(permitted && config.enabled) && config.back!=BACK_ALL
            current=State(peer=p,incoming=true)
            scan()
            return true
        }
        return current.peer==p && !inbound && current.stage==Stage.Pick ||
            current.stage==Stage.Lost && p.id==current.peer?.id && inbound==current.incoming &&
                !current.connected && run { current=current.copy(peer=p); true }
    }
    fun connected(id:String) {
        if(id!=current.peer?.endpoint) return
        timeout?.cancel()
        retry?.cancel()
        current=current.copy(connected=true)
        scan()
        engine.send(Message("hello",level=level,name=config.name,color=config.color,deviceId=config.id,block=limit,
            proof=if(current.incoming) "" else proof(config.keys[current.peer?.id].orEmpty(),engine.link,config.id)))
        if(current.stage==Stage.Lost && !current.incoming) sending=scope.launch {
            // Özeti sonradan gidecek dosya varsa karşı ucun sürümü bilinmeden sürdürülmez.
            negotiate(if(hashes.isEmpty() && !requiresTwo) 1500 else 20000)
            if(requiresTwo && !late || !modern && hashes.isNotEmpty()) fail() else offer()
        }
        else if(current.stage==Stage.Pick) {
            val rows=group.rows.ifEmpty { shared.value }
            if(rows.isEmpty()) query() else send(rows)
        }
        else if(current.stage==Stage.Home) timeout=scope.launch { delay(1800000); if(current.stage==Stage.Home) reset() }
    }
    private var packages=listOf<String>()
    fun query(names:List<String> = packages) {
        packages=names
        if(current.connected && current.stage==Stage.Pick)
            names.chunked(80).forEach { engine.send(Message("pkgQuery",packages=it)) }
    }
    fun lost(id:String,why:String="bilinmiyor") {
        if(current.peer?.endpoint!=id || current.stage==Stage.Done) return
        if(current.stage==Stage.Lost && !current.connected) return
        if(current.stage==Stage.Active) { runCatching { meter?.broke("$why · ${current.safe/1000000} MB güvende · dosya ${index+1}/${current.items.size}, ${if(calm) "sakin" else "hızlı"} kip, parça ${part+1}/${item?.parts?.size ?: 0}, konum $position") }; meter=newMeter() } else resetMeter()
        if(current.stage==Stage.Active && id!=CABLE) calmUntil=SystemClock.elapsedRealtime()+1800000
        hello=CompletableDeferred()
        modern=false
        late=false
        if(current.incoming && current.stage==Stage.Active) flushLater()
        if(current.stage !in listOf(Stage.Active,Stage.Lost)) { ending=L("Bağlanılamadı","Couldn’t connect"); warn(if(current.stage==Stage.Pick && !current.connected) R.string.connection_failed else R.string.disconnected); reset(); return }
        engine.fragments.clear()
        sending?.cancel()
        active=null
        incomingId=null
        success=null
        requested=false
        buffer=null
        freshReader()
        // Uygulama arkadayken de yeniden bağlanabilsin; bildirim zaten açık.
        if(!permitted && !foreground) permitted=radios.state.value.ready
        proofNeeded=proofNeeded || current.verified
        current=current.copy(stage=Stage.Lost,connected=false,verified=false,bytes=current.safe,attempt=0)
        engine.drop(id)
        haptic.play("error")
        scan()
        retry()
        // Kablosuz koptu ama kablo takılı: oradan sürer.
        if(id!=CABLE) cable.room.value.let { if(it.ready) it.peer?.let(::cableReady) }
    }
    /** Son yeniden bağlanma isteği; aynı cihaza üst üste istek gitmez. */
    private var reached="" to 0L
    private fun reach(id:String) {
        val now=SystemClock.elapsedRealtime()
        if(reached.first==id && now-reached.second<6000) return
        reached=id to now
        engine.connect(id)
    }
    /** Yeniden bağlanırken çıkan sorun, sıradaki kopma raporunda görünür. */
    fun trouble(text:String) { if(current.stage==Stage.Lost) meter?.note(text) }
    fun retry() {
        retry?.cancel()
        retry=scope.launch {
            val until=SystemClock.elapsedRealtime()+600000
            var n=0
            while(SystemClock.elapsedRealtime()<until) {
                delay(if(n==0) 1500 else if(n<3) 7000 else 12000)
                if(current.stage!=Stage.Lost || current.connected) return@launch
                n++
                current=current.copy(attempt=minOf(n,3))
                // İki uçta da: başlayamamış arama ya da görünürlük burada yeniden başlar.
                scan()
                if(!current.incoming) {
                    if(n%3==0) { engine.searchAgain(); if(current.stage!=Stage.Lost || current.connected) return@launch }
                    if(engine.loop==null) reach(current.peer!!.endpoint)
                }
            }
            // Kimse dönmezse bildirim sonsuza dek açık kalmasın; inen kısım yine saklanır.
            if(current.stage==Stage.Lost && !current.connected && !group.active) { warn(R.string.disconnected); reset(true) }
        }
    }
    private fun freshReader() { readingBlock=false; val old=reader; reader=ReadAhead(scope) { app.input(it) }; old.close() }
