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
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import android.provider.MediaStore
import android.content.ContentUris

fun Androp.documents()=buildList {
    val uri=MediaStore.Files.getContentUri("external")
    contentResolver.query(uri,arrayOf("_id","_display_name","_size","date_modified"),
        "media_type=0 AND (mime_type LIKE 'text/%' OR mime_type LIKE 'application/%')",null,null)?.use { c ->
        while(c.moveToNext()) {
            val path=ContentUris.withAppendedId(uri,c.getLong(0)).toString()
            val name=c.getString(1) ?: continue
            if(!name.endsWith(".apk",true) && !name.endsWith(".part"))
                add(Item(name,c.getLong(2),"file",path,sources=listOf(path),time=c.getLong(3)*1000))
        }
    }
}
@Composable fun Move(repo:TransferRepository,s:State) {
    val session by repo.app.web.session.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var old by rememberSaveable { mutableStateOf(true) }
    var iphone by rememberSaveable { mutableStateOf(true) }
    val linked=s.peer!=null && s.connected
    if(!linked && session!=null && session?.mode!="web") return WebLive(repo) { step=0 }
    BackHandler(!linked && step>0) { step=0 }
    Page {
        EkranBasligi(L("Yeni telefona taşı","Move to a new phone"))
        if(!linked && step==0) {
            PhotoFlow(Modifier.fillMaxWidth().height(170.dp),true,!old)
            Heading(L("Bu telefon hangisi?","Which phone is this?"),22)
            listOf(true,false).forEach { me ->
                CamKart({ old=me },old==me) {
                    Symbol(if(me) R.drawable.send else R.drawable.receive,24)
                    Column(Modifier.weight(1f)) {
                        Line(if(me) L("Eski telefonum","My old phone") else L("Yeni telefonum","My new phone"),size=16)
                        Caption(if(me) L("İçindekiler buradan gidecek","Send your data from this phone") else L("Eskisindekiler buraya gelecek","Receive data from your old phone"))
                    }
                    Choice(old==me)
                }
            }
            Label(L("DİĞER TELEFON","OTHER PHONE"))
            Segments(listOf("iPhone","Android"),if(iphone) 0 else 1) { iphone=it==0 }
            AnaButon(L("Devam et","Continue"),Modifier.fillMaxWidth()) {
                if(iphone && !old) repo.app.web.start("from",emptyList()) else {
                    if(!iphone && !repo.config.enabled) repo.data.change { it.copy(visible=System.currentTimeMillis()+600000) }
                    step=1
                }
            }
            return@Page
        }
        if(!linked && iphone) { MoveToIphone(repo); return@Page }
        if(!linked && !old) {
            PhotoFlow(Modifier.fillMaxWidth().height(170.dp),true,true)
            Heading(L("Eski telefon bekleniyor","Waiting for your old phone"),22)
            RadioCard(repo)
            Group {
                listOf(L("Eski telefonda Androp'u aç","Open Androp on your old phone"),L("Cihazlar > Yeni telefona taşı > Eski telefonum","Devices > Move to a new phone > My old phone"),L("Listede ${repo.config.name} adını seç","Select ${repo.config.name} from the list")).forEachIndexed { i,text ->
                    Entry(i) {
                        Box(Modifier.size(28.dp).background(soft,CircleShape),contentAlignment=Alignment.Center) { Line("${i+1}",size=13,color=blue) }
                        Text(text,Modifier.weight(1f),fontSize=14.sp,lineHeight=19.sp)
                    }
                }
            }
            return@Page
        }
        if(!linked) {
            Pill("1/3")
            Heading(L("Yeni telefonu seç","Select your new phone"),22)
            RadioCard(repo)
            Radar(s.peers,repo.config,repo::choose,s.peer)
            if(s.peers.isEmpty()) Caption(L("Yeni telefonda Androp'u aç ve görünür ol; burada belirecek.","Open Androp on your new phone and make it visible. It’ll appear here."))
            s.peers.drop(6).forEach { p -> CamKart({ repo.choose(p) }) { Line(p.name) } }
            return@Page
        }
        var reload by remember { mutableIntStateOf(0) }
        val groups by produceState<List<List<Item>>?>(null,s.peer!!.id,reload) {
            value=withContext(Dispatchers.IO) {
                with(repo.app) { listOf(apps(),media("image")+media("video"),documents()) }
            }
        }
        var selected by remember { mutableStateOf(setOf(0,1,2)) }
        var summary by remember { mutableStateOf(false) }
        val rows=groups
        Pill(if(summary) "3/3" else "2/3")
        Caption(repo.config.name+" → "+s.peer!!.name)
        if(rows==null) { Caption(L("Hazırlanıyor…","Preparing…")); return@Page }
        val items=remember(selected,rows) { rows.filterIndexed { i,_ -> i in selected }.flatten() }
        if(!summary) {
            Heading(L("Neleri taşıyalım?","What would you like to move?"),22)
            MediaAccess(L("Yalnızca izin verdiğin fotoğraflar taşınır","Only photos you’ve allowed access to will move")) { reload++ }
            listOf(L("Uygulamalar","Apps"),L("Fotoğraflar ve videolar","Photos and videos"),L("Belgeler","Documents")).forEachIndexed { i,name ->
                CamKart({ selected=if(i in selected) selected-i else selected+i },i in selected) {
                    Symbol(kindIcons[if(i==2) 3 else i])
                    Column(Modifier.weight(1f)) {
                        Line(name)
                        Caption(L("${rows[i].size} öğe · ","${rows[i].size} item${if(rows[i].size==1) "" else "s"} · ")+mb(rows[i].sumOf { it.size }))
                    }
                    Choice(i in selected)
                }
            }
            CamKart { Symbol(R.drawable.shield); Column { Line(L("WhatsApp yedeği","WhatsApp backup")); Caption(L("Bu sürümde yok","Unavailable in this version")) } }
            AnaButon(L("Devam et","Continue"),enabled=s.connected && items.isNotEmpty()) { summary=true }
        } else {
            var ready by remember { mutableStateOf<List<Item>?>(null) }
            val estimate by repo.estimate.collectAsState()
            LaunchedEffect(items) {
                try {
                    val prepared=repo.prepare(items).map { it.copy(id=uuid()) }
                    repo.preview(prepared)
                    ready=prepared
                } catch(e:CancellationException) { throw e } catch(e:Exception) { repo.fail() }
            }
            val prepared=ready
            val skip=estimate
            if(prepared==null || skip==null) Caption(repo.preparationText(repo.preparation.collectAsState().value))
            else if(prepared.isEmpty()) Caption(L("Taşınabilecek okunur dosya bulunamadı","No readable files to move")) else {
                val bytes=remember(prepared,skip) {
                    val ids=skip.toSet()
                    prepared.sumOf { if(it.id in ids) 0L else it.size }
                }
                Heading(L("${items.size} öğe · ","${items.size} item${if(items.size==1) "" else "s"} · ")+mb(bytes),22)
                Caption(L("Yeni telefonda zaten olan ${skip.size} öğe atlanacak","Skipping ${skip.size} item${if(skip.size==1) "" else "s"} already on your new phone"))
                Caption(L("Tahmini süre ~${kotlin.math.ceil(bytes/20971520.0).toLong()} sn","Estimated time ~${kotlin.math.ceil(bytes/20971520.0).toLong()} sec"))
                AnaButon(L("Taşımayı başlat","Start transfer"),Modifier.fillMaxWidth()) { repo.send(prepared) }
            }
        }
    }
}
