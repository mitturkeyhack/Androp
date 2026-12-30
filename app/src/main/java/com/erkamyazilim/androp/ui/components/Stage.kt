package com.erkamyazilim.androp

import androidx.compose.ui.semantics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*

val stageInk=Color(0xFFF2F7FF)
val stageMuted=Color(0xFFA9C2E0)

/** Bütün ekranı kaplayan koyu sahne: animasyonun üstünde başlık, altta kart. Uygulama açık temadayken de koyu kalır. */
@Composable fun FullStage(heading:String,detail:String,scene:@Composable ()->Unit,close:(()->Unit)?=null,busy:Boolean=true,middle:@Composable BoxWithConstraintsScope.(Boolean)->Unit={},foot:(@Composable ColumnScope.()->Unit)?=null) {
    val view=LocalView.current
    // Aktarım sürerken ekran kapanmaz; beklerken ve bittiğinde iki dakika sonra telefonun kendi süresi işler, pil boşa gitmez.
    var lit by remember { mutableStateOf(true) }
    LaunchedEffect(busy,heading) { lit=true; if(!busy) { kotlinx.coroutines.delay(120_000); lit=false } }
    DisposableEffect(lit) { val before=view.keepScreenOn; view.keepScreenOn=lit; onDispose { view.keepScreenOn=before } }
    DisposableEffect(Unit) { darkBars.value=true; onDispose { darkBars.value=false } }
    val wide=LocalConfiguration.current.let { it.screenWidthDp>it.screenHeightDp }
    CompositionLocalProvider(LocalLight provides false) { ProvideTextStyle(body) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF020711)).pointerInputNone()) {
            scene()
            middle(wide)
            Column((if(wide) Modifier.align(Alignment.CenterStart).padding(start=28.dp).fillMaxWidth(.29f) else Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top=22.dp,start=60.dp,end=60.dp).widthIn(max=560.dp)),horizontalAlignment=Alignment.CenterHorizontally) {
                if(heading.isNotEmpty()) Text(heading,Modifier.semantics { heading(); liveRegion=LiveRegionMode.Polite },color=stageInk,style=title.copy(color=stageInk,fontSize=25.sp,letterSpacing=(-.02).em),maxLines=2,textAlign=TextAlign.Center)
                if(detail.isNotEmpty()) Text(detail,Modifier.padding(top=6.dp),color=stageMuted,fontSize=15.sp,lineHeight=21.sp,maxLines=4,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
            }
            if(foot!=null) Column(Modifier.align(if(wide) Alignment.CenterEnd else Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).then(if(wide) Modifier.fillMaxWidth(.32f) else Modifier.widthIn(max=520.dp).fillMaxWidth()),
                Arrangement.spacedBy(10.dp),content=foot)
            if(close!=null) Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(44.dp).clip(CircleShape).background(Color(0x2EA0C8FF)).semantics { contentDescription=L("Kapat","Close"); role=Role.Button }.premiumClick(onClick=close),contentAlignment=Alignment.Center) { Text("✕",color=stageInk,fontSize=16.sp) }
        }
    } }
}
/** Alttaki ekrana dokunuş geçmesin. */
private fun Modifier.pointerInputNone()=clickable(enabled=true,indication=null,interactionSource=androidx.compose.foundation.interaction.MutableInteractionSource()) {}
@Composable fun StageCard(rows:List<Pair<String,String>>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xE60B1A30)).padding(18.dp),Arrangement.spacedBy(9.dp)) {
        rows.forEach { (a,b) -> Row(Modifier.fillMaxWidth(),Arrangement.spacedBy(12.dp)) {
            Text(a,Modifier.weight(1f),color=stageMuted,fontSize=15.sp); Text(b,Modifier.weight(1.5f),color=stageInk,fontSize=15.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.End,maxLines=2)
        } }
    }
}
fun lasted(sec:Long)=if(sec<60) L("$sec sn","$sec sec") else if(sec<3600) L("${sec/60} dk ${sec%60} sn","${sec/60} min ${sec%60} sec") else L("${sec/3600} sa ${sec%3600/60} dk","${sec/3600} h ${sec%3600/60} min")
fun left(s:State)=if(s.speed<1) "" else lasted(((s.total-s.bytes).coerceAtLeast(0)/s.speed).toLong()+1)
/** Sırası gelen dosya. */
fun State.now():Item? { var at=0L; for(i in items) { at+=i.size; if(bytes<at) return i }; return items.lastOrNull() }
fun result(s:State)=listOf(L("Taşınan","Moved") to L("${s.items.size} öğe · ","${s.items.size} item${if(s.items.size==1) "" else "s"} · ")+mb(s.total),L("Süre","Time") to lasted(s.seconds),L("Ortalama hız","Average speed") to mb((s.sessionBytes ?: s.total)/s.seconds.coerceAtLeast(1))+L("/sn","/s"))+
    if(s.skipped.isEmpty()) emptyList() else listOf(L("Zaten vardı","Already there") to L("${s.skipped.size} öğe atlandı","${s.skipped.size} skipped"))
/** Sahnenin üstünde duran düğme; arkasındaki animasyon yazıya karışmaz. */
@Composable fun StageButton(text:String,modifier:Modifier=Modifier,primary:Boolean=true,enabled:Boolean=true,click:()->Unit) {
    Box(modifier.then(if(primary && enabled) Modifier else Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xF20F2340)))) { AnaButon(text,Modifier.fillMaxWidth(),primary,enabled,click=click) }
}
/** Animasyondaki karo: 0 fotoğraf, 1 video, 2 kişi, 3 müzik, 4 belge, 5 uygulama. */
fun tileOf(i:Item?)=when(i?.kind) { null,"image"->0; "video"->1; "app"->5; else -> when(i.name.substringAfterLast('.').lowercase()) { "vcf"->2; "mp3","m4a","ogg","opus","wav","flac","aac"->3; "jpg","jpeg","png","heic"->0; "mp4","mkv"->1; else->4 } }
