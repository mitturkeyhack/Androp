@file:Suppress("DEPRECATION","MissingPermission")
package com.erkamyazilim.androp

import android.app.*
import android.content.*
import android.net.*
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.net.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Açık Androp Web bağlantısı. [error] doluysa kullanıcıya gösterilir; [url] boşsa henüz hazır değildir. */
data class WebSession(val mode:String,val hotspot:Boolean,val url:String="",val ssid:String="",val pass:String="",val error:String="",val name:String="")

fun wifiCode(ssid:String,pass:String):String {
    fun esc(s:String)=s.replace(Regex("([\\\\;,:\"])"),"\\\\$1")
    return "WIFI:T:${if(pass.isEmpty()) "nopass" else "WPA"};S:${esc(ssid)};P:${esc(pass)};;"
}
private fun addresses()=runCatching { NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
    .flatMap { n -> n.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { n.name to it } } }.getOrDefault(emptyList())

/** Sunucuyu ekrandan bağımsız yaşatır: ekran kapansa, uygulama arkaya alınsa da aktarım sürer. */
class WebShare(private val app:Androp) {
    val session=MutableStateFlow<WebSession?>(null)
    val stats=MutableStateFlow(WebStats())
    val clients=MutableStateFlow<List<WebClient>>(emptyList())
    val store=StoreSearch(app.scope)
    var host:PhoneHost?=null; private set
    val running get()=session.value!=null
    private val wifi=app.getSystemService(WifiManager::class.java)!!
    private val cm=app.getSystemService(ConnectivityManager::class.java)!!
    private var server:WebServer?=null
    private var work:Job?=null
    private var link:Job?=null
    private var spot:WifiManager.LocalOnlyHotspotReservation?=null
    private var watch:ConnectivityManager.NetworkCallback?=null
    private var round=0
    private var names:LocalName?=null

    fun start(mode:String,rows:List<WebItem>,apps:List<Item> = emptyList()) {
        stop()
        val phone=PhoneHost(app,mode,rows,store.state)
        val web=WebServer(phone)
        host=phone; server=web
        session.value=WebSession(mode,false)
        app.repo.scan()
        store.start(apps)
        runCatching { ContextCompat.startForegroundService(app,Intent(app,WebService::class.java)) }
        work=app.scope.launch {
            launch { web.stats.collect { stats.value=it } }
            launch { web.clients.collect { next ->
                val new=next.filter { it.access==Access.pending }-clients.value.toSet()
                if((next-clients.value.toSet()).any { it.known }) app.repo.haptic.play("paired")
                clients.value=next
                val c=new.lastOrNull()
                if(c!=null) {
                    app.repo.haptic.play("found")
                    if(!app.repo.foreground) runCatching { app.manager.notify(4,app.notice("offer").setContentTitle("${c.name} bağlanmak istiyor").setContentText("Kod ${c.code} · onaylamak için dokun").setAutoCancel(true).setPriority(1).build()) }
                }
                if(next.none { it.access==Access.pending }) app.manager.cancel(4)
            } }
            while(true) {
                delay(60000)
                // Unutulan bağlantı pili tüketmesin ve açık kapı kalmasın.
                if(!stats.value.busy && System.nanoTime()/1000000-web.lastSeen>1_800_000) { app.repo.files.notices.tryEmit("Androp Web yarım saat kullanılmadığı için kapandı"); stop() }
            }
        }
        connect(wifiAddress()==null)
    }
    fun add(rows:List<WebItem>) { host?.list?.update { old -> old+rows.filter { r -> old.none { it.source==r.source } } } }
    fun say(text:String) { server?.say(text); app.repo.haptic.play("start") }
    /** Hatırlanan tarayıcıyı siler; o an bağlıysa bağlantısı da düşer. */
    fun forget(print:String) {
        app.data.change { it.copy(browsers=it.browsers-print) }
        server?.forget { fingerprint(it)==print }
    }
    fun answer(client:WebClient,allow:Boolean,remember:Boolean=false) { server?.answer(client.token,allow,remember); app.repo.haptic.play(if(allow) "start" else "select") }

