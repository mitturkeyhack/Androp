package com.erkamyazilim.androp

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import kotlin.math.*

private const val LOOP=6000f

/** 3u² − 2u³ geçişi: [a]–[b] aralığında 0'dan 1'e, iki uçta hızı sıfır. */
fun smooth(t:Float,a:Float,b:Float):Float { val u=((t-a)/(b-a)).coerceIn(0f,1f); return u*u*(3-2*u) }
private fun mix(a:Float,b:Float,u:Float)=a+(b-a)*u

/** Parçacığın 320×150'lik sahnedeki yeri ve yoldaki ilerlemesi (0: telefon, 1: tarayıcı). */
fun photoParticle(i:Int,t:Float):Triple<Float,Float,Float> {
    val delay=(i*7%24)*.012f
    val u=smooth(t,.05f+delay,.57f+delay)
    return Triple(mix(49f,215f+i%6*10,u),
        mix(75f,68f+i/6*10,u)+sin(PI.toFloat()*u)*(29*sin(i*13f)-7),u)
}

private fun DrawScope.box(x:Float,y:Float,w:Float,h:Float,r:Float,color:Color,alpha:Float=1f,width:Float=0f) =
    drawRoundRect(color,Offset(x,y),Size(w,h),CornerRadius(r),if(width>0) Stroke(width) else Fill,alpha)

private fun DrawScope.halo(x:Float,y:Float,r:Float,blue:Color) =
    drawCircle(Brush.radialGradient(listOf(blue.copy(alpha=.16f),blue.copy(alpha=0f)),Offset(x,y),r),r,Offset(x,y))

private class PhotoShapes {
    val frame=Path().apply { addRoundRect(RoundRect(-30f,-20f,30f,20f,CornerRadius(6f))) }
    val back=polygon(-32f,12f,-13f,-2f,10f,20f,-32f,20f)
    val front=polygon(-17f,21f,10f,-10f,32f,10f,32f,21f)
    private fun polygon(vararg p:Float)=Path().apply {
        moveTo(p[0],p[1])
        for(k in 2 until p.size step 2) lineTo(p[k],p[k+1])
        close()
    }
}

private fun DrawScope.photo(shapes:PhotoShapes,x:Float,y:Float,size:Float,blue:Color,ground:Color,alpha:Float=1f) {
    if(alpha<=.01f) return
    withTransform({ translate(x,y); scale(size,size,Offset.Zero) }) {
        clipPath(shapes.frame) {
            drawPath(shapes.frame,ground,alpha)
            drawPath(shapes.frame,blue,alpha*.19f)
            drawCircle(blue,5f,Offset(-15f,-8f),alpha)
            drawPath(shapes.back,blue,alpha*.52f)
            drawPath(shapes.front,blue,alpha)
        }
    }
}

/** Androp Web tanıtımı: telefondan çıkan parçacıklar tarayıcı penceresinde fotoğrafa dönüşür. */
@Composable fun PhotoFlow(modifier:Modifier,phone:Boolean=false,reverse:Boolean=false) {
    val ctx=LocalContext.current
    val still=remember { android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f }
    // Yalnızca çizimde okunur; her karede ekranı yeniden kurmaz.
    val phase=remember { mutableFloatStateOf(if(still) .6f else 0f) }
    if(!still) LaunchedEffect(Unit) {
        var last=withFrameNanos { it }
        while(true) {
            val now=withFrameNanos { it }
            phase.floatValue=(phase.floatValue+((now-last)/1e6f).coerceAtMost(100f)/LOOP)%1f
            last=now
        }
    }
    val shapes=remember { PhotoShapes() }
    val blue=blue
    val ground=night
    Canvas(modifier) {
        val t=phase.floatValue
        val k=min(size.width/320,size.height/150)
        withTransform({ translate((size.width-320*k)/2,(size.height-150*k)/2); scale(k,k,Offset.Zero); if(reverse) scale(-1f,1f,Offset(if(phone) 144.5f else 160f,75f)) }) {
            halo(49f,75f,68f,blue)
            box(28f,36f,42f,78f,10f,ground)
            box(28f,36f,42f,78f,10f,blue,.07f)
            box(28f,36f,42f,78f,10f,blue,width=2.4f)
            box(43f,41f,12f,3f,1.5f,blue)
            drawLine(blue,Offset(44f,108f),Offset(54f,108f),2f,StrokeCap.Round)

            halo(240f,75f,75f,blue)
            // Karşı cihaz telefonsa fotoğraf biraz küçülerek ekrana sığar.
            val fit=if(phone) .72f else 1f
            fun fx(x:Float,u:Float)=if(phone) mix(x,240+(x-240)*fit,u) else x
            fun fy(y:Float,u:Float)=if(phone) mix(y,76+(y-83)*fit,u) else y
            if(phone) {
                box(215f,36f,50f,78f,11f,ground); box(215f,36f,50f,78f,11f,blue,.07f); box(215f,36f,50f,78f,11f,blue,width=2.4f)
                box(231f,41f,18f,4f,2f,blue)
            } else {
            box(188f,37f,104f,76f,10f,ground)
            box(188f,37f,104f,76f,10f,blue,.045f)
            box(188f,37f,104f,76f,10f,blue,width=2.2f)
            drawLine(blue,Offset(188f,54f),Offset(292f,54f),1.8f)
            repeat(3) { drawCircle(blue,1.6f,Offset(198f+it*6,46f)) }
            box(222f,44f,58f,4f,2f,blue,.22f)
            }

            photo(shapes,49f,75f,.44f,blue,ground)
            photo(shapes,240f,fy(83f,1f),fit,blue,ground,1-smooth(t,0f,.09f))
            val tiles=1-smooth(t,.81f,.85f)
            repeat(24) { i ->
                val (px,py,u)=photoParticle(i,t)
                val x=fx(px,u); val y=fy(py,u)
                val join=smooth(u,.86f,1f)
                val dot=smooth(u,0f,.09f)*(1-join)*(.46f+i%5*.13f)
                if(dot>.01f) drawCircle(blue,1.5f+i%4*.55f,Offset(x,y),dot)
                if(join*tiles>.01f) clipRect(x-5.3f*fit,y-5.3f*fit,x+5.3f*fit,y+5.3f*fit) { photo(shapes,240f,fy(83f,1f),fit,blue,ground,join*tiles) }
            }
            photo(shapes,240f,fy(83f,1f),fit,blue,ground,smooth(t,.80f,.85f))
        }
    }
}
