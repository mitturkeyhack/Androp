package com.erkamyazilim.androp

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.*
import kotlin.math.*

/** Ana ekrandaki logonun yeri; açılıştaki logo tam oraya iner. */
var radarSpot by mutableStateOf<Rect?>(null)
/** Titreşim vuruşu: an (sn), süre (ms), güç (0-1). */
class Beat(val at:Float,val ms:Int,val power:Float)
val splashBeats=listOf(Beat(.3f,8,.16f),Beat(.46f,8,.22f),Beat(.6f,9,.3f),Beat(.72f,10,.4f),Beat(.83f,11,.5f),Beat(.98f,26,.95f),Beat(1.3f,12,.4f))
/** Ad damlaya akar, ikinci damla yaklaştıkça vuruşlar sıklaşır, birleşince tok vuruş ve sönen dalga. */
val mergeBeats=buildList {
    repeat(16) { add(Beat(4.3f+it*.1f,6,.12f+.012f*it)) }
    add(Beat(6.05f,20,.55f)); add(Beat(7.1f,14,.4f))
    var x=8.05f; var q=0
    while(x<10.2f) { add(Beat(x,9+q*7/10,min(.85f,.2f+.032f*q))); x+=max(.075f,.3f-.019f*q); q++ }
    add(Beat(10.36f,46,1f)); add(Beat(10.52f,20,.5f)); add(Beat(10.66f,14,.28f)); add(Beat(10.8f,9,.14f)); add(Beat(11.35f,16,.5f))
}
private val lockBeats=listOf(Beat(1.38f,18,.7f),Beat(1.52f,14,.45f),Beat(2.88f,12,.55f),Beat(5.45f,12,.4f),Beat(5.56f,22,.8f))
fun Haptics.cross(beats:List<Beat>,from:Float,to:Float) { beats.forEach { if(it.at>from && it.at<=to) beat(it.ms,it.power) } }

private val deep=Color(0xFF020711); private val sky=Color(0xFF4DA3FF); private val pearl=Color(0xFFF2F7FF); private val mist=Color(0xFFA1B2CA)
private const val LOGO_Y=300f
private const val WORD_Y=402f
private const val OUT=1.72f
const val SPLASH_END=2.45f

private class Kit(val shape:LogoShape,val hand:Stagehand,val word:FloatArray,val logo:FloatArray,val outline:FloatArray,val face:android.graphics.Typeface?) { val grains=Grains() }
private var kit:Kit?=null
@Composable private fun kit():Kit {
    val ctx=LocalContext.current
    return remember { kit ?: run {
        val face=ResourcesCompat.getFont(ctx,R.font.manrope_extrabold); val shape=LogoShape()
        Kit(shape,Stagehand(shape,ResourcesCompat.getFont(ctx,R.font.inter_regular),face),wordGrains("Androp",face)!!,logoGrains(shape,99f,true),logoGrains(shape,110f,false),face).also { kit=it }
    } }
}
private fun DrawScope.stage(draw:DrawScope.()->Unit) {
    val s=min(size.width/360,size.height/800)
    withTransform({ translate((size.width-360*s)/2,(size.height-800*s)/2); scale(s,s,Offset.Zero) },draw)
}
private fun bend(t:Float,a:Float,b:Float)=smooth(t,a,b)

/** Örgü toparlanır, logo ve "Androp" oluşur. [spot] verilirse logo sonunda oraya iner (sahne ölçüsünde). */
private fun DrawScope.splash(k:Kit,t:Float,spot:Offset?,spotSize:Float) {
    dust(t,320f,sky)
    haze(180f,LOGO_Y+20,150f,sky,.34f*exp(-5*abs(t-.98f)))
    if(t<1.6f) k.grains.draw(this,t*1.6f,sky) { i,u,a0,q,o ->
        val a=a0+2.1f*bend(t,0f,1f).pow(2); val r=(104+47*q+12*sin(4*a+t*1.8f+5*q))*(1.16f-.1f*bend(t,0f,.5f))
        val x=180+cos(a)*r*1.22f; val y=304+sin(a)*r*.64f+9*sin(a*3+q*5+t)
        val part=i%3==0; val g=if(part) bend(t,.18f+q*.22f,.84f+q*.12f) else bend(t,.42f+u*.42f,1.02f+u*.34f)
        val to=if(part) k.logo else k.word; val ty=if(part) LOGO_Y else WORD_Y; val arc=sin(PI.toFloat()*g)*34
        o[0]=blend(x,to[i*2],g)+arc*sin(a); o[1]=blend(y,ty+to[i*2+1],g)-arc*cos(a)
        o[3]=bend(t,0f,.22f)*(1-if(part) bend(t,.98f,1.2f) else bend(t,1.3f,1.52f))
    }
    val out=if(spot==null) 0f else bend(t,OUT,2.2f)
    val turn=Math.toDegrees(((springy(t-.98f)-1)*3.4f).toDouble()).toFloat()
    mark(k.shape,blend(180f,spot?.x ?: 180f,out),blend(LOGO_Y,spot?.y ?: LOGO_Y,out),blend(99f,spotSize,out),sky,turn,alpha=bend(t,.94f,1.16f))
    with(k.hand) { brand(WORD_Y,bend(t,1.26f,1.5f)*(1-if(spot==null) 0f else bend(t,1.7f,1.9f))) }
}

