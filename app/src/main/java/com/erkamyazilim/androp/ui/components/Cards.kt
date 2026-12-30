package com.erkamyazilim.androp

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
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
    Text(text,Modifier.semantics { heading() },maxLines=if(LocalDensity.current.fontScale>1.2f) 4 else 2,overflow=TextOverflow.Ellipsis,style=title.copy(fontSize=size.sp),textAlign=TextAlign.Center)
}
/** Açıklamalar yarıda kesilmez; yalnızca uzayabilen adlarda [lines] verilir. */
@Composable fun Caption(text:String,color:Color=muted,lines:Int=8) {
    Text(text,maxLines=lines,overflow=TextOverflow.Ellipsis,color=color,fontSize=13.sp)
}
/** [choice]: dokununca seçilen kart; ekran okuyucu seçili olup olmadığını söyler. */
@Composable fun CamKart(click:(()->Unit)?=null,selected:Boolean=false,index:Int=0,choice:Boolean=false,content:@Composable RowScope.()->Unit) {
    val shape=RoundedCornerShape(24.dp)
    Row(Modifier.fillMaxWidth().rise(index).clip(shape).background(if(selected) soft else glass).border(1.dp,edge,shape)
        .then(if(choice) Modifier.semantics { this.selected=selected } else Modifier).then(if(click!=null) Modifier.premiumClick(onClick=click) else Modifier).heightIn(min=64.dp).padding(14.dp),
        Arrangement.spacedBy(12.dp),Alignment.CenterVertically,content)
}
@Composable fun Avatar(name:String,color:Int,size:Int=48) {
    Box(Modifier.size(size.dp).background(palette[color.coerceIn(0,5)],CircleShape),contentAlignment=Alignment.Center) {
        Text(name.take(1).uppercase(),style=title.copy(color=navy,fontSize=(size/2).sp))
    }
}

@Composable fun Modifier.rise(index:Int=0):Modifier {
    val entry=remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { entry.animateTo(1f,tween(240,index.coerceIn(0,4)*20,CubicBezierEasing(.2f,.8f,.2f,1f))) }
    return graphicsLayer { alpha=entry.value; translationY=(1-entry.value)*12.dp.toPx() }
}
@Composable fun Line(value:String,m:Modifier=Modifier,size:Int=14,color:Color=ink) {
    Text(value,m,color,fontSize=size.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
}
@Composable fun Label(value:String) {
    Text(value,Modifier.fillMaxWidth().semantics { heading() },label,11.sp,fontWeight=FontWeight.SemiBold,letterSpacing=1.4.sp)
}
@Composable fun Pill(value:String,active:Boolean=true) {
    Line(value,Modifier.background(if(active) soft else glass,CircleShape).padding(8.dp,4.dp),11,if(active) blue else muted)
}
@Composable fun Group(content:@Composable ColumnScope.()->Unit) {
    val shape=RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(glass).border(1.dp,edge,shape).padding(horizontal=14.dp),content=content)
}
/**
 * [Group] ile aynı görünen kartın satırları; yalnızca ekranda olanlar çizilir. Yüzlerce dosyada tek parça kart ekranı dondurur.
 * [gap] kartın altındaki boşluktur.
 */
fun LazyListScope.groupRows(count:Int,gap:Dp,row:@Composable ColumnScope.(Int)->Unit) = items(count,contentType={ "satır" }) { i ->
    val first=i==0; val last=i==count-1; val line=edge
    val top=if(first) 24.dp else 0.dp; val bottom=if(last) 24.dp else 0.dp
    Column(Modifier.fillMaxWidth().padding(bottom=if(last) gap else 0.dp).clip(RoundedCornerShape(top,top,bottom,bottom)).background(glass).drawWithContent {
        drawContent()
        // Tam kartın çerçevesi; bu satıra düşen bölümü görünür.
        val w=1.dp.toPx(); val r=24.dp.toPx(); val from=if(first) w/2 else -2*r; val to=if(last) size.height-w/2 else size.height+2*r
        drawRoundRect(line,Offset(w/2,from),Size(size.width-w,to-from),CornerRadius(r-w/2),style=Stroke(w))
    }.padding(horizontal=14.dp)) { row(i) }
}
/** Solda yazı, sağda seçici. Büyük yazıda yan yana sığmaz; seçici yazının altına iner. */
@Composable fun RowScope.Sided(text:@Composable (Modifier)->Unit,control:@Composable ()->Unit) {
    if(LocalDensity.current.fontScale<=1.3f) { text(Modifier.weight(1f)); control() }
    else Column(Modifier.weight(1f),Arrangement.spacedBy(8.dp)) { text(Modifier.fillMaxWidth()); control() }
}
/** Listenin satır dışındaki parçaları. */
fun LazyListScope.part(gap:Dp,content:@Composable BoxScope.()->Unit) = item { Box(Modifier.fillMaxWidth().padding(bottom=gap),Alignment.TopCenter,content=content) }
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Entry(index:Int=0,click:(()->Unit)?=null,longPress:(()->Unit)?=null,on:Boolean?=null,content:@Composable RowScope.()->Unit) {
    if(index>0) HorizontalDivider(color=edge)
    val h=feedback()
    Row(Modifier.fillMaxWidth().then(if(on!=null) Modifier.semantics { selected=on } else Modifier).then(if(longPress!=null && click!=null) Modifier.combinedClickable(onLongClickLabel=L("Seç","Select"),onClick={ h.play("select"); click() },onLongClick={ h.play("select"); longPress() }) else if(click!=null) Modifier.premiumClick(onClick=click) else Modifier).heightIn(min=56.dp).padding(vertical=10.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically,content)
}
