@file:Suppress("DEPRECATION")
package com.erkamyazilim.androp

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.*
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Uygulama kapalıyken kimler gönderebilir. */
const val BACK_OFF=0
const val BACK_TRUSTED=1
const val BACK_ALL=2

/** Dinlemeye gerek var mı? Güvenilen kimse yoksa bildirim de pil harcaması da olmaz. */
fun Settings.waiting()=started && (back==BACK_ALL || back==BACK_TRUSTED && trusted.values.any { it.key.isNotEmpty() })
/** Uygulama kapalıyken bağlanmak isteyen kimliğe kapı açılır mı? Kanıt ayrıca istenir. */
fun Settings.admits(id:String)=waiting() && (back==BACK_ALL || trusted[id]?.key?.isNotEmpty()==true)

/** Uygulama kapalıyken görünür kalmayı ve arkada gelen aktarımı yürüten hizmet. */
class StandbyService:Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val app get()=application as Androp
    private var busy=false
    override fun onBind(intent:Intent):IBinder?=null
    override fun onCreate() {
        super.onCreate()
        // Sistem birkaç saniye içinde bildirim bekler; önce o gösterilir.
        if(runCatching { startForeground(4,quiet()) }.isFailure) { stopSelf(); return }
        app.standby=true
        val repo=app.repo
        scope.launch {
            app.data.ready.first { it }
            if(!app.data.settings.value.waiting() || !granted()) { stopSelf(); return@launch }
            repo.scan()
            launch { repo.radios.state.collect { repo.scan() } }
            // Telefon uykudan çıkınca ya da yayın durduysa yeniden dener.
            launch { while(true) { delay(60000); repo.radios.refresh(); repo.scan() } }
            launch { app.data.settings.map { it.back }.distinctUntilChanged().collect { if(!busy) startForeground(4,quiet()) } }
            var pace=Pace()
            repo.state.collectLatest { s ->
                val moving=s.stage==Stage.Active || s.stage==Stage.Lost
                if(moving) { busy=true; if(pace.due(repo.face(s),android.os.SystemClock.elapsedRealtime())) startForeground(4,transferNotice(repo,s)) } else if(busy) { busy=false; pace=Pace(); startForeground(4,quiet()); app.syncStandby() }
                if(s.stage==Stage.Done && s.incoming && !repo.foreground) {
                    manager.notify(6,notice("offer").setContentTitle(if(s.items.size==1) s.items[0].name else L("${s.items.size} dosya geldi","${s.items.size} files received"))
                        .setContentText(L("${s.peer?.name} gönderdi","From ${s.peer?.name}")).setAutoCancel(true).build())
                    // Ekranda kimse yok; bir sonraki istek için yeniden görünür ol.
                    delay(3000)
                    if(!repo.foreground && repo.current.stage==Stage.Done) repo.reset()
                }
            }
        }
    }
    private fun quiet()=notice("standby").setContentTitle(L("Androp görünür","Androp is reachable"))
        .setContentText(if(app.data.settings.value.back==BACK_ALL) L("Yakındaki herkes sana gönderebilir","Anyone nearby can send to you") else L("Güvendiğin cihazlar sana gönderebilir","Devices you trust can send to you"))
        .setPriority(NotificationCompat.PRIORITY_MIN).setSilent(true).setShowWhen(false).setOngoing(true)
        .addAction(0,L("Kapat","Turn off"),action("standby-off")).build()
    override fun onConfigurationChanged(newConfig:android.content.res.Configuration) { super.onConfigurationChanged(newConfig); readLanguage(newConfig); if(!busy) startForeground(4,quiet()) }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int)=START_STICKY
    override fun onDestroy() {
        app.standby=false; scope.cancel()
        if(app.data.ready.value) app.repo.scan()
        super.onDestroy()
    }
}
/** Ayara göre dinlemeyi başlatır ya da durdurur. Sistem izin vermezse uygulama bir sonraki açılışta dener. */
fun Androp.syncStandby() {
    val want=data.ready.value && data.settings.value.waiting() && granted()
    val intent=Intent(this,StandbyService::class.java)
    if(want && !standby) runCatching { ContextCompat.startForegroundService(this,intent) }
    // Süren aktarım bu hizmetin altındaysa bitmesi beklenir.
    else if(!want && standby && repo.current.stage !in listOf(Stage.Active,Stage.Lost)) stopService(intent)
}
/** Telefon yeniden başlayınca ya da uygulama güncellenince dinlemeyi geri açar. */
class Wake:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action !in listOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val app=context.applicationContext as Androp; val pending=goAsync()
        app.scope.launch { try { withTimeoutOrNull(8000) { app.data.ready.first { it } }; app.syncStandby() } finally { pending.finish() } }
    }
}

const val SHARE_CATEGORY="com.erkamyazilim.androp.SHARE"
/** Gönderilen cihaz, telefonun paylaş menüsünde doğrudan çıkar. */
fun Androp.suggest(p:Peer) {
    if(sdk<29) return
    runCatching {
        val tones=intArrayOf(0xFF4DA3FF.toInt(),0xFFC6CEFF.toInt(),0xFFB9D6FF.toInt(),0xFFFFD3AB.toInt(),0xFFFFBFC7.toInt(),0xFFE0C5FF.toInt())
        val map=Bitmap.createBitmap(216,216,Bitmap.Config.ARGB_8888); val c=Canvas(map); c.drawColor(tones[p.color.coerceIn(0,5)])
        val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xFF04101F.toInt(); textSize=88f; textAlign=Paint.Align.CENTER; typeface=androidx.core.content.res.ResourcesCompat.getFont(this@suggest,R.font.manrope_extrabold) }
        c.drawText(p.name.take(1).uppercase(),108f,108-(pen.ascent()+pen.descent())/2,pen)
        val icon=IconCompat.createWithAdaptiveBitmap(map)
        ShortcutManagerCompat.pushDynamicShortcut(this,ShortcutInfoCompat.Builder(this,"peer-${p.id}").setShortLabel(p.name.ifBlank { "Androp" }).setIcon(icon)
            .setPerson(androidx.core.app.Person.Builder().setName(p.name).setKey(p.id).setIcon(icon).build())
            .setCategories(setOf(SHARE_CATEGORY)).setLongLived(true)
            .setIntent(Intent(this,MainActivity::class.java).setAction("com.erkamyazilim.androp.OPEN")).build())
    }
}
fun Androp.unsuggest(id:String) { if(sdk>=29) runCatching { ShortcutManagerCompat.removeLongLivedShortcuts(this,listOf("peer-$id")) } }
