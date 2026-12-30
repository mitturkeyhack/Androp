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

import android.bluetooth.BluetoothManager
import android.net.wifi.WifiManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.*

@Composable fun Share(repo:TransferRepository,cfg:Settings,state:State,note:()->Unit={},group:(List<Peer>)->Unit={},settings:()->Unit) {
    var many by rememberSaveable { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(mapOf<String,Peer>()) }
    if(many) BackHandler { many=false; chosen=emptyMap() }
    val data=repo.data
    val conf=androidx.compose.ui.platform.LocalConfiguration.current
    val wide=conf.screenWidthDp>=720 && conf.screenWidthDp>conf.screenHeightDp
    val ready by repo.shared.collectAsStateWithLifecycle()
    val records by data.history.collectAsStateWithLifecycle()
    val history=repo.files.visible(records).take(4)
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val radarPart:@Composable ColumnScope.()->Unit={
        fun tap(p:Peer) { if(!many) repo.choose(p) else chosen=if(p.id in chosen) chosen-p.id else if(chosen.size<8) chosen+(p.id to p) else chosen }
        Radar(state.peers,cfg,::tap,state.peer?.takeIf { !state.connected },if(many) chosen.keys else null)
        if(many) {
            Caption(L("Göndermek istediğin kişilere dokun","Tap the people you want to send to"))
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                AnaButon(L("Vazgeç","Cancel"),Modifier.weight(1f),false) { many=false; chosen=emptyMap() }
                AnaButon(if(chosen.isEmpty()) L("Kişi seç","Select people") else L("${chosen.size} kişiye gönder","Send to ${chosen.size} ${if(chosen.size==1) "person" else "people"}"),Modifier.weight(1.5f),enabled=chosen.isNotEmpty()) { val list=chosen.values.toList(); many=false; chosen=emptyMap(); group(list) }
            }
        } else if(state.peers.size>1 && state.peer==null) TextButton({ many=true }) { Symbol(R.drawable.phones,18); Spacer(Modifier.width(8.dp)); Text(L("Birden çok kişiye gönder","Send to multiple people"),color=blue) }
        if(state.peers.isEmpty() && cfg.enabled) {
            val beat=cycle(2000)
            Row(Modifier.background(glass,CircleShape).padding(12.dp,7.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).graphicsLayer { alpha=.65f+.35f*cos(beat.value*2*PI).toFloat() }.background(blue,CircleShape))
                Text(L("Görünürsün · gönderi bekleniyor","Visible · Waiting for a transfer"),Modifier.padding(start=7.dp),fontSize=13.sp,color=muted)
            }
        } else if(state.peers.isEmpty()) Caption(t(R.string.empty))
        state.peers.drop(6).forEach { p -> CamKart({ tap(p) },p.id in chosen,choice=many) { if(p.sort=="pc") Symbol(R.drawable.laptop) else Avatar(p.name,p.color); Text(p.name) } }
    }
    val actions:@Composable ColumnScope.()->Unit={
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            AnaButon(t(R.string.send),Modifier.weight(1f),icon=R.drawable.send) { repo.warn(R.string.choose) }
            AnaButon(t(R.string.receive),Modifier.weight(1f),false,icon=R.drawable.receive) {
                data.change { it.copy(visible=System.currentTimeMillis()+600000) }
                repo.engine.restartAdvertising()
            }
        }
        CamKart(note) {
            Symbol(R.drawable.edit)
            Column(Modifier.weight(1f)) { Line(L("Metin, bağlantı ya da pano","Text, link or clipboard")); Caption(L("Yaz, yapıştır ve gönder","Type, paste and send")) }
        }
        Label(t(R.string.recent))
        if(history.isEmpty()) Caption(L("Henüz aktarım yok. Bir cihaza dokunarak başla.","No transfers yet. Tap a device to start."))
        if(history.isNotEmpty()) Group { history.forEachIndexed { i,row ->
            HistoryRow(repo,row,i) {
                scope.launch { runCatching { ctx.openRecord(row.copy(paths=row.locations)) }.onFailure { repo.warn(R.string.error) } }
            }
        } }
    }
    Page(140) {
        if(repo.files.selected.isNotEmpty()) SelectionTitle(repo.files,history) else EkranBasligi("Androp",true,R.drawable.sliders,L("Ayarlar","Settings"),settings)
        if(ready.isNotEmpty()) CamKart(selected=true) {
            val first=packs(ready)
            Symbol(if(ready[0].note.isNotEmpty()) R.drawable.edit else R.drawable.doc)
            Column(Modifier.weight(1f)) { Line(if(first.size==1) first[0].name else L("${ready.size} öğe","${ready.size} item${if(ready.size==1) "" else "s"}")); Caption(L("Göndermek için bir cihaza dokun","Tap a device to send"),blue) }
            TextButton({ repo.shared.value=emptyList() }) { Text(L("Vazgeç","Cancel"),color=muted) }
        }
        if(wide) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(28.dp),verticalAlignment=Alignment.Top) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(16.dp),horizontalAlignment=Alignment.CenterHorizontally,content=radarPart)
                Column(Modifier.weight(1f).padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    Visibility(cfg,repo)
                    RadioCard(repo)
                    actions()
                }
            }
        } else {
            Visibility(cfg,repo)
            RadioCard(repo)
            radarPart()
            actions()
        }
    }
}
