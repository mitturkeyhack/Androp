package com.erkamyazilim.androp

import android.graphics.Paint
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*

/** Tanıtım sahnelerindeki aletler ve yazıları; ölçüler 360×800'lük sahneye göredir. */
class Stagehand(val shape:LogoShape,regular:android.graphics.Typeface?,bold:android.graphics.Typeface?) {
    private val thin=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=regular }
    private val thick=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=bold }
    private val sky=Color(0xFF4DA3FF); private val pale=Color(0xFF8CC8FF); private val white=Color(0xFFF2F7FF)
    private fun DrawScope.words(text:String,x:Float,y:Float,size:Float,color:Color,alpha:Float=1f,bold:Boolean=true,middle:Boolean=false,limit:Float=0f) {
        val p=if(bold) thick else thin
        p.textSize=size; p.textAlign=if(middle) Paint.Align.CENTER else Paint.Align.LEFT
        if(limit>0) p.measureText(text).let { if(it>limit) p.textSize=size*limit/it }
        p.color=color.copy(alpha=(color.alpha*alpha).coerceIn(0f,1f)).toArgb()
        drawContext.canvas.nativeCanvas.drawText(text,x,y,p)
    }
    private fun DrawScope.box(x:Float,y:Float,w:Float,h:Float,r:Float,brush:Brush,alpha:Float=1f)=drawRoundRect(brush,Offset(x,y),Size(w,h),CornerRadius(r),alpha.coerceIn(0f,1f))
    private fun DrawScope.box(x:Float,y:Float,w:Float,h:Float,r:Float,color:Color,alpha:Float=1f)=drawRoundRect(color,Offset(x,y),Size(w,h),CornerRadius(r),alpha=alpha.coerceIn(0f,1f))

    fun DrawScope.device(x:Float,y:Float,w:Float,h:Float,kind:String="phone",a:Float=1f,paint:(DrawScope.(Float,Float)->Unit)?=null)=if(tani==3) Unit else withTransform({ translate(x,y) }) {
        val phone=kind=="phone" || kind=="iphone"
        val r=if(kind=="pc") 8f else if(phone) w*.19f else w*.09f
        val b=if(kind=="pc") 4f else max(3f,w*.036f)
        haze(0f,0f,max(w,h)*.72f,Color(0xFF2F8BFF),.2f*a)
        if(phone) { box(w/2-1,-h*.2f,2.6f,h*.1f,1.3f,Color(0xFF7F9BBD),a); box(w/2-1,-h*.07f,2.6f,h*.17f,1.3f,Color(0xFF7F9BBD),a) }
        box(-w/2,-h/2,w,h,r,if(tani==1) SolidColor(Color.Gray) else Brush.linearGradient(0f to Color(0xFFC8DCF5),.16f to Color(0xFF5B7698),.42f to Color(0xFF1C2B42),.7f to Color(0xFF41597A),1f to Color(0xFFA9C4E6),start=Offset(-w/2,-h/2),end=Offset(w/2,h/2)),a)
        box(-w/2+.8f,-h/2+.8f,w-1.6f,h-1.6f,r-.8f,Color(0xFF04080F),a)
        val iw=w-b*2; val ih=h-b*2
        val glass=Path().apply { addRoundRect(RoundRect(-iw/2,-ih/2,iw/2,ih/2,CornerRadius(r-b*.8f))) }
        clipPath(glass) {
            drawRect(Brush.verticalGradient(0f to Color(0xFF143A6B),.6f to Color(0xFF071630),1f to Color(0xFF0B2245),startY=-ih/2,endY=ih/2),Offset(-iw/2,-ih/2),Size(iw,ih),a)
            if(paint!=null) paint(iw,ih) else {
                haze(0f,-ih*.06f,min(iw,ih)*.6f,sky,.42f*a)
                mark(shape,0f,-ih*.04f,min(iw,ih)*.36f,pale,alpha=a)
            }
            if(tani!=2) drawRect(Brush.linearGradient(0f to Color(0x24FFFFFF),.5f to Color(0x0AFFFFFF),.51f to Color.Transparent,start=Offset(-iw/2,-ih/2),end=Offset(iw*.3f,ih*.1f)),Offset(-iw/2,-ih/2),Size(iw,ih),a)
        }
        when(kind) {
            "iphone" -> box(-w*.15f,-h/2+b+h*.022f,w*.3f,h*.036f,h*.018f,Color.Black,a)
            "phone" -> drawCircle(Color.Black,max(1.7f,w*.026f),Offset(0f,-h/2+b+h*.032f),a)
            "pc" -> {
                val base=Path().apply { moveTo(-w/2-17,h/2+1); lineTo(w/2+17,h/2+1); lineTo(w/2+10,h/2+8); lineTo(-w/2-10,h/2+8); close() }
                drawPath(base,Brush.verticalGradient(listOf(Color(0xFFD5E6FB),Color(0xFF4B6485)),startY=h/2,endY=h/2+9),a)
                box(-17f,h/2+1,34f,2.6f,1.3f,Color(0xFF31486A),a)
            }
        }
    }
    private val hills=Path().apply { moveTo(-21f,14f); lineTo(-6f,-7f); lineTo(6f,7f); lineTo(13f,0f); lineTo(21f,14f); close() }
    private val covers=listOf(Color(0xFFF5A784),Color(0xFF70CAFF),Color(0xFFB294FF))
    private fun DrawScope.photo(x:Float,y:Float,f:Float,j:Int,a:Float) {
        val s=.65f+sin(PI.toFloat()*f)*.5f
        withTransform({ translate(x,y); rotate((f-.5f)*37,Offset.Zero); scale(s,s,Offset.Zero) }) {
            box(-24f,-19f,48f,38f,6f,Color(0xFFDCEDFF),a); box(-22f,-17f,44f,34f,5f,covers[j],a)
            drawCircle(Color(0xFFFFF4CE),5f,Offset(10f,-8f),a); drawPath(hills,Color(0xFF22518B),a)
        }
    }
    fun DrawScope.flow(x0:Float,x1:Float,y:Float,t:Float,amount:Float,rise:Float) {
        if(tani!=4) for(n in 0..2) { val f=(t*.36f+n/3f)%1f; photo(blend(x0,x1,f),y-rise*sin(PI.toFloat()*f),f,n,amount*smooth(f,0f,.15f)*(1-smooth(f,.85f,1f))) }
    }
    /** Üç sahneden [j] numaralısı; [t] sürekli saat, [local] üçüncü sahnenin kendi saati. */
    fun DrawScope.scene(j:Int,t:Float,local:Float,a:Float,near:Float) {
        when(j) {
            0 -> { device(66-near,306f,86f,178f,a=a); device(294+near,306f,86f,178f,a=a); flow(92f,268f,300f,t,a,54f) }
            1 -> { device(190f,262f,214f,134f,"pc",a); device(104f,352f,112f,146f,"tablet",a); device(268f,360f,68f,140f,"iphone",a) }
            else -> {
                val c=local%LOCK_LOOP
                device(62f,330f,80f,166f,a=a)
                val pulse=((c-.35f)/.9f).coerceIn(0f,1f)
                if(pulse>0 && pulse<1) for(q in 0..2) { val f=pulse-q*.13f; if(f>0) { val r=18+120*f; drawArc(pale,-35f,70f,false,Offset(104-r,330-r),Size(r*2,r*2),(1-f)*.8f*a,Stroke(2f)) } }
                device(236f,304f,168f,346f,"phone",a) { w,h -> locked(w,h,c,a) }
                flow(86f,186f,322f,c*1.5f,a*smooth(c,3.2f,3.6f)*(1-smooth(c,5f,5.4f)),46f)
            }
        }
    }
    /** Kilitli telefon: ekran uyanır, istek düşer, kabul edilir, fotoğraflar iner. */
    private fun DrawScope.locked(w:Float,h:Float,t:Float,a:Float) {
        val wake=smooth(t,1.15f,1.6f); val card=min(1.05f,springy(((t-1.35f)/1.1f).coerceIn(0f,1f)))
        val tap=smooth(t,2.75f,2.9f)*(1-smooth(t,3f,3.25f)); val ok=smooth(t,3f,3.3f); val load=smooth(t,3.25f,5.4f); val done=smooth(t,5.4f,5.7f)>.5f
        drawRect(Color(0xFF010308),Offset(-w/2,-h/2),Size(w,h),(1-wake)*a)
        haze(-20f,h*.28f,120f,Color(0xFF1B7BFF),.5f*wake*a); haze(40f,-h*.1f,90f,Color(0xFF6F6BFF),.32f*wake*a)
        val lit=blend(.42f,1f,wake)*a
        words("21:07",0f,-h*.27f,blend(30f,33f,wake),white,lit,middle=true)
        words(L("23 Aralık Çarşamba","Wednesday, December 23"),0f,-h*.27f+16,9.5f,white,lit*.75f,false,true)
        if(card<=0f) return
        val cw=w-12; val alpha=(card*1.4f).coerceIn(0f,1f)*a
        withTransform({ translate(0f,blend(-h*.3f,-6f,card)) }) {
            box(-cw/2,2f,cw,88f,18f,Color(0xFF000814),alpha*.35f)
            box(-cw/2,0f,cw,86f,17f,Brush.verticalGradient(listOf(Color(0xFF2C4A73),Color(0xFF16294A)),startY=0f,endY=86f),alpha)
            drawCircle(Color(0xFF0A2550),11.5f,Offset(-cw/2+20,21f),alpha); mark(shape,-cw/2+20,20.5f,14f,pale,alpha=alpha)
            words(if(done) L("3 fotoğraf geldi","3 photos received") else L("Ece gönderiyor","From Ella"),-cw/2+38,19f,11.5f,white,alpha,limit=cw-48)
            words(if(done) L("Galeride","In your gallery") else if(ok>.5f) "%${(load*100).roundToInt()}" else L("3 fotoğraf · 12 MB","3 photos · 12 MB"),-cw/2+38,32f,10f,Color(0xFFBCD2EE),alpha,false)
            if(ok<1) {
                val bw=(cw-24)/2; val v=alpha*(1-ok); val s=1-.08f*tap
                box(-cw/2+9,48f,bw,28f,14f,Color(0x1FFFFFFF),v); words(L("Reddet","Decline"),-cw/2+9+bw/2,65.8f,10.5f,Color(0xFFD5E4F7),v,middle=true)
                withTransform({ translate(cw/2-9-bw/2,62f); scale(s,s,Offset.Zero) }) { box(-bw/2,-14f,bw,28f,14f,sky,v); words(L("Kabul et","Accept"),0f,3.8f,10.5f,Color(0xFF03142A),v,middle=true) }
                if(tap>0) drawCircle(Color.White,17f,Offset(cw/2-9-bw/2,64f),.5f*tap*v)
            } else {
                box(-cw/2+13,55f,cw-26,7f,3.5f,Color(0x24FFFFFF),alpha)
                if(load>0) box(-cw/2+13,55f,max(7f,(cw-26)*load),7f,3.5f,if(done) Color(0xFF5FE3B4) else Color(0xFF6DB8FF),alpha)
            }
        }
    }
    fun DrawScope.brand(y:Float,alpha:Float) { if(alpha>.01f) words("Androp",180f,y-(thick.apply { textSize=53f }.let { it.ascent()+it.descent() })/2,53f,white,alpha,middle=true) }
}
const val LOCK_LOOP=6.6f
val tani:Int by lazy { runCatching { Class.forName("android.os.SystemProperties").getMethod("get",String::class.java).invoke(null,"debug.androp.tani").toString().toInt() }.getOrDefault(0) }
