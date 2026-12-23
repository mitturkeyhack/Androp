package com.erkamyazilim.androp.kablo

import android.content.*
import android.os.*
import android.system.Os
import android.system.OsConstants
import android.view.WindowManager
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.erkamyazilim.androp.link.*
import kotlin.concurrent.thread

class MainActivity:ComponentActivity() {
    private lateinit var kablo:CableManager; private lateinit var deneme:Deneme; private var gosteri=false
    override fun onCreate(b:Bundle?) {
        super.onCreate(b); enableEdgeToEdge(SystemBarStyle.dark(0),SystemBarStyle.dark(0)); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        gosteri=BuildConfig.DEBUG && intent.hasExtra("gosteri")
        // Ekran yeniden kurulsa da süren bağlantı ve ilerleme aynı kalır.
        val eskisi=ortak; kablo=eskisi?.first ?: CableManager(this,Deneme.ben(this)); deneme=eskisi?.second ?: Deneme(applicationContext,kablo,kablo::note); ortak=kablo to deneme
        if(eskisi!=null) {} else if(gosteri) gosteri(intent.getStringExtra("gosteri")!!) else {
            kablo.start()
            val kablo=kablo; val deneme=deneme
            thread(isDaemon=true) { var eski:Wire?=null; while(ortak?.first===kablo) { val w=kablo.wire; if(w!=null && w!==eski && kablo.state.value.step==CableManager.Step.Ready) { eski=w; deneme.oyna(w,kablo.state.value.host==true) } else Thread.sleep(80) } }
        }
        setContent { MaterialTheme(darkColorScheme(primary=Color(0xFF4DA3FF))) { Sayfa() } }
    }
    override fun onWindowFocusChanged(has:Boolean) { super.onWindowFocusChanged(has); kablo.focused=has }
    override fun onDestroy() { if(isFinishing) { kablo.stop(); if(ortak?.first===kablo) ortak=null }; super.onDestroy() }
    companion object { private var ortak:Pair<CableManager,Deneme>?=null }

    private val titresim by lazy { if(Build.VERSION.SDK_INT>=31) (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as Vibrator) }
    private fun titret(ms:Int,g:Float) { runCatching { if(Build.VERSION.SDK_INT>=26) titresim.vibrate(VibrationEffect.createOneShot(ms.toLong(),(g*255).toInt().coerceIn(1,255))) else @Suppress("DEPRECATION") titresim.vibrate(ms.toLong()) } }

