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

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Root(model:Model) {
    val repo=model.repo
    val ctx=LocalContext.current
    val data=repo.data
    val ready by data.ready.collectAsStateWithLifecycle()
    val cfg by data.settings.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var allowed by remember { mutableStateOf(ctx.granted()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var radio by remember { mutableStateOf(true) }
    var resumed by remember { mutableStateOf(false) }
    val snack=remember { SnackbarHostState() }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed=ctx.granted()
        denied=!allowed
        if(allowed) { radio=ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled==true && ctx.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled==true }
        if(allowed) data.change { it.copy(started=true,visible=System.currentTimeMillis()+600000) }
    }
    LifecycleResumeEffect(Unit) {
        resumed=true
        allowed=ctx.granted()
        if(allowed) {
            radio=ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled==true &&
                ctx.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled==true
            if(denied) data.change { it.copy(started=true) }
        }
        onPauseOrDispose { resumed=false }
    }
    LaunchedEffect(resumed,tab,allowed,radio,cfg.started,ready) {
        repo.permitted=ready && allowed && cfg.started && radio
        repo.radar=resumed && tab==0
        repo.scan()
    }
    LaunchedEffect(Unit) { repo.messages.collect { snack.showSnackbar(ctx.getString(it)) } }
    val home=state.stage==Stage.Home || state.stage==Stage.Offer
    BackHandler(!home) { if(state.stage==Stage.Done) repo.reset() else repo.cancel() }
    Scaffold(modifier=Modifier.systemBarsPadding(),containerColor=night,
        snackbarHost={ SnackbarHost(snack) },bottomBar={
            if(home && allowed && cfg.started) MenuCubugu(tab,cfg.unread) { tab=it }
        }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(horizontal=20.dp)) {
            if(!ready) return@Box
            when {
                !allowed || !cfg.started -> Page {
                    DamlaLogo(92)
                    Heading(t(R.string.welcome))
                    Text(t(R.string.explain),color=muted,textAlign=TextAlign.Center)
                    CamKart { Text(t(R.string.private_info)) }
                    if((denied || cfg.started) && !allowed) {
                        Caption(t(R.string.denied))
                        AnaButon(t(R.string.open_settings),Modifier.fillMaxWidth(),false) {
                            ctx.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))
                        }
                    }
                    AnaButon(t(R.string.start),Modifier.fillMaxWidth()) { launcher.launch(permissions()) }
                }
                state.stage==Stage.Pick -> Picker(model,state)
                !home -> Progress(state,repo) { tab=it }
                tab==0 -> Page {
                    Row(verticalAlignment=Alignment.CenterVertically) { DamlaLogo(); Heading(t(R.string.app)) }
                    Visibility(cfg,repo)
                    if(!radio) AnaButon(t(R.string.radio)) { ctx.startActivity(Intent(SystemSettings.ACTION_SETTINGS)) }
                    Radar(state.peers,cfg,repo::choose)
                    if(state.peers.isEmpty()) Caption(t(if(state.peer!=null) R.string.wait else R.string.empty))
                    state.peers.drop(6).forEach { p -> CamKart({ repo.choose(p) }) { Avatar(p.name,p.color); Text(p.name) } }
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        AnaButon(t(R.string.send),Modifier.weight(1f),icon=R.drawable.send) { repo.warn(R.string.choose) }
                        AnaButon(t(R.string.receive),Modifier.weight(1f),false,icon=R.drawable.receive) {
                            data.change { it.copy(visible=System.currentTimeMillis()+600000) }
                            repo.warn(R.string.wait)
                        }
                    }
                    val history by data.history.collectAsStateWithLifecycle()
                    Caption(t(R.string.recent),label)
                    history.take(4).forEach { row ->
                        CamKart { Text(if(row.paths.isEmpty()) "↗" else "↙",color=blue)
                            Column(Modifier.weight(1f)) { Text(row.item.name); Caption(row.from) }
                            Caption(mb(row.item.size))
                        }
                    }
                }
                tab==1 -> Inbox(repo)
                else -> Preferences(repo,cfg,tab==2)
            }
            if(state.stage==Stage.Offer) ModalBottomSheet(onDismissRequest={ repo.cancel() },containerColor=surface) {
                Offer(state,repo,cfg)
            }
        }
    }
}
@Composable fun Page(content:@Composable ColumnScope.()->Unit) {
    val entry=remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { entry.animateTo(1f,tween(550)) }
    Column(Modifier.fillMaxSize().graphicsLayer { alpha=entry.value; translationY=(1-entry.value)*16.dp.toPx() }.verticalScroll(rememberScrollState()).padding(vertical=16.dp),
        Arrangement.spacedBy(16.dp,Alignment.CenterVertically),Alignment.CenterHorizontally,content)
}
@Composable fun Visibility(cfg:Settings,repo:TransferRepository) {
    var menu by remember { mutableStateOf(false) }
    val modes=listOf(R.string.off,R.string.visible,R.string.always)
    Box {
        TextButton({ menu=true },colors=ButtonDefaults.textButtonColors(containerColor=soft)) {
            Text(t(modes[if(!cfg.enabled) 0 else if(cfg.visible==Long.MAX_VALUE) 2 else 1])+"  ⌄",color=blue)
        }
        DropdownMenu(menu,{ menu=false }) {
            modes.forEachIndexed { i,id ->
                DropdownMenuItem({ Text(t(id)) },{
                    repo.data.change { it.copy(visible=when(i) { 0->0L; 1->System.currentTimeMillis()+600000; else->Long.MAX_VALUE }) }
                    menu=false
                })
            }
        }
    }
}
@Composable fun Toggle(text:String,checked:Boolean,change:(Boolean)->Unit) {
    CamKart { Text(text,Modifier.weight(1f)); Switch(checked,change) }
}
@Composable fun Preferences(repo:TransferRepository,cfg:Settings,devices:Boolean) {
    val data=repo.data
    Page {
        Heading(t(if(devices) R.string.devices else R.string.settings))
        CamKart {
            Avatar(cfg.name,cfg.color)
            Column { Caption(t(R.string.this_device)); Heading(cfg.name,20) }
        }
        Visibility(cfg,repo)
        if(devices) {
            Caption(t(R.string.trusted))
            cfg.trusted.forEach { (id,p) ->
                Toggle(p.name+" · "+t(R.string.always_accept),p.auto) { on ->
                    data.change { it.copy(trusted=it.trusted+(id to p.copy(auto=on))) }
                }
            }
            listOf(R.string.qr,R.string.move).forEach { id ->
                CamKart({ repo.warn(R.string.soon) }) { Text(t(id),Modifier.weight(1f)); Caption(t(R.string.soon),blue) }
            }
        } else {
            var name by remember { mutableStateOf(cfg.name) }
            OutlinedTextField(name,{ name=it.replace("|","").take(24) },label={ Text(t(R.string.name)) },singleLine=true)
            if(name!=cfg.name && name.isNotBlank()) AnaButon(t(R.string.save)) { data.change { it.copy(name=name.trim()) } }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                palette.forEachIndexed { i,c ->
                    Box(Modifier.size(36.dp).background(c,CircleShape).clickable { data.change { it.copy(color=i) } },
                        contentAlignment=Alignment.Center) { if(i==cfg.color) Text("✓",color=navy) }
                }
            }
            Toggle(t(R.string.auto_accept),cfg.auto) { on -> data.change { it.copy(auto=on) } }
            CamKart { Text(t(R.string.folder)); Caption("Download/Androp") }
            Toggle(t(R.string.feedback),cfg.feedback) { on -> data.change { it.copy(feedback=on) } }
            Caption(stringResource(R.string.version,BuildConfig.VERSION_NAME.removeSuffix(".0").let { if(it=="1") "1.0" else it }))
        }
    }
}
