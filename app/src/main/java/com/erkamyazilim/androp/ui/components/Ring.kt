package com.erkamyazilim.androp

import androidx.compose.ui.platform.LocalDensity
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


@Composable fun IlerlemeHalkasi(s:State) {
    val progress by animateFloatAsState(s.progress,tween(400),label="ring")
    val phase=cycle(4000)
    Box(Modifier.size(248.dp),contentAlignment=Alignment.Center) {
        val blue=blue; val soft=soft; val edge=edge
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(soft,Color.Transparent),radius=size.width*(.45f+.05f*cos(phase.value*2*PI).toFloat())))
            val stroke=Stroke(9.dp.toPx(),cap=StrokeCap.Round)
            drawCircle(edge,112.dp.toPx(),style=stroke)
            drawArc(blue,-90f,progress*360,false,Offset(12.dp.toPx(),12.dp.toPx()),Size(224.dp.toPx(),224.dp.toPx()),style=stroke)
        }
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            // Halkanın boyu sabit: yüzde, büyük yazı ayarında halkadan taşmasın.
            Text("%"+(progress*100).toInt(),maxLines=1,style=title.copy(fontSize=with(LocalDensity.current) { 60.dp.toSp() }),textAlign=TextAlign.Center)
            Text(if(s.incoming) L("ALINIYOR","RECEIVING") else L("GÖNDERİLİYOR","SENDING"),fontSize=11.sp,letterSpacing=1.4.sp,color=label,fontWeight=FontWeight.SemiBold)
        }
    }
}
@Composable fun Completion() {
    val phase=cycle(20000)
    val elapsed=remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { elapsed.animateTo(1450f,tween(1450,easing=LinearEasing)) }
    val blue=blue
    Canvas(Modifier.size(200.dp,240.dp)) {
        fun part(delay:Int)=CubicBezierEasing(.2f,.8f,.2f,1f).transform(((elapsed.value-delay)/600).coerceIn(0f,1f))
        rotate(phase.value*360) {
            drawCircle(blue.copy(alpha=.3f),100.dp.toPx(),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(8f,10f))))
        }
        drawArc(blue,-90f,360*part(0),false,Offset(18.dp.toPx(),38.dp.toPx()),Size(164.dp.toPx(),164.dp.toPx()),style=Stroke(1.dp.toPx()))
        translate(46.dp.toPx(),66.dp.toPx()) {
            scale(2.7.dp.toPx(),pivot=Offset.Zero) {
                listOf("M20 2C17 7 6 15 6 24a14 14 0 0 0 28 0C34 15 23 7 20 2Z","M13 24l5 5 9-10").forEachIndexed { i,data ->
                    val path=androidx.compose.ui.graphics.vector.PathParser().parsePathString(data).toPath()
                    val measure=PathMeasure().apply { setPath(path,false) }
                    val trace=Path()
                    measure.getSegment(0f,measure.length*part(if(i==0) 420 else 850),trace,true)
                    drawPath(trace,blue,style=Stroke(2.4f,cap=StrokeCap.Round,join=StrokeJoin.Round))
                }
            }
        }
    }
}
