package com.erkamyazilim.androp

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import android.net.wifi.WifiManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.LifecycleStartEffect

private fun addresses()=NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
    .filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }

@Suppress("DEPRECATION","MissingPermission")
@Composable fun WebPage(repo:TransferRepository,exit:()->Unit) {
    var files by remember { mutableStateOf<List<Item>?>(null) }
    val scope=rememberCoroutineScope()
    val app=repo.app
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            if(uris.isNotEmpty()) files=withContext(Dispatchers.IO) { uris.mapNotNull { runCatching { app.document(it) }.getOrNull() } }
        }
    }
    Page {
        EkranBasligi("Androp Web")
        val rows=files
        if(rows==null) {
            Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.radialGradient(listOf(soft,Color.Transparent))),contentAlignment=Alignment.Center) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                    Box(Modifier.size(64.dp).background(soft,RoundedCornerShape(20.dp)),contentAlignment=Alignment.Center) { Symbol(R.drawable.phone,30) }
                    Symbol(R.drawable.send,22)
                    Box(Modifier.size(64.dp).background(soft,RoundedCornerShape(20.dp)),contentAlignment=Alignment.Center) { Symbol(R.drawable.doc,30) }
                }
            }
            Text("iPhone'a ya da bilgisayara uygulama kurmadan, tarayıcıdan dosya gönder ve al.",color=muted,fontSize=15.sp,lineHeight=21.sp)
            Label("NASIL ÇALIŞIR")
            Group {
                listOf("Göndermek istediğin dosyaları seç","Diğer cihaz aynı Wi‑Fi'de olsun ya da ekranda çıkan Wi‑Fi'ye bağlansın","Ekrandaki QR kodu okutsun veya adresi tarayıcıya yazsın").forEachIndexed { i,s ->
                    Entry(i) {
                        Box(Modifier.size(28.dp).background(soft,CircleShape),contentAlignment=Alignment.Center) { Line("${i+1}",size=13,color=blue) }
                        Text(s,Modifier.weight(1f),fontSize=14.sp,lineHeight=19.sp)
                    }
                }
            }
            Caption("Bağlantı tek kullanımlık şifreyle korunur. Yalnızca güvendiğin ağlarda kullan.")
            AnaButon("Dosya seç",Modifier.fillMaxWidth()) { picker.launch(arrayOf("*/*")) }
            AnaButon("Sadece telefona yükleme al",Modifier.fillMaxWidth(),primary=false) { files=emptyList() }
        } else {
            val server=remember { WebServer(app,rows) }
            val address by server.address.collectAsState()
            val count by server.clients.collectAsState()
            var wifi by remember { mutableStateOf("") }
            LifecycleStartEffect(server) {
                var hot:WifiManager.LocalOnlyHotspotReservation?=null
                var stopped=false
                fun fail() { if(!stopped) { repo.warn(R.string.error); files=null } }
                fun start(ip:InetAddress) {
                    scope.launch { try { server.serve(ip) } catch(e:Exception) { fail() } }
                }
                runCatching {
                    val cm=app.getSystemService(ConnectivityManager::class.java)!!
                    val network=cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true }
                    val ip=network?.let { cm.getLinkProperties(it)?.linkAddresses?.map { a -> a.address }?.filterIsInstance<Inet4Address>()?.firstOrNull() }
                    if(ip!=null) start(ip)
                    else if(sdk>=26) {
                        val before=addresses()
                        app.getSystemService(WifiManager::class.java)!!.startLocalOnlyHotspot(object:WifiManager.LocalOnlyHotspotCallback() {
                            override fun onStarted(r:WifiManager.LocalOnlyHotspotReservation) {
                                if(stopped) { r.close(); return }
                                hot=r
                                wifi=if(sdk>=30) "${r.softApConfiguration.ssid} · ${r.softApConfiguration.passphrase}"
                                    else "${r.wifiConfiguration?.SSID} · ${r.wifiConfiguration?.preSharedKey}"
                                scope.launch {
                                    repeat(20) {
                                        delay(250)
                                        if(stopped) return@launch
                                        (addresses()-before.toSet()).singleOrNull()?.let { start(it); return@launch }
                                    }
                                    fail()
                                }
                            }
                            override fun onFailed(reason:Int)=fail()
                            override fun onStopped()=fail()
                        },null)
                    } else fail()
                }.onFailure { fail() }
                onStopOrDispose { stopped=true; server.close(); if(sdk>=26) hot?.close(); files=null }
            }
            if(wifi.isNotEmpty()) Caption("Wi-Fi · $wifi")
            if(address.isEmpty()) Caption("Hazırlanıyor…") else {
                if(count==0) { Code(address); Text(address) }
                Pill("$count istemci bağlandı")
                Caption("${rows.size} dosya · "+mb(rows.sumOf { it.size }))
            }
            AnaButon("Durdur",Modifier.fillMaxWidth(),false,click=exit)
        }
    }
}
