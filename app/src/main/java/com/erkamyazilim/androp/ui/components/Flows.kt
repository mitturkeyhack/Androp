package com.erkamyazilim.androp

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

// Dört sahne de 256 birim genişliğindedir.
private const val W=256f
private const val TAU=(2*PI).toFloat()
private fun mix(a:Float,b:Float,u:Float)=a+(b-a)*u

/** 0..1 arası dönen zaman; yalnızca çizimde okunur. Hareket kapalıysa [still] anında sabit kalır. */
@Composable private fun loop(ms:Float,running:Boolean=true,still:Float=.75f):FloatState {
    val ctx=LocalContext.current
    val frozen=remember { android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f }
    val time=remember { mutableFloatStateOf(if(frozen) still else 0f) }
    if(!frozen) LaunchedEffect(running) {
        if(!running) return@LaunchedEffect
        var last=withFrameNanos { it }
        while(true) { val now=withFrameNanos { it }; time.floatValue=(time.floatValue+((now-last)/1e6f).coerceAtMost(100f)/ms)%1f; last=now }
    }
    return time
}
private fun DrawScope.scene(height:Float,draw:DrawScope.()->Unit) {
    val k=min(size.width/W,size.height/height)
    withTransform({ translate((size.width-W*k)/2,(size.height-height*k)/2); scale(k,k,Offset.Zero) },draw)
}
private fun DrawScope.frame(x:Float,y:Float,w:Float,h:Float,r:Float,c:Color,line:Float=2f)=drawRoundRect(c,Offset(x,y),Size(w,h),CornerRadius(r),Stroke(line))
private fun DrawScope.words(m:TextMeasurer,text:String,x:Float,y:Float,color:Color,size:Float=12f,max:Float=74f) {
    // Sahne zaten ölçekli çizildiği için yazı sahne biriminde ölçülür; harf araları bozulmasın diye 4 kat büyük dizilir.
    val r=m.measure(text,TextStyle(color=color,fontFamily=inter,fontWeight=FontWeight.SemiBold,fontSize=(size*4/(density*fontScale)).sp),overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,maxLines=1,
        constraints=Constraints(maxWidth=(max*4).toInt()))
    withTransform({ translate(x,y); scale(.25f,.25f,Offset.Zero) }) { drawText(r,topLeft=Offset(-r.size.width/2f,-r.size.height/2f)) }
}

private val lines=floatArrayOf(40f,34f,40f,30f,37f,20f)
/** Pano örgüsü: ekranı dolduran satırlar örülerek karşı telefona geçer. */
@Composable fun NoteFlow(from:String,to:String,modifier:Modifier=Modifier.fillMaxWidth().height(150.dp),running:Boolean=true) {
    val time=loop(6000f,running); val m=rememberTextMeasurer()
    val blue=blue; val pale=lerp(blue,ink,.62f); val mid=lerp(blue,ink,.38f); val muted=muted
    Canvas(modifier) { scene(128f) {
        val t=time.floatValue
        fun rows(at:Float,alpha:Float) {
            val p=smooth(at,.09f,.73f)
            lines.forEachIndexed { j,w ->
                val n=(w/2.5f).roundToInt()
                for(i in 0..n) {
                    val x=i*2.5f; val d=x*.006f+j*.012f
                    val u=smooth(p,d,.66f+d); val f=sin(PI.toFloat()*u).pow(2)
                    val q=weave(j*17+i,at*TAU)
                    val y=22+11.5f*j
                    drawCircle(if(j==0) blue else if(j%2==0) mid else pale,1.45f,Offset(20+x+176*u+q.x*.25f*f,y+(50-y)*f+q.y*.34f*f),alpha)
                }
            }
        }
        for((x,name) in listOf(40f to from,216f to to)) {
            val c=if(x>100) blue else pale
            frame(x-27,8f,54f,92f,12f,c); drawRoundRect(c,Offset(x-7,93f),Size(14f,2.5f),CornerRadius(1.5f))
            words(m,name,x,115f,muted,11f)
        }
        val f=smooth(t,.91f,1f)
        rows(t,1-f); if(f>0) rows(0f,f)
    } }
}

/** Klasör kapsülü: dallar ana klasörde toplanır, karşıda aynı yerlerine açılır. */
@Composable fun FolderFlow(items:List<Item>,from:String,to:String,modifier:Modifier=Modifier.fillMaxWidth().height(190.dp),running:Boolean=true) {
    val time=loop(6000f,running); val m=rememberTextMeasurer()
    val tips=remember(items) { branches(items) }
    val blue=blue; val soft=soft; val edge=lerp(blue,muted,.6f).copy(alpha=.45f); val muted=muted; val ink=ink
    val tints=listOf(blue,lerp(blue,ink,.62f),lerp(blue,ink,.38f),if(LocalLight.current) Color(0xFFD08A45) else Color(0xFFFFD3AB))
    Canvas(modifier) { scene(180f) {
        val t=time.floatValue
        val nodes=listOf(Offset(28f,38f))+tips.indices.map { Offset(62f,75f+it*37) }
        for(side in 0..1) {
            val dx=side*136f
            if(tips.isNotEmpty()) drawLine(edge,Offset(28+dx,38f),Offset(28+dx,nodes.last().y),1f)
            nodes.forEachIndexed { j,n ->
                if(j>0) drawLine(edge,Offset(28+dx,n.y),Offset(62+dx,n.y),1f)
                drawCircle(soft,14f,n+Offset(dx,0f))
                if(j>0) words(m,tips[j-1].first,if(side==1) 232f else 13f,n.y,ink,10f,34f)
            }
            words(m,if(side==0) from else to,45+dx,10f,muted,11f,100f)
        }
        fun dots(at:Float,alpha:Float) {
            val p=smooth(at,.09f,.73f)
            nodes.forEachIndexed { j,n -> for(i in 0 until 36) {
                val folder=j==0 || tips[j-1].second
                if(folder && i in 3..5) continue
                val d=i%7*.022f
                val q=smooth(p,d,.85f+d)
                val f=smooth(q,0f,.32f)-smooth(q,.68f,1f)
                val x=mix(n.x,28f,f)+136*smooth(q,.32f,.68f)
                val y=mix(n.y,38f,f)+f*12*sin(i.toFloat())
                drawCircle(tints[j],1.4f,Offset(x+i%6*3-7.5f,y+i/6*3-7.5f),alpha)
            } }
        }
        val f=smooth(t,.91f,1f)
        dots(t,1-f); if(f>0) dots(0f,f)
    } }
}

