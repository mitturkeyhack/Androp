package com.erkamyazilim.androp

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser

private const val SPIN=1160f
private const val REST=3040f

/** Okların açısı (derece): hafif geri çekilme, bir tur, küçük taşma ve oturma. [u] 0→1. */
fun spinAngle(u:Float)=-9*smooth(u,.1f,.24f)+372*smooth(u,.24f,.75f)-3*smooth(u,.75f,.9f)

/** Dönerken ok uçları damlanın çizgisine değmesin diye oklar biraz küçülür. */
fun spinSize(u:Float)=1-.07f*smooth(u,0f,.1f)*(1-smooth(u,.9f,1f))

/** Dönüşü belli aralıklarla başlatır; tempo yarıda değişse de oklar sıçramaz. */
class Spin {
    var u=1f; private set
    private var rest=1200f
    val idle get()=u>=1f
    fun step(ms:Float,active:Boolean,busy:Boolean) {
        if(u<1f) {
            u=(u+ms/(if(busy) SPIN*.8f else SPIN)).coerceAtMost(1f)
            if(u>=1f) rest=REST
        } else if(active) {
            if(busy) rest=rest.coerceAtMost(REST*.42f)
            rest-=ms
            if(rest<=0f) u=0f
        }
    }
}

class LogoShape {
    private fun path(d:String)=PathParser().parsePathString(d).toPath()
    val drop=path("M20 2C17 7 6 15 6 24a14 14 0 0 0 28 0C34 15 23 7 20 2Z")
    val arrows=path("M13 23a7.2 7.2 0 0 1 12-5l2 2m0-5v5h-5M27 25a7.2 7.2 0 0 1-12 5l-2-2m0 5v-5h5")
}

/** 40×40'lık logoyu tuvalin ortasına çizer; damla sabit, yalnızca oklar döner. */
fun DrawScope.spinLogo(shape:LogoShape,u:Float,unit:Float,color:Color) {
    val pen=Stroke(2.7f,cap=StrokeCap.Round,join=StrokeJoin.Round)
    withTransform({ translate(center.x,center.y); scale(unit,unit,Offset.Zero); translate(-20f,-20f) }) {
        drawPath(shape.drop,color,style=pen)
        withTransform({ rotate(spinAngle(u),Offset(20f,24f)); scale(spinSize(u),spinSize(u),Offset(20f,24f)) }) {
            drawPath(shape.arrows,color,style=pen)
        }
    }
}
