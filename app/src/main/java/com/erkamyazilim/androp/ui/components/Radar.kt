package com.erkamyazilim.androp

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.core.content.res.ResourcesCompat
import kotlin.math.*

// Bütün ölçüler 330×330'luk bir sahneye göredir; merkez (0,0).
private const val SCENE=330f
private const val TAU=(2*PI).toFloat()
private const val LOOP=8000f
private const val BIRTH=950f
private const val NAME_FROM=330f
private const val NAME_TIME=590f
const val LEAVE=720f
const val DROPS=7

/** Cihaz yerleri: önce üst, sonra sağ alt, sol alt, sağ üst, sol üst, alt. */
val slots=listOf(0f to -.371f,.31f to .142f,-.31f to .142f,.31f to -.19f,-.31f to -.19f,0f to .30f)
    .map { (u,v) -> Offset(u*SCENE,v*SCENE) }

/** Örgüdeki [i]. noktanın yeri; [a] bir turda (0..2π) dikişsiz başa sarar. */
fun weave(i:Int,a:Float):Offset {
    val b=TAU*i/96+if(i%2==1) a else -a
    val r=100+30*sin(3*b+a*2+PI.toFloat()*(i%2))+12*cos(i*41+a)
    return Offset(r*cos(b),r*sin(b))
}

/** Simge ve ad birlikte bu kadar süzülür. */
fun drift(slot:Int,a:Float)=Offset(8*cos(a*2),5*sin(a*2+slot))

/** Yakındaki noktayı simgeye çekerken çevresinde de döndürür: düz değil, kıvrılarak yaklaşır. */
fun curl(point:Offset,center:Offset,strength:Float):Offset {
    val d=point-center
    val g=strength*smooth(75-d.getDistance(),0f,45f)
    if(g<=0f) return point
    val turn=1.1f*g
    val k=1-.34f*g
    return center+Offset(d.x*cos(turn)-d.y*sin(turn),d.x*sin(turn)+d.y*cos(turn))*k
}

/** Birleşen damla: dışarıdan sarmal çizerek merkeze iner. [p] 0→1 doğuş ilerlemesi. */
fun drop(j:Int,p:Float,turn:Float):Offset {
    val e=smooth(p-j*.03f,0f,.78f)
    val angle=TAU*j/DROPS+turn+2.6f*e
    val d=(1-e)*58
    return Offset(d*cos(angle),d*sin(angle))
}

/** Boş yerlerin ilki; çözülmekte olan cihazın yeri mümkünse beklenir. */
fun freeSlot(present:Collection<Int>,leaving:Collection<Int>):Int =
    slots.indices.firstOrNull { it !in present && it !in leaving } ?: slots.indices.first { it !in present }

/** Adın yazısı ve harflerini oluşturan noktalar. */
private class NameShape(val text:String,val width:Float,val points:FloatArray)

private class Pens(name:android.graphics.Typeface?,initial:android.graphics.Typeface?,font:Float) {
    val name=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        typeface=name; textSize=12*font; textAlign=Paint.Align.CENTER
    }
    val initial=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        typeface=initial; textSize=22f; textAlign=Paint.Align.CENTER
    }
    val nameLine=-(this.name.ascent()+this.name.descent())/2
    val initialLine=-(this.initial.ascent()+this.initial.descent())/2

    fun shape(value:String):NameShape {
        val text=android.text.TextUtils.ellipsize(value,android.text.TextPaint(name),92f,android.text.TextUtils.TruncateAt.END).toString()
        val map=Bitmap.createBitmap(112,24,Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(map).drawText(text,56f,12+nameLine,name.apply { color=-1; alpha=255 })
        val pixels=IntArray(112*24)
        map.getPixels(pixels,0,112,0,0,112,24)
        map.recycle()
        val hits=ArrayList<Int>()
        for(x in 0 until 112) for(y in 0 until 24) if(pixels[y*112+x] ushr 24>95) hits+=y*112+x
        val n=min(70,hits.size)
        val points=FloatArray(n*2)
        repeat(n) { val h=hits[it*hits.size/n]; points[it*2]=h%112-55.5f; points[it*2+1]=h/112-11.5f }
        return NameShape(text,name.measureText(text),points)
    }
}

private class Node(peer:Peer,val slot:Int,val born:Float) {
    var peer by mutableStateOf(peer)
    var label=""
    var labelAt=born+NAME_FROM
    var shape:NameShape?=null
    var left=Float.POSITIVE_INFINITY
}

private class Weave(private val pens:Pens) {
    var clock by mutableFloatStateOf(0f)
    var phase=.08f
    var motion=1f
    var focus=0f
    var turn=0f
    var target=-1
    var aim=Offset.Zero
    val spin=Spin()
    val nodes=mutableStateListOf<Node>()

