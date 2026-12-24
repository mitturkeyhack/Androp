package com.erkamyazilim.androp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.*

private val navy=Color(0xff04101f)
private const val SCENE=330f
private const val TAU=(2*PI).toFloat()
private const val LOOP=8000f
private const val BIRTH=950f
private const val NAME_FROM=330f
private const val NAME_TIME=590f
private const val LEAVE=720f
private const val DROPS=7


private val slots=listOf(Offset(144f,-106f),Offset(-149f,-92f),Offset(-55f,147f),
    Offset(133f,85f),Offset(-166f,73f),Offset(-5f,-154f)).map { it/1.36f }

/** Örgüdeki [i]. noktanın yeri; [a] bir turda (0..2π) dikişsiz başa sarar. */
private fun weave(i:Int,a:Float):Offset {
    val b=TAU*i/96+if(i%2==1) a else -a
    val r=100+30*sin(3*b+a*2+PI.toFloat()*(i%2))+12*cos(i*41+a)
    return Offset(r*cos(b),r*sin(b))
}

/** Simge ve ad birlikte bu kadar süzülür. */
private fun drift(slot:Int,a:Float)=Offset(8*cos(a*2),5*sin(a*2+slot))

/** Yakındaki noktayı simgeye çekerken çevresinde de döndürür: düz değil, kıvrılarak yaklaşır. */
private fun curl(point:Offset,center:Offset,strength:Float):Offset {
    val d=point-center
    val g=strength*smooth(75-d.getDistance(),0f,45f)
    if(g<=0f) return point
    val turn=1.1f*g
    val k=1-.34f*g
    return center+Offset(d.x*cos(turn)-d.y*sin(turn),d.x*sin(turn)+d.y*cos(turn))*k
}

/** Birleşen damla: dışarıdan sarmal çizerek merkeze iner. [p] 0→1 doğuş ilerlemesi. */
private fun drop(j:Int,p:Float,turn:Float):Offset {
    val e=smooth(p-j*.03f,0f,.78f)
    val angle=TAU*j/DROPS+turn+2.6f*e
    val d=(1-e)*58
    return Offset(d*cos(angle),d*sin(angle))
}

/** Boş yerlerin ilki; çözülmekte olan cihazın yeri mümkünse beklenir. */
private fun freeSlot(present:Collection<Int>,leaving:Collection<Int>):Int =
    slots.indices.firstOrNull { it !in present && it !in leaving } ?: slots.indices.first { it !in present }

/** Adın yazısı ve harflerini oluşturan noktalar. */
private class NameShape(val text:String,val width:Float,val points:FloatArray)


private class Pens {
    val name=yaziTipi("inter_semibold",14f/1.36f)
    val initial=yaziTipi("manrope_extrabold",31f/1.36f)
    val paint=org.jetbrains.skia.Paint()
    val nameLine=-(name.metrics.ascent+name.metrics.descent)/2
    val initialLine=-(initial.metrics.ascent+initial.metrics.descent)/2

    fun shape(value:String):NameShape {
        var text=value
        var end=text.length
        while(end>0 && name.measureTextWidth(text)>94f) text=value.take(--end)+"…"
        val width=name.measureTextWidth(text)
        val hits=ArrayList<Int>()
        org.jetbrains.skia.Bitmap().use { map ->
            map.allocN32Pixels(112,24)
            org.jetbrains.skia.Canvas(map).use {
                it.clear(0)
                paint.color=-1
                it.drawString(text,56-width/2,12+nameLine,name,paint)
            }
            for(x in 0 until 112) for(y in 0 until 24) if(map.getColor(x,y) ushr 24>95) hits+=y*112+x
        }
        val n=min(70,hits.size)
        val points=FloatArray(n*2)
        repeat(n) { val h=hits[it*hits.size/n]; points[it*2]=h%112-55.5f; points[it*2+1]=h/112-11.5f }
        return NameShape(text,width,points)
    }
}

private class Node(peer:Peer,val slot:Int,val born:Float) {
    var peer by mutableStateOf(peer)
    var initial=peer.name.take(1).uppercase()
    var spot=Offset.Zero
    var birth=0f
    var exit=-1f
    var label=""
    var labelAt=born+NAME_FROM
    var shape:NameShape?=null
    var left=Float.POSITIVE_INFINITY
}

private class Weave(private val pens:Pens) {
    var clock by mutableFloatStateOf(0f)
    var phase=.08f
    var focus=0f
    var turn=0f
    var target=-1
    var aim=Offset.Zero

    val nodes=mutableStateListOf<Node>()

