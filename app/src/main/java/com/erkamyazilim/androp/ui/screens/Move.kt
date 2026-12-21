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
import android.provider.MediaStore
import android.content.ContentUris

private fun Androp.documents()=buildList {
    val uri=MediaStore.Files.getContentUri("external")
    contentResolver.query(uri,arrayOf("_id","_display_name","_size"),
        "media_type=0 AND (mime_type LIKE 'text/%' OR mime_type LIKE 'application/%')",null,null)?.use { c ->
        while(c.moveToNext()) {
            val path=ContentUris.withAppendedId(uri,c.getLong(0)).toString()
            val name=c.getString(1) ?: continue
            if(!name.endsWith(".apk",true) && !name.endsWith(".part"))
                add(Item(name,c.getLong(2),"file",path,sources=listOf(path)))
        }
    }
}
@Composable fun Move(repo:TransferRepository,s:State) {
    Page {
        EkranBasligi("Yeni telefona taşı")
        if(s.peer==null || !s.connected) {
            Pill("1/3")
            Heading("Yeni telefonu seç",22)
            RadioCard(repo)
            Radar(s.peers,repo.config,repo::choose,s.peer)
            if(s.peers.isEmpty()) Caption("Yeni telefonda Androp'u aç ve görünür ol; burada belirecek.")
            s.peers.drop(6).forEach { p -> CamKart({ repo.choose(p) }) { Line(p.name) } }
            return@Page
        }
        var reload by remember { mutableIntStateOf(0) }
        val groups by produceState<List<List<Item>>?>(null,s.peer.id,reload) {
            value=withContext(Dispatchers.IO) {
                with(repo.app) { listOf(apps(),media("image")+media("video"),documents()) }
            }
        }
        var selected by remember { mutableStateOf(setOf(0,1,2)) }
        var summary by remember { mutableStateOf(false) }
        val rows=groups
        Pill(if(summary) "3/3" else "2/3")
        Caption(repo.config.name+" → "+s.peer.name)
        if(rows==null) { Caption("Hazırlanıyor…"); return@Page }
        val items=remember(selected,rows) { rows.filterIndexed { i,_ -> i in selected }.flatten() }
        if(!summary) {
            Heading("Neleri taşıyalım?",22)
            MediaAccess("Yalnızca izin verdiğin fotoğraflar taşınır") { reload++ }
            listOf("Uygulamalar","Fotoğraflar ve videolar","Belgeler").forEachIndexed { i,name ->
                CamKart({ selected=if(i in selected) selected-i else selected+i },i in selected) {
                    Symbol(kindIcons[if(i==2) 3 else i])
                    Column(Modifier.weight(1f)) {
                        Line(name)
                        Caption("${rows[i].size} öğe · "+mb(rows[i].sumOf { it.size }))
                    }
                    Choice(i in selected)
                }
            }
            CamKart { Symbol(R.drawable.shield); Column { Line("WhatsApp yedeği"); Caption("Bu sürümde yok") } }
            AnaButon("Devam et",enabled=s.connected && items.isNotEmpty()) { summary=true }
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
            if(prepared==null || skip==null) Caption(repo.preparation.collectAsState().value)
            else if(prepared.isEmpty()) Caption("Taşınabilecek okunur dosya bulunamadı") else {
                val bytes=remember(prepared,skip) {
                    val ids=skip.toSet()
                    prepared.sumOf { if(it.id in ids) 0L else it.size }
                }
                Heading("${items.size} öğe · "+mb(bytes),22)
                Caption("Yeni telefonda zaten olan ${skip.size} öğe atlanacak")
                Caption("Tahmini süre ~${kotlin.math.ceil(bytes/20971520.0).toLong()} sn")
                AnaButon("Taşımayı başlat",Modifier.fillMaxWidth()) { repo.send(prepared) }
            }
        }
    }
}
