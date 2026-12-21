package com.erkamyazilim.androp

import android.Manifest.permission.*
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.lifecycle.AndroidViewModel
import coil.*
import coil.decode.VideoFrameDecoder

fun permissions()=buildList {
    if(sdk>=31) addAll(listOf(BLUETOOTH_CONNECT,BLUETOOTH_SCAN,BLUETOOTH_ADVERTISE))
    if(sdk>=33) addAll(listOf(NEARBY_WIFI_DEVICES,READ_MEDIA_IMAGES,READ_MEDIA_VIDEO,POST_NOTIFICATIONS))
    else addAll(listOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION,READ_EXTERNAL_STORAGE))
    if(sdk<=28) add(WRITE_EXTERNAL_STORAGE)
}.toTypedArray()
fun Context.granted()=permissions().all { checkSelfPermission(it)==0 }
class Model(app:Application):AndroidViewModel(app) {
    val repo=(app as Androp).repo
    val state=repo.state
    val loader=ImageLoader.Builder(app).components { add(VideoFrameDecoder.Factory()) }.build()
}
class MainActivity:ComponentActivity() {
    private val model by viewModels<Model>()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0),SystemBarStyle.dark(0))
        setContent { Theme { Root(model) } }
    }
    override fun onResume() {
        super.onResume()
        model.repo.foreground=true
        model.repo.haptic.view=window.decorView
    }
    override fun onPause() {
        model.repo.foreground=false
        model.repo.haptic.view=null
        super.onPause()
    }
}
