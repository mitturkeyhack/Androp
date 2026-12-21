package com.erkamyazilim.androp

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.*

val lostColor=Color(0xFFFFB27A)

/** Akışın temposu: gerçek aktarım hızından (bayt/sn) 0,5–2,5 arası çarpan. */
fun flowTempo(bytesPerSecond:Double):Float =
    (.5+ln(1+bytesPerSecond.coerceAtLeast(0.0)/1048576)/ln(2.0)/2.6).coerceIn(.5,2.5).toFloat()

/** Bir parçacığın yol üzerindeki yeri (0..1) ve dikey sapması (dp). [phase] 4'te bir dikişsiz başa sarar. */
fun particle(i:Int,phase:Float):Pair<Float,Float> {
    val u=(i*.618034+phase*(1+i%3*.25)).mod(1.0)
    val y=sin(PI*u)*(10+10*sin(i*32.0))*sin(i*13+u*2*PI*1.2)
    return u.toFloat() to y.toFloat()
}

class Flow {
    var phase by mutableFloatStateOf(.39f)
    var motion by mutableFloatStateOf(1f)
    var alpha by mutableFloatStateOf(1f)
    var tempo by mutableFloatStateOf(1f)
    var gap by mutableFloatStateOf(0f)
    /** Parçacık dalgası alıcıya ulaştıkça 0→1→0 atan nabız. */
    val pulse get()=(phase%1f).let { motion*max(0f,1-min(it,1-it)*8).pow(2) }
}

@Composable fun rememberFlow(tempo:Float,paused:Boolean,lost:Boolean):Flow {
    val ctx=LocalContext.current
    val still=remember { android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f }
    val flow=remember { Flow().also { it.tempo=tempo } }
    val target by rememberUpdatedState(tempo)
    LaunchedEffect(paused,lost,still) {
        if(still) {
            flow.phase=.47f; flow.motion=0f; flow.gap=if(lost) 1f else 0f; flow.alpha=if(paused) .34f else 1f; flow.tempo=target
            return@LaunchedEffect
        }
        var last=withFrameNanos { it }
        while(true) {
            val now=withFrameNanos { it }
            val dt=((now-last)/1e9f).coerceAtMost(.05f)
            last=now
            val blend=1-exp(-dt*9)
            flow.motion+=((if(paused || lost) 0f else 1f)-flow.motion)*blend
            flow.alpha+=((if(paused) .34f else 1f)-flow.alpha)*blend
            flow.gap+=((if(lost) 1f else 0f)-flow.gap)*blend
            flow.tempo+=(target-flow.tempo)*(1-exp(-dt*2))
            flow.phase=(flow.phase+dt*flow.tempo*flow.motion/1.85f)%4f
            // Durunca kare üretmeyi bırak: pil harcamasın.
            if((paused || lost) && flow.motion<.002f) { flow.motion=0f; flow.gap=if(lost) 1f else 0f; break }
        }
    }
    return flow
}

/** İki cihaz dairesinin kenarları arasında soldan (gönderen) sağa (alan) akar. */
@Composable fun ParticleFlow(flow:Flow,modifier:Modifier) {
    val blue=blue
    Canvas(modifier) {
        val edge=28.dp.toPx()
        val from=size.width/6+edge
        val length=size.width*5/6-edge-from
        val d=1.dp.toPx()
        if(length<=0) return@Canvas
        translate(from,size.height/2) {
            val gap=flow.gap
            val visible=flow.alpha*(1-gap)
            if(visible>.01f) repeat(82) { i ->
                val dense=(53+flow.tempo*24-i).coerceIn(0f,1f)
                if(dense>0) {
                    val (u,y)=particle(i,flow.phase)
                    drawCircle(blue,(.85f+i%5*.34f)*d,Offset(length*u,y*d),alpha=(.3f+.7f*(i%7)/6)*dense*visible)
                }
            }
            if(gap>.01f) {
                val arm=(length/2-21*d)*gap
                drawLine(lostColor,Offset.Zero,Offset(arm,0f),3*d,StrokeCap.Round)
                drawLine(lostColor,Offset(length,0f),Offset(length-arm,0f),3*d,StrokeCap.Round)
                drawCircle(lostColor,4*d*gap,Offset(arm,0f))
                drawCircle(lostColor,4*d*gap,Offset(length-arm,0f))
                for(x in listOf(-5f,2f))
                    drawLine(lostColor,Offset(length/2+x*d,7*d),Offset(length/2+(x+6)*d,-7*d),2.5f*d,StrokeCap.Round,alpha=gap)
            }
        }
        val pulse=flow.pulse
        if(pulse>.01f) drawCircle(blue,(24+5+pulse*3)*d,Offset(size.width*5/6,size.height/2),alpha=.21f,style=Stroke(pulse*6*d))
    }
}
