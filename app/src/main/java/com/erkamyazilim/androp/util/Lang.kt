package com.erkamyazilim.androp

import android.content.res.Configuration

/** Telefon (ya da uygulama) dili Türkçe mi? Değilse her şey İngilizce görünür. */
@Volatile var turkish=true
fun readLanguage(c:Configuration) { @Suppress("DEPRECATION") val l=if(sdk>=24) c.locales[0] else c.locale; turkish=l?.language=="tr" }
/** Ekrana ya da bildirime çıkan metin: Türkçesi ve İngilizcesi yan yana. */
fun L(tr:String,en:String)=if(turkish) tr else en
