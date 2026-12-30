package com.erkamyazilim.androp
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.flow.receiveAsFlow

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Root(model:Model,fresh:Boolean=false) {
    val repo=model.repo
    val ctx=LocalContext.current
    val data=repo.data
    val ready by data.ready.collectAsStateWithLifecycle()
    val cfg by data.settings.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var demo by rememberSaveable { mutableStateOf(false) }
    // Açılış: -1 yok, 0 baştan, 1.72 yalnızca ana ekrana geçiş.
    var splash by rememberSaveable { mutableFloatStateOf(if(fresh) 0f else -1f) }
    var tour by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(repo) { repo.demoTab.receiveAsFlow().collect { if(it==8) tour=true else { tab=it; demo=BuildConfig.DEBUG } } }
    var allowed by remember { mutableStateOf(ctx.granted()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val radio by repo.radios.state.collectAsStateWithLifecycle()
    var missing by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    // Çıkış ve dönüş aynı kareye denk gelirse "resumed" değişmemiş görünür; sayaç, görünürlüğün yine de açılmasını sağlar.
    var returns by remember { mutableIntStateOf(0) }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed=ctx.granted()
        denied=!allowed
        repo.radios.refresh()
        if(allowed) data.change { it.copy(started=true,visible=System.currentTimeMillis()+600000) }
    }
    LifecycleResumeEffect(Unit) {
        resumed=true
        returns++
        repo.radios.refresh()
        allowed=ctx.granted()
        if(allowed) {
            if(denied) data.change { it.copy(started=true) }
        }
        onPauseOrDispose { resumed=false }
    }
    LaunchedEffect(resumed,returns,allowed,radio,cfg.started,ready) {
        val active=resumed && ready && allowed && cfg.started
        if(active) {
            if(missing && radio.ready) repo.haptic.play("select")
            missing=!radio.ready
        }
        repo.permitted=(active || repo.group.active || repo.current.stage==Stage.Lost) && radio.ready
        repo.scan()
    }
    LaunchedEffect(state.peers,cfg.trusted.keys,state.peer,cfg.started) {
        val nearby=(state.peers.map { it.id }+listOfNotNull(state.peer?.id)).intersect(cfg.trusted.keys)
        if(nearby.isNotEmpty()) {
            val now=System.currentTimeMillis()
            data.change { old -> old.copy(trusted=old.trusted.mapValues { (id,device) ->
                if(id in nearby) device.copy(seen=now) else device
            }) }
        }
    }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(target,tab,state.stage) {
        val id=target ?: return@LaunchedEffect
        if(tab==0 && state.stage==Stage.Home) {
            val peer=withTimeoutOrNull(20000) {
                while(!repo.permitted || repo.current.peers.none { it.id==id }) delay(100)
                repo.current.peers.first { it.id==id }
            }
            if(peer!=null) repo.choose(peer) else repo.warn(R.string.connection_failed)
        }
        target=null
    }
    val home=state.stage==Stage.Home || state.stage==Stage.Offer
    val shared by repo.shared.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { if(shared.isNotEmpty()) tab=0 }
    val aim by repo.aim.collectAsStateWithLifecycle()
    LaunchedEffect(aim,shared) { if(aim!=null && shared.isNotEmpty()) { target=aim; repo.aim.value=null } }
    val crowd by repo.group.state.collectAsStateWithLifecycle()
    var people by model::people
    BackHandler(home && tab>=4) { tab=if(tab==7) 0 else 2 }
    val reading by repo.reading.collectAsStateWithLifecycle()
    var sure by remember { mutableStateOf(false) }
    // Geri hareketi süren aktarımı tek dokunuşla öldürmesin.
    BackHandler(!home && crowd==null) { if(state.stage==Stage.Done) repo.reset() else if(state.stage==Stage.Active || state.stage==Stage.Lost) sure=true else repo.cancel() }
    LaunchedEffect(state.stage) { if(state.stage!=Stage.Active && state.stage!=Stage.Lost) sure=false }
    if(sure) StopDialog({ sure=false }) { repo.cancel() }
    BackHandler(crowd==null && people.isNotEmpty()) { people=emptyList() }
    BackHandler(crowd!=null) { if(crowd?.running==true) repo.files.notices.tryEmit(L("Gönderim sürüyor. Bitirmek için Durdur'a dokun.","Still sending. Tap Stop to finish.")) else repo.group.close() }
    Box(Modifier.fillMaxSize().background(night).systemBarsPadding()) {
        if(!ready) return@Box
        val conf=androidx.compose.ui.platform.LocalConfiguration.current
        val wide=conf.screenWidthDp>=720 && conf.screenWidthDp>conf.screenHeightDp
        Box(Modifier.align(Alignment.TopCenter).widthIn(max=if(wide && tab==0) 980.dp else 560.dp).fillMaxSize().padding(horizontal=20.dp)) {
            when {
                !cfg.started && !denied && !demo -> Unit
                (!allowed || !cfg.started) && !demo -> Welcome((denied || cfg.started) && !allowed) { launcher.launch(permissions()) }
                crowd!=null -> GroupPage(repo,crowd!!) { tab=0 }
                people.isNotEmpty() -> Picker(model,state,people) { rows -> repo.group.start(people,rows); people=emptyList() }
                tab==7 && home -> NotePage(repo) { tab=0 }
                state.stage==Stage.Pick && state.peer?.endpoint==CABLE -> Move(repo,state)
                tab==5 && (home || state.stage==Stage.Pick) -> Move(repo,state)
                state.stage==Stage.Pick && !state.connected -> Share(repo,cfg,state) {}
                state.stage==Stage.Pick && shared.isNotEmpty() -> Page { Caption(if(state.preparing) repo.preparationText(repo.preparation.collectAsState().value) else L("Bağlanıyor…","Connecting…")) }
                state.stage==Stage.Pick -> Picker(model,state)
                !home -> Progress(state,repo) { tab=it }
                tab==0 -> Share(repo,cfg,state,{ tab=7 },{ list -> if(shared.isEmpty()) people=list else { repo.group.start(list,shared); repo.shared.value=emptyList() } }) { tab=3 }
                tab==1 -> Inbox(repo)
                tab==2 -> Devices(repo,cfg,state.peers) { tab=it }
                tab==4 -> PairPage(repo,cfg) { target=it; tab=0 }
                tab==6 -> WebPage(repo) { tab=2 }
                else -> Preferences(repo,cfg) { tour=true }
            }
        }
        if(tab<4 && home && crowd==null && people.isEmpty() && (allowed && cfg.started || demo)) Box(Modifier.align(Alignment.BottomCenter).widthIn(max=480.dp)) {
            if(repo.files.selected.isEmpty() && repo.files.pending.isEmpty())
            MenuCubugu(tab,cfg.unread) { tab=it }
        }
        FileBar(repo,Modifier.align(Alignment.BottomCenter))
        LaunchedEffect(tab,state.stage) { repo.files.selected=emptySet() }
        AndropToast(repo,Modifier.align(Alignment.TopCenter))
        WebApproval(repo.app.web)
        // Aktarımın, onayın ya da paylaşımın üstüne binmesin; yalnızca ana sekmelerde açılır.
        val webOpen by repo.app.web.session.collectAsStateWithLifecycle()
        val calm=splash<0 && !tour && webOpen==null && tab<4 && state.stage==Stage.Home && crowd==null && people.isEmpty() && shared.isEmpty() && reading==null && (allowed && cfg.started || demo)
        LaunchedEffect(resumed,calm) { if(resumed && calm && !demo) { delay(1500); repo.app.updater.check() } }
        if(calm) UpdateSheet(repo.app.updater)
        reading?.let { NoteSheet(it) { repo.reading.value=null } }
        if(state.stage==Stage.Offer) ModalBottomSheet(onDismissRequest={ repo.cancel() },containerColor=surface,shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max=560.dp)) { Offer(state,repo,cfg) }
        }
    }
    // Yaklaşma ve kablo sahneleri durum çubuğunun altına dek uzanır.
    val wired by repo.cable.room.collectAsStateWithLifecycle()
    val opened=ready && (allowed && cfg.started || demo) && splash<0 && !tour
    if(opened && crowd==null && !wired.open) NearStage(repo,state,tab==0 && state.stage==Stage.Home && state.peer==null && people.isEmpty() && reading==null) { tab=it }
    if(opened && wired.open && !(state.stage==Stage.Pick && state.connected) && (state.peer==null || state.peer?.endpoint==CABLE)) CableStage(repo,state) { tab=it }
    // Açılış bütün ekranı kaplar; ana ekran altta hazır bekler.
    if(ready && (tour || !cfg.started && !denied && !demo)) Intro(repo.haptic,cfg.name,cfg.color,tour,{ name,color -> data.change { it.copy(name=name.ifBlank { it.name },color=color) } }) {
        if(tour) { tour=false; tab=0; splash=1.72f } else { splash=1.72f; if(allowed) data.change { it.copy(started=true,visible=System.currentTimeMillis()+600000) } else launcher.launch(permissions()) }
    } else if(ready && splash>=0f && cfg.started && (allowed || demo)) Splash(repo.haptic,splash) { splash=-1f }
}
@Composable fun Page(bottom:Int=16,typing:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().then(if(typing) Modifier.imePadding() else Modifier).rise().verticalScroll(rememberScrollState()).padding(top=20.dp,bottom=bottom.dp),
        Arrangement.spacedBy(16.dp),Alignment.CenterHorizontally,content)
}

@Composable fun AndropToast(repo:TransferRepository,m:Modifier) {
    var id by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { repo.files.notices.collect { message=it; delay(repo.app.patience(2300).toLong()); message="" } }
    if(message.isNotEmpty()) Text(message,m.padding(top=12.dp).semantics { liveRegion=LiveRegionMode.Polite }.background(surface,CircleShape).padding(16.dp),color=ink)
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(repo) {
        repo.messages.collect { next ->
            if(next!=id || !visible) { id=next; visible=true }
        }
    }
    LaunchedEffect(id,visible) { if(visible) { delay(repo.app.patience(2200).toLong()); visible=false } }
    AnimatedVisibility(visible,m.padding(top=10.dp),enter=slideInVertically { -it }+fadeIn(),exit=fadeOut()) {
        Row(Modifier.semantics(true) { liveRegion=LiveRegionMode.Polite }.background(Color(0xF516233A),CircleShape).border(1.dp,Color(0x24A0C8FF),CircleShape).padding(14.dp,10.dp),
            Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
            Symbol(if(id==R.string.choose) R.drawable.phone else R.drawable.warn,18)
            if(id!=0) Text(t(id),fontSize=14.sp,color=Color(0xFFEAF3FF))
        }
    }
}