    fun sync(peers:List<Peer>,connecting:Peer?,still:Boolean) {
        nodes.forEach { n -> if(n.left.isInfinite() && peers.none { it.id==n.peer.id }) n.left=if(still) clock-LEAVE else clock }
        var wait=0f
        peers.forEach { p ->
            val old=nodes.firstOrNull { it.left.isInfinite() && it.peer.id==p.id }
            if(old!=null) old.peer=p
            else {
                val (here,gone)=nodes.partition { it.left.isInfinite() }
                nodes+=Node(p,freeSlot(here.map { it.slot },gone.map { it.slot }),if(still) clock-BIRTH*3 else clock+wait)
                wait+=120f
            }
        }
        target=-1
        nodes.forEach { n ->
            if(!n.left.isInfinite()) return@forEach
            val busy=n.peer.id==connecting?.id
            if(busy) target=n.slot
            val label=if(busy) L("Bağlanılıyor…","Connecting…") else n.peer.name
            if(label!=n.label) {
                if(n.label.isNotEmpty()) n.labelAt=if(still) clock-NAME_TIME else clock
                n.label=label
                n.shape=pens.shape(label)
            }
        }
        if(still) { focus=if(target>=0) 1f else 0f; nodes.removeAll { it.left+LEAVE<=clock } }
    }

    fun step(ms:Float,active:Boolean) {
        val blend=1-exp(-ms*.006f)
        motion+=((if(active) 1f else 0f)-motion)*blend
        focus+=((if(target>=0) 1f else 0f)-focus)*blend
        phase=(phase+ms*motion/LOOP)%1f
        turn=(turn+ms*focus*TAU/1100)%TAU
        spin.step(ms,active,target>=0)
        clock+=ms
        if(nodes.any { it.left+LEAVE<=clock }) nodes.removeAll { it.left+LEAVE<=clock }
    }
    /** Hareket bitti; kare üretmeye gerek yok. */
    val settled get()=motion<.003f && spin.idle && target<0 && focus<.003f && nodes.all { it.left.isInfinite() && clock>max(it.born+BIRTH,it.labelAt+NAME_TIME) }
}

private fun birth(n:Node,clock:Float)=((clock-n.born)/BIRTH).coerceIn(0f,1f)

/** Arama alanı: parçacık örgüsü, kıvrılıp birleşen damlalardan doğan cihazlar ve harf örgüsüyle yazılan adlar. */
@Composable fun Radar(peers:List<Peer>,config:Settings,choose:(Peer)->Unit,connecting:Peer?=null,chosen:Set<String>?=null) {
    val screen=LocalConfiguration.current
    val limit=if(screen.screenWidthDp>screen.screenHeightDp && screen.smallestScreenWidthDp<600)
        minOf(360.dp,screen.screenHeightDp.dp*.55f) else 360.dp
    val ctx=LocalContext.current
    val font=LocalDensity.current.fontScale.coerceIn(1f,1.2f)
    val still=remember { android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f }
    val pens=remember(font) { Pens(ResourcesCompat.getFont(ctx,R.font.inter_semibold),ResourcesCompat.getFont(ctx,R.font.manrope_extrabold),font) }
    val weave=remember(pens) { Weave(pens) }
    val shown=peers.distinctBy { it.id }.take(slots.size)
    val live by rememberUpdatedState(config)
    LaunchedEffect(weave,shown,connecting?.id,config.visible) {
        weave.sync(shown,connecting,still)
        if(still) { weave.motion=if(live.enabled) 1f else 0f; weave.clock+=1; return@LaunchedEffect }
        var last=withFrameNanos { it }
        while(true) {
            val now=withFrameNanos { it }
            weave.step(((now-last)/1e6f).coerceIn(0f,64f),live.enabled || connecting!=null)
            last=now
            // Görünürlük kapalıyken durur: pil harcamasın.
            if(weave.settled) break
        }
    }
    BoxWithConstraints(Modifier.widthIn(max=limit).fillMaxWidth().aspectRatio(1f),contentAlignment=Alignment.Center) {
        val k=minOf(maxWidth,maxHeight).value/SCENE
        val look=Look(blue,surface,ink,palette,painterResource(R.drawable.shield))
        val path=remember { Path() }
        Canvas(Modifier.fillMaxSize()) {
            weave.clock // yalnızca çizimi yeniler
            val s=size.minDimension/SCENE
            withTransform({ translate(center.x,center.y); scale(s,s,Offset.Zero) }) { scene(weave,pens,look,config.trusted.keys,path,chosen) }
        }
        Box(Modifier.size(74.dp*k).onGloballyPositioned { radarSpot=it.boundsInRoot() }.background(surface,CircleShape).border(1.5.dp,blue,CircleShape),contentAlignment=Alignment.Center) {
            val logo=remember { LogoShape() }
            val blue=blue
            Canvas(Modifier.fillMaxSize()) { weave.clock; spinLogo(logo,weave.spin.u,k.dp.toPx(),blue) }
        }
        weave.nodes.filter { it.left.isInfinite() }.forEach { n ->
            key(n.peer.id) {
                Box(Modifier
                    .offset { weave.clock; ((slots[n.slot]+drift(n.slot,weave.phase*TAU))*k).let { IntOffset(it.x.dp.roundToPx(),(it.y+12*k).dp.roundToPx()) } }
                    .size(92.dp*k,78.dp*k).clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                    .premiumClick { choose(n.peer) }
                    .semantics { contentDescription=n.peer.name; role=Role.Button; if(chosen!=null) selected=n.peer.id in chosen; if(n.peer.id==connecting?.id) stateDescription=L("Bağlanılıyor","Connecting") })
            }
        }
    }
}