    fun sync(peers:List<Peer>,connecting:String?,still:Boolean) {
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
            val busy=n.peer.id==connecting
            if(busy) target=n.slot
            val label=if(busy) L("Bağlanılıyor…","Connecting…") else n.peer.name
            if(label!=n.label) {
                if(n.label.isNotEmpty()) n.labelAt=if(still) clock-NAME_TIME else clock
                n.initial=n.peer.name.take(1).uppercase()
                n.label=label
                n.shape=pens.shape(label)
            }
        }
        if(still) { focus=if(target>=0) 1f else 0f; nodes.removeAll { it.left+LEAVE<=clock } }
    }

    fun step(ms:Float) {
        val blend=1-exp(-ms*.006f)
        focus+=((if(target>=0) 1f else 0f)-focus)*blend
        phase=(phase+ms/LOOP)%1f
        turn=(turn+ms*focus*TAU/1100)%TAU

        clock+=ms
        if(nodes.any { it.left+LEAVE<=clock }) nodes.removeAll { it.left+LEAVE<=clock }
    }

}

private fun birth(n:Node,clock:Float)=((clock-n.born)/BIRTH).coerceIn(0f,1f)


@Composable fun Orgu(cihazlar:List<Peer>,secili:String?,baglanan:String?,imlec:Offset?,
    sec:(Peer)->Unit,uzerinde:(Peer?)->Unit,modifier:Modifier) {
    val pens=remember { Pens() }
    val w=remember { Weave(pens) }
    val shown=cihazlar.distinctBy { it.id }.take(slots.size)
    val active=cizimAcik()
    val renk=LocalRenk.current
    var alan by remember { mutableStateOf(IntSize.Zero) }
    val k=with(androidx.compose.ui.platform.LocalDensity.current) {
        min(min(alan.width,alan.height)/SCENE,1.36f*density)
    }
    val mouse=if(k>0) imlec?.let { (it-Offset(alan.width/2f,alan.height/2f))/k } else null
    val hover by rememberUpdatedState(uzerinde)
    LaunchedEffect(shown,baglanan) {
        w.sync(shown,baglanan,sakinCizim)
        w.clock+=1
    }
    LaunchedEffect(active,shown,baglanan,mouse!=null) {
        if(!active || sakinCizim) return@LaunchedEffect
        val idle=shown.isEmpty() && mouse==null
        if(idle && w.nodes.isEmpty()) return@LaunchedEffect
        var last=withFrameNanos { it }
        while(true) {
            val now=withFrameNanos { it }
            w.step(((now-last)/1e6f).coerceIn(0f,64f))
            last=now
            if(idle && w.nodes.isEmpty()) break
        }
    }
    LaunchedEffect(mouse,shown) {
        if(mouse==null) hover(null)
        else snapshotFlow {
            w.clock
            w.nodes.firstOrNull {
                val d=mouse-slots[it.slot]-drift(it.slot,w.phase*TAU)
                it.left.isInfinite() && (d.getDistance()<33 || abs(d.x)<48 && d.y in 24f..49f)
            }?.peer
        }.collect { hover(it) }
    }
    val path=remember { Path() }
    val look=remember(renk) { Look(renk.mavi,renk.kart,renk.yazi,palet) }
    Box(modifier.onSizeChanged { alan=it },contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            if(k>0) withTransform({ translate(center.x,center.y); scale(k,k,Offset.Zero) }) {
                scene(w,pens,look,mouse,path,secili)
                drawCircle(renk.kart,31.82f,Offset.Zero)
                drawCircle(renk.mavi,31.82f,Offset.Zero,style=Stroke(1.1f))
                logo(Offset.Zero,40/1.36f,renk.mavi,w.phase*720)
            }
        }
        w.nodes.forEach { n ->
            if(n.left.isInfinite()) key(n) {
                val peer=n.peer
                Box(Modifier.offset {
                    w.clock
                    val p=(slots[n.slot]+drift(n.slot,w.phase*TAU))*k
                    IntOffset(p.x.roundToInt(),(p.y+12*k).roundToInt())
                }.size(with(androidx.compose.ui.platform.LocalDensity.current){ (88*k).toDp() },
                    with(androidx.compose.ui.platform.LocalDensity.current){ (76*k).toDp() })
                    .clickable(role=Role.Button) { sec(peer) }
                    .semantics { contentDescription=peer.name; selected=peer.id==secili })
            }
        }
    }
}

private class Look(val blue:Color,val paper:Color,val ink:Color,val palette:List<Color>) {
    val glow=Brush.radialGradient(listOf(blue.copy(alpha=if(paper==Color.White) .16f else .13f),blue.copy(alpha=0f)),Offset.Zero,158f)
}

