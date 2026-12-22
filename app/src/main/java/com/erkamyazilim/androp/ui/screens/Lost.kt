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


@Composable fun Lost(s:State,p:Peer,repo:TransferRepository) {
    val ctx=LocalContext.current
    val fraction=s.safe.toFloat()/s.total.coerceAtLeast(1)
    Page {
        EkranBasligi(L("Aktarım duraklatıldı","Transfer paused"),true)
        Connection(p,s.incoming,lost=true)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp),color=blue,strokeWidth=2.dp)
            Caption(stringResource(R.string.retrying,s.attempt.coerceAtLeast(1)),blue)
        }
        Heading(L("Bağlantı koptu","Connection lost"),32)
        Text(L("Endişelenme, hiçbir şey kaybolmadı. Bağlantı gelince aktarım kaldığı yerden devam edecek.","Your progress is saved. When you reconnect, the transfer will pick up where it left off."),color=muted,textAlign=TextAlign.Center)
        CamKart {
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row {
                    Line(stringResource(R.string.safe,mb(s.safe),mb(s.total)),Modifier.weight(1f))
                    Line("%"+(fraction*100).toInt(),color=blue)
                }
                val blue=blue; val muted=muted
                Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(edge)) {
                    val step=8.dp.toPx()
                    repeat((size.width/step).toInt()+2) { drawLine(muted,Offset(it*step,0f),Offset(it*step-size.height,size.height),2.dp.toPx()) }
                    drawRect(blue,size=Size(size.width*fraction,size.height))
                }
                Caption(L("Kalan ","Remaining · ")+mb(s.total-s.safe))
            }
        }
        listOf(L("Telefonları birbirine yaklaştır","Move the phones closer together"),L("Wi-Fi ve Bluetooth açık kalsın","Keep Wi-Fi and Bluetooth on")).forEachIndexed { i,line ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Symbol(if(i==0) R.drawable.phones else R.drawable.wifi)
                Text(line)
            }
        }
        AnaButon(L("Şimdi tekrar dene","Try again now"),Modifier.fillMaxWidth()) { repo.retry() }
        AnaButon(L("Daha sonra devam et","Resume later"),Modifier.fillMaxWidth(),false) { (ctx as? android.app.Activity)?.moveTaskToBack(true) }
    }
}
