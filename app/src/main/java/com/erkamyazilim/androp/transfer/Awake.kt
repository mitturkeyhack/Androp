package com.erkamyazilim.androp

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/** Aktarım sürerken işlemci ve Wi‑Fi güç tasarrufuna geçmez; geçerse hat yavaşlar ya da kopar. */
internal class Awake(private val app:Context) {
    private val cpu by lazy { app.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"androp:aktarim")?.apply { setReferenceCounted(false) } }
    @Suppress("DEPRECATION") private val radio by lazy { app.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"androp:aktarim")?.apply { setReferenceCounted(false) } }
    private var held=false
    fun hold() { held=true; runCatching { cpu?.acquire(6*3600*1000L) }; runCatching { radio?.acquire() } }
    fun free() { if(!held) return; held=false; runCatching { if(cpu?.isHeld==true) cpu?.release() }; runCatching { if(radio?.isHeld==true) radio?.release() } }
}
