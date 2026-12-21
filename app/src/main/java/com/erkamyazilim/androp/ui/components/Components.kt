package com.erkamyazilim.androp

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

@Composable fun t(id:Int)=stringResource(id)
@Composable fun DamlaLogo(size:Int=40) {
    Icon(painterResource(R.drawable.drop),null,Modifier.size(size.dp),tint=blue)
}
@Composable fun Heading(text:String,size:Int=28) {
    Text(text,style=title.copy(fontSize=size.sp),textAlign=TextAlign.Center)
}
@Composable fun Caption(text:String,color:Color=muted) {
    Text(text,color=color,fontSize=13.sp)
}
@Composable fun CamKart(click:(()->Unit)?=null,content:@Composable RowScope.()->Unit) {
    val shape=RoundedCornerShape(24.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(glass).border(1.dp,edge,shape)
        .then(if(click!=null) Modifier.clickable(onClick=click) else Modifier).padding(16.dp),
        Arrangement.spacedBy(12.dp),Alignment.CenterVertically,content)
}
@Composable fun AnaButon(text:String,modifier:Modifier=Modifier,primary:Boolean=true,enabled:Boolean=true,icon:Int?=null,click:()->Unit) {
    val shape=RoundedCornerShape(18.dp)
    Button(click,modifier.height(56.dp).then(if(primary && enabled) Modifier.shadow(12.dp,shape,spotColor=blue) else Modifier),
        enabled=enabled,shape=shape,colors=ButtonDefaults.buttonColors(if(primary) blue else soft,if(primary) navy else blue),
        contentPadding=PaddingValues(horizontal=12.dp)) {
        if(icon!=null) {
            Icon(painterResource(icon),null,Modifier.size(21.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text,color=if(!enabled) label else if(primary) navy else blue,fontWeight=FontWeight.SemiBold)
    }
}
@Composable fun Avatar(name:String,color:Int,size:Int=48) {
    Box(Modifier.size(size.dp).background(palette[color.coerceIn(0,5)],CircleShape),contentAlignment=Alignment.Center) {
        Text(name.take(1).uppercase(),style=title.copy(color=navy,fontSize=(size/2).sp))
    }
}
val tabs=listOf(R.string.share,R.string.inbox,R.string.devices,R.string.settings)
val categories=listOf(R.string.apps,R.string.photos,R.string.videos,R.string.files)
@Composable fun MenuCubugu(tab:Int,unread:Boolean,onTab:(Int)->Unit) {
    val icons=listOf(R.drawable.drop,R.drawable.inbox,R.drawable.phones,R.drawable.sliders)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp).background(surface,CircleShape)
        .border(1.dp,edge,CircleShape).padding(6.dp)) {
        val w=maxWidth/4
        val x by animateDpAsState(w*tab,spring(stiffness=250f),label="tab")
        Box(Modifier.offset(x).width(w).height(60.dp).background(soft,CircleShape))
        Row {
            tabs.forEachIndexed { i,id ->
                val c=if(tab==i) blue else muted
                Column(Modifier.width(w).height(60.dp).clip(CircleShape).clickable { onTab(i) },
                    Arrangement.Center,Alignment.CenterHorizontally) {
                    Box {
                        Icon(painterResource(icons[i]),null,Modifier.size(24.dp),tint=c)
                        if(i==1 && unread) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(blue,CircleShape))
                    }
                    Text(t(id),color=c,fontSize=11.sp)
                }
            }
        }
    }
}
@Composable fun cycle(duration:Int):Float {
    val ctx=LocalContext.current
    if(android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f) return 1f
    return rememberInfiniteTransition(label="cycle").animateFloat(0f,1f,
        infiniteRepeatable(tween(duration,easing=LinearEasing)),label="phase").value
}
@Composable fun Radar(peers:List<Peer>,config:Settings,choose:(Peer)->Unit) {
    val angle=cycle(4000)
    val wave=cycle(2800)
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max=332.dp).aspectRatio(1f),contentAlignment=Alignment.Center) {
        val radius=minOf(maxWidth,maxHeight)/2
        Canvas(Modifier.size(radius*2)) {
            val r=size.minDimension/2
            drawCircle(Brush.radialGradient(listOf(soft,Color.Transparent)))
            for(i in 1..4) drawCircle(edge,r*i/4,style=Stroke(1.dp.toPx()))
            drawCircle(blue.copy(alpha=(1-wave)*.4f),r*wave,style=Stroke(2.dp.toPx()))
            val echo=(wave+.5f)%1f
            drawCircle(blue.copy(alpha=(1-echo)*.26f),r*echo,style=Stroke(1.dp.toPx()))
            rotate(angle*360) {
                drawArc(Brush.sweepGradient(listOf(Color.Transparent,soft)), -22f,22f,true)
                drawLine(blue.copy(alpha=.55f),center,Offset(size.width,center.y),1.dp.toPx())
            }
        }
        Box(Modifier.size(76.dp).background(surface,CircleShape).border(1.dp,blue,CircleShape),contentAlignment=Alignment.Center) { DamlaLogo() }
        peers.take(6).forEachIndexed { i,p ->
            key(p.endpoint) {
                val a=-1.0+i*2.4
                val visible=remember { MutableTransitionState(false).apply { targetState=true } }
                AnimatedVisibility(visible,Modifier.offset(radius*(cos(a).toFloat()*.72f),radius*(sin(a).toFloat()*.72f)),
                    enter=scaleIn(tween(480))+fadeIn(tween(400))) {
                    Column(Modifier.width(104.dp).clickable { choose(p) },horizontalAlignment=Alignment.CenterHorizontally) {
                        Box {
                            Avatar(p.name,p.color)
                            if(p.id in config.trusted) Icon(painterResource(R.drawable.shield),null,Modifier.align(Alignment.BottomEnd).size(20.dp).background(surface,CircleShape),tint=blue)
                        }
                        Text(p.name,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=12.sp)
                        Caption("▂▄▆",blue)
                    }
                }
            }
        }
    }
}
@Composable fun IlerlemeHalkasi(s:State) {
    val done=s.stage==Stage.Done
    val progress by animateFloatAsState(s.progress,tween(400),label="ring")
    val check=remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(done) { if(done) check.animateTo(1f,tween(1400)) }
    Box(Modifier.size(200.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val stroke=Stroke(9.dp.toPx(),cap=StrokeCap.Round)
            drawCircle(edge,style=stroke)
            drawArc(blue,-90f,progress*360,false,style=stroke)
            if(check.value>.55f) {
                val f=(check.value-.55f)/.45f
                val a=center+Offset(-40.dp.toPx(),0f)
                val b=center+Offset(-10.dp.toPx(),28.dp.toPx())
                val c=center+Offset(40.dp.toPx(),-30.dp.toPx())
                drawLine(blue,a,a+(b-a)*min(1f,f*3),stroke.width,StrokeCap.Round)
                if(f>1f/3) drawLine(blue,b,b+(c-b)*((f*3-1)/2),stroke.width,StrokeCap.Round)
            }
        }
        if(done) { if(check.value in 0.16f..0.55f) DamlaLogo(70) }
        else Heading("%"+(progress*100).toInt(),44)
    }
}
