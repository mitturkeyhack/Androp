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

@Composable fun Offer(s:State,repo:TransferRepository,cfg:Settings) {
    var trust by remember { mutableStateOf(false) }
    val p=s.peer ?: return
    Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()),Arrangement.spacedBy(14.dp),Alignment.CenterHorizontally) {
        Avatar(p.name,p.color,60)
        Heading(p.name)
        if(p.id in cfg.trusted) Caption(t(R.string.trusted_one),blue)
        Text(stringResource(R.string.request,s.items.size))
        s.items.forEach { row ->
            CamKart {
                Avatar(row.name,kinds.indexOf(row.kind))
                Column(Modifier.weight(1f)) {
                    Text(row.name)
                    if(row.kind=="app") Caption(t(if(repo.app.version(row.pkg)<0) R.string.install else R.string.upgrade))
                }
                Caption(mb(row.size))
            }
        }
        Text(t(R.string.total)+"  "+mb(s.total))
        Caption(stringResource(R.string.free,freeSpace/1073741824.0))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(trust,{ trust=it }); Text(t(R.string.trust))
        }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            AnaButon(t(R.string.reject),Modifier.weight(1f),false) { repo.cancel() }
            AnaButon(t(R.string.accept),Modifier.weight(1f)) { repo.accept(trust) }
        }
    }
}
@Composable fun Progress(s:State,repo:TransferRepository,tab:(Int)->Unit) {
    val done=s.stage==Stage.Done
    val lost=s.stage==Stage.Lost
    val p=s.peer ?: return
    Page {
        Heading(t(when(s.stage) {
            Stage.Lost->R.string.disconnected
            Stage.Waiting->R.string.wait_accept
            Stage.Done->R.string.done
            else->R.string.active
        }))
        CamKart {
            Text(if(s.incoming) p.name else t(R.string.this_device),Modifier.weight(1f))
            val f=if(done) 1f else cycle(1800)
            Canvas(Modifier.width(64.dp).height(16.dp)) {
                drawLine(blue,Offset(0f,center.y),Offset(size.width,center.y),2.dp.toPx(),
                    pathEffect=if(lost) PathEffect.dashPathEffect(floatArrayOf(10f,10f)) else null)
                if(!lost) drawCircle(blue,4.dp.toPx(),Offset(size.width*f,center.y))
            }
            Text(if(s.incoming) t(R.string.this_device) else p.name,Modifier.weight(1f),textAlign=TextAlign.End)
        }
        if(lost) {
            CircularProgressIndicator()
            Caption(stringResource(R.string.retrying,s.attempt))
            Heading(stringResource(R.string.safe,mb(s.safe),mb(s.total)),20)
            Caption(t(R.string.nearer))
            AnaButon(t(R.string.retry),Modifier.fillMaxWidth()) { repo.retry() }
            AnaButon(t(R.string.later),Modifier.fillMaxWidth(),false) { repo.cancel() }
        } else {
            IlerlemeHalkasi(s)
            val speed=if(done) s.total/s.seconds.coerceAtLeast(1) else s.speed.toLong()
            val seconds=if(done) s.seconds else if(speed>0) (s.total-s.bytes).coerceAtLeast(0)/speed else null
            CamKart {
                Column(Modifier.weight(1f)) { Caption(t(if(done) R.string.avg else R.string.speed)); Text(mb(speed)+"/s") }
                Column(Modifier.weight(1f)) { Caption(t(if(done) R.string.duration else R.string.left)); Text(seconds?.let { stringResource(R.string.seconds,it) } ?: "—") }
                Column(Modifier.weight(1f)) { Caption(t(R.string.total)); Text((if(done) "" else mb(s.bytes)+" / ")+mb(s.total)) }
            }
            if(done) {
                AnaButon(t(R.string.new_transfer),Modifier.fillMaxWidth()) { tab(0); repo.reset() }
                AnaButon(t(R.string.finish),Modifier.fillMaxWidth(),false) { tab(if(s.incoming) 1 else 0); repo.reset() }
            } else {
                AnaButon(t(R.string.cancel),Modifier.fillMaxWidth(),false) { repo.cancel() }
                var offset=0L
                s.items.forEach { row ->
                    val bytes=(s.bytes-offset).coerceIn(0,row.size)
                    offset+=row.size
                    CamKart {
                        Avatar(row.name,kinds.indexOf(row.kind))
                        Column {
                            Text(row.name)
                            Caption(mb(bytes)+" / "+mb(row.size))
                            LinearProgressIndicator(progress={ bytes.toFloat()/row.size.coerceAtLeast(1) })
                        }
                    }
                }
            }
        }
    }
}
