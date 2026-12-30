package com.erkamyazilim.androp

import android.content.res.Configuration

/** Telefon (ya da uygulama) dili Türkçe mi? Değilse her şey İngilizce görünür. */
@Volatile var turkish=true
fun readLanguage(c:Configuration) { @Suppress("DEPRECATION") val l=if(sdk>=24) c.locales[0] else c.locale; turkish=l?.language=="tr" }
/** Ekrana ya da bildirime çıkan metin: Türkçesi ve İngilizcesi yan yana. */
fun L(tr:String,en:String)=if(turkish) tr else en

/** Kısa süreli bildirimin ekranda kalacağı süre: "işlem için süre" erişilebilirlik ayarı açıksa Android'in önerdiği kadar. */
fun android.content.Context.patience(ms:Int):Int = if(android.os.Build.VERSION.SDK_INT<29) ms else
    getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.getRecommendedTimeoutMillis(ms,
        android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT or android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS) ?: ms
