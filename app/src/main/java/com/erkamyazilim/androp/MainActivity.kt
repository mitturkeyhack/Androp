package com.erkamyazilim.androp

import androidx.compose.runtime.*
import android.Manifest.permission.*
import android.app.Application
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.*
import android.content.Context
import android.os.Bundle
import android.os.Parcelable
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.lifecycle.AndroidViewModel
import coil.*
import coil.decode.VideoFrameDecoder

// Bağlanmak ve kaydetmek için şart olanlar. Fotoğraf ve bildirim izni reddedilse de uygulama çalışır.
private fun required()=buildList {
    if(sdk>=31) addAll(listOf(BLUETOOTH_CONNECT,BLUETOOTH_SCAN,BLUETOOTH_ADVERTISE))
    if(sdk>=33) add(NEARBY_WIFI_DEVICES) else addAll(listOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION))
    if(sdk<=28) add(WRITE_EXTERNAL_STORAGE)
}
fun permissions()=(required()+mediaPermissions()+if(sdk>=33) listOf(POST_NOTIFICATIONS) else emptyList()).toTypedArray()
fun Context.granted()=required().all { checkSelfPermission(it)==0 }
/**
 * Paylaş menüsünde doğrudan seçilen cihaz. Başka bir uygulama, kendisinin okuyamadığı ama Androp'un okuyabildiği bir fotoğrafı
 * uydurma bir hedefle yollatmasın: gönderen dosyayı okuyabildiğini sisteme kanıtlamadıysa cihazı kullanıcı seçer.
 */
@Suppress("DEPRECATION")
internal fun Intent.direct():String? {
    val id=getStringExtra("android.intent.extra.shortcut.ID")?.takeIf { sdk>=29 && it.startsWith("peer-") }?.removePrefix("peer-") ?: return null
    val sent=if(action==Intent.ACTION_SEND_MULTIPLE) getParcelableArrayListExtra<Parcelable>(Intent.EXTRA_STREAM).orEmpty() else listOfNotNull(getParcelableExtra<Parcelable>(Intent.EXTRA_STREAM))
    if(sent.isEmpty()) return id
    val shown=clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } }.orEmpty()
    return id.takeIf { flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0 && shown.containsAll(sent) }
}
class Model(app:Application):AndroidViewModel(app) {
    val repo=(app as Androp).repo
    val state=repo.state
    /** Seçim ekranında işaretlenenler; pencere yeniden kurulsa da durur. */
    class Basket(val key:String) { val chosen=mutableStateListOf<Item>(); val docs=mutableStateListOf<Pack>() }
    private var basket:Basket?=null
    var people by mutableStateOf(listOf<Peer>())
    fun basket(key:String)=basket?.takeIf { it.key==key } ?: Basket(key).also { basket=it }
    fun dropBasket(b:Basket) { if(basket===b) basket=null }
    val loader=ImageLoader.Builder(app).components { add(VideoFrameDecoder.Factory()) }.build()
}
class MainActivity:ComponentActivity() {
    private val model by viewModels<Model>()
    private val app get()=application as Androp
    private var loading:Job?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        readLanguage(resources.configuration)
        if(savedInstanceState==null) receiveShare(intent)
        // Damla açılışı yalnızca uygulama simgesinden sıfırdan açılınca; paylaşırken ya da bildirimden gelince bekletmez.
        val fresh=savedInstanceState==null && intent.action==Intent.ACTION_MAIN && !intent.hasExtra("androp_demo")
        enableEdgeToEdge(SystemBarStyle.dark(0),SystemBarStyle.dark(0))
        setContent { Theme { Root(model,fresh) } }
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); receiveShare(intent) }
    @Suppress("DEPRECATION")
    private fun receiveShare(intent:Intent) {
        // Hedef, içerikle birlikte ve ondan sonra yazılır: eski dosya yeni kişiye gitmesin.
        val aim:String?
        val demo:String?
        val words:String
        val stream:Boolean
        val uris:List<Uri>
        try {
            aim=intent.direct()
            demo=if(BuildConfig.DEBUG) intent.getStringExtra("androp_demo") else null
            words=intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            stream=intent.hasExtra(Intent.EXTRA_STREAM)
            uris=when(intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Parcelable>(Intent.EXTRA_STREAM) as? Uri)
                Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Parcelable>(Intent.EXTRA_STREAM).orEmpty().filterIsInstance<Uri>()
                else -> emptyList()
            }
        } catch(_:RuntimeException) { return }
        fun share(load:()->List<Item>) {
            loading?.cancel(); app.repo.aim.value=null; app.repo.shared.value=emptyList()
            loading=app.scope.launch { val rows=withContext(Dispatchers.IO) { load() }; app.repo.shared.value=rows; if(rows.isNotEmpty()) app.repo.aim.value=aim }
        }
        if(demo!=null) { model.repo.demo(demo); return }
        // Tarayıcıdan ya da başka uygulamadan paylaşılan bağlantı ve yazılar.
        if(intent.action==Intent.ACTION_SEND && words.isNotEmpty() && !stream) {
            share { listOf(app.noteItem(words)) }
            return
        }
        // Kablo takılınca Android uygulamayı bununla açar.
        if(intent.action==android.hardware.usb.UsbManager.ACTION_USB_ACCESSORY_ATTACHED || intent.action==android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            if(app.repo.current.stage==Stage.Home && !app.repo.cable.room.value.open) app.repo.cable.open(null)
            return
        }
        if(uris.isEmpty()) return
        share { uris.filter { it.scheme=="content" && it.authority?.substringAfterLast('@')!="$packageName.files" }.mapNotNull { runCatching { document(it) }.getOrNull() } }
    }
    override fun onWindowFocusChanged(has:Boolean) { super.onWindowFocusChanged(has); app.repo.cable.focus(has) }
    override fun onResume() {
        super.onResume()
        model.repo.foreground=true
        model.repo.back()
        model.repo.meter?.note("ekrana dönüldü")
        model.repo.haptic.view=window.decorView
        app.syncStandby()
        app.manager.cancel(6)
        app.clearOffer()
    }
    override fun onStart() { super.onStart(); app.repo.cable.hidden(false) }
    override fun onStop() { if(!isChangingConfigurations) app.repo.cable.hidden(true); super.onStop() }
    override fun onPause() {
        model.repo.foreground=false
        model.repo.meter?.note("ekrandan çıkıldı")
        if(!isChangingConfigurations) model.repo.leaving()
        // İstek ekrandayken çıkılırsa bildirimde kalsın.
        if(!isChangingConfigurations && model.repo.current.stage==Stage.Offer) app.notifyOffer(model.repo.current,model.repo.ticket)
        if(!model.repo.group.active && model.repo.current.stage!=Stage.Lost) model.repo.permitted=false
        model.repo.scan()
        model.repo.haptic.view=null
        super.onPause()
    }
}
