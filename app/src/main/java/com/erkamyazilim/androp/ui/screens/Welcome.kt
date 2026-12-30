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

import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings

@Composable fun Welcome(denied:Boolean,start:()->Unit) {
    val feedback=feedback()
    val ctx=LocalContext.current
    Page {
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            repeat(3) { Box(Modifier.height(6.dp).width(if(it==0) 20.dp else 6.dp).background(if(it==0) blue else edge,CircleShape)) }
        }
        val phase=cycle(4800)
        Box(Modifier.height(350.dp).fillMaxWidth().rise(1),contentAlignment=Alignment.Center) {
            val blue=blue
            val soft=soft
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Brush.radialGradient(listOf(soft,Color.Transparent)))
                listOf(79,117,155).forEachIndexed { i,r ->
                    val f=(phase.value+i/3f)%1
                    drawCircle(blue.copy(alpha=.08f+.14f*sin(f*PI).toFloat()),r.dp.toPx()*(.88f+.18f*f),style=Stroke(1.dp.toPx()))
                }
                listOf(-94 to -70,130 to -76,24 to 115).forEach { (x,y) ->
                    val at=center+Offset(x.dp.toPx(),y.dp.toPx())
                    drawLine(blue.copy(alpha=.5f),center,at,1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(8f,8f)))
                }
            }
            listOf(-94 to -70,130 to -76,24 to 115).forEachIndexed { i,(x,y) ->
                val shape=RoundedCornerShape(20.dp)
                Symbol(R.drawable.phone,24,ink,Modifier.offset(x.dp,y.dp).rise(i+2).background(glass,shape).border(1.dp,edge,shape).padding(14.dp))
            }
            Box(Modifier.size(136.dp).background(surface,CircleShape),contentAlignment=Alignment.Center) { DamlaLogo(120) }
        }
        Heading(L("Yakınındaki\ntelefonları bul","Find nearby\nphones"),32)
        Text(t(R.string.explain).substringBefore(L(" Medya"," Media")),color=muted,textAlign=TextAlign.Center)
        Column(Modifier.rise(3),Arrangement.spacedBy(10.dp)) {
            t(R.string.private_info).lines().forEachIndexed { i,line ->
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Symbol(if(i==0) R.drawable.wifi else R.drawable.shield,18)
                    Text(line,fontSize=13.sp)
                }
            }
        }
        if(denied) {
            Caption(t(R.string.denied))
            AnaButon(t(R.string.open_settings),Modifier.fillMaxWidth(),false) {
                ctx.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))
            }
        }
        AnaButon(t(R.string.start),Modifier.fillMaxWidth()) { start() }
        TextButton({ feedback.play("select"); (ctx as? android.app.Activity)?.moveTaskToBack(true) }) { Text(L("Daha sonra","Later"),color=muted) }
    }
}
