@file:JvmName("SettingsScreenKt")

package com.erkamyazilim.androp

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.*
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


@Composable fun Visibility(cfg:Settings,repo:TransferRepository,compact:Boolean=false) {
    val feedback=feedback()
    var menu by remember { mutableStateOf(false) }
    val modes=listOf(R.string.off,R.string.visible,R.string.always)
    Box {
        TextButton({ feedback.play("select"); menu=true },colors=ButtonDefaults.textButtonColors(containerColor=soft)) {
            if(!compact) { Symbol(R.drawable.eye); Spacer(Modifier.width(8.dp)) }
            Line(if(compact && cfg.enabled && cfg.visible!=Long.MAX_VALUE) L("Herkes · 10 dk","Everyone · 10 min") else t(modes[if(!cfg.enabled) 0 else if(cfg.visible==Long.MAX_VALUE) 2 else 1]) ,color=blue)
            Symbol(R.drawable.down,16)
        }
        DropdownMenu(menu,{ menu=false },containerColor=surface) {
            modes.forEachIndexed { i,id ->
                DropdownMenuItem({ Text(t(id)) },{ feedback.play("select");
                    repo.data.change { it.copy(back=if(i==0) BACK_OFF else it.back,visible=when(i) { 0->0L; 1->System.currentTimeMillis()+600000; else->Long.MAX_VALUE }) }
                    if(i==0 && cfg.back!=BACK_OFF) repo.files.notices.tryEmit(L("Uygulama kapalıyken de görünmeyeceksin","You're hidden, even when the app is closed"))
                    menu=false
                })
            }
        }
    }
}

