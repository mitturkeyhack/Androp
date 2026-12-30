package com.erkamyazilim.androp

import androidx.compose.ui.semantics.*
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


@Composable fun Progress(s:State,repo:TransferRepository,tab:(Int)->Unit) {
    val p=s.peer ?: return
    val app=repo.app
    // Aşama değişince ekran okuyucu yeni ekranı kendiliğinden söyler.
    key(s.stage) { Box(Modifier.semantics { paneTitle=when(s.stage) { Stage.Done -> L("Tamamlandı","Complete"); Stage.Lost -> L("Bağlantı koptu","Connection lost"); Stage.Waiting -> app.getString(R.string.wait_accept); else -> app.getString(R.string.active) } }) {
        when(s.stage) {
            Stage.Done -> Done(s,p,repo,tab)
            Stage.Lost -> Lost(s,p,repo)
            else -> {
            val rows=remember(s.items) { packs(s.items) }
            // Her satırın toplam içindeki başlangıcı.
            val starts=remember(rows) { rows.runningFold(0L) { sum,row -> sum+row.size } }
            LazyColumn(Modifier.fillMaxSize().rise(),contentPadding=PaddingValues(top=20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                part(16.dp) { EkranBasligi(t(if(s.stage==Stage.Waiting) R.string.wait_accept else R.string.active),true) }
                if(s.stage==Stage.Waiting && s.code.isNotEmpty() && !s.verified) part(16.dp) { CodeLine(L("Bilgisayarda bu kodu gör:","Look for this code on the computer:"),s.code) }
                part(16.dp) { Scene(s,p,Modifier.fillMaxWidth()) }
                part(16.dp) { IlerlemeHalkasi(s) }
                part(16.dp) { Stats(s) }
                if(s.full) part(16.dp) { CamKart {
                    Symbol(R.drawable.disk,24)
                    Column(Modifier.weight(1f)) {
                        Line(if(s.incoming) L("Hafıza doldu","Storage full") else L("Karşı telefonda yer bitti","The other phone is out of space"),size=16)
                        Caption(if(s.incoming) L("İnenler duruyor. Yer açıp Devam et'e bas, kaldığı yerden sürer.","Your progress is saved. Free up space and tap Resume to pick up where you left off.") else L("İnenler duruyor. Yer açılınca kaldığı yerden sürer.","Your progress is saved. The transfer will resume when space is available."))
                    }
                } }
                if(s.hot) part(16.dp) { Pill(L("Telefon ısındı, hız düşürüldü","Phone is warm. Transfer speed reduced")) }
                if(s.skipped.isNotEmpty()) part(16.dp) { Caption(L("Onda zaten olan ${s.skipped.size} dosya atlandı · ","Skipped ${s.skipped.size} file${if(s.skipped.size==1) "" else "s"} already on the other device · ")+mb(s.skipped.sumOf { it.size })+L(" tasarruf"," saved")) }
                if(s.stage==Stage.Active) part(16.dp) { AnaButon(if(s.paused) L("Devam et","Resume") else L("Duraklat","Pause"),Modifier.fillMaxWidth(),false) { repo.pause() } }
                groupRows(rows.size,16.dp) { i ->
                    val row=rows[i]
                    val bytes=(s.bytes-starts[i]).coerceIn(0,row.size)
                    val fraction=bytes.toFloat()/row.size.coerceAtLeast(1)
                    Entry(i) {
                        if(row.folder || row.items[0].note.isNotEmpty()) PackIcon(row) else Avatar(row.name,kinds.indexOf(row.items[0].kind),40)
                        Column(Modifier.weight(1f),Arrangement.spacedBy(4.dp)) {
                            Line(row.name)
                            Caption(if(bytes==row.size) mb(bytes) else mb(bytes)+" / "+mb(row.size))
                            LinearProgressIndicator(progress={ fraction },modifier=Modifier.fillMaxWidth().height(4.dp),color=blue,trackColor=edge)
                        }
                        if(bytes==row.size) Symbol(R.drawable.tick) else if(bytes>0) Line("%"+(fraction*100).toInt(),color=blue)
                    }
                }
                part(16.dp) { AnaButon(L("İptal","Cancel"),Modifier.fillMaxWidth(),false) { repo.cancel() } }
            }
            }
        }
    } }
}
/** Kod sığmazsa alt satıra iner, asla kesilmez; ekran okuyucu rakamları tek tek söyler. */
@Composable fun CodeLine(text:String,code:String) {
    Text("$text  $code",Modifier.semantics { contentDescription=text+" "+code.toList().joinToString(" ") },textAlign=TextAlign.Center)
}
/** "120 MB/980 MB": birimler aynıysa bir kez yazılır, değilse ikisi de; yoksa 512 MB, 512 GB sanılır. */
fun ratio(part:Long,all:Long):String {
    val a=mb(part); val b=mb(all)
    return if(a.substringAfterLast(' ')==b.substringAfterLast(' ')) a.substringBeforeLast(' ')+"/"+b else "$a/$b"
}
/** Süren aktarım yanlışlıkla durmasın diye sorulur. */
@Composable fun StopDialog(close:()->Unit,stop:()->Unit) {
    AlertDialog(onDismissRequest=close,containerColor=surface,title={ Heading(L("Aktarım durdurulsun mu?","Stop the transfer?"),22) },text={ Text(L("Biten dosyalar kalır, kalanlar aktarılmaz.","Finished files stay. The rest won’t be transferred."),color=muted) },
        confirmButton={ TextButton({ close(); stop() }) { Text(L("Durdur","Stop"),color=LocalAndropColors.current.danger) } },dismissButton={ TextButton(close) { Text(L("Devam et","Keep going"),color=blue) } })
}
/** Ne gönderiliyorsa onu anlatan sahne: metin, klasör ya da genel akış. */
@Composable fun Scene(s:State,p:Peer,modifier:Modifier) {
    val me=L("Bu cihaz","This device"); val from=if(s.incoming) p.name else me; val to=if(s.incoming) me else p.name
    val moving=!s.paused
    when {
        s.items.isNotEmpty() && s.items.all { it.note.isNotEmpty() } -> NoteFlow(from,to,modifier.height(170.dp),moving)
        s.items.any { it.folder.isNotEmpty() } -> FolderFlow(s.items.filter { it.folder.isNotEmpty() },from,to,modifier.height(200.dp),moving)
        else -> Connection(p,s.incoming,s.speed,s.paused)
    }
}
@Composable fun Connection(p:Peer,incoming:Boolean,speed:Double=0.0,paused:Boolean=false,lost:Boolean=false) {
    val flow=rememberFlow(flowTempo(speed),paused,lost)
    Box(Modifier.fillMaxWidth().padding(vertical=12.dp)) {
        ParticleFlow(flow,Modifier.fillMaxWidth().height(48.dp))
        Row(Modifier.fillMaxWidth()) {
            repeat(2) { i ->
                val local=(i==0)!=incoming
                Column(Modifier.weight(1f),Arrangement.spacedBy(10.dp),Alignment.CenterHorizontally) {
                    Box(Modifier.graphicsLayer { val s=if(i==1) 1+flow.pulse*.045f else 1f; scaleX=s; scaleY=s }) {
                        DeviceIcon(if(local) null else p,ring=if(lost) lostColor else blue)
                    }
                    Line(if(local) L("Bu cihaz","This device") else p.name,size=13)
                }
                if(i==0) Spacer(Modifier.weight(1f))
            }
        }
    }
}
@Composable fun Stats(s:State) {
    val done=s.stage==Stage.Done
    val speed=if(done) s.total/s.seconds.coerceAtLeast(1) else s.speed.toLong()
    val seconds=if(done) s.seconds else if(speed>0) (s.total-s.bytes).coerceAtLeast(0)/speed else null
    val time=seconds?.let { lasted(it) } ?: "—"
    val rate=mb(speed)+"/s"
    val stats=if(done) listOf(L("SÜRE","TIME") to time,L("ORT. HIZ","AVG. SPEED") to rate,L("TOPLAM","TOTAL") to mb(s.total))
        else listOf(L("HIZ","SPEED") to rate,L("KALAN","LEFT") to time,L("AKTARILAN","TRANSFERRED") to ratio(s.bytes,s.total))
    Group {
        Row(Modifier.padding(vertical=16.dp),verticalAlignment=Alignment.CenterVertically) {
            stats.forEachIndexed { i,(name,value) ->
                if(i>0) VerticalDivider(Modifier.height(40.dp),color=edge)
                Column(Modifier.weight(if(i==2) 1.35f else 1f),Arrangement.spacedBy(6.dp),Alignment.CenterHorizontally) {
                    CalmFont { Text(name,color=label,fontSize=11.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.SemiBold,maxLines=1) }
                    Text(value,fontSize=13.sp,textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}
