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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import java.util.Calendar

@Composable fun Segments(ids:List<String>,selected:Int,select:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().background(glass,CircleShape).border(1.dp,edge,CircleShape).padding(4.dp)) {
        ids.forEachIndexed { i,id ->
            Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if(selected==i) soft else Color.Transparent).premiumClick { select(i) },contentAlignment=Alignment.Center) {
                Line(id,size=12,color=if(selected==i) blue else muted)
            }
        }
    }
}
@Composable fun Search(query:String,m:Modifier=Modifier,change:(String)->Unit) {
    val shape=RoundedCornerShape(18.dp)
    androidx.compose.foundation.text.BasicTextField(query,change,m.fillMaxWidth().height(52.dp).background(glass,shape).border(1.dp,edge,shape).padding(horizontal=16.dp),
        textStyle=body,singleLine=true,cursorBrush=SolidColor(blue),decorationBox={ input ->
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Symbol(R.drawable.search,color=muted)
                Box { if(query.isEmpty()) Caption("Ara"); input() }
            }
        })
}
@Composable fun Picker(model:Model,s:State) {
    val repo=model.repo
    val ctx=LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    val chosen=remember { mutableStateListOf<Item>() }
    val docs=remember { mutableStateListOf<Item>() }
    val scope=rememberCoroutineScope()
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { paths ->
        scope.launch {
            paths.forEach { uri -> runCatching { ctx.contentResolver.takePersistableUriPermission(uri,3) }.recoverCatching { ctx.contentResolver.takePersistableUriPermission(uri,1) } }
            val extra=withContext(Dispatchers.IO) { paths.mapNotNull { runCatching { ctx.document(it) }.getOrNull() } }
            extra.filter { it !in docs }.forEach { docs.add(it); chosen.add(it) }
        }
    }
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
        if(s.preparing) Caption(repo.preparation.collectAsState().value)
        Segments(categories.map { t(it) },tab) { tab=it; query="" }
        if(tab==0) Search(query) { query=it }
        if(tab in 1..2) MediaAccess("Yalnızca izin verdiğin öğeler görünüyor") { reload++ }
        if(tab==3) AnaButon(t(R.string.browse)) { launcher.launch(arrayOf("*/*")) }
        if(tab in 1..2) LazyVerticalGrid(GridCells.Fixed(3),Modifier.weight(1f),contentPadding=PaddingValues(bottom=100.dp),
            horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            items(rows) { row ->
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).premiumClick { toggle(row) }) {
                    AsyncImage(row.sources.first(),row.name,model.loader,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    if(row in chosen) Box(Modifier.fillMaxSize().border(2.dp,blue,RoundedCornerShape(12.dp)).padding(6.dp),contentAlignment=Alignment.TopEnd) { Choice(true) }
                }
            }
        } else LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=100.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            itemsIndexed(if(tab==3) docs.toList() else rows.filter { it.name.contains(query,true) }) { i,row ->
                CamKart({ toggle(row) },row in chosen,i) {
                    if(row.kind=="app") {
                        val icon=remember(row.pkg) { runCatching { ctx.packageManager.getApplicationIcon(row.pkg) }.getOrNull() }
                        AsyncImage(icon,row.name,Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)))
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
                Caption(stringResource(R.string.target,s.peer?.name.orEmpty()))
            }
            AnaButon(t(if(s.connected) R.string.send else R.string.connecting),enabled=chosen.isNotEmpty() && s.connected) {
                repo.send(chosen.toList())
            }
            }
        }
    }
}