    @Composable private fun Sayfa() {
        val e by deneme.ekran.collectAsStateWithLifecycle(); val k by kablo.state.collectAsStateWithLifecycle()
        // Aktarım sürerken yazıları deneme belirler; bağlantı kurulurken kablo.
        val adim=k.step; val bag=!gosteri && !e.bitti && e.faz!=Faz.Tasiyor && adim!=CableManager.Step.Ready; val kopuk=e.faz==Faz.Koptu
        val faz=when { !bag -> e.faz; kopuk && (adim==CableManager.Step.Waiting || adim==CableManager.Step.Off || adim==CableManager.Step.Plugged) -> Faz.Koptu; adim==CableManager.Step.Waiting || adim==CableManager.Step.Off -> Faz.Bekle; adim==CableManager.Step.Plugged || adim==CableManager.Step.Asking || adim==CableManager.Step.Denied -> Faz.Takildi; else -> Faz.Baglaniyor }
        val (bas,alt)=when { !bag || kopuk && (adim==CableManager.Step.Waiting || adim==CableManager.Step.Off) -> e.baslik to e.alt
            adim==CableManager.Step.Waiting || adim==CableManager.Step.Off -> "Kabloyu tak" to "İki cihazda da bu uygulama açık olsun"
            adim==CableManager.Step.Plugged -> "Kablo takıldı" to k.hint.ifEmpty { "Cihazlar birbirini buluyor" }
            adim==CableManager.Step.Asking -> "İzin ver" to k.hint
            adim==CableManager.Step.Denied -> "İzin verilmedi" to "Yeniden denemek için ekrana dokun"
            else -> "Bağlanıyor" to k.hint.ifEmpty { "Kabloyu çıkarma, bir kez kopup gelmesi normal" } }
        val yatay=androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp>it.screenHeightDp }
        Box(Modifier.fillMaxSize().background(Color(0xFF020711)).clickable(enabled=adim==CableManager.Step.Denied) { kablo.retry() }) {
            Makara(faz,e.oran,e.gonderen,Modifier.fillMaxSize(),::titret)
            // Hız çemberin içinde, yüzdenin altında durur; başlıkla çakışmaz.
            if(e.hiz.isNotEmpty() && e.faz==Faz.Tasiyor) BoxWithConstraints(Modifier.fillMaxSize()) { val r=minOf(maxWidth,maxHeight*.62f)*.33f
                Text(e.hiz,Modifier.align(Alignment.TopCenter).offset(y=maxHeight*(if(yatay) .4f else .45f)+r*.42f),color=Color(0xFFE3F3FF),fontSize=17.sp,fontWeight=FontWeight.SemiBold) }
            Column(if(yatay) Modifier.align(Alignment.CenterStart).padding(start=28.dp).fillMaxWidth(.29f) else Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top=18.dp,start=22.dp,end=22.dp).widthIn(max=560.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(bas,color=Color(0xFFF2F7FF),fontSize=26.sp,fontWeight=FontWeight.Bold,maxLines=1,textAlign=TextAlign.Center)
                Text(alt,Modifier.padding(top=6.dp),maxLines=2,color=Color(0xFFA9C2E0),fontSize=16.sp,lineHeight=22.sp,textAlign=TextAlign.Center)
            }
            if(e.bitti) Column(Modifier.align(if(yatay) Alignment.CenterEnd else Alignment.BottomCenter).navigationBarsPadding().padding(18.dp).then(if(yatay) Modifier.fillMaxWidth(.3f) else Modifier.widthIn(max=520.dp).fillMaxWidth()).clip(RoundedCornerShape(26.dp)).background(Color(0xF00B1A30)).padding(20.dp),Arrangement.spacedBy(10.dp)) {
                e.sonuc.forEach { (a,b) -> Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp)) { Text(a,Modifier.weight(1f),color=Color(0xFFA9C2E0),fontSize=15.sp); Text(b,Modifier.weight(1.4f),color=Color(0xFFF2F7FF),fontSize=15.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.End) } }
                Dugme("Raporu kopyala") { rapor() }
            } else Text("Rapor",Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(10.dp).clip(CircleShape).clickable { rapor() }.padding(14.dp),color=Color(0xFF7FA3CC),fontSize=14.sp)
        }
    }
    @Composable private fun Dugme(ad:String,is_:()->Unit) = Box(Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(Color(0xFF1C4272)).clickable(onClick=is_),contentAlignment=Alignment.Center) { Text(ad,color=Color(0xFFE8F4FF),fontSize=16.sp,fontWeight=FontWeight.SemiBold) }
    private fun rapor() {
        val metin="Androp Kablo ${BuildConfig.VERSION_NAME} raporu\n"+kablo.journal
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Rapor",metin))
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,metin),"Raporu gönder")) }
    }

    /** Kablosuz sınama: iki uç aynı uygulamada, çekirdek soketi üzerinden konuşur; ortada hat bir kez kesilir. */
    private fun gosteri(tur:String) {
        val karsi=Deneme(object:ContextWrapper(applicationContext) { override fun getCacheDir()=java.io.File(super.getCacheDir(),"karsi").apply { mkdirs() } },null) { kablo.note("  karşı: $it") }
        if(tur=="fazlar") { thread(isDaemon=true) { val s=deneme.ekran; Thread.sleep(2500); s.value=s.value.copy(faz=Faz.Takildi,baslik="Kablo takıldı",alt="Cihazlar birbirini buluyor"); Thread.sleep(2500); s.value=s.value.copy(faz=Faz.Baglaniyor,baslik="Bağlanıyor"); Thread.sleep(3000); s.value=s.value.copy(faz=Faz.Hazir,baslik="Kabloyla bağlandı")
            Thread.sleep(2000); for(i in 0..100) { s.value=s.value.copy(faz=if(i in 55..70) Faz.Koptu else Faz.Tasiyor,oran=(if(i>55) maxOf(55,i-15) else i)/85f,gonderen=false,baslik="Alınıyor",alt="Gösteri"); Thread.sleep(90) }; s.value=s.value.copy(faz=Faz.Bitti,oran=1f,baslik="Taşındı",alt="") }; return }
        deneme.olcek=.1f; karsi.olcek=.1f
        thread(isDaemon=true) {
            var tur2=0
            while(!deneme.ekran.value.bitti || !karsi.ekran.value.bitti) {
                val a=java.io.FileDescriptor(); val b=java.io.FileDescriptor(); Os.socketpair(OsConstants.AF_UNIX,OsConstants.SOCK_STREAM,0,a,b)
                val pa=AccessoryPipe(ParcelFileDescriptor.dup(a)); val pb=AccessoryPipe(ParcelFileDescriptor.dup(b)); Os.close(a); Os.close(b)
                val w1=Wire(pa,Peer("Telefon","gösteri")) { kablo.note("hat kapandı: ${it.message}") }; val w2=Wire(pb,Peer("Tablet","gösteri")) {}
                w1.start(); w2.start(); w1.await(5000); w2.await(5000)
                val t=thread { karsi.oyna(w2,false) }
                if(tur2++==0) thread(isDaemon=true) { while(!(deneme.ekran.value.alt.contains("çek"))) Thread.sleep(5); kablo.note("sınama hattı kesti"); w1.fail(LinkBroken("sınama kesti")); w2.fail(LinkBroken("sınama kesti")) }
                thread { while(!deneme.ekran.value.bitti || !karsi.ekran.value.bitti) { if(!w1.alive) return@thread; Thread.sleep(50) }; Thread.sleep(300); w1.fail(LinkBroken("gösteri bitti")); w2.fail(LinkBroken("gösteri bitti")) }
                deneme.oyna(w1,true); t.join(); kablo.note("hat bırakıldı: ${w1.freed(2000)} ${w2.freed(2000)}"); Thread.sleep(1500)
            }
            java.io.File(getExternalFilesDir(null),"kablo.txt").writeText(kablo.journal.toString())
        }
    }
}
