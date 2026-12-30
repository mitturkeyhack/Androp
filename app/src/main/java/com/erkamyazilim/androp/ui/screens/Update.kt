package com.erkamyazilim.androp

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.*

/** Suyun yüzeyi, 40×40 logo birimiyle: 0'da damlanın altında, 1'de tepesinin üstünde. */
fun waterLine(p:Float)=39.5f-39.5f*p.coerceIn(0f,1f)

/** G2 "Dolan damla": indirdikçe dolar, bitince oklar yaylı bir tur döner. */
@Composable fun FillingDrop(progress:Float,done:Boolean,modifier:Modifier=Modifier) {
    val shape=remember { LogoShape() }
    val level by animateFloatAsState(progress,tween(500),label="su")
    val turn=remember { Animatable(if(done) 1f else 0f) }
    LaunchedEffect(done) { if(done) turn.animateTo(1f,tween(1160,350,LinearEasing)) else turn.snapTo(0f) }
    val phase=cycle(2600)
    val light=night.luminance()>.5f
    val empty=if(light) Color(0xFFDCEBFF) else Color(0xFF0D2442)
    val base=if(light) blue else Color.White
    val edge=blue
    val pen=remember { Stroke(2.7f,cap=StrokeCap.Round,join=StrokeJoin.Round) }
    val sea=remember { Brush.linearGradient(0f to Color(0xFF9DEAFF),.46f to Color(0xFF4DA3FF),1f to Color(0xFF1264EE),start=Offset(6f,2f),end=Offset(20f,38f)) }
    val water=remember { Path() }
    Canvas(modifier.size(112.dp,128.dp).semantics { contentDescription=if(done) L("İndirildi","Downloaded") else L("Yüzde ${(progress*100).toInt()} indi","${(progress*100).toInt()}% downloaded") }) {
        val unit=size.height/42f
        val y=waterLine(level)
        // Tam dolunca ve boşken dalga olmaz.
        val wave=1.3f*sin(PI.toFloat()*level.coerceIn(0f,1f)).coerceAtLeast(0f)
        water.reset(); water.moveTo(-2f,42f)
        var x=-2f
        while(x<=42f) { water.lineTo(x,y+wave*sin(x*.32f+phase.value*2*PI.toFloat())); x+=1f }
        water.lineTo(42f,42f); water.close()
        withTransform({ translate(center.x,center.y); scale(unit,unit,Offset.Zero); translate(-20f,-20f) }) {
            fun arrows(color:Color)=withTransform({ rotate(spinAngle(turn.value),Offset(20f,24f)); scale(spinSize(turn.value),spinSize(turn.value),Offset(20f,24f)) }) { drawPath(shape.arrows,color,style=pen) }
            drawPath(shape.drop,empty)
            clipPath(shape.drop) { if(level>0f) drawPath(water,sea) }
            drawPath(shape.drop,edge,style=Stroke(1.2f))
            arrows(base)
            if(light) clipPath(water) { clipPath(shape.drop) { arrows(Color.White) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun UpdateSheet(updater:Updater) {
    val s by updater.state.collectAsState()
    val r=s.release ?: return
    if(!s.open) return
    val context=LocalContext.current
    ModalBottomSheet({ updater.close() },sheetState=rememberModalBottomSheetState(true),containerColor=surface,shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp)) {
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max=480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=20.dp).navigationBarsPadding(),
            Arrangement.spacedBy(8.dp),Alignment.CenterHorizontally) {
            Heading(L("Yeni sürüm hazır","Update ready"),22)
            Caption("Androp ${r.name} · ${megabytes(r.size)}"+if(s.phase==Fetch.offer && updater.metered) L(" · mobil verinle iner"," · Uses mobile data") else "")
            FillingDrop(s.progress,s.phase==Fetch.ready,Modifier.padding(vertical=8.dp))
            r.news.take(3).forEach { Text(it.take(90),Modifier.fillMaxWidth(),color=muted,fontSize=14.sp,lineHeight=19.sp,textAlign=TextAlign.Center) }
            if(s.error.isNotEmpty()) Text(s.error,Modifier.fillMaxWidth(),color=ink,fontSize=14.sp,lineHeight=19.sp,textAlign=TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            when(s.phase) {
                Fetch.loading -> AnaButon(L("İndiriliyor · %${(s.progress*100).toInt()}","Downloading · ${(s.progress*100).toInt()}%"),Modifier.fillMaxWidth(),false,false) {}
                Fetch.ready -> AnaButon(L("Kur","Install"),Modifier.fillMaxWidth()) { updater.install(context) }
                else -> AnaButon(if(s.error.isEmpty()) L("İndir","Download") else L("Yeniden dene","Try again"),Modifier.fillMaxWidth()) { updater.start() }
            }
        }
    }
}
fun megabytes(size:Long)="${(size/1_000_000.0).roundToInt().coerceAtLeast(1)} MB"
