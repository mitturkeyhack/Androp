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
import kotlin.math.*


@Composable fun Devices(repo:TransferRepository,cfg:Settings,peers:List<Peer>,open:(Int)->Unit) {
    Page(140) {
        EkranBasligi(L("Cihazlar","Devices"),action=R.drawable.plus,description="QR",click={ open(4) })
        CamKart {
            DeviceIcon(size=64)
            Column(Modifier.weight(1f)) {
                Caption(L("Bu cihaz","This device"))
                Line(cfg.name,size=20)
                Caption(if(!cfg.enabled) L("Kapalı","Off") else if(cfg.visible==Long.MAX_VALUE) L("Her zaman görünür","Always visible") else L("Görünür · Herkese, 10 dk","Visible to everyone · 10 min"),blue)
            }
        }
        Label(L("GÜVENİLEN CİHAZLAR","TRUSTED DEVICES"))
        Group {
            if(cfg.trusted.isEmpty()) Entry { Caption(L("Aktarım isteğini kabul ederken güvendiğin cihazları buraya ekleyebilirsin.","You can add trusted devices here when you accept a transfer.")) }
            cfg.trusted.entries.forEachIndexed { i,(id,p) ->
                val peer=peers.find { it.id==id }
                Entry(i) {
                    DeviceIcon(peer ?: Peer("",p.name,i%6,id),40,true)
                    Column(Modifier.weight(1f)) {
                        Line(p.name)
                        Caption(if(peer!=null) L("Şimdi yakında","Nearby now") else p.seen.takeIf { it>0 }?.let { android.text.format.DateUtils.getRelativeTimeSpanString(it).toString() } ?: L("Henüz yakında görülmedi","Never seen nearby"))
                        Caption(L("Her zaman kabul et","Always accept"))
                    }
                    BlueSwitch(p.auto,p.name+" · "+L("Her zaman kabul et","Always accept")) { on -> repo.data.change { it.copy(trusted=it.trusted+(id to p.copy(auto=on))) } }
                }
            }
        }
        if(cfg.browsers.isNotEmpty()) {
            Label(L("HATIRLANAN BİLGİSAYARLAR","REMEMBERED COMPUTERS"))
            Group { cfg.browsers.entries.sortedByDescending { it.value.seen }.forEachIndexed { i,(print,b) ->
                Entry(i) {
                    Symbol(R.drawable.phone)
                    Column(Modifier.weight(1f)) {
                        Line(b.name)
                        Caption(L("Kodsuz bağlanır · ","Connects without a code · ")+android.text.format.DateUtils.getRelativeTimeSpanString(b.seen))
                    }
                    TextButton({ repo.app.web.forget(print); repo.files.notices.tryEmit(L("${b.name} unutuldu","Forgot ${b.name}")) }) { Text(L("Unut","Forget"),color=LocalAndropColors.current.danger) }
                }
            } }
        }
        Label(L("BAĞLAN","CONNECT"))
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            listOf(L("QR ile bağlan","Connect with QR code"),L("Yeni telefona taşı","Move to a new phone")).forEachIndexed { i,name ->
                Box(Modifier.weight(1f)) {
                    CamKart({ open(4+i) }) {
                        Column(Modifier.heightIn(min=126.dp),Arrangement.spacedBy(6.dp)) {
                            Symbol(if(i==0) R.drawable.qr else R.drawable.phones,26)
                            Text(name)
                            Caption(if(i==0) L("Kodu tara","Scan code") else L("Verilerini aktar","Transfer your data"))
                        }
                    }
                }
            }
        }
        val session by repo.app.web.session.collectAsState()
        CamKart({ open(if(session==null || session?.mode=="web") 6 else 5) },session!=null) {
            Symbol(R.drawable.send)
            Column(Modifier.weight(1f)) {
                Line("Androp Web")
                Caption(if(session==null) L("Bilgisayar, iPhone ve tablete kurulumsuz gönder","Send to computers, iPhones and tablets without installing an app") else L("Bağlantı açık · görmek için dokun","Connected · Tap to view"),if(session==null) muted else blue)
            }
        }
    }
}
