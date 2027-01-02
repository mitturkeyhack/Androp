@file:Suppress("DEPRECATION","MissingPermission")
package com.erkamyazilim.androp

import android.app.*
import android.content.*
import android.content.pm.PackageInstaller
import android.os.IBinder
import android.service.quicksettings.*
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class Androp:Application() {
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    val data by lazy { Data(this,scope) }
    val repo by lazy { TransferRepository(this) }
    val web by lazy { WebShare(this) }
    val updater by lazy { Updater(this) }
    /** Uygulama kapalıyken görünür tutan hizmet çalışıyor mu? */
    var standby=false
    /** Kanal adları dil değişince yenilenir. */
    private fun channels() {
        if(sdk>=26) {
            manager.createNotificationChannel(NotificationChannel("standby",L("Uygulama kapalıyken görün","Reachable when closed"),NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
            manager.createNotificationChannel(NotificationChannel("transfer",getString(R.string.active),NotificationManager.IMPORTANCE_LOW))
            manager.createNotificationChannel(NotificationChannel("offer",getString(R.string.incoming),NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(false)
                setSound(null,null)
            })
        }
    }
    override fun onConfigurationChanged(newConfig:android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        readLanguage(newConfig)
        channels()
    }
    override fun onCreate() {
        super.onCreate()
        readLanguage(resources.configuration)
        channels()
        scope.launch { data.ready.first { it }; data.settings.map { it.waiting() }.distinctUntilChanged().collect { syncStandby() } }
        scope.launch {
            data.ready.first { it }
            data.settings.collectLatest {
                if(repo.permitted || standby) repo.scan()
                if(it.enabled && it.visible!=Long.MAX_VALUE) {
                    delay((it.visible-System.currentTimeMillis()).coerceAtLeast(1))
                    data.change { old -> old.copy(visible=0) }
                }
            }
        }
    }
}
val Context.manager get()=getSystemService(NotificationManager::class.java)!!
/** [ticket]: düğme yalnızca bu istek için geçerlidir; yerine başkası geldiyse işlemez. */
fun Context.action(name:String,ticket:String="")=PendingIntent.getBroadcast(this,0,
    Intent(this,Actions::class.java).setAction(name).apply { if(ticket.isNotEmpty()) data=android.net.Uri.fromParts("androp",ticket,null) },PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
fun Context.notice(channel:String)=NotificationCompat.Builder(this,channel)
    .setSmallIcon(R.drawable.drop).setContentIntent(PendingIntent.getActivity(this,0,
        Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)).setOnlyAlertOnce(true)
/** Gelen istek bildirimde gösterilebilir mi? Uygulamanın bildirimleri açıkken yalnızca bu kanal da kapatılmış olabilir. */
fun Context.canAsk()=androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled() &&
    (sdk<26 || manager.getNotificationChannel("offer")?.importance!=NotificationManager.IMPORTANCE_NONE)
/** Android saniyede beşten çok bildirim yenilemesini atar ve her biri pil harcar: durum değişince hemen, yoksa en çok yarım saniyede bir. */
internal class Pace(private val gap:Long=500) {
    private var key:Any?=null
    private var at=0L
    fun due(k:Any,now:Long):Boolean { if(k==key && now-at<gap) return false; key=k; at=now; return true }
}
internal fun TransferRepository.face(s:State)=listOf(s.stage,s.paused,s.full,s.peer?.id,group.state.value?.done)
fun Context.notifyOffer(s:State,ticket:String) {
    manager.notify(2,notice("offer").setContentTitle(s.peer?.name)
        .setContentText((if(s.items.size==1) L(getString(R.string.request,s.items.size),"wants to send you 1 item") else getString(R.string.request,s.items.size))+" · "+mb(s.total))
        .setPriority(NotificationCompat.PRIORITY_HIGH).setOngoing(true)
        .addAction(0,getString(R.string.reject),action("reject",ticket))
        .addAction(0,getString(R.string.accept),action("accept",ticket)).build())
}
fun Context.clearOffer()=manager.cancel(2)
class Actions:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val repo=(context.applicationContext as Androp).repo
        // Eski isteğin düğmesi, yerine gelen başka cihazın isteğini yanıtlamasın.
        if(intent.action=="accept" || intent.action=="reject") if(intent.data?.schemeSpecificPart!=repo.ticket) return
        when(intent.action) {
            "standby-off" -> repo.data.change { it.copy(back=BACK_OFF) }
            "web-stop" -> repo.app.web.stop()
            "toggle" -> repo.pause()
            "accept" -> repo.accept(false)
            "reject","cancel" -> if(repo.group.active) repo.group.stop() else repo.cancel()
            "install" -> when(intent.getIntExtra(PackageInstaller.EXTRA_STATUS,-1)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let {
                    context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS -> Toast.makeText(context,R.string.installed,Toast.LENGTH_SHORT).show()
                PackageInstaller.STATUS_FAILURE_ABORTED -> Toast.makeText(context,L("Kurulum iptal edildi","Installation canceled"),Toast.LENGTH_SHORT).show()
                PackageInstaller.STATUS_FAILURE_BLOCKED -> Toast.makeText(context,L("Kurulumu telefon engelledi. Samsung'da Ayarlar > Güvenlik ve gizlilik > Otomatik Engelleyici'ye bak.","Your phone blocked installation. On Samsung, check Settings > Security and privacy > Auto Blocker."),Toast.LENGTH_LONG).show()
                else -> Toast.makeText(context,installError(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)),Toast.LENGTH_LONG).show()
            }
        }
    }
}
fun Context.transferNotice(repo:TransferRepository,s:State):Notification {
    val pct=(s.progress*100).toInt()
    val group=repo.group.state.value
    if(group==null && s.stage !in listOf(Stage.Active,Stage.Lost,Stage.Done)) return notice("transfer")
        .setContentTitle(s.peer?.name ?: "Androp")
        .setContentText(when(s.stage) { Stage.Waiting -> getString(R.string.wait_accept)+" · "+mb(s.total); Stage.Offer -> L("Yanıtını bekliyor","Waiting for your answer"); else -> L("Bağlı","Connected") }).setOngoing(true)
        .addAction(0,getString(R.string.cancel),action("cancel")).build()
    return notice("transfer")
        .setContentTitle(if(group!=null) L("${group.done+1}. kişiye gönderiliyor · ","Sending to recipient ${group.done+1} · ")+(s.peer?.name ?: L("Bağlanılıyor","Connecting")) else getString(if(s.stage==Stage.Lost) R.string.disconnected else R.string.active)+" · "+s.peer?.name)
        .setContentText(if(s.full) L("Yer bitti · yer açıp devam et","Out of space · Free up space to resume") else "$pct% · "+mb(s.bytes)+" / "+mb(s.total)+" · "+mb(s.speed.toLong())+"/s")
        .setProgress(100,pct,false).setOngoing(true)
        .apply { if(s.stage==Stage.Active) addAction(0,if(s.paused) L("Devam et","Resume") else L("Duraklat","Pause"),action("toggle")) }
        .addAction(0,getString(R.string.cancel),action("cancel")).build()
}
class TransferService:Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    override fun onBind(intent:Intent):IBinder?=null
    override fun onCreate() {
        super.onCreate()
        val repo=(application as Androp).repo
        scope.launch {
            val pace=Pace()
            repo.state.collect { s -> if(pace.due(repo.face(s),android.os.SystemClock.elapsedRealtime())) startForeground(1,transferNotice(repo,s)) }
        }
        repo.serving=true
        if(!repo.guarded) { repo.serving=false; stopSelf() }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int)=START_NOT_STICKY
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
class VisibilityTile:TileService() {
    private val app get()=application as Androp
    private var job:Job?=null
    override fun onStartListening() {
        job=app.scope.launch {
            app.data.ready.first { it }
            app.data.settings.collect {
                qsTile?.apply { state=if(it.enabled && it.started) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() }
            }
        }
    }
    override fun onStopListening() { job?.cancel() }
    override fun onClick() {
        if(!app.granted() || !app.data.settings.value.started) {
            val intent=Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if(sdk>=34) startActivityAndCollapse(PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE))
            else startActivityAndCollapse(intent)
        } else {
            app.repo.permitted=true
            app.data.change { it.copy(visible=if(it.enabled) 0 else System.currentTimeMillis()+600000) }
        }
    }
}
