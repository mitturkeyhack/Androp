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
    LaunchedEffect(state.peers,cfg.trusted.keys,state.peer,cfg.started) {
        val nearby=(state.peers.map { it.id }+listOfNotNull(state.peer?.id)).intersect(cfg.trusted.keys)
        if(nearby.isNotEmpty()) {
            val now=System.currentTimeMillis()
            data.change { old -> old.copy(trusted=old.trusted.mapValues { (id,device) ->
                if(id in nearby) device.copy(seen=now) else device
            }) }
        }
    }
    val home=state.stage==Stage.Home || state.stage==Stage.Offer
    BackHandler(!home) { if(state.stage==Stage.Done) repo.reset() else repo.cancel() }
    Box(Modifier.fillMaxSize().background(night).systemBarsPadding()) {
        if(!ready) return@Box
        Box(Modifier.fillMaxSize().padding(horizontal=20.dp)) {
            when {
                !allowed || !cfg.started -> Welcome((denied || cfg.started) && !allowed) { launcher.launch(permissions()) }
                state.stage==Stage.Pick -> Picker(model,state)
                !home -> Progress(state,repo) { tab=it }
                tab==0 -> Share(repo,cfg,state,radio) { tab=3 }
                tab==1 -> Inbox(repo)
                tab==2 -> Devices(repo,cfg,state.peers) { tab=0 }
                else -> Preferences(repo,cfg)
            }
        }
        if(home && allowed && cfg.started) Box(Modifier.align(Alignment.BottomCenter)) {
            MenuCubugu(tab,cfg.unread) { tab=it }
        }
        SnackbarHost(snack,Modifier.align(Alignment.BottomCenter).padding(bottom=112.dp)) { d -> Snackbar(d,shape=RoundedCornerShape(18.dp),containerColor=Color(0xFF16233A),contentColor=Color(0xFFEAF3FF),actionColor=Color(0xFF4DA3FF)) }
        if(state.stage==Stage.Offer) ModalBottomSheet(onDismissRequest={ repo.cancel() },containerColor=Color(0xFF121A2B),shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp)) {
            Offer(state,repo,cfg)
        }
    }
}
@Composable fun Page(bottom:Int=16,content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().rise().verticalScroll(rememberScrollState()).padding(top=20.dp,bottom=bottom.dp),
        Arrangement.spacedBy(16.dp),Alignment.CenterHorizontally,content)
}