@Composable fun Toggle(text:String,checked:Boolean,change:(Boolean)->Unit) {
    // Bütün satır anahtardır: yazıya dokunmak da değiştirir, ekran okuyucu adıyla durumunu birlikte söyler.
    val feedback=feedback()
    HorizontalDivider(color=edge)
    Row(Modifier.fillMaxWidth().toggleable(checked,role=Role.Switch) { feedback.play("select"); change(it) }.heightIn(min=56.dp).padding(vertical=10.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f)); BlueSwitch(checked,"",null)
    }
}
@Composable fun BlueSwitch(on:Boolean,name:String,change:((Boolean)->Unit)?) {
    val feedback=feedback()
    Switch(on,change?.let { f -> { feedback.play("select"); f(it) } },if(change==null) Modifier.minimumInteractiveComponentSize() else Modifier.semantics { contentDescription=name },colors=SwitchDefaults.colors(checkedTrackColor=blue,checkedThumbColor=Color(0xFF061329),uncheckedTrackColor=Color(0xFF394860),uncheckedThumbColor=Color.White,uncheckedBorderColor=Color.Transparent))
}
@Composable fun BackChoice(cfg:Settings,repo:TransferRepository) {
    val feedback=feedback()
    var menu by remember { mutableStateOf(false) }
    val names=listOf(L("Kapalı","Off"),L("Güvendiklerim","People I trust"),L("Herkes","Everyone"))
    Box {
        TextButton({ feedback.play("select"); menu=true },colors=ButtonDefaults.textButtonColors(containerColor=soft)) { Line(names[cfg.back.coerceIn(0,2)],color=blue); Symbol(R.drawable.down,16) }
        DropdownMenu(menu,{ menu=false },containerColor=surface) { names.forEachIndexed { i,n -> DropdownMenuItem({ Text(n) },{ feedback.play("select"); menu=false; repo.data.change { it.copy(back=i) } }) } }
    }
}
@Composable fun Preferences(repo:TransferRepository,cfg:Settings,tour:()->Unit={}) {
    val feedback=feedback()
    val data=repo.data
    var edit by remember { mutableStateOf(false) }
    if(edit) {
        var name by remember { mutableStateOf(cfg.name) }
        AlertDialog(onDismissRequest={ edit=false },containerColor=surface,title={ Heading(L("Cihaz adı","Device name"),22) },
            text={ OutlinedTextField(name,{ name=it.replace("|","").take(24) },singleLine=true,shape=RoundedCornerShape(18.dp)) },
            confirmButton={ TextButton({ feedback.play("select"); data.change { it.copy(name=name.trim()) }; edit=false },enabled=name.isNotBlank()) { Text(L("Kaydet","Save"),color=blue) } },
            dismissButton={ TextButton({ feedback.play("select"); edit=false }) { Text(L("İptal","Cancel"),color=muted) } })
    }
    Page(140) {
        EkranBasligi(L("Ayarlar","Settings"))
        CamKart({ edit=true }) {
            Symbol(R.drawable.drop,46,navy,Modifier.background(palette[cfg.color],CircleShape).padding(9.dp))
            Column(Modifier.weight(1f),Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Line(cfg.name,Modifier.weight(1f,false),19)
                    Symbol(R.drawable.edit,18)
                }
                Caption(L("Diğer telefonlar seni bu adla görür","Other phones see you by this name"))
                Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
                    palette.forEachIndexed { i,c ->
                        Box(Modifier.weight(1f,false).widthIn(max=32.dp).aspectRatio(1f).then(if(i==cfg.color) Modifier.border(1.dp,c,CircleShape) else Modifier).padding(3.dp).background(c,CircleShape).semantics { contentDescription=L("Renk","Color")+" ${i+1}"; selected=i==cfg.color }.premiumClick { data.change { it.copy(color=i) } })
                    }
                }
            }
        }
        Label(L("GÖRÜNÜRLÜK","VISIBILITY"))
        Group {
            Entry { Sided({ Text(L("Kim görebilir","Who can see you"),it) }) { Visibility(cfg,repo,true) } }
            Entry(1) { Sided({ m -> Column(m) { Text(L("Uygulama kapalıyken","When the app is closed")); Caption(when {
                cfg.back==BACK_OFF -> L("Yalnızca Androp açıkken gönderilebilir","Only reachable while Androp is open")
                cfg.back==BACK_ALL -> L("Yakındaki herkes gönderebilir, sen onaylarsın","Anyone nearby can send, you approve")
                cfg.waiting() -> L("Güvendiğin cihazlar gönderebilir","Devices you trust can send")
                else -> L("Bir cihaza güvenince çalışmaya başlar","Starts once you trust a device")
            }) } }) { BackChoice(cfg,repo) } }
            Toggle(t(R.string.auto_accept),cfg.auto) { on -> data.change { it.copy(auto=on) } }
        }
        Label(L("YAKLAŞTIRMA","TAP TOGETHER"))
        val near by repo.near.state.collectAsState()
        Group {
            Toggle(L("Yaklaştırınca bağlan","Connect when close"),cfg.near) { on -> data.change { it.copy(near=on) } }
            if(cfg.near) Entry(1) { Column(Modifier.weight(1f).padding(vertical=10.dp),Arrangement.spacedBy(8.dp)) {
                Segments(listOf(L("Değince","Touching"),L("Yanında","Next to it"),L("Bir karıştan","A bit away")),cfg.nearLevel) { i -> data.change { it.copy(nearLevel=i) } }
                Caption(if(near.dbm>-127) L("Şu an bir Androp duyuluyor · güç ${near.dbm}","Hearing an Androp now · strength ${near.dbm}") else L("İki telefonda da Androp açıkken birbirine yaklaştır","Bring two phones together with Androp open on both"))
            } }
        }
        Label(L("AKTARIM","TRANSFER"))
        Group {
            Entry { Sided({ Text(t(R.string.folder),it) }) { Caption("Download/Androp") } }
            Toggle(L("Isınınca yavaşla","Slow down when warm"),cfg.cool) { on -> data.change { it.copy(cool=on) } }
        }
        Label(L("GÖRÜNÜM","APPEARANCE"))
        Group {
            Entry { Sided({ Text(L("Tema","Theme"),if(LocalDensity.current.fontScale<=1.3f) Modifier else it) }) { Segments(listOf(L("Otomatik","Automatic"),L("Koyu","Dark"),L("Açık","Light")),cfg.theme) { mode -> data.change { it.copy(theme=mode) } } } }
            Toggle(t(R.string.feedback),cfg.feedback) { on -> data.change { it.copy(feedback=on) } }
        }
        Label(L("SÜRÜM","VERSION"))
        val update by repo.app.updater.state.collectAsState()
        Group {
            Entry(click={ repo.app.updater.check(true) }) {
                Text(L("Güncelleme","Update"),Modifier.weight(1f))
                Caption(when {
                    update.checking -> L("Bakılıyor…","Checking…")
                    update.phase==Fetch.loading -> L("İndiriliyor · %${(update.progress*100).toInt()}","Downloading · ${(update.progress*100).toInt()}%")
                    update.phase==Fetch.ready -> L("${update.release?.name} kurulmaya hazır","${update.release?.name} is ready to install")
                    update.phase==Fetch.offer -> L("${update.release?.name} hazır","${update.release?.name} is ready")
                    else -> L("Denetle","Check for updates")
                },if(update.phase==Fetch.none) muted else blue)
            }
        }
        Group { Entry(click=tour) { Text(L("Tanıtımı izle","Watch the intro"),Modifier.weight(1f)); Symbol(R.drawable.drop,18) } }
        Caption(L("Androp ${BuildConfig.VERSION_NAME} · Reklamsız","Androp ${BuildConfig.VERSION_NAME} · Ad-free"))
    }
}
