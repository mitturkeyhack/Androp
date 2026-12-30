package com.erkamyazilim.androp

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
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale

@Composable fun RowScope.FileDetails(row:Record,detail:String=mb(row.item.size)) {
    val ctx=LocalContext.current
    val item=row.item
    val path=row.locations.firstOrNull()
    if(row.text.isNotEmpty()) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(soft),contentAlignment=Alignment.Center) { Symbol(R.drawable.edit) }
        Column(Modifier.weight(1f)) { Line(item.note); Line(detail,size=12,color=muted) }
        return
    }
    val loader=androidx.lifecycle.viewmodel.compose.viewModel<Model>().loader
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(soft),contentAlignment=Alignment.Center) {
        Symbol(kindIcons[kinds.indexOf(item.kind).coerceAtLeast(0)])
        if(item.kind=="app") {
            val icon by produceState<android.graphics.drawable.Drawable?>(null,item.pkg,path) {
                value=withContext(Dispatchers.IO) {
                    val pm=ctx.packageManager
                    runCatching { pm.getApplicationIcon(item.pkg) }.getOrNull() ?: runCatching {
                        ctx.contentResolver.openFileDescriptor(Uri.parse(path ?: return@runCatching null),"r")?.use {
                            val apk="/proc/self/fd/${it.fd}"
                            pm.getPackageArchiveInfo(apk,0)?.applicationInfo?.apply {
                                sourceDir=apk
                                publicSourceDir=apk
                            }?.loadIcon(pm)
                        }
                    }.getOrNull()
                }
            }
            AsyncImage(icon,null,Modifier.fillMaxSize())
        } else if(item.kind in listOf("image","video") || mime(item.name).substringBefore('/') in listOf("image","video"))
            AsyncImage(path,null,loader,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
    }
    Column(Modifier.weight(1f)) { Line(item.name); Line(if(item.folder.isEmpty()) detail else item.folder+" · "+detail,size=12,color=muted) }
}

@Composable fun DeleteChoice(on:Boolean) {
    val red=LocalAndropColors.current.danger
    Box(Modifier.size(23.dp).border(1.dp,if(on) red else muted,CircleShape).background(if(on) red else Color.Transparent,CircleShape),contentAlignment=Alignment.Center) {
        if(on) Symbol(R.drawable.tick,16,Color.White)
    }
}

