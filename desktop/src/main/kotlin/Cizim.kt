package com.erkamyazilim.androp

import androidx.compose.runtime.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import kotlin.math.*

data class Renkler(val zemin:Color,val kart:Color,val cam:Color,val kenar:Color,val mavi:Color,val yazi:Color,val soluk:Color,val secili:Color,val acik:Boolean)
val koyu=Renkler(Color(0xff060b16),Color(0xff0e1626),Color(0x0da0c8ff),Color(0x1fa0c8ff),Color(0xff4da3ff),Color(0xffeaf3ff),Color(0xff93a4bd),Color(0x294da3ff),false)
val acik=Renkler(Color(0xfff4f8ff),Color.White,Color(0x0d143c78),Color(0x20143c78),Color(0xff2f7fe0),Color(0xff0a1426),Color(0xff55657e),Color(0x242f7fe0),true)
val LocalRenk=staticCompositionLocalOf { koyu }
val palet=listOf(Color(0xff8fc3ff),Color(0xffc6ceff),Color(0xffb9d6ff),Color(0xffffd3ab),Color(0xffffbfc7),Color(0xffe0c5ff))
internal val sakinCizim=java.lang.Boolean.getBoolean("androp.sakin")
@Composable internal fun cizimAcik()=LocalWindowInfo.current.isWindowFocused
internal fun smooth(t:Float,a:Float,b:Float):Float {
    val u=((t-a)/(b-a)).coerceIn(0f,1f)
    return u*u*(3-2*u)
}

private val simgeler=mapOf(
    "near" to "M2 9q10-9 20 0M6 13q6-6 12 0M10 17q2-2 4 0M12 20h.1",
    "flow" to "M7 4v16M3 16l4 4 4-4M17 20V4M13 8l4-4 4 4",
    "past" to "M3 4v6h6M3 10a9 9 0 1 1 1 7M12 8v5l3 2",
    "gear" to "M3 7h4m4 0h10M3 17h10m4 0h4M7 7a2 2 0 1 0 4 0 2 2 0 1 0-4 0M13 17a2 2 0 1 0 4 0 2 2 0 1 0-4 0",
    "phone" to "M8 2h8q2 0 2 2v16q0 2-2 2H8q-2 0-2-2V4q0-2 2-2M11 18h2",
    "tab" to "M5 3h14q2 0 2 2v14q0 2-2 2H5q-2 0-2-2V5q0-2 2-2M11 18h2",
    "lap" to "M5 5h14v11H5ZM2 20h20",
    "folder" to "M3 7Q3 5 5 5H9L12 8H19Q21 8 21 10V17Q21 19 19 19H5Q3 19 3 17Z",
    "wifi" to "M2 9q10-9 20 0M6 13q6-6 12 0M10 17q2-2 4 0",
    "search" to "M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 1 0 0-13M15.5 15.5 21 21",
    "up" to "M6 15l6-6 6 6",
    "tick" to "M5 12l5 5 9-10",
    "vol" to "M4 9v6h4l5 4V5L8 9ZM17 9q2 3 0 6",
    "bat" to "M2 8h17v8H2ZM22 11v2",
    "eye" to "M2 12q10-14 20 0q-10 14-20 0M12 9.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5",
    "down" to "M7 10l5 5 5-5",
    "send" to "M6 18 18 6M9 6h9v9",
    "take" to "M18 6 6 18M6 9v9h9",
    "edit" to "M4 20h4L19 9l-4-4L4 16ZM13 7l4 4",
    "inbox" to "M4 13l2-8h12l2 8v6H4ZM4 13h5l1 3h4l1-3h5",
    "phones" to "M5 3h7q2 0 2 2v14q0 2-2 2H5q-2 0-2-2V5q0-2 2-2M8 18h1M17 9q2 3 0 6M20 7q3 5 0 10",
    "drop" to "M12 2.5C10.500 5.500 4.500 9.500 4.500 14.500a7.500 7.500 0 0 0 15 0C19.500 9.500 13.500 5.500 12 2.500Z",
    "qr" to "M4 4h6v6H4ZM14 4h6v6h-6ZM4 14h6v6H4ZM14 14h2v2h-2ZM18 18h2v2h-2Z",
    "globe" to "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18M3 12h18M12 3q6 9 0 18q-6-9 0-18",
    "photo" to "M3 4h18v16H3ZM3 17l6-6 4 4 3-3 5 5",
    "play" to "M4 5h16v14H4ZM10 9l5 3-5 3Z",
    "doc" to "M6 3h9l4 4v14H6ZM9 12h7M9 16h5",
    "apps" to "M4 4h7v7H4ZM13 4h7v7h-7ZM4 13h7v7H4ZM13 13h7v7h-7Z",
    "x" to "M6 6L18 18M18 6L6 18"
).mapValues { PathParser().parsePathString(it.value).toPath() }

