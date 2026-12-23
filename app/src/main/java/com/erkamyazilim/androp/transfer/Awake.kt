package com.erkamyazilim.androp

import android.content.Context
import android.os.PowerManager

/**
 * Aktarım sürerken işlemci uyumaz. Wi‑Fi kilidi bilerek yok: Android 14'ten beri yalnızca uygulama ekrandayken
 * çalışan düşük gecikme kipine dönüşüyor, yani ekrana her giriş çıkışta radyonun ayarını değiştiriyor.
 */
internal class Awake(private val app:Context) {
    private val cpu by lazy { app.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"androp:aktarim")?.apply { setReferenceCounted(false) } }
    private var held=false
    fun hold() { held=true; runCatching { cpu?.acquire(6*3600*1000L) } }
    fun free() { if(!held) return; held=false; runCatching { if(cpu?.isHeld==true) cpu?.release() } }
}
