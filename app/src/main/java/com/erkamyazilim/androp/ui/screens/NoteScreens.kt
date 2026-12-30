package com.erkamyazilim.androp

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable fun PackIcon(pack:Pack) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(soft),contentAlignment=Alignment.Center) {
        Symbol(when { pack.folder -> R.drawable.folder; pack.items[0].note.isNotEmpty() -> R.drawable.edit; else -> R.drawable.doc })
    }
}
fun packDetail(p:Pack)=when { p.folder -> L("Klasör · ${p.items.size} dosya · ","Folder · ${p.items.size} file${if(p.items.size==1) "" else "s"} · ")+mb(p.size); p.items[0].note.isNotEmpty() -> if(linkIn(p.name)!=null) L("Bağlantı","Link") else L("Metin","Text"); else -> mb(p.size) }

@Composable private fun Pad(value:String,change:(String)->Unit) {
    val shape=RoundedCornerShape(22.dp)
    BasicTextField(value,change,Modifier.fillMaxWidth().heightIn(min=140.dp,max=260.dp).clip(shape).background(glass).border(1.dp,edge,shape).padding(16.dp),
        textStyle=body.copy(fontSize=16.sp,lineHeight=23.sp),cursorBrush=SolidColor(blue),decorationBox={ inner ->
            Box { if(value.isEmpty()) Text(L("Bir şey yaz ya da bağlantı yapıştır","Type or paste a link"),color=muted,fontSize=16.sp); inner() }
        })
}
/** Pano kendiliğinden okunmaz; yalnızca düğmeye basınca alınır. */
@Composable private fun Paste(repo:TransferRepository,add:(String)->Unit) {
    val ctx=LocalContext.current
    AnaButon(L("Panodan yapıştır","Paste from clipboard"),Modifier.fillMaxWidth(),false) { ctx.pasteText().let { if(it.isEmpty()) repo.files.notices.tryEmit(L("Pano boş","Clipboard is empty")) else add(it) } }
}
@Composable fun NotePage(repo:TransferRepository,next:()->Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    Page(typing=true) {
        EkranBasligi(L("Metin gönder","Send text"))
        NoteFlow(L("Sen","You"),L("Karşı taraf","Recipient"))
        Pad(text) { text=it.take(200_000) }
        Paste(repo) { text=if(text.isBlank()) it else text.trimEnd()+"\n"+it }
        AnaButon(L("Kime göndereceğini seç","Choose a recipient"),Modifier.fillMaxWidth(),enabled=text.isNotBlank()) {
            scope.launch { repo.shared.value=listOf(withContext(Dispatchers.IO) { repo.app.noteItem(text.trim()) }); next() }
        }
        Text(L("Karşı taraf metni tek dokunuşla kopyalar ya da bağlantıyı açar.","They can copy the text or open the link with one tap."),color=muted,fontSize=13.sp,textAlign=TextAlign.Center)
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun NoteDialog(close:()->Unit,send:(String)->Unit) {
    val repo=(LocalContext.current.applicationContext as Androp).repo
    var text by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(close,sheetState=rememberModalBottomSheetState(true),containerColor=surface,shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp)) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=20.dp).navigationBarsPadding(),Arrangement.spacedBy(12.dp),Alignment.CenterHorizontally) {
            Heading(L("Metin gönder","Send text"),22)
            Pad(text) { text=it.take(200_000) }
            Paste(repo) { text=if(text.isBlank()) it else text.trimEnd()+"\n"+it }
            AnaButon(L("Tamam","OK"),Modifier.fillMaxWidth(),enabled=text.isNotBlank()) { send(text.trim()) }
        }
    }
}
@Composable fun NoteCard(row:Record) {
    val ctx=LocalContext.current; val repo=(ctx.applicationContext as Androp).repo
    val link=remember(row.text) { linkIn(row.text) }
    val shape=RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(glass).border(1.dp,edge,shape).padding(16.dp),Arrangement.spacedBy(12.dp)) {
        SelectionContainer(Modifier.heightIn(max=240.dp).verticalScroll(rememberScrollState())) { Text(row.text.take(20_000),fontSize=15.sp,lineHeight=22.sp) }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            AnaButon(L("Kopyala","Copy"),Modifier.weight(1f),link==null) { ctx.copyText(row.text); repo.haptic.play("select"); if(sdk<33) repo.files.notices.tryEmit(L("Kopyalandı","Copied")) }
            if(link!=null) AnaButon(L("Aç","Open"),Modifier.weight(1f)) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { repo.files.notices.tryEmit(L("Bağlantıyı açacak uygulama yok","No app can open this link")) }
            }
        }
        // Adres yazının içindeyse nereye gidileceği açıkça görünsün.
        if(link!=null && link!=row.text.trim()) Caption(link,blue)
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun NoteSheet(row:Record,close:()->Unit) {
    ModalBottomSheet(close,sheetState=rememberModalBottomSheetState(true),containerColor=surface,shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=20.dp).navigationBarsPadding(),Arrangement.spacedBy(12.dp),Alignment.CenterHorizontally) {
            Heading(if(row.direction=="sent") L("${row.from} kişisine gönderildi","Sent to ${row.from}") else L("${row.from} gönderdi","From ${row.from}"),20)
            NoteCard(row)
        }
    }
}

