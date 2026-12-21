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

@Composable fun Share(repo:TransferRepository,cfg:Settings,state:State,radio:Boolean,settings:()->Unit) {
    val data=repo.data
    val ctx=LocalContext.current
    Page(140) {
        EkranBasligi("Androp",true,R.drawable.sliders,"Ayarlar",settings)
        val ready by repo.shared.collectAsStateWithLifecycle()
        if(ready.isNotEmpty()) Pill("${ready.size} öğe gönderilmeye hazır")
        Visibility(cfg,repo)
        if(!radio) AnaButon(t(R.string.radio)) { ctx.startActivity(Intent(SystemSettings.ACTION_SETTINGS)) }
        Radar(state.peers,cfg,repo::choose)
        if(state.peers.isEmpty() && cfg.enabled) {
            val alpha=.65f+.35f*cos(cycle(2000)*2*PI).toFloat()
            Row(Modifier.background(glass,CircleShape).padding(12.dp,7.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).alpha(alpha).background(blue,CircleShape))
                Text("  Görünürsün · gönderi bekleniyor",fontSize=13.sp,color=muted)
            }
        } else if(state.peers.isEmpty()) Caption(t(R.string.empty))
        state.peers.drop(6).forEach { p -> CamKart({ repo.choose(p) }) { Avatar(p.name,p.color); Text(p.name) } }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            AnaButon(t(R.string.send),Modifier.weight(1f),icon=R.drawable.send) { repo.warn(R.string.choose) }
            AnaButon(t(R.string.receive),Modifier.weight(1f),false,icon=R.drawable.receive) {
                data.change { it.copy(visible=System.currentTimeMillis()+600000) }
            }
        }
        val history by data.history.collectAsStateWithLifecycle()
        Label(t(R.string.recent))
        if(history.isEmpty()) Caption("Henüz aktarım yok. Bir cihaza dokunarak başla.")
        if(history.isNotEmpty()) Group { history.take(4).forEachIndexed { i,row ->
            Entry(i) { Symbol(if(row.paths.isEmpty()) R.drawable.send else R.drawable.receive,m=Modifier.background(soft,CircleShape).padding(10.dp))
                Column(Modifier.weight(1f)) { Line(row.item.name); Line(row.from+" · "+if(android.text.format.DateUtils.isToday(row.time)) "Bugün" else "Daha önce",size=13,color=muted) }
                Caption(mb(row.item.size))
            }
        } }
    }
}
