package com.erkamyazilim.androp

import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.util.Locale
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle

fun L(tr:String,en:String)=if(Locale.getDefault().language=="tr") tr else en
val win=System.getProperty("os.name").startsWith("Windows")
val inter=FontFamily(androidx.compose.ui.text.platform.Font("inter_regular.ttf"),
    androidx.compose.ui.text.platform.Font("inter_semibold.ttf",FontWeight.SemiBold))
val baslik=FontFamily(androidx.compose.ui.text.platform.Font("manrope_extrabold.ttf"))
fun boy(n:Long)=when {
    n<1024 -> "$n B"
    n<1048576 -> "${n/1024} KB"
    else -> java.text.DecimalFormat("0.#").format(n/1048576.0)+" MB"
}
@Composable fun Y(s:String,n:Int=14,c:Color=LocalRenk.current.yazi,m:Modifier=Modifier,kalin:Boolean=true,satir:Int=1){
    Text(s,m,letterSpacing=if(n>=24)(-0.02).em else 0.sp,color=c,fontSize=n.sp,fontFamily=if(n>=24) baslik else inter,
        fontWeight=if(kalin) FontWeight.SemiBold else FontWeight.Normal,maxLines=satir,overflow=TextOverflow.Ellipsis)
}
fun Modifier.kart(r:Renkler,renk:Color=r.cam,k:Int=22)=clip(RoundedCornerShape(k.dp)).background(renk,RoundedCornerShape(k.dp)).border(1.dp,r.kenar,RoundedCornerShape(k.dp))
@Composable fun Tus(s:String,m:Modifier=Modifier,on:Boolean=false,ikon:String="",tik:()->Unit){
    val r=LocalRenk.current
    val c=if(on) Color(0xff041326) else r.yazi
    Row(m.height(48.dp).kart(r,if(on) r.mavi else r.cam,18).tikla(tik).padding(horizontal=12.dp),
        Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),Alignment.CenterVertically){
        if(ikon!="") Simge(ikon,20.dp,c)
        Y(s,15,c)
    }
}

val sure get()=if(sakinCizim) 0 else 180
fun Modifier.tikla(f:()->Unit)=composed {
    val kaynak=remember { MutableInteractionSource() }
    val ust by kaynak.collectIsHoveredAsState()
    val odak by kaynak.collectIsFocusedAsState()
    val bas by kaynak.collectIsPressedAsState()
    val ton by animateFloatAsState(when { bas->.23f; odak->.18f; ust->.1f; else->0f },tween(sure))
    background(LocalRenk.current.mavi.copy(alpha=ton)).clickable(kaynak,null,onClick=f)
}
@Composable fun Salter(v:Boolean,f:(Boolean)->Unit){
    val r=LocalRenk.current
    val x by animateDpAsState(if(v)23.dp else 3.dp,tween(sure))
    Box(Modifier.size(46.dp,26.dp).kart(r,if(v)r.mavi else r.kenar).tikla { f(!v) }){
        Box(Modifier.offset(x,3.dp).size(20.dp).background(if(v)Color(0xff04101f) else r.soluk,RoundedCornerShape(50)))
    }
}
@Composable fun Secenek(ad:List<String>,i:Int,m:Modifier,f:(Int)->Unit){
    val r=LocalRenk.current
    BoxWithConstraints(m.height(42.dp).kart(r).padding(4.dp)){
        val w=maxWidth/ad.size
        val x by animateDpAsState(w*i,tween(sure))
        Box(Modifier.offset(x).width(w).fillMaxHeight().background(r.secili,RoundedCornerShape(20.dp)))
        Row {
            ad.forEachIndexed { j,t->
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).tikla { f(j) },Alignment.Center){
                    Y(t,13,if(i==j)r.mavi else r.soluk)
                }
            }
        }
    }
}
@Composable fun Alan(v:String,m:Modifier,ipucu:String="",tek:Boolean=true,f:(String)->Unit){
    val r=LocalRenk.current
    val kaynak=remember { MutableInteractionSource() }
    val odak by kaynak.collectIsFocusedAsState()
    BasicTextField(v,f,m.border(1.dp,if(odak)r.mavi else Color.Transparent,RoundedCornerShape(22.dp)).padding(8.dp),
        singleLine=tek,interactionSource=kaynak,cursorBrush=SolidColor(r.mavi),
        textStyle=TextStyle(color=r.yazi,fontFamily=inter,fontSize=15.sp,letterSpacing=0.sp),
        decorationBox={ alan->Box { if(v.isEmpty())Y(ipucu,14,r.soluk); alan() } })
}
