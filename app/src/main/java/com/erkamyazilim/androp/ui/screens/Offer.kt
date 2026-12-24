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
    val feedback=feedback()
    var trust by remember { mutableStateOf(false) }
    val p=s.peer ?: return
    Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()),Arrangement.spacedBy(14.dp),Alignment.CenterHorizontally) {
        val phase=cycle(2400)
        Box(Modifier.scale(1f+.04f*sin(phase*2*PI).toFloat())) { DeviceIcon(p,64) }
        Heading(p.name)
        if(s.code.isNotEmpty() && !s.verified) Line(L("Bilgisayardaki kod aynı mı?  ${s.code}","Does the code on the computer match?  ${s.code}"))
        if(s.verified) Row(verticalAlignment=Alignment.CenterVertically) {
            Symbol(R.drawable.shield,16)
            Pill(L("Güvenilen cihaz · doğrulandı","Trusted device · Verified"))
        } else if(p.id in cfg.trusted) Caption(L("Bu ad kayıtlı ama cihazın kimliği doğrulanmadı. Karşındakini tanıyorsan aşağıdaki kutuyu işaretleyip bir kez onayla.","This name is saved, but the device is unverified. If you recognize it, check the box below and confirm once."))
        Text((if(s.items.size==1) L(stringResource(R.string.request,s.items.size),"wants to send you 1 item") else stringResource(R.string.request,s.items.size)))
        if(s.skipped.isNotEmpty()) Pill(L("${s.skipped.size} kopya atlanacak","Skipping ${s.skipped.size} duplicate${if(s.skipped.size==1) "" else "s"}"))
        Group {
            packs(s.items).forEachIndexed { i,pack ->
                val row=pack.items[0]
                if(pack.folder || row.note.isNotEmpty()) Entry(i) {
                    PackIcon(pack)
                    Column(Modifier.weight(1f)) { Line(pack.name); Caption(packDetail(pack)) }
                } else Entry(i) {
                    Avatar(row.name,kinds.indexOf(row.kind),40)
                    Line(row.name,Modifier.weight(1f))
                    Pill(if(row.kind=="app") t(if(repo.app.version(row.pkg)<0) R.string.install else R.string.upgrade) else mb(row.size))
                }
            }
            Entry(1) { Line(L("Toplam","Total"),Modifier.weight(1f)); Line(mb(s.total)) }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Symbol(R.drawable.disk)
            Caption(stringResource(R.string.free,freeSpace/1073741824.0))
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(trust,{ feedback.play("select"); trust=it },colors=CheckboxDefaults.colors(checkedColor=blue,checkmarkColor=navy)); Text(t(R.string.trust))
        }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            AnaButon(t(R.string.reject),Modifier.weight(1f),false) { repo.cancel() }
            AnaButon(t(R.string.accept),Modifier.weight(1f)) { repo.accept(trust) }
        }
    }
}
