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
    Text(text,maxLines=2,overflow=TextOverflow.Ellipsis,style=title.copy(fontSize=size.sp),textAlign=TextAlign.Center)
}
@Composable fun Caption(text:String,color:Color=muted) {
    Text(text,maxLines=2,overflow=TextOverflow.Ellipsis,color=color,fontSize=13.sp)
}
@Composable fun CamKart(click:(()->Unit)?=null,selected:Boolean=false,index:Int=0,content:@Composable RowScope.()->Unit) {
    val shape=RoundedCornerShape(24.dp)
    Row(Modifier.fillMaxWidth().rise(index).clip(shape).background(if(selected) soft else glass).border(1.dp,edge,shape)
        .then(if(click!=null) Modifier.premiumClick(onClick=click) else Modifier).heightIn(min=64.dp).padding(14.dp),
        Arrangement.spacedBy(12.dp),Alignment.CenterVertically,content)
}
@Composable fun Avatar(name:String,color:Int,size:Int=48) {
    Box(Modifier.size(size.dp).background(palette[color.coerceIn(0,5)],CircleShape),contentAlignment=Alignment.Center) {
        Text(name.take(1).uppercase(),style=title.copy(color=navy,fontSize=(size/2).sp))
    }
}

@Composable fun Modifier.rise(index:Int=0):Modifier {
    val entry=remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { entry.animateTo(1f,tween(550,index.coerceIn(0,6)*80,CubicBezierEasing(.2f,.8f,.2f,1f))) }
    return graphicsLayer { alpha=entry.value; translationY=(1-entry.value)*12.dp.toPx() }
}
@Composable fun Line(value:String,m:Modifier=Modifier,size:Int=14,color:Color=ink) {
    Text(value,m,color,fontSize=size.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
}
@Composable fun Label(value:String) {
    Text(value,Modifier.fillMaxWidth(),label,11.sp,fontWeight=FontWeight.SemiBold,letterSpacing=1.4.sp)
}
@Composable fun Pill(value:String,active:Boolean=true) {
    Line(value,Modifier.background(if(active) soft else glass,CircleShape).padding(8.dp,4.dp),11,if(active) blue else muted)
}
@Composable fun Group(content:@Composable ColumnScope.()->Unit) {
    val shape=RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().rise(2).clip(shape).background(glass).border(1.dp,edge,shape).padding(horizontal=14.dp),content=content)
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Entry(index:Int=0,click:(()->Unit)?=null,longPress:(()->Unit)?=null,content:@Composable RowScope.()->Unit) {
    if(index>0) HorizontalDivider(color=edge)
    val h=feedback()
    Row(Modifier.fillMaxWidth().rise(index).then(if(longPress!=null && click!=null) Modifier.combinedClickable(onClick={ h.play("select"); click() },onLongClick={ h.play("select"); longPress() }) else if(click!=null) Modifier.premiumClick(onClick=click) else Modifier).heightIn(min=56.dp).padding(vertical=10.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically,content)
}