private fun DrawScope.scene(w:Weave,pens:Pens,look:Look,mouse:Offset?,path:Path,chosen:String?) {
    val a=w.phase*TAU
    val now=w.clock
    val blue=look.blue
    drawCircle(look.glow,158f,Offset.Zero)

    w.nodes.forEach {
        it.spot=slots[it.slot]+drift(it.slot,a)
        it.birth=birth(it,now)
        it.exit=if(it.left.isInfinite()) -1f else now-it.left
    }
    if(w.target>=0) w.aim=slots[w.target]+drift(w.target,a)

    fun seat(i:Int):Offset {
        var q=weave(i,a)
        w.nodes.forEach { q=curl(q,it.spot,it.birth*(1-smooth(it.exit,0f,320f))) }
        return if(mouse==null) q else curl(q,mouse,1f)
    }
    for(i in 0 until 96) {
        var q=seat(i)
        var alpha=(.52f+.31f*sin(i*23+a*2))
        var r=1.1f+i%5*.46f
        if(w.focus>.003f) q+=(w.aim-q)*(w.focus*(.35f+.55f*(1+sin(i*13-a*4))*.5f))
        // Her nokta bir cihazın oluşumuna katılır, sonra örgüye döner.
        val j=w.nodes.indexOfFirst { it.slot==i/2%6 && it.left.isInfinite() }
        if(j>=0 && w.nodes[j].birth<1) {
            val p=w.nodes[j].birth
            val pull=smooth(p,0f,.75f)*(1-smooth(p,.8f,.85f))
            q+=(w.nodes[j].spot-q)*pull
            r+=pull
            alpha*=1-smooth(p,.68f,.8f)*smooth(1-p,0f,.15f)
        }
        drawCircle(if(i%11==3) Color(0xFF59C6EF) else blue,r,q,alpha.coerceIn(0f,1f))
    }
    if(w.focus>.01f) drawLine(blue,Offset.Zero,w.aim,2f,StrokeCap.Round,alpha=w.focus*.7f)

    w.nodes.forEach { node ->
        val c=node.spot; val p=node.birth; val away=node.exit
        if(p<=0f) return@forEach
        letters(node,c,a,now,away,blue)
        profile(node,c,a,p,away,if(node.slot==w.target) w.focus else 0f,w.turn,pens,look,node.peer.id==chosen || mouse!=null && (mouse-c).getDistance()<33,path)
    }
    // Adlar en üstte: noktalar yazının önüne geçmez.
    w.nodes.forEach { node ->
        val shape=node.shape ?: return@forEach
        val reveal=smooth((now-node.labelAt)/NAME_TIME,.62f,.97f)*(1-smooth(node.exit,0f,165f))
        if(reveal<=.01f) return@forEach
        val c=node.spot
        drawRoundRect(look.paper,Offset(c.x-shape.width/2-8,c.y+28),Size(shape.width+16,19f),CornerRadius(11f),alpha=reveal)
        pens.paint.color=look.ink.copy(alpha=reveal).toArgb()
        drawContext.canvas.nativeCanvas.drawString(shape.text,c.x-shape.width/2,c.y+37.5f+pens.nameLine,pens.name,pens.paint)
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
        val home=Offset(c.x+points[j*2],c.y+37.5f+points[j*2+1])
        val t=if(away>=0) gone else 1-smooth(p-j*.002f,0f,.61f)
        drawCircle(blue,1.15f,home+(weave((j*37+node.slot*13)%96,a)-home)*t,alpha)
    }
}

private fun DrawScope.profile(node:Node,c:Offset,a:Float,p:Float,away:Float,pulse:Float,turn:Float,pens:Pens,look:Look,hot:Boolean,path:Path) {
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
    val radius=22.8f*size*(1-pulse*.1f)*(if(hot) 1.22f else 1f)
    path.rewind()
    for(j in 0..72) {
        val b=j*TAU/72
        val r=radius+size*(1.8f*sin(3*b-swirl*2)+.85f*cos(5*b+swirl*3))
        if(j==0) path.moveTo(c.x+r*cos(b),c.y+r*sin(b)) else path.lineTo(c.x+r*cos(b),c.y+r*sin(b))
    }
    path.close()
    drawPath(path,color,fade)
    if(radius>=14) {
        pens.paint.color=navy.copy(alpha=fade*smooth(radius,14f,20f)).toArgb()
        if(node.peer.sort=="pc") {
            drawRect(navy,c-Offset(11f,9f)*size,Size(22f,15f)*size,fade,Stroke(2f))
            drawLine(navy,c+Offset(-14f,10f)*size,c+Offset(14f,10f)*size,2.5f,alpha=fade)
        } else drawContext.canvas.nativeCanvas.drawString(node.initial,c.x-pens.initial.measureTextWidth(node.initial)/2,c.y+pens.initialLine,pens.initial,pens.paint)
    }
    if(pulse>.01f) drawArc(look.blue,Math.toDegrees(turn.toDouble()).toFloat(),260f,false,c-Offset(29f,29f),Size(58f,58f),pulse,Stroke(2.5f,cap=StrokeCap.Round))
}
