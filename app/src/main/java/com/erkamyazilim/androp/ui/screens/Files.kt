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

@Composable fun Segments(ids:List<Int>,selected:Int,select:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().background(glass,CircleShape).padding(4.dp).horizontalScroll(rememberScrollState())) {
        ids.forEachIndexed { i,id ->
            Text(t(id),Modifier.clip(CircleShape).background(if(selected==i) soft else Color.Transparent)
                .clickable { select(i) }.padding(10.dp),fontSize=12.sp,color=if(selected==i) blue else muted)
        }
    }
}
@Composable fun Search(query:String,change:(String)->Unit) {
    OutlinedTextField(query,change,Modifier.fillMaxWidth(),placeholder={ Caption(t(R.string.search)) },singleLine=true,shape=RoundedCornerShape(18.dp))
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
            val extra=withContext(Dispatchers.IO) { paths.mapNotNull { runCatching { ctx.document(it) }.getOrNull() } }
            extra.filter { it !in docs }.forEach { docs.add(it); chosen.add(it) }
        }
    }
    val rows by produceState(emptyList<Item>(),tab) {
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
    Column(Modifier.fillMaxSize().padding(vertical=12.dp),Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton({ repo.reset() }) { Text("←",color=blue,fontSize=24.sp) }
            Heading(t(R.string.pick),23)
        }
        Segments(categories,tab) { tab=it; query="" }
        if(tab==0) Search(query) { query=it }
        if(tab==3) AnaButon(t(R.string.browse)) { launcher.launch(arrayOf("*/*")) }
        if(tab in 1..2) LazyVerticalGrid(GridCells.Fixed(3),Modifier.weight(1f),
            horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            items(rows) { row ->
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable { toggle(row) }) {
                    AsyncImage(row.sources.first(),row.name,model.loader,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    if(row in chosen) Text("✓",Modifier.background(blue,CircleShape).padding(6.dp),color=navy)
                }
            }
        } else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(if(tab==3) docs.toList() else rows.filter { it.name.contains(query,true) }) { row ->
                CamKart({ toggle(row) }) {
                    if(row.kind=="app") {
                        val icon=remember(row.pkg) { runCatching { ctx.packageManager.getApplicationIcon(row.pkg) }.getOrNull() }
                        AsyncImage(icon,row.name,Modifier.size(44.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(row.name,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Caption(mb(row.size))
                        s.versions[row.pkg]?.let {
                            Caption(when {
                                it<0 -> t(R.string.fresh)
                                it<row.versionCode -> t(R.string.update)+" · v"+row.versionName
                                else -> t(R.string.has)
                            },blue)
                        }
                    }
                    Checkbox(row in chosen,null)
                }
            }
        }
        CamKart {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.selected,chosen.size)+" · "+mb(chosen.sumOf { it.size }))
                Caption(stringResource(R.string.target,s.peer?.name.orEmpty()))
            }
            AnaButon(t(if(s.connected) R.string.send else R.string.connecting),enabled=chosen.isNotEmpty() && s.connected) {
                repo.send(chosen.toList())
            }
        }
    }
}
@Composable fun Inbox(repo:TransferRepository) {
    val history by repo.data.history.collectAsStateWithLifecycle()
    val rows=history.filter { it.paths.isNotEmpty() }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(-1) }
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    LaunchedEffect(history) { repo.data.change { it.copy(unread=false) } }
    val today=Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0)
    }.timeInMillis
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=16.dp)) {
        item { Heading(t(R.string.inbox_title)) }
        item { Search(query) { query=it } }
        items(2) { line ->
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for(i in line*2..line*2+1) Box(Modifier.weight(1f)) {
                    CamKart({ filter=if(filter==i) -1 else i }) {
                        Column {
                            Caption(t(if(i==3) R.string.docs else categories[i]),if(i==filter) blue else muted)
                            Heading(rows.count { it.item.kind==kinds[i] }.toString(),20)
                        }
                    }
                }
            }
        }
        rows.filter { (filter<0 || it.item.kind==kinds[filter]) && (it.item.name.contains(query,true) || it.from.contains(query,true)) }
            .groupBy { it.time>=today }.forEach { (recent,list) ->
                item { Caption(t(if(recent) R.string.today else R.string.earlier)) }
                items(list) { row ->
                    CamKart({ scope.launch { runCatching { ctx.openRecord(row) }.onFailure { repo.warn(R.string.error) } } }) {
                        Avatar(row.item.name,kinds.indexOf(row.item.kind))
                        Column { Text(row.item.name); Caption(row.from+" · "+mb(row.item.size)) }
                    }
                }
            }
    }
}
