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

// Bütün sahneler 256 birim genişliğindedir. Telefon her yerde aynı: 54 x 92, köşe 12; içeriği ekranı doldurur.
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
@Composable fun NoteFlow(from:String,to:String,modifier:Modifier=Modifier.fillMaxWidth().height(170.dp),running:Boolean=true) {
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

private fun shape(d:String)=androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toPath()
/** Açılan klasör sahnesinin simgeleri; bir kez kurulur. */
private class Office {
    val back=shape("M-38 21V-21Q-38 -29 -30 -29H-13C-7 -29 -6 -22 0 -22H30Q38 -22 38 -14V21Q38 28 31 28H-31Q-38 28 -38 21Z")
    val sheet=shape("M-12 -22H6L17 -11V17Q17 22 12 22H-12Q-17 22 -17 17V-17Q-17 -22 -12 -22Z")
    val fold=shape("M6 -22V-15Q6 -11 10 -11H17Z")
    val hills=shape("M-12 12L-4 -1L2 7L6 3L13 12Z")
    val play=shape("M-6 -7L10 3L-6 13Z")
    val cover=Path()
}
private val paperWhite=Color(0xFFEEF7FF)
private fun DrawScope.folderBack(o:Office,x:Float,y:Float) = withTransform({ translate(x,y) }) {
    drawPath(o.back,Brush.verticalGradient(listOf(Color(0xFF458FF1),Color(0xFF174383)),-29f,25f))
    drawRoundRect(Color(0xFFB9D6FF),Offset(-33f,-17f),Size(66f,39f),CornerRadius(5f))
    drawRoundRect(paperWhite,Offset(-31f,-14f),Size(62f,35f),CornerRadius(4f))
}
/** Ön kapak; [open] büyüdükçe öne doğru yatar. */
private fun DrawScope.folderFront(o:Office,x:Float,y:Float,open:Float) = withTransform({ translate(x,y) }) {
    val t=-11+17*open; val w=40+5*open
    o.cover.apply {
        rewind(); moveTo(-37f,22f); lineTo(-w,t+7); quadraticTo(-w,t,7-w,t); lineTo(w-7,t); quadraticTo(w,t,w,t+7); lineTo(37f,22f)
        quadraticTo(36f,28f,29f,28f); lineTo(-29f,28f); quadraticTo(-36f,28f,-37f,22f); close()
    }
    drawPath(o.cover,Brush.verticalGradient(listOf(Color(0xFF83CAFF),Color(0xFF317FF2)),t,29f))
    drawPath(o.cover,Color(0x88BCDEFF),style=Stroke(1f))
    drawRoundRect(Color(0x99EEF8FF),Offset(-11f,12+open*4),Size(22f,3f),CornerRadius(1.5f))
}
/** 0 fotoğraf, 1 PDF ya da belge, 2 video, 3 not. */
private fun DrawScope.paper(o:Office,m:TextMeasurer,type:Int,tag:String,a:Float) {
    val tint=listOf(Color(0xFFB9D6FF),Color(0xFFFFD3AB),Color(0xFFC6CEFF),Color(0xFF4DA3FF))[type]
    drawPath(o.sheet,Brush.verticalGradient(listOf(if(type==3) Color(0xFF89CBFF) else Color.White,tint),-25f,14f),a)
    drawPath(o.sheet,Color(0x5518396C),a,Stroke(1f))
    drawPath(o.fold,Color(0x663763A2),a)
    when(type) {
        0 -> { drawCircle(Color(0xFF337DD6),3.5f,Offset(6.5f,-2.5f),a); drawPath(o.hills,Color(0xFF245BA4),a) }
        2 -> drawPath(o.play,navy,a)
        else -> {
            for(i in 0 until if(type==1) 2 else 4) drawRoundRect(if(type==3) Color(0xFFEFF8FF) else navy,Offset(-11f,-8f+i*6),Size(if(i==0) 12f else if(i==3) 15f else 22f,2.5f),CornerRadius(1f),alpha=a)
            if(type==1) { drawRoundRect(Color(0xFF9D421E),Offset(-15f,5f),Size(30f,13f),CornerRadius(3f),alpha=a); words(m,tag,0f,11.6f,Color.White.copy(alpha=a),10f,28f) }
        }
    }
}
/** Klasördeki gerçek dosyalardan sahnede uçacak dört kâğıt: tür ve etiket. */
fun papers(items:List<Item>):List<Pair<Int,String>> {
    val kinds=items.map { val e=it.name.substringAfterLast('.',"").lowercase()
        when(e) { "jpg","jpeg","png","heic","webp","gif" -> 0 to ""; "mp4","mov","mkv","3gp","webm" -> 2 to ""; "txt","md","" -> 3 to ""; else -> 1 to e.uppercase().take(4) } }.distinct().ifEmpty { listOf(3 to "") }
    return List(4) { kinds[it%kinds.size] }
}
/** Açılan klasör: kapak açılır, dosyalar yay çizerek karşı klasöre uçar, kapak kapanır. */
@Composable fun FolderFlow(items:List<Item>,from:String,to:String,modifier:Modifier=Modifier.fillMaxWidth().height(200.dp),running:Boolean=true) {
    val time=loop(6000f,running,.4f); val m=rememberTextMeasurer()
    val o=remember { Office() }; val sheets=remember(items) { papers(items) }
    val muted=muted; val blue=blue
    Canvas(modifier) { scene(180f) {
        val t=time.floatValue*6
        val open=smooth(t,.1f,.72f)-smooth(t,4.65f,5.22f)
        for(x in listOf(48f,208f)) folderBack(o,x,111f)
        sheets.forEachIndexed { i,(type,tag) ->
            val a=.55f+i*.88f; val u=smooth(t,a,a+1.43f)
            val seen=smooth(u,0f,.13f)-smooth(u,.87f,1f)
            if(seen>.01f) {
                val h=sin(PI.toFloat()*u); val w=sin(TAU*u)
                val at=Offset(48+160*u,112-78*h+3*w)
                drawRoundRect(blue,at+Offset(-39f,-1f),Size(35f,2f),CornerRadius(1f),alpha=seen*h)
                for(j in 0 until 5) drawCircle(blue,1f,at+Offset(-22f-j*6,sin(j*8+t*4)*6+1),seen*h)
                withTransform({ translate(at.x,at.y); rotate(Math.toDegrees(-.22*w).toFloat(),Offset.Zero); scale(.79f+.33f*h,.79f+.33f*h,Offset.Zero) }) { paper(o,m,type,tag,seen) }
            }
        }
        for(x in listOf(48f,208f)) folderFront(o,x,111f,open)
        words(m,from,48f,162f,muted,12f,96f); words(m,to,208f,162f,muted,12f,96f)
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
        // Diğer sahnelerdeki telefonla aynı oran.
        drawRoundRect(soft,Offset(110f,69f),Size(36f,62f),CornerRadius(8f)); frame(110f,69f,36f,62f,8f,blue); drawRoundRect(blue,Offset(123f,125.5f),Size(10f,2f),CornerRadius(1f))
    } }
}

/** Kalıcı örgü: telefonla bilgisayar arasındaki bağ. [lit] olunca baştan sona aydınlanır. */
@Composable fun LinkFlow(lit:Boolean,other:String,modifier:Modifier=Modifier.fillMaxWidth().height(170.dp)) {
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
