package com.erkamyazilim.androp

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


@Composable fun Radar(peers:List<Peer>,config:Settings,choose:(Peer)->Unit,connecting:Peer?=null) {
    val angle=cycle(4000)
    val wave=cycle(2800)
    val screen=androidx.compose.ui.platform.LocalConfiguration.current
    val limit=if(screen.screenWidthDp>screen.screenHeightDp && screen.smallestScreenWidthDp<600)
        minOf(360.dp,screen.screenHeightDp.dp*.55f) else 360.dp
    BoxWithConstraints(Modifier.widthIn(max=limit).fillMaxWidth().aspectRatio(1f),contentAlignment=Alignment.Center) {
        val radius=minOf(maxWidth,maxHeight)/2-2.dp
        val blue=blue; val edge=edge; val soft=soft
        Canvas(Modifier.fillMaxSize()) {
            val r=size.minDimension/2-2.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(soft,Color.Transparent)),r)
            drawCircle(edge,r,style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),6.dp.toPx()))))
            for(i in 1..3) drawCircle(edge,r*i/3.6f,style=Stroke(1.dp.toPx()))
            drawCircle(blue.copy(alpha=(1-wave)*.4f),r*wave,style=Stroke(2.dp.toPx()))
            val echo=(wave+.5f)%1f
            drawCircle(blue.copy(alpha=(1-echo)*.26f),r*echo,style=Stroke(1.dp.toPx()))
            rotate(angle*360) {
                drawArc(Brush.sweepGradient(listOf(Color.Transparent,soft)), -22f,22f,true,Offset(center.x-r,center.y-r),Size(2*r,2*r))
                drawLine(blue.copy(alpha=.55f),center,Offset(center.x+r,center.y),1.dp.toPx())
            }
        }
        // Keep the hexagon readable as its horizontal spacing shrinks.
        val scale=minOf(1f,radius.value*.62f/108f)
        Box(Modifier.scale(scale).size(76.dp).background(surface,CircleShape).border(1.dp,blue,CircleShape),contentAlignment=Alignment.Center) { DamlaLogo() }
        peers.take(6).forEachIndexed { i,p ->
            key(p.endpoint) {
                val count=minOf(6,peers.size)
                val a=i*2*PI/count + when(count) { 4 -> PI/4; 6 -> 0.0; else -> -PI/2 }
                val bound=maxOf(0.dp,radius-52.dp*scale)
                val x=(radius*(cos(a).toFloat()*.62f)).coerceIn(-bound,bound)
                val y=(radius*(sin(a).toFloat()*.62f)).coerceIn(-bound,bound)
                val pending=p==connecting
                val visible=remember { MutableTransitionState(false).apply { targetState=true } }
                AnimatedVisibility(visible,Modifier.offset(x,y).scale(scale),
                    enter=scaleIn(tween(480))+fadeIn(tween(400))) {
                    Column(Modifier.width(104.dp).premiumClick { choose(p) },horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(contentAlignment=Alignment.Center) {
                            if(p.id in config.trusted) DeviceIcon(p,trusted=true) else Avatar(p.name,p.color)
                            if(pending) CircularProgressIndicator(Modifier.size(54.dp),color=blue,strokeWidth=2.dp)
                        }
                        Row(Modifier.padding(top=5.dp).heightIn(max=30.dp).background(surface,CircleShape).padding(7.dp,4.dp),verticalAlignment=Alignment.CenterVertically) {
                            Line(if(pending) "Bağlanılıyor…" else p.name,Modifier.weight(1f,false),12)
                            if(!pending) {
                                Spacer(Modifier.width(4.dp))
                                Row(horizontalArrangement=Arrangement.spacedBy(2.dp),verticalAlignment=Alignment.Bottom) {
                                    repeat(3) { j ->
                                        Box(Modifier.width(3.dp).height((4+j*3).dp).background(if(j<2) blue else muted,CircleShape))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
