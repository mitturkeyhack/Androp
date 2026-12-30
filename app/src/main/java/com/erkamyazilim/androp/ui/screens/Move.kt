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
/** Zil sesleri değil, müzik klasöründekiler. */
fun Androp.music()=buildList {
    val uri=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    contentResolver.query(uri,arrayOf("_id","_display_name","_size","date_modified"),"is_music!=0",null,null)?.use { c ->
        while(c.moveToNext()) { val path=ContentUris.withAppendedId(uri,c.getLong(0)).toString(); add(Item(c.getString(1) ?: continue,c.getLong(2),"file",path,sources=listOf(path),time=c.getLong(3)*1000)) }
    }
}
/** Rehber tek dosya olarak gider; yeni telefonda dosyaya dokununca kişiler eklenir. */
fun Androp.contacts()=contactFile()?.let { listOf(Item(it.name,it.bytes,"file",sources=listOf(it.source))) }.orEmpty()
private fun has(app:Androp,p:String)=app.checkSelfPermission(p)==0
private val audio get()=if(sdk>=33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE
@Composable fun Move(repo:TransferRepository,s:State) {
    val session by repo.app.web.session.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var old by rememberSaveable { mutableStateOf(true) }
    var iphone by rememberSaveable { mutableStateOf(false) }
    var wire by rememberSaveable { mutableStateOf(true) }
    val linked=s.peer!=null && s.connected
    if(!linked && session!=null && session?.mode!="web") return WebLive(repo) { step=0 }
    BackHandler(!linked && step>0) { step=0 }
    Page {
        EkranBasligi(L("Yeni telefona taşı","Move to a new phone"))
        if(!linked && step==0) {
            PhotoFlow(Modifier.fillMaxWidth().height(170.dp),true,!old)
            Heading(L("Bu telefon hangisi?","Which phone is this?"),22)
            listOf(true,false).forEach { me ->
                CamKart({ old=me },old==me,choice=true) {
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
            if(!iphone) {
                Label(L("NASIL","HOW"))
                Segments(listOf(L("Kabloyla","With a cable"),L("Kablosuz","Wirelessly")),if(wire) 0 else 1) { wire=it==0 }
                Caption(if(wire) L("Type-C kablo iki telefona takılır. İnternet gerekmez, telefonlar arası en güvenli yol.","Connect both phones with a USB-C cable. No internet needed.") else L("İki telefon yan yana dursun, internet gerekmez","Keep both phones side by side. No internet needed."))
            }
            AnaButon(L("Devam et","Continue"),Modifier.fillMaxWidth()) {
                if(!iphone && wire) repo.cable.open(old)
                else if(iphone && !old) repo.app.web.start("from",emptyList()) else {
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
                fun safe(load:()->List<Item>)=runCatching(load).getOrDefault(emptyList())
                with(repo.app) { listOf(safe { apps() },safe { media("image")+media("video") },if(has(this,audio)) safe { music() } else emptyList(),if(has(this,android.Manifest.permission.READ_CONTACTS)) safe { contacts() } else emptyList(),safe { documents() }) }
            }
        }
        var selected by rememberSaveable(stateSaver=androidx.compose.runtime.saveable.listSaver({ it.toList() },{ it.toSet() })) { mutableStateOf(setOf(0,1,2,3,4)) }
        var summary by rememberSaveable { mutableStateOf(false) }
        var folder by remember { mutableStateOf(emptyList<Item>()) }
        var walking by remember { mutableStateOf(false) }
        val scope=rememberCoroutineScope()
        val ask=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if(ok) reload++ else repo.files.notices.tryEmit(L("İzin verilmedi. Telefon ayarlarından açabilirsin.","Not allowed. You can turn it on in phone settings.")) }
        val folders=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
            if(uri!=null) scope.launch { walking=true; val found=withContext(Dispatchers.IO) { runCatching { repo.app.folderItems(uri) }.getOrDefault(emptyList()) }; walking=false
                if(found.isEmpty()) repo.files.notices.tryEmit(L("Bu klasörde taşınacak dosya yok","No files to move in this folder")) else folder=(folder+found).distinctBy { it.sources } }
        }
        val rows=groups
        Pill(if(summary) "3/3" else "2/3")
        Caption(repo.config.name+" → "+s.peer!!.name)
        if(rows==null) { Caption(L("Hazırlanıyor…","Preparing…")); return@Page }
        val items=remember(selected,rows,folder) { rows.filterIndexed { i,_ -> i in selected }.flatten()+folder }
        if(!summary) {
            Heading(L("Neleri taşıyalım?","What would you like to move?"),22)
            MediaAccess(L("Yalnızca izin verdiğin fotoğraflar taşınır","Only photos you’ve allowed access to will move")) { reload++ }
            listOf(L("Uygulamalar","Apps"),L("Fotoğraflar ve videolar","Photos and videos"),L("Müzikler","Music"),L("Kişiler","Contacts"),L("Belgeler","Documents")).forEachIndexed { i,name ->
                val need=when(i) { 2->audio; 3->android.Manifest.permission.READ_CONTACTS; else->null }
                if(need!=null && !has(repo.app,need)) CamKart({ ask.launch(need) }) { Symbol(if(i==2) R.drawable.doc else R.drawable.phone); Column(Modifier.weight(1f)) { Line(name); Caption(L("Taşımak için izin ver","Allow access to move")) }; Line(L("İzin ver","Allow"),color=blue) }
                else CamKart({ selected=if(i in selected) selected-i else selected+i },i in selected,choice=true) {
                    Symbol(when(i) { 3->R.drawable.phone; 2,4->R.drawable.doc; else->kindIcons[i] })
                    Column(Modifier.weight(1f)) {
                        Line(name)
                        Caption(if(i==3) rows[i].firstOrNull()?.name?.removeSuffix(".vcf")?.let { L(it,it.replace("kişi","contacts")) } ?: L("Rehber boş","No contacts") else L("${rows[i].size} öğe · ","${rows[i].size} item${if(rows[i].size==1) "" else "s"} · ")+mb(rows[i].sumOf { it.size }))
                    }
                    Choice(i in selected)
                }
            }
            CamKart({ folders.launch(null) }) { Symbol(R.drawable.doc); Column(Modifier.weight(1f)) { Line(L("Klasör ekle","Add a folder")); Caption(if(walking) L("Taranıyor…","Scanning…") else if(folder.isEmpty()) L("Listede görünmeyen belgeler için klasörünü seç","Pick a folder for files not listed here") else L("${folder.size} dosya eklendi · ","${folder.size} files added · ")+mb(folder.sumOf { it.size })) }; Line("+",size=20,color=blue) }
            Caption(L("WhatsApp fotoğrafları galeriyle birlikte gider. Sohbetler ve uygulama içi veriler Android izin vermediği için taşınamaz.","WhatsApp photos move with your gallery. Chats and in-app data can’t be moved because Android doesn’t allow it."))
            AnaButon(L("Devam et","Continue"),Modifier.fillMaxWidth(),enabled=s.connected && items.isNotEmpty()) { summary=true }
        } else {
            var ready by remember { mutableStateOf<List<Item>?>(null) }
            val estimate by repo.estimate.collectAsState()
            LaunchedEffect(items) {
                try {
                    val prepared=repo.preparePreview(items).map { it.copy(id=uuid()) }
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
                // Gerçek cihazlarda ölçülen alt sınır; fazla iyimser söz verilmez.
                val time=lasted(kotlin.math.ceil(bytes/(if(s.peer!!.endpoint==CABLE) 23e6 else 18e6)).toLong().coerceAtLeast(1))
                Caption(L("Yaklaşık $time sürer","Takes about $time"))
                AnaButon(L("Taşımayı başlat","Start transfer"),Modifier.fillMaxWidth()) { repo.send(prepared) }
            }
        }
    }
}
