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

fun L(tr:String,en:String)=if(Locale.getDefault().language=="tr") tr else en
val win=System.getProperty("os.name").startsWith("Windows")
val inter=FontFamily(androidx.compose.ui.text.platform.Font("inter_regular.ttf"),
    androidx.compose.ui.text.platform.Font("inter_semibold.ttf",FontWeight.SemiBold))
val baslik=FontFamily(androidx.compose.ui.text.platform.Font("manrope_extrabold.ttf"))
fun boy(n:Long)=when {
    n<1024 -> "$n B"
    n<1048576 -> "${n/1024} KB"
    else -> "%.1f MB".format(n/1048576.0)
}
@Composable fun Y(s:String,n:Int=14,c:Color=LocalRenk.current.yazi,m:Modifier=Modifier,kalin:Boolean=true,satir:Int=1){
    Text(s,m,color=c,fontSize=n.sp,fontFamily=if(n>=24) baslik else inter,
        fontWeight=if(kalin) FontWeight.SemiBold else FontWeight.Normal,maxLines=satir,overflow=TextOverflow.Ellipsis)
}
fun Modifier.kart(r:Renkler,renk:Color=r.cam,k:Int=22)=background(renk,RoundedCornerShape(k.dp)).border(1.dp,r.kenar,RoundedCornerShape(k.dp))
@Composable fun Tus(s:String,m:Modifier=Modifier,on:Boolean=false,ikon:String="",tik:()->Unit){
    val r=LocalRenk.current
    val c=if(on) Color(0xff041326) else r.yazi
    Row(m.height(48.dp).kart(r,if(on) r.mavi else r.cam,18).clickable(onClick=tik).padding(horizontal=12.dp),
        Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),Alignment.CenterVertically){
        if(ikon!="") Simge(ikon,20.dp,c)
        Y(s,15,c)
    }
}