private val kalem=Stroke(1.8f,cap=StrokeCap.Round,join=StrokeJoin.Round)
@Composable fun Simge(ad:String,boy:Dp,renk:Color) {
    if(ad=="drop") return Damla(boy*.9f,renk)
    val yol=simgeler[ad] ?: return
    Canvas(Modifier.size(boy)) {
        scale(size.minDimension/24,Offset.Zero) { drawPath(yol,renk,style=kalem) }
    }
}
private object LogoShape {
    private fun path(d:String)=PathParser().parsePathString(d).toPath()
    val drop=path("M20 2C17 7 6 15 6 24a14 14 0 0 0 28 0C34 15 23 7 20 2Z")
    val arrows=path("M13 23a7.2 7.2 0 0 1 12-5l2 2m0-5v5h-5M27 25a7.2 7.2 0 0 1-12 5l-2-2m0 5v-5h5")
}

private val cizgi=Stroke(2.6f,cap=StrokeCap.Round,join=StrokeJoin.Round)
internal fun DrawScope.logo(at:Offset,boy:Float,renk:Color,donus:Float) {
    withTransform({ translate(at.x,at.y); scale(boy/36,boy/36,Offset.Zero); translate(-20f,-20f) }) {
        drawPath(LogoShape.drop,renk,style=cizgi)
        rotate(donus,Offset(20f,24f)) { drawPath(LogoShape.arrows,renk,style=cizgi) }
    }
}
@Composable fun Damla(boy:Dp,renk:Color,donus:Float=0f,modifier:Modifier=Modifier) {
    Canvas(modifier.size(boy)) { logo(center,size.minDimension,renk,donus) }
}

internal fun yaziTipi(ad:String,boy:Float):org.jetbrains.skia.Font {
    val bytes=LogoShape::class.java.getResourceAsStream("/$ad.ttf")!!.use { it.readBytes() }
    val face=org.jetbrains.skia.FontMgr.default.makeFromData(org.jetbrains.skia.Data.makeFromBytes(bytes))
    return org.jetbrains.skia.Font(face,boy).apply { isSubpixel=true }
}

@Composable fun Acilis(bitti:()->Unit,modifier:Modifier) {
    val renk=LocalRenk.current
    val son by rememberUpdatedState(bitti)
    val aktif=cizimAcik()
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(aktif) {
        if(sakinCizim) { son(); return@LaunchedEffect }
        if(!aktif) return@LaunchedEffect
        var last=withFrameNanos { it }
        while(t<2.45f) {
            val now=withFrameNanos { it }
            t+=(now-last)/1e9f
            last=now
        }
        son()
    }
    val font=remember { yaziTipi("manrope_extrabold",62f) }
    val x=remember { -font.measureTextWidth("Androp")/2 }
    val paint=remember { org.jetbrains.skia.Paint() }
    Canvas(modifier) {
        drawRect(renk.zemin)
        val k=size.minDimension/620
        withTransform({ translate(center.x,center.y); scale(k,k,Offset.Zero) }) {
            val at=Offset(0f,-52f)
            val v=smooth(t,.82f,1.24f)
            if(v<1) repeat(180) { i ->
                val f=smooth(t,i%11*.025f,.94f+i%11*.023f)
                val a=i*2.399f+f*3.4f
                val r=(1-f)*(125+i%17*15)
                drawCircle(renk.mavi,2f+i%4,at+Offset(cos(a),sin(a))*r,1-v)
            }
            val l=max(0f,t-.72f)
            logo(at,144f,renk.mavi.copy(alpha=v),-195*exp(-6.6f*l)*cos(8.8f*l))
            paint.color=renk.yazi.copy(alpha=v).toArgb()
            drawContext.canvas.nativeCanvas.drawString("Androp",x,94f,font,paint)
        }
    }
}