/**
 * Her açılışta ana ekranın üstünde oynar; ekran bu sırada altta hazırdır ve cihaz araması başlamıştır.
 * [from] verilirse baştan değil o andan başlar: tanıtım bitince yalnızca ana ekrana geçiş oynar.
 */
@Composable fun Splash(haptics:Haptics,from:Float=0f,end:()->Unit) {
    val ctx=LocalContext.current
    if(remember { android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f }) { LaunchedEffect(Unit) { end() }; return }
    val k=kit(); var t by remember { mutableFloatStateOf(from) }
    LaunchedEffect(Unit) {
        var last=withFrameNanos { it }
        while(t<SPLASH_END) {
            val now=withFrameNanos { it }; val was=t
            // Soğuk açılışta kare atlansa da animasyon sıçramaz.
            t+=((now-last)/1e9f).coerceIn(0f,.034f); last=now
            haptics.cross(splashBeats,was,t)
        }
        end()
    }
    val hole=remember { Path() }
    Canvas(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { if(t<OUT) t=OUT } }.semantics { contentDescription="Androp" }) {
        val s=min(size.width/360,size.height/800); val ox=(size.width-360*s)/2; val oy=(size.height-800*s)/2
        val box=radarSpot; val at=box?.center ?: Offset(size.width/2,oy+328*s)
        val open=smooth(t,1.8f,SPLASH_END)
        hole.reset(); hole.addOval(Rect(at,open*hypot(size.width,size.height)))
        clipPath(hole,ClipOp.Difference) { drawRect(deep); stage { splash(k,t,Offset((at.x-ox)/s,(at.y-oy)/s),(box?.width ?: (74*s))/74*36/s) } }
        if(open>0 && open<1) drawCircle(Color(0xFF85D5FF),open*hypot(size.width,size.height),at,(1-open)*.8f,Stroke(3*s))
    }
}

