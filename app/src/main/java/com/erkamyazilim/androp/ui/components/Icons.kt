package com.erkamyazilim.androp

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



@Composable fun Symbol(id:Int,size:Int=20,color:Color=blue,m:Modifier=Modifier,description:String?=null) {
    Icon(painterResource(id),description,m.size(size.dp),color)
}
@Composable fun EkranBasligi(text:String,logo:Boolean=false,action:Int?=null,description:String?=null,click:()->Unit={}) {
    Row(Modifier.fillMaxWidth().heightIn(min=44.dp),Arrangement.spacedBy(8.dp),Alignment.CenterVertically) {
        if(logo) DamlaLogo(34)
        Text(text,Modifier.weight(1f).semantics { heading() },style=title.copy(fontSize=if(text.length>16) 23.sp else 26.sp),maxLines=2,overflow=TextOverflow.Ellipsis)
        if(action!=null) Box(Modifier.size(44.dp).clip(CircleShape).background(glass).border(1.dp,edge,CircleShape).premiumClick(onClick=click),contentAlignment=Alignment.Center) {
            Symbol(action,22,ink,description=description)
        }
    }
}
@Composable fun DeviceIcon(peer:Peer?=null,size:Int=48,trusted:Boolean=false,ring:Color=blue) {
    val blue=blue
    Box(Modifier.size(size.dp).drawBehind {
        drawCircle(ring,radius=this.size.width/2+3.dp.toPx(),style=Stroke(1.5.dp.toPx()))
    }.background(soft,CircleShape),contentAlignment=Alignment.Center) {
        if(peer==null) Symbol(R.drawable.phone,size/2) else if(peer.sort=="pc") Symbol(R.drawable.laptop,size/2) else Avatar(peer.name,peer.color,size)
        if(trusted) Symbol(R.drawable.shield,12,navy,Modifier.align(Alignment.BottomEnd).background(blue,CircleShape).padding(2.dp))
    }
}
@Composable fun Choice(on:Boolean) {
    Box(Modifier.size(24.dp).background(if(on) blue else surface,CircleShape).border(1.dp,if(on) blue else muted,CircleShape),contentAlignment=Alignment.Center) {
        if(on) Symbol(R.drawable.tick,16,navy)
    }
}
val kindIcons=listOf(R.drawable.qr,R.drawable.photo,R.drawable.video,R.drawable.doc)
