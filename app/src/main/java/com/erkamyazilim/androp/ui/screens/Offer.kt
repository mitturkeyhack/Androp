package com.erkamyazilim.androp

import androidx.compose.foundation.selection.toggleable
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

@Composable fun Offer(s:State,repo:TransferRepository,cfg:Settings) {
    val feedback=feedback()
    var trust by remember { mutableStateOf(false) }
    val p=s.peer ?: return
    val packs=remember(s.items) { packs(s.items) }
    LazyColumn(Modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        part(14.dp) { val phase=cycle(2400); Box(Modifier.graphicsLayer { scaleX=1f+.04f*sin(phase.value*2*PI).toFloat(); scaleY=scaleX }) { DeviceIcon(p,64) } }
        part(14.dp) { Heading(p.name) }
        if(s.code.isNotEmpty() && !s.verified) part(14.dp) { CodeLine(L("Bilgisayardaki kod aynı mı?","Does the code on the computer match?"),s.code) }
        if(s.verified) part(14.dp) { Row(verticalAlignment=Alignment.CenterVertically) {
            Symbol(R.drawable.shield,16)
            Pill(L("Güvenilen cihaz · doğrulandı","Trusted device · Verified"))
        } } else if(p.id in cfg.trusted) part(14.dp) { Caption(L("Bu ad kayıtlı ama cihazın kimliği doğrulanmadı. Karşındakini tanıyorsan aşağıdaki kutuyu işaretleyip bir kez onayla.","This name is saved, but the device is unverified. If you recognize it, check the box below and confirm once.")) }
        part(14.dp) { Text((if(s.items.size==1) L(stringResource(R.string.request,s.items.size),"wants to send you 1 item") else stringResource(R.string.request,s.items.size))) }
        if(s.skipped.isNotEmpty()) part(14.dp) { Pill(L("${s.skipped.size} kopya atlanacak","Skipping ${s.skipped.size} duplicate${if(s.skipped.size==1) "" else "s"}")) }
        groupRows(packs.size+1,14.dp) { i ->
            val pack=packs.getOrNull(i)
            val row=pack?.items?.get(0)
            if(pack==null || row==null) Entry(1) { Line(L("Toplam","Total"),Modifier.weight(1f)); Line(mb(s.total)) }
            else if(pack.folder || row.note.isNotEmpty()) Entry(i) {
                PackIcon(pack)
                Column(Modifier.weight(1f)) { Line(pack.name); Caption(packDetail(pack)) }
            } else Entry(i) {
                Avatar(row.name,kinds.indexOf(row.kind),40)
                Line(row.name,Modifier.weight(1f))
                Pill(if(row.kind=="app") t(if(repo.app.version(row.pkg)<0) R.string.install else R.string.upgrade) else mb(row.size))
            }
        }
        part(14.dp) { Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Symbol(R.drawable.disk)
            Caption(stringResource(R.string.free,freeSpace/1073741824.0))
        } }
        part(14.dp) { Row(Modifier.toggleable(trust,role=Role.Checkbox) { feedback.play("select"); trust=it },verticalAlignment=Alignment.CenterVertically) {
            Checkbox(trust,null,Modifier.minimumInteractiveComponentSize(),colors=CheckboxDefaults.colors(checkedColor=blue,checkmarkColor=navy)); Text(t(R.string.trust))
        } }
        part(0.dp) { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            AnaButon(t(R.string.reject),Modifier.weight(1f),false) { repo.cancel() }
            AnaButon(t(R.string.accept),Modifier.weight(1f)) { repo.accept(trust) }
        } }
    }
}