/** İlk açılış: aynı toparlanma, üç sahne, ad ve renk, izin. Düğme yok; dokununca ya da kaydırınca ilerler. */
@Composable fun Intro(haptics:Haptics,first:String,tone:Int,replay:Boolean,save:(String,Int)->Unit,done:()->Unit) {
    val k=kit(); val ctx=LocalContext.current; val focus=LocalFocusManager.current
    val still=remember { android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f }
    // 0 toparlanma, 1 sahneler, 2 ad, 3 hazır
    // Telefon döndürülünce kaldığı yerden sürer.
    var stage by rememberSaveable { mutableIntStateOf(if(still) 1 else 0) }
    var dest by rememberSaveable { mutableIntStateOf(0) }
    var t by remember { mutableFloatStateOf(when(stage) { 0->0f; 1->2f; 2->1f; else->12f }) }
    var clock by remember { mutableFloatStateOf(0f) }
    var page by remember { mutableFloatStateOf(dest.toFloat()) }
    var from by remember { mutableFloatStateOf(0f) }
    var move by remember { mutableFloatStateOf(1f) }
    var local by remember { mutableFloatStateOf(0f) }
    var name by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableIntStateOf(tone.coerceIn(0,5)) }
    var old by remember { mutableStateOf<FloatArray?>(null) }
    var letters by remember { mutableStateOf<FloatArray?>(null) }
    var written by remember { mutableFloatStateOf(0f) }
    val tones=palette
    LaunchedEffect(name) { val next=withContext(Dispatchers.Default) { wordGrains(name.trim(),k.face,57f) }; if(next!=null || letters!=null) { old=letters; letters=next; written=0f } }
    fun page(n:Int) { if(n in 0..2 && n!=dest) { haptics.beat(10,.38f); from=page; dest=n; move=0f } }
    fun naming() { haptics.beat(10,.38f); stage=2; t=if(still) 1f else 0f }
    fun forward() {
        when(stage) {
            0 -> if(t<1.7f) t=1.7f
            1 -> if(dest<2) page(dest+1) else naming()
            2 -> if(t<4.2f) { focus.clearFocus(); save(name.trim(),color); haptics.beat(12,.5f); if(letters==null) { t=if(still) 12f else 6f } else t=if(still) 12f else 4.15f; stage=3 }
            else -> if(t>10.5f) done()
        }
    }
    fun back() { when { stage==1 && dest>0 -> page(dest-1); stage>=2 -> { stage=1; t=2f; page=2f; dest=2; move=1f; focus.clearFocus() }; replay -> done() } }
    BackHandler(stage>=2 || stage==1 && dest>0 || replay) { back() }
    LaunchedEffect(Unit) {
        var last=withFrameNanos { it }
        while(true) {
            val now=withFrameNanos { it }; val dt=((now-last)/1e9f).coerceIn(0f,.05f); last=now
            if(still) { if(move<1f) { move=1f; page=dest.toFloat() }; local=if(page>1.5f) 5.9f else 0f; written=9f; delay(60); continue }
            val was=t; clock+=dt; t+=dt; written+=dt
            when(stage) {
                0 -> { haptics.cross(splashBeats,was,t); if(t>1.75f) { stage=1; t=0f } }
                1 -> {
                    if(move<1f) { move=min(1f,move+dt/.7f); page=if(move==1f) dest.toFloat() else blend(from,dest.toFloat(),smooth(move,0f,1f)) }
                    if(page>1.5f) { val w=local; local+=dt; if(local<LOCK_LOOP) haptics.cross(lockBeats,w,local) } else local=0f
                }
                2 -> t=min(t,4.1f)
                else -> { haptics.cross(mergeBeats,was,t); t=min(t,60f) }
            }
        }
    }
    // Pencere klavyeyle birlikte kaymasın; yerleşimi ekran kendisi ayarlar.
    DisposableEffect(Unit) {
        val window=(ctx as? android.app.Activity)?.window; val was=window?.attributes?.softInputMode ?: 0
        @Suppress("DEPRECATION") window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window?.setSoftInputMode(was) }
    }
    val hue by animateColorAsState(tones[color],tween(350),label="ton")
    Box(Modifier.fillMaxSize().background(deep)
        .pointerInput(Unit) { detectTapGestures { forward() } }
        .pointerInput(Unit) { var sum=0f; detectHorizontalDragGestures(onDragStart={ sum=0f },onDragEnd={ if(sum< -60) { if(stage==1 && dest<2) page(dest+1) else forward() } else if(sum>60) back() }) { c,d -> c.consume(); sum+=d } }
        .semantics { onClick(L("Devam","Continue")) { forward(); true } },contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { stage {
            when(stage) {
                0 -> splash(k,t,null,0f)
                1 -> scenes(k,clock,page,t/1.1f,local)
                else -> person(k,t,hue,clock,old,letters,written,stage==3)
            }
        } }
        // Yazılar sahneyle aynı ölçüde: 360×800.
        BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            val s=min(maxWidth.value/360,maxHeight.value/800)
            val dens=LocalDensity.current; val tall=with(dens) { maxHeight.toPx() }; val ime=WindowInsets.ime.getBottom(dens)
            var form by remember { mutableIntStateOf(0) }
            Box(Modifier.size((360*s).dp,(800*s).dp)) {
                if(stage>0) Row(Modifier.padding(start=(22*s).dp,top=(62*s).dp),Arrangement.spacedBy(6.dp)) {
                    val p=when(stage) { 1->page+1; 2->3.12f; else->3+smooth(t,4.2f,10.5f) }
                    repeat(4) { i -> Box(Modifier.size(26.dp,4.dp).background(Color(0x1FFFFFFF),CircleShape)) { Box(Modifier.fillMaxHeight().fillMaxWidth((p-i).coerceIn(0f,1f)).background(sky,CircleShape)) } }
                }
                if(stage==1) Box(Modifier.align(Alignment.TopEnd).padding(end=(20*s).dp,top=(46*s).dp).height(36.dp).clip(CircleShape).background(Color(0x148FC4FF)).clickable { if(replay) done() else naming() }.padding(horizontal=16.dp),contentAlignment=Alignment.Center) {
                    Text(if(replay) L("Kapat","Close") else L("Atla","Skip"),color=Color(0xFFC9DAF0),fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                }
                if(stage==1 || stage==3 && t>10.5f) {
                    val j=page.roundToInt().coerceIn(0,2)
                    val (big,small)=if(stage==3) (if(name.isBlank()) L("Hazırsın.","You're all set.") else L("Hazırsın, ${name.trim()}.","You're all set, ${name.trim()}.")) to
                        (if(replay) "" else L("Yakındaki telefonları bulmak için bir izin gerekiyor. Dosyaların hiçbir sunucuya gitmez.","Androp needs permission to find phones nearby. Your files never touch a server."))
                    else when(j) {
                        0 -> L("Yaklaştır, gönder.","Get close. Send.") to L("Fotoğraf, video, uygulama. İnternet harcamadan.","Photos, videos, apps. No data used.")
                        1 -> L("iPhone'a ve bilgisayara da.","To iPhone and computers, too.") to L("Karşı tarafa bir şey kurmadan, tarayıcıdan.","Straight from the browser. Nothing to install.")
                        else -> L("Uygulama kapalıyken de görün.","Reachable even when closed.") to L("Güvendiğin kişilerin isteği bildirime gelir, oradan kabul edersin.","Requests from people you trust arrive as a notification.")
                    }
                    val alpha=if(stage==3) smooth(t,10.5f,11.1f) else (1-2.4f*abs(j-page)).coerceIn(0f,1f)*smooth(t,.35f,.8f)
                    Column(Modifier.align(Alignment.TopCenter).padding(top=(518*s).dp).padding(horizontal=(20*s).dp).graphicsLayer { this.alpha=alpha },Arrangement.spacedBy(9.dp),Alignment.CenterHorizontally) {
                        Text(big,style=title.copy(fontSize=27.sp,color=pearl,textAlign=TextAlign.Center,lineHeight=32.sp))
                        if(small.isNotEmpty()) Text(small,color=mist,fontSize=15.sp,lineHeight=21.sp,textAlign=TextAlign.Center)
                    }
                }
                if(stage==2) Column(Modifier.align(Alignment.TopCenter)
                    // Klavye açılınca ezilmeden yukarı kayar; örülen ad üstte görünmeye devam eder.
                    .offset { val top=(438*s).dp.roundToPx(); val floor=(tall-ime-16.dp.toPx()-(tall-800*s.dp.toPx())/2).toInt(); IntOffset(0,if(ime>0) min(top,max((268*s).dp.roundToPx(),floor-form)) else top) }
                    .onSizeChanged { form=it.height }.padding(horizontal=(20*s).dp).graphicsLayer { alpha=smooth(t,.15f,.55f) },horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(L("Sana ne diyelim?","What should we call you?"),style=title.copy(fontSize=25.sp,color=pearl,textAlign=TextAlign.Center))
                    Spacer(Modifier.height(16.dp))
                    BasicTextField(name,{ next -> val clean=next.replace("|","").replace("\n","").take(24); if(clean!=name) { haptics.beat(8,.28f); name=clean } },Modifier.fillMaxWidth().semantics { contentDescription=L("Adın","Your name") },
                        singleLine=true,textStyle=TextStyle(color=pearl,fontSize=19.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center,fontFamily=inter),cursorBrush=SolidColor(hue),
                        keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Words,imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={ forward() })) { field ->
                        Box(Modifier.fillMaxWidth().height(58.dp).background(Brush.verticalGradient(listOf(Color(0xFF16263F),Color(0xFF0B1628))),RoundedCornerShape(29.dp)).padding(horizontal=22.dp),contentAlignment=Alignment.Center) {
                            if(name.isEmpty()) Text(first,color=Color(0xFF6C82A0),fontSize=19.sp,maxLines=1)
                            field()
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row { tones.forEachIndexed { i,c ->
                        val on=i==color; val grow by animateFloatAsState(if(on) 1.26f else 1f,spring(.45f,420f),label="damla")
                        Canvas(Modifier.size(48.dp).graphicsLayer { scaleX=grow; scaleY=grow }.clip(CircleShape).clickable { haptics.beat(12,.5f); color=i }.semantics { contentDescription=L("Renk","Color")+" ${i+1}"; selected=on }) {
                            val u=size.minDimension/62; withTransform({ translate(center.x,center.y); scale(u,u,Offset.Zero); translate(-20f,-20f) }) { drawPath(k.shape.drop,c,if(on) 1f else .32f); drawPath(k.shape.drop,c,1f,Stroke(2.4f)) }
                        }
                    } }
                }
                // Düğme yerine yavaşça parlayan bir ipucu.
                val hint=when { stage==1 && t>.8f -> if(dest<2) L("Kaydır","Swipe") else L("Devam","Continue"); stage==2 -> L("Hazır olunca dokun","Tap when ready"); stage==3 && t>11f -> if(replay) L("Kapatmak için dokun","Tap to close") else L("Başlamak için damlana dokun","Tap your drop to start"); else -> "" }
                if(hint.isNotEmpty() && ime==0) {
                    val beat=cycle(2600); val push=cycle(1700)
                    Row(Modifier.align(Alignment.BottomCenter).padding(bottom=(34*s).dp).heightIn(min=48.dp).clip(CircleShape).clickable { forward() }.padding(horizontal=20.dp).graphicsLayer { alpha=.81f+.19f*cos(beat.value*TURN) },Arrangement.spacedBy(9.dp),Alignment.CenterVertically) {
                        Text(hint,color=Color(0xFFCFE3FA),fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                        if(stage<3) Canvas(Modifier.size(20.dp).graphicsLayer { translationX=3.dp.toPx()*(1-cos(push.value*TURN)) }) {
                            val u=size.width/24; val pen=Stroke(2*u,cap=StrokeCap.Round,join=StrokeJoin.Round)
                            drawPath(Path().apply { moveTo(5*u,12*u); lineTo(19*u,12*u); moveTo(13*u,6*u); lineTo(19*u,12*u); lineTo(13*u,18*u) },sky,style=pen)
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.scenes(k:Kit,t:Float,page:Float,born:Float,local:Float) {
    dust(t,307f,sky)
    val v=smooth(page,0f,1f); val w=smooth(page,1f,2f)
    k.grains.draw(this,t,sky) { i,u,a,q,o ->
        val r=104+47*q+12*sin(4*a+t*1.8f+5*q); val x=cos(a); val y=sin(a)
        o[0]=180+x*blend(blend(r*1.22f,r,v),r*1.16f,w); o[1]=304+y*blend(blend(r*.64f,r,v),r*1.05f,w)+9*sin(a*3+q*5+t); o[3]=.84f
        if(born<1.3f) { val g=smooth(born,u*.3f,.7f+u*.3f); val part=i%3==0; val f=if(part) k.logo else k.word; o[0]=blend(f[i*2],o[0],g); o[1]=blend((if(part) LOGO_Y else WORD_Y)+f[i*2+1],o[1],g) }
    }
    val show=smooth(born,.45f,1f)
    for(j in 0..2) { val d=j-page; if(abs(d)<1) withTransform({ translate(d*380,0f) }) { with(k.hand) { scene(j,t,local,(1-abs(d))*show,blend(26f,0f,show)) } } }
}

private fun DrawScope.person(k:Kit,t:Float,color:Color,clock:Float,old:FloatArray?,now:FloatArray?,written:Float,going:Boolean) {
    val join=smooth(t,8f,10.65f); val angle=join*4.8f
    val dx=84*cos(angle)*(1-join); val dy=67*sin(angle)*(1-join)
    val split=smooth(t,6.7f,8f); val x=180-dx*split; val y=245-dy*split+50*split
    dust(clock,y,color)
    k.grains.draw(this,clock,color) { i,u,a,q,o ->
        val r=98+50*q+12*sin(a*4+5*q+clock*2); val rx=180+r*cos(a); val ry=230+r*.8f*sin(a)
        if(i%5==0) { o[0]=rx; o[1]=blend(230f,295f,split)+r*sin(a)*.86f; o[3]=.65f*smooth(t+(if(going) 9f else 0f),0f,.5f); return@draw }
        val g=smooth(written,u*.35f,.55f+u*.35f)
        val ax=old?.get(i*2) ?: rx; val ay=old?.let { 230+it[i*2+1] } ?: ry
        val bx=now?.get(i*2) ?: rx; val by=now?.let { 230+it[i*2+1] } ?: ry
        val m=smooth(t,4.15f+u*.5f,6+u*.5f)
        o[0]=blend(blend(ax,bx,g),x+k.outline[i*2]-180,m); o[1]=blend(blend(ay,by,g),y+k.outline[i*2+1],m); o[3]=1-smooth(t,6f,6.7f)
    }
    val drops=smooth(t,5.95f,6.7f)*(1-smooth(t,10.1f,10.7f))
    glassDrop(k.shape,x,y,105-23*split,color,drops)
    if(split>0) glassDrop(k.shape,180+dx,295+dy,78*split,sky,drops)
    haze(180f,295f,155f,color,.6f*exp(-abs(t-10.38f)*3))
    // Birleşince iki halka dışarı yayılır.
    for(j in 0..1) { val f=((t-10.4f-j*.22f)/1.3f).coerceIn(0f,1f); if(f>0 && f<1) drawCircle(color,60+190*f,Offset(180f,295f),(1-f)*.45f,Stroke(1.6f)) }
    mark(k.shape,180f,295f,110f,color,Math.toDegrees(((springy(t-10.24f)-1)*4f).toDouble()).toFloat(),alpha=smooth(t,10f,10.7f))
}
