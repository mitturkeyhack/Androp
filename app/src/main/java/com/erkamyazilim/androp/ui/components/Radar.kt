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


@Composable fun Radar(peers:List<Peer>,config:Settings,choose:(Peer)->Unit) {
    val angle=cycle(4000)
    val wave=cycle(2800)
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max=332.dp).aspectRatio(1f),contentAlignment=Alignment.Center) {
        val radius=minOf(maxWidth,maxHeight)/2
        val blue=blue; val edge=edge; val soft=soft
        Canvas(Modifier.size(radius*2)) {
            val r=size.minDimension/2
            drawCircle(Brush.radialGradient(listOf(soft,Color.Transparent)))
            drawCircle(edge,r,style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),6.dp.toPx()))))
            for(i in 1..3) drawCircle(edge,r*i/3.6f,style=Stroke(1.dp.toPx()))
            drawCircle(blue.copy(alpha=(1-wave)*.4f),r*wave,style=Stroke(2.dp.toPx()))
            val echo=(wave+.5f)%1f
            drawCircle(blue.copy(alpha=(1-echo)*.26f),r*echo,style=Stroke(1.dp.toPx()))
            rotate(angle*360) {
                drawArc(Brush.sweepGradient(listOf(Color.Transparent,soft)), -22f,22f,true)
                drawLine(blue.copy(alpha=.55f),center,Offset(size.width,center.y),1.dp.toPx())
            }
        }
        Box(Modifier.size(76.dp).background(surface,CircleShape).border(1.dp,blue,CircleShape),contentAlignment=Alignment.Center) { DamlaLogo() }
        peers.take(6).forEachIndexed { i,p ->
            key(p.endpoint) {
                val a=-PI/2+i*PI/3*(if(peers.size<=3) 2 else 1)
                val visible=remember { MutableTransitionState(false).apply { targetState=true } }
                AnimatedVisibility(visible,Modifier.offset(radius*(cos(a).toFloat()*.74f),radius*(sin(a).toFloat()*.74f)),
                    enter=scaleIn(tween(480))+fadeIn(tween(400))) {
                    Column(Modifier.width(96.dp).premiumClick { choose(p) },horizontalAlignment=Alignment.CenterHorizontally) {
                        if(p.id in config.trusted) DeviceIcon(p,trusted=p.id in config.trusted) else Avatar(p.name,p.color)
                        Row(Modifier.padding(top=5.dp).background(surface,CircleShape).padding(7.dp,4.dp),verticalAlignment=Alignment.CenterVertically) {
                            Line(p.name,Modifier.weight(1f,false),12)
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