private class Look(val blue:Color,val paper:Color,val ink:Color,val palette:List<Color>,val shield:Painter)

private fun DrawScope.scene(w:Weave,pens:Pens,look:Look,trusted:Set<String>,path:Path,chosen:Set<String>?=null) {
    val a=w.phase*TAU
    val now=w.clock
    val blue=look.blue
    val shine=.38f+.62f*w.motion
    drawCircle(Brush.radialGradient(listOf(blue.copy(alpha=.16f),blue.copy(alpha=0f)),Offset.Zero,158f),158f,Offset.Zero)

    val spots=w.nodes.map { slots[it.slot]+drift(it.slot,a) }
    val births=w.nodes.map { birth(it,now) }
    val exits=w.nodes.map { if(it.left.isInfinite()) -1f else now-it.left }
    if(w.target>=0) w.aim=slots[w.target]+drift(w.target,a)

    fun seat(i:Int):Offset {
        var q=weave(i,a)
        spots.forEachIndexed { j,c -> q=curl(q,c,births[j]*(1-smooth(exits[j],0f,320f))) }
        return q
    }
    for(i in 0 until 96) {
        var q=seat(i)
        var alpha=(.52f+.31f*sin(i*23+a*2))*shine
        var r=1.1f+i%5*.46f
        if(w.focus>.003f) q+=(w.aim-q)*(w.focus*(.35f+.55f*(1+sin(i*13-a*4))*.5f))
        // Her nokta bir cihazın oluşumuna katılır, sonra örgüye döner.
        val j=w.nodes.indexOfFirst { it.slot==i/2%6 && it.left.isInfinite() }
        if(j>=0 && births[j]<1) {
            val p=births[j]
            val pull=smooth(p,0f,.75f)*(1-smooth(p,.8f,.85f))
            q+=(spots[j]-q)*pull
            r+=pull
            alpha*=1-smooth(p,.68f,.8f)*smooth(1-p,0f,.15f)
        }
        drawCircle(if(i%11==3) Color(0xFF59C6EF) else blue,r,q,alpha.coerceIn(0f,1f))
    }
    if(w.focus>.01f) drawLine(blue,Offset.Zero,w.aim,2f,StrokeCap.Round,alpha=w.focus*.7f)

    w.nodes.forEachIndexed { n,node ->
        val c=spots[n]; val p=births[n]; val away=exits[n]
        if(p<=0f) return@forEachIndexed
        letters(node,c,a,now,away,blue)
        profile(node,c,a,p,away,if(node.slot==w.target) w.focus else 0f,w.turn,pens,look,node.peer.id in trusted && chosen==null,path)
        if(chosen!=null && away<0 && p>.9f) {
            // Çoklu seçim: seçilen kişiler halka ve onay işaretiyle belli olur.
            val on=node.peer.id in chosen; val at=c+Offset(19f,-18f)
            if(on) drawCircle(blue,30f,c,style=Stroke(2.5f))
            drawCircle(look.paper,10f,at); drawCircle(blue,8.5f,at,style=if(on) Fill else Stroke(1.6f))
            if(on) { drawLine(navy,at+Offset(-3.6f,.3f),at+Offset(-1f,3f),2f,StrokeCap.Round); drawLine(navy,at+Offset(-1f,3f),at+Offset(4f,-2.8f),2f,StrokeCap.Round) }
        }
    }
    // Adlar en üstte: noktalar yazının önüne geçmez.
    w.nodes.forEachIndexed { n,node ->
        val shape=node.shape ?: return@forEachIndexed
        val reveal=smooth((now-node.labelAt)/NAME_TIME,.62f,.97f)*(1-smooth(exits[n],0f,165f))
        if(reveal<=.01f) return@forEachIndexed
        val c=spots[n]
        drawRoundRect(look.paper,Offset(c.x-shape.width/2-6,c.y+29),Size(shape.width+12,22f),CornerRadius(11f),alpha=reveal)
        pens.name.color=look.ink.copy(alpha=reveal).toArgb()
        drawContext.canvas.nativeCanvas.drawText(shape.text,c.x,c.y+40+pens.nameLine,pens.name)
    }
}

