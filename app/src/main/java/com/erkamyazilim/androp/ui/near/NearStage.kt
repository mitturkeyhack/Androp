package com.erkamyazilim.androp

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

/** İki telefon yaklaşınca açılan su girdabı; buluşma, onay ve aktarım aynı sahnede sürer. */
@Composable fun NearStage(repo:TransferRepository,s:State,calm:Boolean,show:(Int)->Unit) {
    val now by repo.near.state.collectAsState()
    SideEffect { repo.near.calm=calm }
    DisposableEffect(Unit) { onDispose { repo.near.calm=false } }
    val mine=now.met && (s.peer==null || s.peer.id==now.id) && s.peer?.endpoint!=CABLE && s.stage in listOf(Stage.Home,Stage.Waiting,Stage.Offer,Stage.Active,Stage.Done)
    // Yaklaşırken ekran yavaşça suya döner; uzaklaşınca kendiliğinden geri açılır.
    val target=if(mine) 1f else if(calm && !now.met) ((now.level-.4f)/.45f).coerceIn(0f,1f) else 0f
    val veil by animateFloatAsState(target,tween(if(target==0f) 420 else 260),label="yakın")
    val looking=s.peer==null && s.stage==Stage.Home && (now.met || calm && now.level>.4f)
    LaunchedEffect(looking,now.id) {
        if(looking && repo.engine.loop==null) repo.near.find(now.id)
    }
    if(veil<.01f) return
    if(!mine) { Box(Modifier.fillMaxSize().alpha(veil)) { Girdap(GirdapFaz.Yaklasiyor,now.level,0f,false,0,Modifier.fillMaxSize(),repo.haptic::beat) }; return }
    val p=s.peer ?: s.peers.firstOrNull { it.id==now.id }
    var known by remember(now.id) { mutableStateOf(p) }
    if(p!=null) known=p
    val shared by repo.shared.collectAsState()
    fun leave() { if(s.stage==Stage.Done) repo.reset() else if(s.peer!=null) repo.cancel(); repo.near.dismiss() }
    var sure by remember { mutableStateOf(false) }
    BackHandler { if(s.stage==Stage.Active) sure=true else leave() }
    if(sure && s.stage==Stage.Active) StopDialog({ sure=false }) { leave() }
    // Kimse bir şey yapmazsa ekran sonsuza dek açık kalmaz.
    LaunchedEffect(s.stage,s.peer) { if(s.stage==Stage.Home && s.peer==null) { delay(60000); repo.near.dismiss() } }
    val name=known?.name.orEmpty()
    val faz=when(s.stage) { Stage.Active -> GirdapFaz.Geciyor; Stage.Done -> GirdapFaz.Bitti; else -> GirdapFaz.Bulustu }
    val kind=tileOf(s.now())
    val meet by animateFloatAsState(1f,tween(900,250,FastOutSlowInEasing),label="tanışma")
    Box(Modifier.fillMaxSize().alpha(veil)) {
        FullStage(when { s.stage==Stage.Done -> if(s.incoming) L("Alındı","Received") else L("Gönderildi","Sent"); else -> "" },
            if(s.stage==Stage.Done) name else "",{ Girdap(faz,1f,s.progress,!s.incoming,kind,Modifier.fillMaxSize(),repo.haptic::beat) },{ if(s.stage==Stage.Active) sure=true else leave() },s.stage==Stage.Active,
            middle={
                if(s.stage==Stage.Active) Column(Modifier.align(Alignment.TopCenter).offset(y=maxHeight*.41f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("%"+(s.progress*100).toInt(),style=title.copy(color=stageInk,fontSize=54.sp))
                    Text(when { s.full -> L("Yer bitti","Out of space"); s.paused -> L("Duraklatıldı","Paused"); s.speed>0 -> mb(s.speed.toLong())+L("/sn","/s"); else -> "" },color=stageInk,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
                    Text(if(s.incoming) L("$name gönderiyor","From $name") else L("$name cihazına","To $name"),Modifier.padding(top=8.dp).widthIn(max=200.dp),color=stageMuted,fontSize=14.sp,maxLines=2,textAlign=TextAlign.Center)
                }
                if(s.stage!=Stage.Active && s.stage!=Stage.Done) Column(Modifier.align(Alignment.TopCenter).offset(y=maxHeight*.4f).graphicsLayer { alpha=meet; scaleX=.7f+.3f*meet; scaleY=scaleX }.padding(horizontal=30.dp),Arrangement.spacedBy(12.dp),Alignment.CenterHorizontally) {
                    DeviceIcon(known ?: Peer("","A",0,""),88)
                    Text(name.ifEmpty { "Androp" },style=title.copy(color=stageInk,fontSize=27.sp),maxLines=2,textAlign=TextAlign.Center)
                    Text(when {
                        s.stage==Stage.Waiting -> L("Onay bekleniyor","Waiting for approval")
                        s.stage==Stage.Offer -> L("Sana bir şey gönderiyor","Wants to send you something")
                        s.incoming -> L("Göndereceklerini seçiyor","Choosing what to send")
                        known==null -> L("Bağlantı hazırlanıyor…","Getting ready…")
                        else -> L("Hemen yanında","Right next to you")
                    },color=stageMuted,fontSize=16.sp)
                }
            }) {
            when {
                s.stage==Stage.Done -> {
                    StageCard(result(s))
                    if(s.incoming) StageButton(L("Gelenleri gör","View received files"),Modifier.fillMaxWidth(),false) { leave(); show(1) }
                    StageButton(L("Bitti","Done"),Modifier.fillMaxWidth()) { leave(); show(0) }
                }
                s.stage==Stage.Active -> Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    StageButton(L("İptal","Cancel"),Modifier.weight(1f),false) { repo.cancel() }
                    StageButton(if(s.paused) L("Devam et","Resume") else L("Duraklat","Pause"),Modifier.weight(1f),s.paused) { repo.pause() }
                }
                s.stage==Stage.Home && s.peer==null -> StageButton(if(shared.isEmpty()) L("Dosya seç ve gönder","Choose files to send") else L("${shared.size} öğeyi gönder","Send ${shared.size} item${if(shared.size==1) "" else "s"}"),Modifier.fillMaxWidth(),enabled=p!=null) { p?.let(repo::choose) }
            }
        }
    }
}
