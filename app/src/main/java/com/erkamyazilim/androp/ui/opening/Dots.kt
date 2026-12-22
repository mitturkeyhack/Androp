package com.erkamyazilim.androp

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*

/** Açılıştaki parçacık sayısı: 12 halka × 80 nokta. */
const val GRAINS=960
private const val PER=80
const val TURN=(2*PI).toFloat()

fun blend(a:Float,b:Float,t:Float)=a+(b-a)*t
fun springy(x:Float)=if(x<=0f) 0f else 1-exp(-5*x)*cos(9*x)

/** Bir yazının ya da şeklin noktaları, soldan sağa: x,y çiftleri; merkez (180,0). */
fun grains(draw:(android.graphics.Canvas)->Unit):FloatArray? {
    val w=540; val h=300
    val map=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(map).apply { scale(1.5f,1.5f); draw(this) }
    val pixels=IntArray(w*h); map.getPixels(pixels,0,w,0,0,w,h); map.recycle()
    val hits=IntArray(w*h); var n=0
    for(x in 0 until w) for(y in 0 until h) if(pixels[y*w+x] ushr 24>100) hits[n++]=y*w+x
    if(n==0) return null
    return FloatArray(GRAINS*2).also { out -> repeat(GRAINS) { i -> val p=hits[(i.toLong()*n/GRAINS).toInt()]; out[i*2]=p%w/1.5f; out[i*2+1]=p/w/1.5f-100 } }
}
fun wordGrains(text:String,face:Typeface?,size:Float=53f):FloatArray? {
    if(text.isBlank()) return null
    val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=face; textSize=size; textAlign=Paint.Align.CENTER; color=-1 }
    // Uzun adlar kenarlara taşmasın.
    p.measureText(text).let { if(it>300) p.textSize=size*300/it }
    return grains { it.drawText(text,180f,100-(p.ascent()+p.descent())/2,p) }
}
fun logoGrains(shape:LogoShape,size:Float,arrows:Boolean)=grains { c ->
    val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; strokeWidth=2.7f; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND; color=-1 }
    c.translate(180f,100f); c.scale(size/36,size/36); c.translate(-20f,-20f)
    c.drawPath(shape.drop.asAndroidPath(),p); if(arrows) c.drawPath(shape.arrows.asAndroidPath(),p)
}!!

/** Noktaları saydamlık, renk ve boya göre kümeler; aynı boyayla art arda çizilen daireleri ekran kartı tek işte toplar. */
class Grains {
    private val store=Array(5*2*3) { FloatArray(GRAINS*2) }
    private val counts=IntArray(30)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.FILL }
    /** [place] konumu [out] dizisine yazar: x, y, yarıçap, saydamlık. */
    fun draw(scope:DrawScope,t:Float,color:Color,place:(i:Int,u:Float,a:Float,k:Float,out:FloatArray)->Unit) {
        counts.fill(0)
        val out=FloatArray(4)
        for(i in 0 until GRAINS) {
            out[2]=1f; out[3]=1f
            place(i,i/GRAINS.toFloat(),i%PER*TURN/PER+t*.16f,i/PER/11f,out)
            val alpha=(out[3]*(.66f+.34f*sin(i*73+t*2))).coerceIn(0f,1f)
            if(alpha<.05f) continue
            val shade=min(4,(alpha*5).toInt())
            val slot=(shade*2+if(i%9==0) 1 else 0)*3+i%3
            val n=counts[slot]; store[slot][n]=out[0]; store[slot][n+1]=out[1]; counts[slot]=n+2
        }
        scope.drawIntoCanvas { c ->
            for(slot in 0 until 30) if(counts[slot]>0) {
                val alpha=(slot/6+.75f)/5
                paint.color=(if(slot/3%2==1) Color(0xFFBDEAFF) else color).copy(alpha=alpha.coerceAtMost(1f)).toArgb()
                // drawPoints bazı ekran sürücülerini çökertiyor; daireler aynı boyayla zaten tek seferde toplanıyor.
                val r=(1.7f+slot%3*.55f)/2; val row=store[slot]
                for(n in 0 until counts[slot] step 2) c.nativeCanvas.drawCircle(row[n],row[n+1],r,paint)
            }
        }
    }
}

fun DrawScope.haze(x:Float,y:Float,r:Float,color:Color,power:Float) {
    if(power<=.01f) return
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha=power.coerceAtMost(1f)),color.copy(alpha=0f)),Offset(x,y),r),r,Offset(x,y))
}
fun DrawScope.dust(t:Float,y:Float,color:Color) {
    haze(180f,y,230f,color,.15f)
    for(i in 0 until 60) drawCircle(color,if(i%3==0) 1.2f else .65f,Offset(180+175*sin(45f*i),y+215*cos(813f*i+t*.031f)),(.25f+.22f*sin(t+i)).coerceIn(0f,1f))
}
/** Damla logosu; [size] damlanın yüksekliği. */
fun DrawScope.mark(shape:LogoShape,x:Float,y:Float,size:Float,color:Color,degrees:Float=0f,arrows:Boolean=true,alpha:Float=1f) {
    if(alpha<=.01f) return
    val pen=Stroke(2.7f,cap=StrokeCap.Round,join=StrokeJoin.Round)
    withTransform({ translate(x,y); scale(size/36,size/36,Offset.Zero); translate(-20f,-20f) }) {
        drawPath(shape.drop,color,alpha,pen)
        if(arrows) withTransform({ rotate(degrees,Offset(20f,24f)) }) { drawPath(shape.arrows,color,alpha,pen) }
    }
}
/** Cam gibi parlayan dolu damla. */
fun DrawScope.glassDrop(shape:LogoShape,x:Float,y:Float,size:Float,color:Color,alpha:Float) {
    if(alpha<=.01f || size<=1f) return
    haze(x,y+size*.08f,size*.95f,color,.4f*alpha)
    withTransform({ translate(x,y); scale(size/36,size/36,Offset.Zero); translate(-20f,-20f) }) {
        drawPath(shape.drop,Brush.radialGradient(0f to Color(0xFFE4F6FF),.32f to color,.6f to color,1f to Color(0xFF0B2A5C),center=Offset(17f,19f),radius=25f),alpha)
        drawPath(shape.drop,Color(0xFFCFF5FF),alpha,Stroke(.5f))
        val shine=Path().apply { moveTo(18f,10f); quadraticBezierTo(9f,19f,10f,24f) }
        drawPath(shine,Color(0xFFF2F7FF),alpha,Stroke(1.2f,cap=StrokeCap.Round))
    }
}