/** Harf örgüsü: ad, örgüden kopan noktalarla yazılır; ayrılırken aynı noktalar örgüye döner. */
private fun DrawScope.letters(node:Node,c:Offset,a:Float,now:Float,away:Float,blue:Color) {
    val points=node.shape?.points ?: return
    val p=(now-node.labelAt)/NAME_TIME
    if(p<=0f || p>=1f && away<0) return
    val gone=smooth(away,0f,LEAVE)
    val alpha=if(away>=0) (1-gone)*smooth(away,0f,100f) else smooth(p,0f,.17f)*(1-smooth(p,.62f,.97f))
    for(j in 0 until points.size/2) {
        val home=Offset(c.x+points[j*2],c.y+40+points[j*2+1])
        val t=if(away>=0) gone else 1-smooth(p-j*.002f,0f,.61f)
        drawCircle(blue,1.15f,home+(weave((j*37+node.slot*13)%96,a)-home)*t,alpha)
    }
}

private fun DrawScope.profile(node:Node,c:Offset,a:Float,p:Float,away:Float,pulse:Float,turn:Float,pens:Pens,look:Look,trusted:Boolean,path:Path) {
    val color=look.palette[node.peer.color.coerceIn(0,5)]
    val spin=a*2+node.slot
    val size=smooth(p,.22f,1f)
    if(away>=0) {
        // Daire çözülür: parçaları kıvrılarak örgüye geri döner.
        val alpha=(1-smooth(away,0f,LEAVE))*smooth(away,0f,100f)
        for(j in 0 until 64) {
            val f=smooth(away-j%6*22,0f,610f)
            val d=22*sqrt(j/64f)*size*(1-f)+18*sin(PI.toFloat()*f)
            val b=j*2.4f+2.2f*f
            val home=c+(weave((j*37+node.slot*13)%96,a)-c)*f
            drawCircle(color,3.6f-2*f,home+Offset(d*cos(b),d*sin(b)),alpha)
        }
        if(away>160) return
    }
    val fade=1-smooth(away,65f,160f)
    if(p<1) for(j in 0 until DROPS) {
        // Kuyruk, damlanın az önce geçtiği yerlerden oluşur.
        for(tail in 4 downTo 1) drawCircle(color,(4+5*p)*(1-tail*.17f),c+drop(j,p-tail*.035f,spin),fade*smooth(p,0f,.17f)*(.42f-tail*.08f))
        drawCircle(color,4+6*p,c+drop(j,p,spin),fade*smooth(p,0f,.17f))
    }
    val swirl=spin+turn
    val radius=24*size*(1-pulse*.1f)
    path.rewind()
    for(j in 0..72) {
        val b=j*TAU/72
        val r=radius+size*(1.8f*sin(3*b-swirl*2)+.85f*cos(5*b+swirl*3))
        if(j==0) path.moveTo(c.x+r*cos(b),c.y+r*sin(b)) else path.lineTo(c.x+r*cos(b),c.y+r*sin(b))
    }
    path.close()
    drawPath(path,color,fade)
    if(radius>=14) {
        pens.initial.color=navy.copy(alpha=fade*smooth(radius,14f,20f)).toArgb()
        if(node.peer.sort=="pc") {
            drawRect(navy,c-Offset(11f,9f)*size,Size(22f,15f)*size,fade,Stroke(2f))
            drawLine(navy,c+Offset(-14f,10f)*size,c+Offset(14f,10f)*size,2.5f,alpha=fade)
        } else drawContext.canvas.nativeCanvas.drawText(node.peer.name.take(1).uppercase(),c.x,c.y+pens.initialLine,pens.initial)
    }
    if(trusted && size>.9f) {
        val at=c+Offset(18f,17f)
        drawCircle(look.paper,9.5f,at,fade)
        drawCircle(look.blue,8f,at,fade)
        withTransform({ translate(at.x-5.5f,at.y-5.5f) }) { with(look.shield) { draw(Size(11f,11f),fade,ColorFilter.tint(navy)) } }
    }
    if(pulse>.01f) drawArc(look.blue,Math.toDegrees(turn.toDouble()).toFloat(),260f,false,c-Offset(29f,29f),Size(58f,58f),pulse,Stroke(2.5f,cap=StrokeCap.Round))
}
