@file:Suppress("DEPRECATION","MissingPermission")
package com.erkamyazilim.androp

import android.bluetooth.*
import android.content.*
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.flow.*

data class RadioState(val bt:Boolean,val wifi:Boolean,val location:Boolean,val needsLocation:Boolean=sdk<=30) {
    val ready get()=bt && wifi && (!needsLocation || location)
}

class Radios(private val app:Androp):BroadcastReceiver() {
    val wifi=app.getSystemService(WifiManager::class.java)
    private fun read()=RadioState(
        runCatching { app.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled==true }.getOrDefault(false),
        wifi?.isWifiEnabled==true,
        sdk>30 || app.getSystemService(LocationManager::class.java)?.let { LocationManagerCompat.isLocationEnabled(it) }==true)
    private val current=MutableStateFlow(read())
    val state=current.asStateFlow()
    init {
        ContextCompat.registerReceiver(app,this,IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
        },ContextCompat.RECEIVER_EXPORTED)
    }
    override fun onReceive(context:Context,intent:Intent)=refresh()
    fun refresh() { current.value=read() }
}

@Composable fun RadioCard(repo:TransferRepository) {
    val radios=repo.radios
    val r by radios.state.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        radios.refresh()
        step++
    }
    LaunchedEffect(step) {
        fun open(action:String) {
            runCatching { launcher.launch(Intent(action)) }.onFailure { step=0; repo.warn(R.string.error) }
        }
        when(step) {
            1 -> if(!r.bt && repo.app.granted()) open(BluetoothAdapter.ACTION_REQUEST_ENABLE) else step++
            2 -> if(r.wifi) step++ else if(sdk>=29) open(Settings.Panel.ACTION_WIFI) else {
                radios.wifi?.setWifiEnabled(true)
                step++
            }
            3 -> if(r.needsLocation && !r.location) open(Settings.ACTION_LOCATION_SOURCE_SETTINGS) else step=0
            4 -> step=0
        }
    }
    AnimatedVisibility(!r.ready) {
        CamKart {
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                @Composable fun status(icon:Int,on:Boolean,name:String) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Symbol(icon,18,if(on) blue else muted,description=name)
                        if(on) Symbol(R.drawable.tick,12)
                        else Box(Modifier.padding(3.dp).size(6.dp).background(Color(0xFFFFB27A),CircleShape))
                    }
                }
                status(R.drawable.bluetooth,r.bt,"Bluetooth")
                status(R.drawable.wifi,r.wifi,"Wi‑Fi")
                if(r.needsLocation) status(R.drawable.location,r.location,L("Konum","Location"))
            }
            Column(Modifier.weight(1f)) {
                Text(when {
                    !r.bt && !r.wifi -> L("Bluetooth ve Wi‑Fi kapalı","Bluetooth and Wi‑Fi are off")
                    !r.bt -> L("Bluetooth kapalı","Bluetooth is off")
                    !r.wifi -> L("Wi‑Fi kapalı","Wi‑Fi is off")
                    else -> L("Konum kapalı","Location is off")
                },color=ink)
                Caption(if(!r.location) L("Yakındaki cihazları bulmak için konum da açık olmalı","Turn on location to find nearby devices") else L("Yakındaki cihazları bulmak için ikisi de açık olmalı","Turn on both to find nearby devices"))
            }
            Button({ step=1 },enabled=step==0,colors=ButtonDefaults.buttonColors(containerColor=blue)) { Text(L("Aç","Turn on")) }
        }
    }
}
