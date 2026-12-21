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

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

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
    val focus=remember { FocusRequester() }
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=20.dp,bottom=100.dp)) {
        item { EkranBasligi("Gelen kutusu",action=R.drawable.search,description="Ara") { focus.requestFocus() } }
        item { Search(query,Modifier.focusRequester(focus)) { query=it } }
        items(2) { line ->
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                for(i in line*2..line*2+1) Box(Modifier.weight(1f)) {
                    CamKart({ filter=if(filter==i) -1 else i },filter==i,i) {
                        Column(Modifier.height(77.dp),Arrangement.SpaceBetween) {
                            Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween) {
                                Symbol(kindIcons[i],26)
                                Line(rows.count { it.item.kind==kinds[i] }.toString(),size=18)
                            }
                            Line(t(if(i==3) R.string.docs else categories[i]))
                        }
                    }
                }
            }
        }
        if(rows.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top=32.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Symbol(R.drawable.drop,80,soft)
                Caption("Henüz bir şey gelmedi")
            }
        }
        rows.filter { (filter<0 || it.item.kind==kinds[filter]) && (it.item.name.contains(query,true) || it.from.contains(query,true)) }
            .groupBy { it.time>=today }.forEach { (recent,list) ->
                item { Heading(if(recent) "Bugün" else "Daha önce",18) }
                item { Group {
                    list.forEachIndexed { i,row ->
                        val installed=row.item.kind=="app" && ctx.version(row.item.pkg)>=row.item.versionCode
                        var menu by remember(row) { mutableStateOf(false) }
                        val open:()->Unit={ scope.launch { runCatching { ctx.openRecord(row) }.onFailure { repo.warn(R.string.error) } } }
                        Entry(i,open,{ menu=true }) {
                            DropdownMenu(menu,{ menu=false }) {
                                DropdownMenuItem({ Text("Paylaş") },{
                                    repo.haptic.play("select"); menu=false
                                    runCatching {
                                        val uris=ArrayList(row.paths.map { path ->
                                            val uri=android.net.Uri.parse(path)
                                            if(uri.scheme=="file") androidx.core.content.FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",java.io.File(uri.path!!)) else uri
                                        })
                                        val share=android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM,uris).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        ctx.startActivity(android.content.Intent.createChooser(share,"Paylaş"))
                                    }.onFailure { repo.warn(R.string.error) }
                                })
                                DropdownMenuItem({ Text("Sil") },{
                                    repo.haptic.play("select"); menu=false
                                    if(row.paths.all { repo.app.erase(it) }) repo.data.remove(row) else repo.warn(R.string.error)
                                })
                            }
                            Symbol(kindIcons[kinds.indexOf(row.item.kind).coerceAtLeast(0)],20,blue,Modifier.background(soft,RoundedCornerShape(14.dp)).padding(10.dp))
                            Column(Modifier.weight(1f)) {
                                Line(row.item.name)
                                Line(row.from+"'dan · "+if(installed) "Kuruldu" else mb(row.item.size),size=13,color=muted)
                            }
                            if(installed) Symbol(R.drawable.tick)
                            else if(row.item.kind=="app" || row.item.name.endsWith(".apk",true)) AnaButon("Kur",primary=false,click=open)
                        }
                    }
                } }
            }
    }
}