@Composable fun SelectionTitle(f:FileActions,rows:List<Record>) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(L("${f.selected.size} seçildi","${f.selected.size} selected"),Modifier.weight(1f),style=title.copy(fontSize=21.sp))
        TextButton({ f.selected=rows.filter { it.locations.isNotEmpty() }.toSet() }) { Text(L("Tümü","All")) }
        IconButton({ f.selected=emptySet() },Modifier.semantics { contentDescription=L("Seçimi kapat","Clear selection") }) { Text("×",fontSize=26.sp) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun HistoryRow(repo:TransferRepository,row:Record,i:Int,open:()->Unit={}) {
    val f=repo.files
    val selecting=f.selected.isNotEmpty()
    val checked=row in f.selected
    val ctx=LocalContext.current
    val colors=LocalAndropColors.current
    val sent=row.direction=="sent"
    val installed=!sent && row.item.kind=="app" && ctx.version(row.item.pkg)>=row.item.versionCode
    fun toggle() {
        if(row.locations.isEmpty()) repo.warn(R.string.error)
        else f.selected=if(checked) f.selected-row else f.selected+row
    }
    key(row) {
        val swipe=rememberSwipeToDismissBoxState()
        LaunchedEffect(swipe.targetValue) {
            if(swipe.targetValue==SwipeToDismissBoxValue.EndToStart) repo.haptic.play("select")
        }
        LaunchedEffect(swipe.currentValue) {
            if(swipe.currentValue==SwipeToDismissBoxValue.EndToStart) {
                swipe.snapTo(SwipeToDismissBoxValue.Settled)
                if(sent && (sdk<29 || Uri.parse(row.sources.first()).authority!="media"))
                    f.sheet=listOf(row)
                else f.delete(listOf(row))
            }
        }
        if(i>0) HorizontalDivider(color=edge)
        SwipeToDismissBox(swipe,backgroundContent={
            if(swipe.dismissDirection==SwipeToDismissBoxValue.EndToStart)
                Box(Modifier.fillMaxSize().background(colors.dangerSoft).padding(14.dp),contentAlignment=Alignment.CenterEnd) {
                    Symbol(R.drawable.trash,24,colors.danger)
                }
        },enableDismissFromStartToEnd=false,enableDismissFromEndToStart=row.removable && !selecting) {
            Entry(0,{ if(selecting) toggle()
                else if(sent && row.item.kind=="app") ctx.packageManager.getLaunchIntentForPackage(row.item.pkg)?.let { ctx.startActivity(it) }
                else if(row.text.isNotEmpty()) repo.reading.value=row
                else if(!sent || row.removable) open() },{ toggle() },if(selecting) checked else null) {
                androidx.compose.animation.AnimatedVisibility(selecting) { DeleteChoice(checked) }
                FileDetails(row,(if(sent) "→ " else "← ")+row.from+" · "+mb(row.item.size))
                if(!selecting && installed) Symbol(R.drawable.tick)
                else if(!selecting && !sent && (row.item.kind=="app" || row.item.name.endsWith(".apk",true)))
                    AnaButon(L("Kur","Install"),primary=false,click=open)
            }
        }
    }
}

@Composable fun FileBar(repo:TransferRepository,m:Modifier) {
    val f=repo.files
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        f.answer(it.resultCode==android.app.Activity.RESULT_OK)
    }
    LaunchedEffect(f.request) {
        f.request?.let {
            runCatching { launcher.launch(IntentSenderRequest.Builder(it).build()) }.onFailure { f.answer(false); repo.warn(R.string.error) }
            f.request=null
        }
    }
    if(f.sheet.isNotEmpty()) DeleteSheet(f)
    BackHandler(f.selected.isNotEmpty() && f.sheet.isEmpty()) { f.selected=emptySet() }
    if(f.pending.isEmpty() && f.selected.isEmpty()) return
    Column(m.padding(16.dp).widthIn(max=500.dp).background(surface,RoundedCornerShape(24.dp))) {
        Group {
            if(f.pending.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Line(L("${f.pending.size} dosya silindi","Deleted ${f.pending.size} file${if(f.pending.size==1) "" else "s"}"),Modifier.weight(1f).semantics { liveRegion=LiveRegionMode.Polite })
                    TextButton(f::undo) { Text(L("Geri al","Undo"),color=blue) }
                }
                val left=remember(f.deadline) { Animatable(((f.deadline-android.os.SystemClock.elapsedRealtime())/f.grace.toFloat()).coerceIn(0f,1f)) }
                LaunchedEffect(left) { left.animateTo(0f,tween((left.value*f.grace).toInt(),easing=LinearEasing)) }
                Box(Modifier.padding(bottom=8.dp).fillMaxWidth(left.value).height(2.dp).background(blue))
            }
            if(f.selected.isNotEmpty()) Row(Modifier.fillMaxWidth(),Arrangement.SpaceEvenly) {
                TextButton({ scope.launch {
                    val selection=f.selected
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val files=selection.filter { it.text.isEmpty() }
                            if(files.isEmpty()) return@withContext Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,selection.joinToString("\n\n") { it.text })
                            val uris=ArrayList(files.flatMap { it.locations }.distinct().map { path ->
                                val uri=Uri.parse(path)
                                if(uri.scheme!="file") uri else {
                                    var file=java.io.File(uri.path!!)
                                    if(file.extension=="apk" && !file.path.contains("/Download/Androp/"))
                                        file=file.copyTo(java.io.File(ctx.cacheDir,"open/${uuid()}.apk"))
                                    androidx.core.content.FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",file)
                                }
                            })
                            Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }.let { ctx.startActivity(Intent.createChooser(it,L("Paylaş","Share"))) }
                    }.onFailure { repo.warn(R.string.error) }
                } }) { Symbol(R.drawable.send); Text(L(" Paylaş"," Share")) }
                TextButton({ f.sheet=f.selected.toList() }) {
                    val red=LocalAndropColors.current.danger
                    Symbol(R.drawable.trash,20,red); Text(L(" Sil"," Delete"),color=red)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun DeleteSheet(f:FileActions) {
    val rows=f.sheet.distinctBy { it.locations }
    val all=rows.filter { it.removable }.toSet()
    var chosen by remember(rows) { mutableStateOf(all) }
    val n=chosen.size
    val size=mb(chosen.sumOf { it.item.size })
    val c=LocalAndropColors.current
    val close={ f.sheet=emptyList() }
    ModalBottomSheet(close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp),containerColor=surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=16.dp),Arrangement.spacedBy(10.dp),Alignment.CenterHorizontally) {
            LazyColumn(Modifier.weight(1f,false),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                item {
                    val beat=cycle(2400)
                    Box(Modifier.size(64.dp).graphicsLayer { scaleX=1f+.04f*kotlin.math.sin(beat.value*6.283f); scaleY=scaleX }.background(c.dangerSoft,CircleShape),contentAlignment=Alignment.Center) {
                        Symbol(R.drawable.trash,28,c.danger)
                    }
                }
                item { Heading(L("$n dosya bu telefondan silinsin mi?","Delete $n file${if(n==1) "" else "s"} from this phone?"),22) }
                item {
                    val peers=rows.filter { it.direction=="sent" }.map { it.from }.distinct()
                    Text(buildString {
                        if(peers.isNotEmpty()) append(L("${peers.joinToString()}'e aktarılan kopyalar silinmez. $size yer açılacak. ","Copies sent to ${peers.joinToString()} will stay on those devices. You’ll free up $size. "))
                        if(rows.any { it.direction=="received" }) append(L("Download/Androp içindeki kopyalar silinir.","Copies in Download/Androp will be deleted."))
                    },color=muted,fontSize=13.sp)
                }
                if(rows.any { !it.removable }) item { Caption(L("Uygulamalar silinmez","Apps won’t be uninstalled")) }
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Line(L("$n seçili · $size","$n selected · $size"),Modifier.weight(1f))
                        TextButton({ chosen=if(chosen==all) emptySet() else all }) { Text(if(chosen==all) L("Hiçbiri","None") else L("Tümünü seç","Select all")) }
                    }
                }
                items(rows) { row ->
                    Entry(click=if(row.removable) ({ chosen=if(row in chosen) chosen-row else chosen+row }) else null,on=if(row.removable) row in chosen else null) {
                        if(row.removable) DeleteChoice(row in chosen)
                        FileDetails(row)
                    }
                }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                AnaButon(L("Vazgeç","Cancel"),Modifier.weight(1f),false,click=close)
                val shape=RoundedCornerShape(18.dp)
                val red=Color(0xFFE5484D)
                Button({ f.delete(chosen.toList()) },Modifier.weight(1.25f).heightIn(min=56.dp).shadow(if(n>0) 9.dp else 0.dp,shape,ambientColor=red,spotColor=red),
                    enabled=n>0,shape=shape,colors=ButtonDefaults.buttonColors(containerColor=red,contentColor=Color.White),contentPadding=PaddingValues(4.dp)) {
                    Text(L("$n dosyayı sil","Delete $n file${if(n==1) "" else "s"}"))
                }
            }
        }
    }
}