    /** [hotspot] true ise telefon kendi ağını açar, değilse bağlı olduğu Wi‑Fi kullanılır. */
    fun connect(hotspot:Boolean) {
        val now=session.value ?: return
        release()
        val id=++round
        session.value=WebSession(now.mode,hotspot)
        link=app.scope.launch { if(hotspot) openSpot(id) else useWifi(id) }
    }
    private fun fail(id:Int,text:String) { if(id==round) session.update { it?.copy(url="",error=text) } }
    private suspend fun listen(id:Int,ip:InetAddress,ssid:String="",pass:String="") {
        val web=server ?: return
        try {
            val url=withContext(Dispatchers.IO) { web.listen(ip) }
            if(id!=round) return
            session.update { it?.copy(url=url,ssid=ssid,pass=pass,error="",name="") }
            names?.close()
            // Sabit ad bulunursa adres her seferinde aynı olur; bulunamazsa IP ile sürer.
            val dns=LocalName(app,ip).also { names=it }
            val name=withContext(Dispatchers.IO) { dns.claim("androp","androp-"+app.data.settings.value.id.take(3)) } ?: return
            if(id==round) { web.alias=name; session.update { it?.copy(name="http://$name:"+url.substringAfterLast(':')) } }
        } catch(e:CancellationException) { throw e } catch(e:Exception) { fail(id,"Bağlantı açılamadı. Yeniden dene.") }
    }
    // VPN de kendini Wi‑Fi gibi gösterir; onun adresine karşı cihaz ulaşamaz.
    private fun wifiNetwork()=cm.allNetworks.firstOrNull { n -> cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) }==true }
    private fun ip(p:LinkProperties?)=p?.linkAddresses?.map { it.address }?.filterIsInstance<Inet4Address>()?.firstOrNull { !it.isLinkLocalAddress }
    private fun wifiAddress()=wifiNetwork()?.let { ip(cm.getLinkProperties(it)) }
    private fun useWifi(id:Int) {
        if(wifiAddress()==null) return fail(id,"Telefon bir Wi‑Fi ağına bağlı değil.")
        var last:InetAddress?=null
        val callback=object:ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network:Network,p:LinkProperties) {
                val next=ip(p) ?: return
                app.scope.launch { if(id==round && (next!=last || session.value?.error?.isNotEmpty()==true)) { last=next; listen(id,next) } }
            }
            override fun onLost(network:Network) { app.scope.launch { if(id==round && wifiAddress()==null) { last=null; fail(id,"Wi‑Fi bağlantısı kesildi. Bağlanınca kaldığı yerden sürer.") } } }
        }
        watch=callback
        cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),callback)
    }
    private suspend fun openSpot(id:Int) {
        if(sdk<26) return fail(id,"Bu Android sürümü kendi ağını açamıyor. İki cihazı aynı Wi‑Fi'ye bağla.")
        val before=addresses().map { it.second }.toSet()
        val result=CompletableDeferred<Any>()
        try {
            wifi.startLocalOnlyHotspot(object:WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r:WifiManager.LocalOnlyHotspotReservation) { if(id!=round || !result.complete(r)) r.close() else spot=r }
                override fun onFailed(reason:Int) { result.complete(reason) }
                override fun onStopped() { spot=null; fail(id,"Telefonun ağı kapandı. Yeniden dene.") }
            },null)
        } catch(e:SecurityException) { return fail(id,if(sdk<33) "Telefonun ağını açmak için konum açık ve konum izni verilmiş olmalı." else "Yakındaki cihazlar izni gerekli.") }
        catch(e:IllegalStateException) { return fail(id,"Önceki ağ henüz kapanmadı. Birkaç saniye sonra yeniden dene.") }
        val r=withTimeoutOrNull(20000) { result.await() } ?: return fail(id,"Telefon ağını açamadı. Wi‑Fi'yi kapatıp açarak yeniden dene.")
        if(r !is WifiManager.LocalOnlyHotspotReservation) return fail(id,when(r) {
            WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE -> "Kişisel erişim noktası açık. Onu kapatıp yeniden dene."
            WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED -> "Bu telefonda ağ açmak engellenmiş. İki cihazı aynı Wi‑Fi'ye bağla."
            else -> "Telefon ağını açamadı. Wi‑Fi'yi kapatıp açarak yeniden dene."
        })
        val (ssid,pass)=if(sdk>=30) r.softApConfiguration.let { it.ssid.orEmpty() to it.passphrase.orEmpty() } else (r.wifiConfiguration?.SSID.orEmpty() to r.wifiConfiguration?.preSharedKey.orEmpty())
        repeat(48) {
            val now=addresses()
            val fresh=now.filter { it.second !in before }
            val ip=(fresh.firstOrNull { it.first.startsWith("ap") || it.first.startsWith("swlan") || it.first.startsWith("softap") || it.first.startsWith("wlan") } ?: fresh.firstOrNull()
                ?: now.firstOrNull { it.first.startsWith("ap") || it.first.startsWith("swlan") || it.first.startsWith("softap") })?.second
            if(ip!=null) return listen(id,ip,ssid.trim('"'),pass.trim('"'))
            delay(250)
        }
        fail(id,"Telefonun ağı açıldı ama adres alınamadı. Yeniden dene.")
    }
    private fun release() {
        round++
        names?.let { n -> app.scope.launch(Dispatchers.IO) { n.close() } }; names=null
        server?.alias=""
        link?.cancel(); link=null
        watch?.let { runCatching { cm.unregisterNetworkCallback(it) } }; watch=null
        if(sdk>=26) runCatching { spot?.close() }
        spot=null
    }
    fun stop() {
        if(session.value==null) return
        session.value=null
        release()
        work?.cancel(); work=null
        store.stop()
        val web=server; val phone=host
        server=null; host=null
        app.scope.launch(Dispatchers.IO) {
            web?.close()
            phone?.discard()
            withContext(Dispatchers.Main) { phone?.flush() }
            if(!running) app.clearWebCache()
        }
        phone?.items?.forEach { if(it.source.startsWith("content://") && !it.source.startsWith("content://media/")) runCatching { app.contentResolver.releasePersistableUriPermission(Uri.parse(it.source),Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        clients.value=emptyList(); stats.value=WebStats()
        app.manager.cancel(4)
        app.stopService(Intent(app,WebService::class.java))
        app.repo.scan()
    }
}

class WebService:Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var awake:PowerManager.WakeLock?=null
    private var radio:WifiManager.WifiLock?=null
    override fun onBind(intent:Intent?):IBinder?=null
    private fun show(s:WebSession?,w:WebStats,clients:List<WebClient>) {
        val who=clients.firstOrNull { it.access==Access.ok }?.name
        val text=when {
            s==null || s.url.isEmpty() -> "Hazırlanıyor…"
            who==null -> "Cihazın bağlanması bekleniyor"
            w.busy -> w.current
            w.sent+w.received>0 -> mb(w.sent+w.received)+" aktarıldı"
            else -> "Bağlı"
        }
        startForeground(3,notice("transfer").setContentTitle("Androp Web"+(who?.let { " · $it" } ?: "")).setContentText(text).setOngoing(true)
            .addAction(0,"Durdur",PendingIntent.getBroadcast(this,3,Intent(this,Actions::class.java).setAction("web-stop"),PendingIntent.FLAG_IMMUTABLE)).build())
    }
    override fun onCreate() {
        super.onCreate()
        val web=(application as Androp).web
        show(web.session.value,web.stats.value,web.clients.value)
        awake=getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"androp:web")?.apply { setReferenceCounted(false); acquire(6*3600*1000L) }
        radio=(applicationContext.getSystemService(WifiManager::class.java))?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"androp:web")?.apply { setReferenceCounted(false); acquire() }
        scope.launch {
            combine(web.session,web.stats,web.clients) { s,w,c -> Triple(s,w,c) }.conflate().collect { (s,w,c) -> if(s==null) stopSelf() else show(s,w,c); delay(1000) }
        }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int)=START_NOT_STICKY
    override fun onDestroy() {
        scope.cancel()
        runCatching { awake?.release() }; runCatching { radio?.release() }
        super.onDestroy()
    }
}
