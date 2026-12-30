package com.erkamyazilim.androp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.erkamyazilim.androp.link.CableManager.Hint
import com.erkamyazilim.androp.link.CableManager.Step

/** Kabloyla taşımanın bağlanmadan bitişe kadarki tek ekranı. */
@Composable fun CableStage(repo:TransferRepository,s:State,show:(Int)->Unit) {
    val cable=repo.cable
    val room by cable.room.collectAsState()
    val step=room.step.step
    val him=(s.peer ?: room.peer)?.name.orEmpty()
    val linking=s.stage==Stage.Home || s.stage==Stage.Pick || s.stage==Stage.Offer || s.stage==Stage.Waiting
    val faz=when {
        s.stage==Stage.Done -> Faz.Bitti
        s.stage==Stage.Lost -> Faz.Koptu
        s.stage==Stage.Active -> Faz.Tasiyor
        room.ready -> Faz.Hazir
        step==Step.Off || step==Step.Waiting -> Faz.Bekle
        step==Step.Plugged || step==Step.Asking || step==Step.Denied -> Faz.Takildi
        else -> Faz.Baglaniyor
    }
    val sending=if(s.peer!=null && (s.items.isNotEmpty() || s.incoming)) !s.incoming else room.old!=false
    val opened=L("Öteki cihazda da Androp'u aç, kabloyla taşımayı seç","Open Androp on the other device and choose cable")
    val (heading,detail)=when {
        s.stage==Stage.Done -> L("Taşındı","All moved") to if(s.incoming) L("$him cihazındakiler artık burada","Everything from $him is here") else L("Hepsi $him cihazında","Everything is on $him")
        s.stage==Stage.Lost -> L("Kablo çıktı","Cable unplugged") to L("${mb(s.safe)} güvende. Kabloyu yeniden tak, kaldığı yerden sürer. Cihazlar yakınsa kablosuz da devam eder.","${mb(s.safe)} is safe. Plug the cable back in to continue. If the devices are close, it will also continue wirelessly.")
        s.stage==Stage.Active -> when { s.full -> L("Yer bitti","Out of space") to L("Yer açılınca kaldığı yerden sürer","It will continue once there’s space"); s.paused -> L("Duraklatıldı","Paused") to L("Kaldığı yerden devam edecek","It will pick up where it left off")
            else -> (if(s.incoming) L("Alınıyor","Receiving") else L("Gönderiliyor","Sending")) to (s.now()?.name.orEmpty()+left(s).let { if(it.isEmpty()) "" else L("\nyaklaşık $it kaldı","\nabout $it left") }) }
        s.stage==Stage.Waiting -> L("Onay bekleniyor","Waiting for approval") to L("$him ekranında Kabul et'e dokun","Tap Accept on $him")
        s.stage==Stage.Pick -> L("Bağlanıyor","Connecting") to him
        room.clash -> L("Yönü seç","Choose the direction") to L("İki cihazda da eski telefon seçili. Birinde Yeni telefonum'u seç.","Both devices are set as the old phone. Choose My new phone on one of them.")
        room.ready && room.old==null && s.peer==null -> L("Kabloyla bağlandı","Connected by cable") to L("Bu cihaz hangisi?","Which phone is this?")
        room.ready && s.peer!=null -> L("Kabloyla bağlandı","Connected by cable") to L("$him taşınacakları seçiyor","$him is choosing what to move")
        room.ready -> L("Kabloyla bağlandı","Connected by cable") to if(room.old==true) him else L("$him cihazında Eski telefonum'u seç","Choose My old phone on $him")
        step==Step.Off || step==Step.Waiting -> L("Kabloyu tak","Plug in the cable") to opened
        step==Step.Asking -> L("İzin ver","Allow access") to L("Açılan pencereden izin ver","Tap Allow in the window that appears")
        step==Step.Denied -> L("İzin verilmedi","Access denied") to L("Kabloyla konuşabilmek için izin gerekiyor","Permission is needed to use the cable")
        step==Step.Plugged -> L("Kablo takıldı","Cable detected") to if(room.step.hint==Hint.Replug) replug() else if(room.step.hint==Hint.OpenThere) opened else L("Cihazlar birbirini buluyor","The devices are finding each other")
        else -> L("Bağlanıyor","Connecting") to when(room.step.hint) {
            Hint.Replug -> replug(); Hint.AllowThere -> L("Öteki cihazda açılan pencereye izin ver","Allow access on the other device")
            Hint.Restart -> L("Öteki cihazda Androp'u kapatıp yeniden aç","Close and reopen Androp on the other device")
            Hint.Refused -> L("Öteki cihaz kabloyla bağlantıyı reddetti. Kablosuz taşımayı dene.","The other device refused the cable. Try moving wirelessly.")
            else -> L("Kabloyu çıkarma, bir kez kopup gelmesi normal","Keep the cable in. One brief disconnect is normal") }
    }
    fun leave() { if(s.peer!=null || s.stage!=Stage.Home) { if(s.stage==Stage.Done) repo.reset() else repo.cancel() }; cable.close() }
    // Yüzde çemberi açılmadan hız yazılmaz.
    var steady by remember { mutableStateOf(false) }
    LaunchedEffect(s.stage) { steady=false; if(s.stage==Stage.Active) { kotlinx.coroutines.delay(1400); steady=true } }
    var sure by remember { mutableStateOf(false) }
    BackHandler { if(s.stage==Stage.Active || s.stage==Stage.Lost) sure=true else leave() }
    if(sure) AlertDialog(onDismissRequest={ sure=false },containerColor=surface,title={ Heading(L("Taşıma durdurulsun mu?","Stop moving?"),22) },text={ Text(L("Biten dosyalar kalır, kalanlar taşınmaz.","Finished files stay. The rest won’t be moved.")) },
        confirmButton={ TextButton({ sure=false; leave() }) { Text(L("Durdur","Stop"),color=LocalAndropColors.current.danger) } },dismissButton={ TextButton({ sure=false }) { Text(L("Devam et","Keep going"),color=blue) } })
    FullStage(heading,detail,{ Makara(faz,s.progress,sending,tileOf(s.now()),Modifier.fillMaxSize(),repo.haptic::beat) },if(linking) ::leave else null,s.stage==Stage.Active,
        middle={ wide ->
            // Hız çemberin içinde, yüzdenin altında durur.
            if(steady && s.stage==Stage.Active && !s.paused && s.speed>0) { val r=minOf(maxWidth,maxHeight*.62f)*.33f
                Text(mb(s.speed.toLong())+L("/sn","/s"),Modifier.align(Alignment.TopCenter).offset(y=maxHeight*(if(wide) .4f else .45f)+r*.42f),color=Color(0xFFE3F3FF),fontSize=17.sp,fontWeight=FontWeight.SemiBold) }
        }) {
        when {
            s.stage==Stage.Done -> {
                StageCard(result(s))
                if(s.incoming) StageButton(L("Gelenleri gör","View received files"),Modifier.fillMaxWidth(),false) { leave(); show(1) }
                StageButton(L("Bitti","Done"),Modifier.fillMaxWidth()) { leave(); show(0) }
            }
            s.stage==Stage.Active -> Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                StageButton(L("Durdur","Stop"),Modifier.weight(1f),false) { sure=true }
                StageButton(if(s.paused) L("Devam et","Resume") else L("Duraklat","Pause"),Modifier.weight(1f),s.paused) { repo.pause() }
            }
            s.stage==Stage.Lost -> StageButton(L("Durdur","Stop"),Modifier.fillMaxWidth(),false) { sure=true }
            step==Step.Denied && !room.ready -> StageButton(L("Yeniden sor","Ask again"),Modifier.fillMaxWidth()) { cable.retry() }
            s.stage==Stage.Home && s.peer==null && (room.old==null || room.clash) -> {
                StageButton(L("Eski telefonum · buradan gönder","My old phone · send from here"),Modifier.fillMaxWidth()) { cable.role(true) }
                StageButton(L("Yeni telefonum · buraya al","My new phone · receive here"),Modifier.fillMaxWidth(),false) { cable.role(false) }
            }
            s.stage==Stage.Home && s.peer==null && room.ready && room.old==true -> StageButton(L("Taşınacakları seç","Choose what to move"),Modifier.fillMaxWidth()) { cable.role(true) }
        }
    }
}
private fun replug()=L("Kabloyu çıkarıp yeniden tak","Unplug the cable and plug it back in")
