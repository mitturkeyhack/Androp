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


@Composable fun Done(s:State,p:Peer,repo:TransferRepository,tab:(Int)->Unit) {
    Page {
        EkranBasligi("Androp",true)
        Box(Modifier.size(100.dp,120.dp),contentAlignment=Alignment.Center) {
            Box(Modifier.requiredSize(200.dp,240.dp).scale(.5f)) { Completion() }
        }
        Heading("Tamamlandı",38)
        if(s.skipped.isNotEmpty()) Pill("${s.skipped.size} kopya atlandı")
        Line(p.name+" · "+s.items.size+" öğe · "+mb(s.total),color=muted)
        Stats(s)
        val notes=s.items.filter { it.note.isNotEmpty() }
        if(notes.isNotEmpty()) {
            val history by repo.data.history.collectAsState()
            notes.forEach { n -> history.firstOrNull { it.item.id==n.id && it.text.isNotEmpty() }?.let { NoteCard(it) } }
        }
        if(notes.size<s.items.size || s.skipped.isNotEmpty()) CompletedFiles(s,p,repo)
        AnaButon("Yeni aktarım",Modifier.fillMaxWidth()) { tab(0); repo.reset() }
        AnaButon("Bitti",Modifier.fillMaxWidth(),false) { tab(if(s.incoming) 1 else 0); repo.reset() }
    }
}

@Composable private fun CompletedFiles(s:State,p:Peer,repo:TransferRepository) {
    val history by repo.data.history.collectAsState()
    val f=repo.files
    val byId=history.filter { (it.direction=="received")==s.incoming && it.from==p.name }.distinctBy { it.item.id }.associateBy { it.item.id }
    val rows=f.visible(s.items.filter { it.note.isEmpty() }.mapNotNull { byId[it.id] })
    val display=rows+s.skipped.map { Record(it,emptyList(),p.name,sources=it.sources) }
    if(display.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    Label("AKTARILANLAR")
    Group {
        display.take(if(expanded) display.size else 4).forEachIndexed { i,row ->
            Entry(i) {
                FileDetails(row)
                if(i>=rows.size) Pill("Zaten vardı",false) else Symbol(R.drawable.tick,18)
            }
        }
        if(!expanded && display.size>4) Entry(4,{ expanded=true }) { Line("+${display.size-4} öğe daha",color=blue) }
    }
    if(rows.isEmpty()) return
    val c=LocalAndropColors.current
    val shape=RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().height(52.dp).clip(shape).background(c.dangerSoft).border(1.dp,c.dangerEdge,shape).premiumClick { f.sheet=rows },
        Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),Alignment.CenterVertically) {
        Symbol(R.drawable.trash,20,c.danger)
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Line(if(s.incoming) "Alınanları sil" else "Bu telefondan sil",color=c.danger)
            if(!s.incoming) Line("${mb(rows.filter { it.removable }.distinctBy { it.locations }.sumOf { it.item.size })} yer açılır · ${p.name}'de kopyası duruyor",size=11,color=muted)
        }
    }
}