/** Çoklu gönderimin ekranı. */
@Composable fun GroupPage(repo:TransferRepository,g:Group,close:()->Unit) {
    val view=androidx.compose.ui.platform.LocalView.current
    DisposableEffect(g.running) { view.keepScreenOn=g.running; onDispose { view.keepScreenOn=false } }
    val failed=g.targets.count { it.leg==Leg.Failed }
    LaunchedEffect(g.running) { if(!g.running) repo.haptic.play(if(failed==0) "done" else "error") }
    val state by repo.state.collectAsState()
    Page {
        EkranBasligi(L("Çoklu gönder","Send to multiple people"),true)
        GroupFlow(g.targets,g.running)
        Heading(when { g.running -> L("${g.done} / ${g.targets.size} tamamlandı","${g.done} / ${g.targets.size} complete"); failed==0 -> L("Herkese gönderildi","Sent to everyone"); else -> L("${g.done} kişiye gönderildi","Sent to ${g.done} ${if(g.done==1) "person" else "people"}") },24)
        val one=packs(g.items)
        Caption((if(one.size==1) one[0].name else L("${g.items.size} öğe","${g.items.size} item${if(g.items.size==1) "" else "s"}"))+" · "+mb(g.items.sumOf { it.size })+if(g.running && state.speed>0) " · "+mb(state.speed.toLong())+"/s" else "",lines=2)
        Group { g.targets.forEachIndexed { i,target ->
            Entry(i) {
                Avatar(target.peer.name,target.peer.color,40)
                Column(Modifier.weight(1f),Arrangement.spacedBy(5.dp)) {
                    Row { Line(target.peer.name,Modifier.weight(1f)); Line(when(target.leg) {
                        Leg.Queued -> L("Sırada","Queued"); Leg.Linking -> target.note.ifEmpty { L("Bağlanılıyor","Connecting") }; Leg.Asking -> L("Onay bekleniyor","Waiting for approval")
                        Leg.Sending -> "%"+(target.progress*100).toInt(); Leg.Done -> L("Gönderildi","Sent"); Leg.Failed -> target.note
                    },size=12,color=if(target.leg==Leg.Failed) lostColor else if(target.leg==Leg.Queued) muted else blue) }
                    LinearProgressIndicator(progress={ target.progress },modifier=Modifier.fillMaxWidth().height(4.dp),color=palette[target.peer.color.coerceIn(0,5)],trackColor=edge)
                }
                if(target.leg==Leg.Done) Symbol(R.drawable.tick,18)
            }
        } }
        if(g.running) {
            Text(L("Sırayla ve tam hızda gönderilir. Biri kabul etmezse sıradakine geçilir.","Files go to one person at a time at full speed. If someone declines, the next transfer starts."),color=muted,fontSize=13.sp,textAlign=TextAlign.Center)
            if(g.targets.size-g.done-failed>1) AnaButon(L("Bu kişiyi atla","Skip this person"),Modifier.fillMaxWidth(),false) { repo.group.skip() }
            AnaButon(L("Durdur","Stop"),Modifier.fillMaxWidth(),false) { repo.group.stop() }
        } else {
            if(failed>0) AnaButon(L("$failed kişi için yeniden dene","Retry for $failed ${if(failed==1) "person" else "people"}"),Modifier.fillMaxWidth()) { repo.group.retry() }
            AnaButon(L("Bitti","Done"),Modifier.fillMaxWidth(),failed==0) { repo.group.close(); close() }
        }
    }
}
