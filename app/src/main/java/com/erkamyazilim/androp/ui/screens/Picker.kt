package com.erkamyazilim.androp

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.selectableGroup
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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import java.util.Calendar

@Composable fun Segments(ids:List<String>,selected:Int,select:(Int)->Unit) {
    CalmFont { Row(Modifier.fillMaxWidth().background(glass,CircleShape).border(1.dp,edge,CircleShape).padding(4.dp).selectableGroup()) {
        ids.forEachIndexed { i,id ->
            Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if(selected==i) soft else Color.Transparent).semantics { role=Role.Tab; this.selected=selected==i }.premiumClick { select(i) },contentAlignment=Alignment.Center) {
                Line(id,size=12,color=if(selected==i) blue else muted)
            }
        }
    } }
}
@Composable fun Search(query:String,m:Modifier=Modifier,change:(String)->Unit) {
    val shape=RoundedCornerShape(18.dp)
    androidx.compose.foundation.text.BasicTextField(query,change,m.fillMaxWidth().height(52.dp).background(glass,shape).border(1.dp,edge,shape).padding(horizontal=16.dp),
        textStyle=body,singleLine=true,cursorBrush=SolidColor(blue),decorationBox={ input ->
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Symbol(R.drawable.search,color=muted)
                Box { if(query.isEmpty()) Caption(L("Ara","Search")); input() }
            }
        })
}
@Composable fun Picker(model:Model,s:State,people:List<Peer>?=null,deliver:(List<Item>)->Unit={ model.repo.send(it) }) {
    val repo=model.repo
    val ctx=LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    // Karanlık tema ya da yazı boyu değişince Android pencereyi baştan kurar; seçilenler o sırada kaybolmasın.
    val basket=remember { model.basket(people?.joinToString { it.id } ?: s.peer?.id.orEmpty()) }
    val chosen=basket.chosen
    val docs=basket.docs
    DisposableEffect(Unit) { onDispose { if((ctx as? android.app.Activity)?.isChangingConfigurations!=true) model.dropBasket(basket) } }
    var writing by remember { mutableStateOf(false) }
    var walking by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { paths ->
        scope.launch {
            paths.forEach { uri -> runCatching { ctx.contentResolver.takePersistableUriPermission(uri,3) }.recoverCatching { ctx.contentResolver.takePersistableUriPermission(uri,1) } }
            val extra=withContext(Dispatchers.IO) { paths.mapNotNull { runCatching { ctx.document(it) }.getOrNull() } }
            extra.filter { x -> docs.none { x in it.items } }.forEach { docs.add(Pack(it.name,false,listOf(it))); chosen.add(it) }
        }
    }
    val folders=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) scope.launch {
            walking=true
            val found=withContext(Dispatchers.IO) { runCatching { ctx.folderItems(uri) }.getOrDefault(emptyList()) }
            walking=false
            if(found.isEmpty()) repo.files.notices.tryEmit(L("Bu klasörde gönderilecek dosya yok","No files to send in this folder")) else {
                if(found.size>=FOLDER_LIMIT) repo.files.notices.tryEmit(L("Klasör çok büyük, ilk $FOLDER_LIMIT dosya alındı","Folder too large. Selected the first $FOLDER_LIMIT files"))
                docs.add(packs(found).first()); chosen.addAll(found)
            }
        }
    }
    if(writing) NoteDialog({ writing=false }) { text -> writing=false; scope.launch { val note=withContext(Dispatchers.IO) { repo.app.noteItem(text) }; docs.add(packs(listOf(note)).first()); chosen.add(note) } }
    var reload by remember { mutableIntStateOf(0) }
    val rows by produceState(emptyList<Item>(),tab,reload) {
        val kind=kinds[tab]
        value=emptyList()
        if(kind!="file") {
            value=withContext(Dispatchers.IO) {
                runCatching { if(kind=="app") ctx.apps() else ctx.media(kind) }.getOrDefault(emptyList())
            }
            if(kind=="app") repo.query(value.map { it.pkg })
        }
    }
    fun toggle(row:Item) { if(!chosen.remove(row)) chosen.add(row) }
    Box(Modifier.fillMaxSize().padding(vertical=12.dp)) {
    Column(Modifier.fillMaxSize(),Arrangement.spacedBy(12.dp)) {
        EkranBasligi(t(R.string.pick),true)
        if(s.preparing) Caption(repo.preparationText(repo.preparation.collectAsState().value))
        Segments(categories.map { t(it) },tab) { tab=it; query="" }
        if(tab==0) Search(query) { query=it }
        if(tab in 1..2) MediaAccess(L("Yalnızca izin verdiğin öğeler görünüyor","Only items you’ve allowed access to are shown")) { reload++ }
        if(tab==3) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                AnaButon(L("Dosya","File"),Modifier.weight(1f)) { launcher.launch(arrayOf("*/*")) }
                AnaButon(if(walking) L("Taranıyor…","Scanning…") else L("Klasör","Folder"),Modifier.weight(1f),false,!walking) { folders.launch(null) }
                AnaButon(L("Metin","Text"),Modifier.weight(1f),false) { writing=true }
            }
        }
        if(tab in 1..2) LazyVerticalGrid(GridCells.Fixed(3),Modifier.weight(1f),contentPadding=PaddingValues(bottom=100.dp),
            horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            items(rows) { row ->
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).semantics { selected=row in chosen }.premiumClick { toggle(row) }) {
                    AsyncImage(row.sources.first(),row.name,model.loader,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    if(row in chosen) Box(Modifier.fillMaxSize().border(2.dp,blue,RoundedCornerShape(12.dp)).padding(6.dp),contentAlignment=Alignment.TopEnd) { Choice(true) }
                }
            }
        } else if(tab==3) LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=100.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            itemsIndexed(docs.toList()) { i,pack ->
                val on=pack.items[0] in chosen
                CamKart({ if(on) chosen.removeAll(pack.items.toSet()) else chosen.addAll(pack.items) },on,i,true) {
                    PackIcon(pack)
                    Column(Modifier.weight(1f)) { Line(pack.name); Caption(packDetail(pack)) }
                    Choice(on)
                }
            }
        } else LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=100.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            itemsIndexed(rows.filter { it.name.contains(query,true) }) { i,row ->
                CamKart({ toggle(row) },row in chosen,i,true) {
                    if(row.kind=="app") {
                        val icon=remember(row.pkg) { runCatching { ctx.packageManager.getApplicationIcon(row.pkg) }.getOrNull() }
                        AsyncImage(icon,null,Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)))
                    }
                    Column(Modifier.weight(1f).heightIn(min=52.dp),Arrangement.Center) {
                        Text(row.name,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Caption(mb(row.size))
                        s.versions[row.pkg]?.let {
                            Pill(when {
                                it<0 -> t(R.string.fresh)
                                it<row.versionCode -> t(R.string.update)+" · v"+row.versionName
                                else -> t(R.string.has)
                            },it<row.versionCode)
                        }
                        }
                    }
                    Choice(row in chosen)
                }
            }
        }
    }
        Box(Modifier.align(Alignment.BottomCenter).shadow(16.dp,RoundedCornerShape(24.dp)).background(surface.copy(alpha=.92f))) { CamKart {
            Column(Modifier.weight(1f).heightIn(min=52.dp),Arrangement.Center) {
                Line(stringResource(R.string.selected,chosen.size)+" · "+mb(chosen.sumOf { it.size }))
                Caption(if(people!=null) people.joinToString { it.name } else stringResource(R.string.target,s.peer?.name.orEmpty()),lines=2)
            }
            AnaButon(t(if(s.connected || people!=null) R.string.send else R.string.connecting),enabled=chosen.isNotEmpty() && (s.connected || people!=null)) {
                // Bir klasörün dosyaları yan yana gitsin.
                deliver(packs(chosen.toList()).flatMap { it.items })
            }
            }
        }
    }
}
