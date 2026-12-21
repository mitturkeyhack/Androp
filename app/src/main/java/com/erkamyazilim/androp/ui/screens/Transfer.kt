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


@Composable fun Progress(s:State,repo:TransferRepository,tab:(Int)->Unit) {
    val p=s.peer ?: return
    key(s.stage) {
        when(s.stage) {
            Stage.Done -> Done(s,p,repo,tab)
            Stage.Lost -> Lost(s,p,repo)
            else -> Page {
                EkranBasligi(t(if(s.stage==Stage.Waiting) R.string.wait_accept else R.string.active),true)
                Connection(p,s.incoming)
                IlerlemeHalkasi(s)
                Stats(s)
                if(s.hot) Pill("Telefon ısındı, hız düşürüldü")
                if(s.skipped.isNotEmpty()) Caption("Onda zaten olan ${s.skipped.size} dosya atlandı · "+mb(s.skipped.sumOf { it.size })+" tasarruf")
                if(s.stage==Stage.Active) AnaButon(if(s.paused) "Devam et" else "Duraklat",Modifier.fillMaxWidth(),false) { repo.pause() }
                Group {
                    var offset=0L
                    s.items.forEachIndexed { i,row ->
                        val bytes=(s.bytes-offset).coerceIn(0,row.size)
                        offset+=row.size
                        val fraction=bytes.toFloat()/row.size.coerceAtLeast(1)
                        Entry(i) {
                            Avatar(row.name,kinds.indexOf(row.kind),40)
                            Column(Modifier.weight(1f),Arrangement.spacedBy(4.dp)) {
                                Line(row.name)
                                Caption(if(bytes==row.size) mb(bytes) else mb(bytes)+" / "+mb(row.size))
                                LinearProgressIndicator(progress={ fraction },modifier=Modifier.fillMaxWidth().height(4.dp),color=blue,trackColor=edge)
                            }
                            if(bytes==row.size) Symbol(R.drawable.tick) else if(bytes>0) Line("%"+(fraction*100).toInt(),color=blue)
                        }
                    }
                }
                AnaButon("İptal",Modifier.fillMaxWidth(),false) { repo.cancel() }
            }
        }
    }
}
@Composable fun Connection(p:Peer,incoming:Boolean,lost:Boolean=false) {
    val phase=cycle(1600)
    Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        repeat(2) { i ->
            val local=(i==0)!=incoming
            Column(Modifier.weight(1f),Arrangement.spacedBy(10.dp),Alignment.CenterHorizontally) {
                DeviceIcon(if(local) null else p)
                Line(if(local) "Bu cihaz" else p.name,size=13)
            }
            if(i==0) Box(Modifier.weight(1f).padding(bottom=26.dp),contentAlignment=Alignment.Center) {
        val blue=blue
                Canvas(Modifier.fillMaxWidth().height(32.dp)) {
                    drawLine(blue,Offset(0f,center.y),Offset(size.width,center.y),1.8.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),5.dp.toPx())))
                    drawCircle(if(lost) Color(0xFFFFB27A) else blue,4.dp.toPx(),Offset(size.width*if(lost) .8f else phase,center.y))
                }
                if(lost) Symbol(R.drawable.warn,24,Color(0xFFFFB27A),Modifier.background(night).padding(6.dp))
            }
        }
    }
}
@Composable fun Stats(s:State) {
    val done=s.stage==Stage.Done
    val speed=if(done) s.total/s.seconds.coerceAtLeast(1) else s.speed.toLong()
    val seconds=if(done) s.seconds else if(speed>0) (s.total-s.bytes).coerceAtLeast(0)/speed else null
    val time=seconds?.let { "$it sn" } ?: "—"
    val rate=mb(speed)+"/s"
    val stats=if(done) listOf("SÜRE" to time,"ORT. HIZ" to rate,"TOPLAM" to mb(s.total))
        else listOf("HIZ" to rate,"KALAN" to time,"AKTARILAN" to mb(s.bytes).removeSuffix(" MB")+"/"+mb(s.total))
    Group {
        Row(Modifier.padding(vertical=16.dp),verticalAlignment=Alignment.CenterVertically) {
            stats.forEachIndexed { i,(name,value) ->
                if(i>0) VerticalDivider(Modifier.height(40.dp),color=edge)
                Column(Modifier.weight(if(i==2) 1.35f else 1f),Arrangement.spacedBy(6.dp),Alignment.CenterHorizontally) {
                    Text(name,color=label,fontSize=11.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.SemiBold)
                    Text(value,fontSize=13.sp,textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}