/** Kişilerin sahnedeki yeri; dört kişide köşeler, diğerlerinde eşit aralıklı elips. */
fun circlePlaces(n:Int):List<Offset> = if(n==4) listOf(Offset(43f,42f),Offset(213f,42f),Offset(43f,158f),Offset(213f,158f))
    else (0 until n).map { i -> val a=-PI/2+(if(n==2) PI/2 else 0.0)+i*2*PI/n; Offset(128+(92*cos(a)).toFloat(),100+(74*sin(a)).toFloat()) }

/** Dört akış: ortadaki telefondan kişilere akar, halkalar gerçek ilerlemeyle dolar. */
@Composable fun GroupFlow(targets:List<Target>,running:Boolean,modifier:Modifier=Modifier.fillMaxWidth().height(230.dp)) {
    val time=loop(6000f,running); val m=rememberTextMeasurer()
    val shown=targets.take(8)
    val fill=shown.map { animateFloatAsState(it.progress,tween(300),label="kisi") }
    val blue=blue; val soft=surface; val dim=edge; val palette=palette; val red=lostColor
    Canvas(modifier) { scene(200f) {
        val t=time.floatValue; val places=circlePlaces(shown.size); val c=Offset(128f,100f)
        shown.forEachIndexed { j,target ->
            val at=places[j]; val color=palette[target.peer.color.coerceIn(0,5)]
            val live=target.leg in listOf(Leg.Linking,Leg.Asking,Leg.Sending)
            for(i in 0 until 24) {
                val u=if(live) (i/24f+t*4)%1f else i/24f
                val s=sin(PI.toFloat()*u)
                drawCircle(color,1+i%3*.55f,Offset(mix(c.x,at.x,u),mix(c.y,at.y,u)+8*s*sin(i*3f)),if(live) s*(if(target.leg==Leg.Sending) 1f else .55f) else .15f)
            }
        }
        shown.forEachIndexed { j,target ->
            val at=places[j]; val color=palette[target.peer.color.coerceIn(0,5)]
            drawCircle(color,17f,at,if(target.leg==Leg.Failed) .45f else 1f)
            words(m,target.peer.name.take(1).uppercase(),at.x,at.y,navy,14f)
            drawCircle(dim,21f,at,style=Stroke(3f))
            if(target.leg==Leg.Failed) drawCircle(red,21f,at,style=Stroke(2f))
            else drawArc(color,-90f,360*fill[j].value,false,at-Offset(21f,21f),Size(42f,42f),style=Stroke(3f,cap=StrokeCap.Round))
        }
        drawCircle(soft,21f,c); drawCircle(blue,21f,c,style=Stroke(1f))
        frame(120f,87f,16f,26f,4f,blue); drawCircle(blue,1.4f,Offset(128f,109f))
    } }
}

/** Kalıcı örgü: telefonla bilgisayar arasındaki bağ. [lit] olunca baştan sona aydınlanır. */
@Composable fun LinkFlow(lit:Boolean,other:String,modifier:Modifier=Modifier.fillMaxWidth().height(140.dp)) {
    val time=loop(6000f); val m=rememberTextMeasurer()
    val glow by animateFloatAsState(if(lit) 1f else 0f,tween(900,easing=LinearEasing),label="bag")
    val blue=blue; val pale=lerp(blue,ink,.62f); val mid=lerp(blue,ink,.38f); val muted=muted
    Canvas(modifier) { scene(128f) {
        val t=time.floatValue
        frame(16f,8f,54f,92f,12f,pale); drawRoundRect(pale,Offset(36f,93f),Size(14f,2.5f),CornerRadius(1.5f))
        val c=lerp(muted,blue,glow)
        frame(172f,26f,74f,56f,8f,c); drawRoundRect(c,Offset(166f,86f),Size(86f,4f),CornerRadius(2f))
        for(i in 0 until 66) {
            val u=i/65f
            drawCircle(when(i%3) { 0->blue; 1->pale; else->mid },1.65f,Offset(79+84*u,54+(if(i%2==1) 1 else -1)*12*sin(u*TAU*2-t*TAU*2)),.17f+.83f*smooth(glow,u*.8f,u*.8f+.2f))
        }
        words(m,"Telefon",43f,115f,muted,11f); words(m,other,207f,115f,muted,11f,90f)
    } }
}
