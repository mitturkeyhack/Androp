package com.erkamyazilim.androp

import android.Manifest.permission.READ_CONTACTS
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable private fun Note(text:String)=Text(text,Modifier.fillMaxWidth(),color=muted,fontSize=13.sp,lineHeight=18.sp,textAlign=TextAlign.Center)

@Composable fun WebPage(repo:TransferRepository,exit:()->Unit) {
    val app=repo.app
    val session by app.web.session.collectAsState()
    if(session!=null) return WebLive(repo,exit)
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) scope.launch {
            val rows=withContext(Dispatchers.IO) { app.webDocuments(uris) }
            if(rows.isEmpty()) repo.files.notices.tryEmit("Seçilen dosyalar okunamadı") else app.web.start("web",rows)
        }
    }
    Page {
        EkranBasligi("Androp Web")
        PhotoFlow(Modifier.fillMaxWidth().height(170.dp))
        Text("iPhone'a, bilgisayara ya da tablete uygulama kurmadan, tarayıcıdan dosya gönder ve al.",color=muted,fontSize=15.sp,lineHeight=21.sp)
        CamKart({ picker.launch(arrayOf("*/*")) }) {
            Symbol(R.drawable.send,24)
            Column(Modifier.weight(1f)) { Line("Dosya gönder",size=16); Caption("Fotoğraf, video, belge ya da APK seç") }
        }
        CamKart({ app.web.start("web",emptyList()) }) {
            Symbol(R.drawable.receive,24)
            Column(Modifier.weight(1f)) { Line("Sadece dosya al",size=16); Caption("Karşı taraf sana yükler") }
        }
        Note("Dosyalar iki cihaz arasında doğrudan gider, internete çıkmaz. Wi‑Fi yoksa telefon kendi ağını açar.")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun WebApproval(web:WebShare) {
    val clients by web.clients.collectAsState()
    val c=clients.firstOrNull { it.access==Access.pending } ?: return
    key(c.token) {
        ModalBottomSheet(onDismissRequest={},sheetState=rememberModalBottomSheetState(true) { it!=SheetValue.Hidden },
            properties=ModalBottomSheetProperties(shouldDismissOnBackPress=false),containerColor=surface,shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=20.dp).navigationBarsPadding(),Arrangement.spacedBy(14.dp),Alignment.CenterHorizontally) {
                var remember by remember { mutableStateOf(false) }
                LinkFlow(remember,c.name)
                Heading("${c.name} bağlanmak istiyor",22)
                Note("Kod iki ekranda da aynıysa izin ver.")
                Text(c.code,Modifier.semantics { contentDescription=c.code.toList().joinToString(" ") },style=title.copy(fontSize=44.sp,letterSpacing=10.sp))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Line("Bu cihazı hatırla"); Caption("Bir daha kod sorulmaz. Yalnızca kendi bilgisayarında aç.") }
                    BlueSwitch(remember) { remember=it }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    AnaButon("Reddet",Modifier.weight(1f),false) { web.answer(c,false) }
                    AnaButon("İzin ver",Modifier.weight(1f)) { web.answer(c,true,remember) }
                }
            }
        }
    }
}

/** Açık bağlantının ekranı: önce bağlanma adımları, cihaz onaylanınca canlı durum. */
@Composable fun WebLive(repo:TransferRepository,exit:()->Unit) {
    val web=repo.app.web
    val session by web.session.collectAsState()
    val s=session ?: return
    val clients by web.clients.collectAsState()
    val friends=clients.filter { it.access==Access.ok }
    var code by rememberSaveable { mutableStateOf(false) }
    val title=when(s.mode) { "to"->"iPhone'a taşı"; "from"->"iPhone'dan taşı"; else->"Androp Web" }
    Page {
        EkranBasligi(title)
        when {
            s.error.isNotEmpty() -> {
                PhotoFlow(Modifier.fillMaxWidth().height(150.dp),s.mode!="web",s.mode=="from")
                Heading(s.error,18)
                AnaButon("Yeniden dene",Modifier.fillMaxWidth()) { web.connect(s.hotspot) }
                if(!s.hotspot && sdk>=26) AnaButon("Telefonun ağını aç",Modifier.fillMaxWidth(),false) { web.connect(true) }
                if(s.hotspot) AnaButon("Bağlı olduğum Wi‑Fi'yi kullan",Modifier.fillMaxWidth(),false) { web.connect(false) }
                AnaButon("Vazgeç",Modifier.fillMaxWidth(),false) { web.stop(); exit() }
            }
            s.url.isEmpty() -> {
                PhotoFlow(Modifier.fillMaxWidth().height(170.dp),s.mode!="web",s.mode=="from")
                Heading(if(s.hotspot) "Telefonun ağı açılıyor…" else "Hazırlanıyor…",20)
                AnaButon("Vazgeç",Modifier.fillMaxWidth(),false) { web.stop(); exit() }
            }
            friends.isEmpty() || code -> {
                Connect(web,s)
                if(friends.isNotEmpty()) AnaButon("Aktarıma dön",Modifier.fillMaxWidth(),false) { code=false }
                else AnaButon("Durdur",Modifier.fillMaxWidth(),false) { web.stop(); exit() }
            }
            else -> Live(repo,s,friends,{ code=true }) { web.stop(); exit() }
        }
    }
}

@Composable private fun ColumnScope.Connect(web:WebShare,s:WebSession) {
    val other=if(s.mode=="web") "Diğer cihaz" else "iPhone"
    var step by rememberSaveable(s.ssid) { mutableIntStateOf(if(s.hotspot) 0 else 1) }
    if(s.hotspot) Segments(listOf("1 · Ağa katıl","2 · Sayfayı aç"),step) { step=it }
    if(s.hotspot && step==0) {
        Heading("Önce bu ağa katılsın",20)
        Code(wifiCode(s.ssid,s.pass))
        Note(if(s.mode=="web") "Kamerayla kodu okut ve ağa katıl. Bilgisayarda Wi‑Fi listesinden bu ağı seç." else "iPhone kamerasını koda tut, çıkan \"Katıl\" yazısına dokun.")
        Group {
            Entry { Symbol(R.drawable.wifi); Column(Modifier.weight(1f)) { Caption("Ağ"); SelectionLine(s.ssid) } }
            Entry(1) { Symbol(R.drawable.shield); Column(Modifier.weight(1f)) { Caption("Şifre"); SelectionLine(s.pass) } }
        }
        AnaButon("Katıldı, devam et",Modifier.fillMaxWidth()) { step=1 }
        Note("Bu ağ yalnızca aktarım içindir, internet harcamaz. \"İnternet yok\" uyarısı çıkarsa bağlı kal.")
    } else {
        Heading("$other sayfayı açsın",20)
        Code(s.url+"/")
        SelectionLine((s.name.ifEmpty { s.url }).removePrefix("http://"),20)
        if(s.name.isNotEmpty()) Note("Açılmazsa: "+s.url.removePrefix("http://"))
        Note(if(s.mode=="web") "Kamerayla okut ya da bu adresi tarayıcının adres çubuğuna yaz." else "iPhone kamerasıyla okut, çıkan bağlantıya dokun. Safari'de açılır.")
        if(!s.hotspot) {
            Note("İki cihaz da aynı Wi‑Fi ağında olmalı.")
            if(sdk>=26) AnaButon("Aynı ağda değiller: telefonun ağını aç",Modifier.fillMaxWidth(),false) { web.connect(true) }
        }
    }
}
@Composable private fun SelectionLine(text:String,size:Int=15) {
    androidx.compose.foundation.text.selection.SelectionContainer { Text(text,color=ink,fontSize=size.sp) }
}

@Composable private fun ColumnScope.Live(repo:TransferRepository,s:WebSession,friends:List<WebClient>,code:()->Unit,stop:()->Unit) {
    val app=repo.app; val web=app.web
    val w by web.stats.collectAsState()
    val store by web.store.state.collectAsState()
    val items=web.host?.list?.collectAsState()?.value.orEmpty()
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) scope.launch { web.add(withContext(Dispatchers.IO) { app.webDocuments(uris) }) }
    }
    var speed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var last=0L
        while(true) { val now=web.stats.value.let { it.sent+it.received }; speed=if(last==0L) 0 else (speed+(now-last)*2)/3; last=now; delay(1000) }
    }
    val all=items.isNotEmpty() && w.downloaded.size>=items.size
    LaunchedEffect(all) { if(all && s.mode=="to") repo.haptic.play("done") }
    // Hatırlanan bilgisayar kodsuz bağlanınca önce bağ aydınlanır, sonra akış sahnesine geçilir.
    val known=friends.lastOrNull { it.known }
    var greet by remember(known?.token) { mutableStateOf(known!=null) }
    var lit by remember(known?.token) { mutableStateOf(false) }
    LaunchedEffect(known?.token) { if(known!=null) { lit=true; delay(4500); greet=false } }
    if(greet && known!=null) LinkFlow(lit,known.name,Modifier.fillMaxWidth().height(150.dp))
    else PhotoFlow(Modifier.fillMaxWidth().height(150.dp),s.mode!="web",s.mode=="from" || s.mode=="web" && w.received>w.sent)
    Heading(when {
        s.mode=="from" -> if(w.busy) "Geliyor" else if(w.files>0) "${w.files} dosya geldi" else "${friends.first().name} bağlandı"
        greet -> "${known?.name} tanındı"
        w.busy -> "Aktarılıyor"
        all && s.mode=="to" -> "Hepsi gönderildi"
        else -> friends.joinToString(" ve ") { it.name }+" bağlı"
    },22)
    if(w.busy) Caption("${mb(speed)}/s · ${w.current}")
    else Note(when {
        s.mode=="from" && w.files==0 -> "Ne taşınacağını iPhone'daki sayfadan seç."
        s.mode=="to" && w.downloaded.isEmpty() -> "iPhone'daki sayfada \"İndir\"e dokun."
        else -> "Bitene kadar iki cihazı yakın tut. Ekranı kapatabilirsin."
    })
    Group {
        var n=0
        if(items.isNotEmpty()) {
            Entry(n++) {
                Symbol(R.drawable.send)
                Column(Modifier.weight(1f)) { Line("Gönderilen"); Caption("${w.downloaded.size} / ${items.size} dosya · "+mb(w.sent)) }
                if(all) Symbol(R.drawable.tick,18)
            }
        }
        if(s.mode!="to") Entry(n++) {
            Symbol(R.drawable.receive)
            Column(Modifier.weight(1f)) { Line("Gelen"); Caption(if(w.files==0 && w.received==0L) "Henüz dosya yok" else "${w.files} dosya · "+mb(w.received)) }
        }
        if(store.state!="off") Entry(n++) {
            Symbol(R.drawable.search)
            Column(Modifier.weight(1f)) {
                Line("App Store listesi")
                Caption(when(store.state) {
                    "searching" -> "${store.checked} / ${store.total} uygulama arandı"
                    "error" -> "Arama için internet gerekli"
                    else -> "${store.items.count { it.found }} bulundu, ${store.items.count { !it.found }} bulunamadı"
                })
            }
        }
    }
    if(s.mode!="from") AnaButon("Dosya ekle",Modifier.fillMaxWidth(),icon=R.drawable.plus) { picker.launch(arrayOf("*/*")) }
    var writing by remember { mutableStateOf(false) }
    if(writing) NoteDialog({ writing=false }) { writing=false; web.say(it); repo.files.notices.tryEmit("Metin sayfada göründü") }
    if(s.mode=="web") AnaButon("Metin gönder",Modifier.fillMaxWidth(),false,icon=R.drawable.edit) { writing=true }
    AnaButon("Kodu yeniden göster",Modifier.fillMaxWidth(),false,click=code)
    AnaButon(if(w.busy) "Durdur" else "Bitir",Modifier.fillMaxWidth(),false,click=stop)
}

private class Haul(val photos:List<WebItem>,val videos:List<WebItem>,val files:List<WebItem>,val apps:List<Item>)

/** iPhone'a taşımadan önce neyin gideceğini seçtirir. */
@Composable fun MoveToIphone(repo:TransferRepository) {
    val app=repo.app; val ctx=LocalContext.current; val scope=rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val haul by produceState<Haul?>(null,reload) {
        value=withContext(Dispatchers.IO) { with(app) { Haul(runCatching { webMedia("photo") }.getOrDefault(emptyList()),runCatching { webMedia("video") }.getOrDefault(emptyList()),documents().map(::webItem),apps().filter { it.pkg!=packageName }) } }
    }
    var on by remember { mutableStateOf(setOf("photo","video")) }
    var extra by remember { mutableStateOf(listOf<WebItem>()) }
    var people by remember { mutableIntStateOf(-1) }
    var busy by remember { mutableStateOf(false) }
    fun flip(k:String) { on=if(k in on) on-k else on+k }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) scope.launch { extra=(extra+withContext(Dispatchers.IO) { app.webDocuments(uris) }).distinctBy { it.source }; on=on+"file" }
    }
    val contacts=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if(ok) scope.launch { people=withContext(Dispatchers.IO) { app.contactCount() }; if(people>0) on=on+"contact" } else repo.files.notices.tryEmit("Kişileri taşımak için izin gerekli")
    }
    val h=haul
    Heading("Neleri taşıyalım?",22)
    MediaAccess("Yalnızca izin verdiğin fotoğraflar taşınır") { reload++ }
    if(h==null) { Caption("Hazırlanıyor…"); return }
    val docs=h.files+extra
    @Composable fun row(k:String,icon:Int,name:String,detail:String,enabled:Boolean=true,click:()->Unit={ flip(k) }) {
        CamKart(click,k in on && enabled) { Symbol(icon); Column(Modifier.weight(1f)) { Line(name); Caption(detail) }; Choice(k in on && enabled) }
    }
    fun sum(rows:List<WebItem>)="${rows.size} öğe · "+mb(rows.sumOf { it.bytes })
    row("photo",R.drawable.photo,"Fotoğraflar",if(h.photos.isEmpty()) "Fotoğraf bulunamadı" else sum(h.photos),h.photos.isNotEmpty())
    row("video",R.drawable.video,"Videolar",if(h.videos.isEmpty()) "Video bulunamadı" else sum(h.videos),h.videos.isNotEmpty())
    row("file",R.drawable.doc,"Belgeler",if(docs.isEmpty()) "Dokun ve belgeleri seç" else sum(docs),docs.isNotEmpty()) { if(docs.isEmpty()) picker.launch(arrayOf("*/*")) else flip("file") }
    if(docs.isNotEmpty()) TextButton({ picker.launch(arrayOf("*/*")) }) { Text("Başka belge ekle",color=blue) }
    row("contact",R.drawable.phone,"Kişiler",if(people>=0) "$people kişi" else "Dokun ve izin ver",people>0) {
        if(people>0) flip("contact") else if(ctx.checkSelfPermission(READ_CONTACTS)==0) scope.launch { people=withContext(Dispatchers.IO) { app.contactCount() }; if(people>0) on=on+"contact" } else contacts.launch(READ_CONTACTS)
    }
    row("app",R.drawable.search,"Uygulama listesi",if(h.apps.isEmpty()) "Uygulama bulunamadı" else "${h.apps.size} uygulamanın App Store karşılığı aranır",h.apps.isNotEmpty())
    if("app" in on) Note("Uygulama adları arama için Apple'a gönderilir ve internet kullanır. Uygulamaları iPhone'da sen indirirsin.")
    val rows=(if("photo" in on) h.photos else emptyList())+(if("video" in on) h.videos else emptyList())+(if("file" in on) docs else emptyList())
    AnaButon(if(busy) "Hazırlanıyor…" else "Devam et",Modifier.fillMaxWidth(),enabled=!busy && (rows.isNotEmpty() || "contact" in on && people>0 || "app" in on && h.apps.isNotEmpty())) {
        busy=true
        scope.launch {
            val book=if("contact" in on && people>0) withContext(Dispatchers.IO) { runCatching { app.contactFile() }.getOrNull() } else null
            if("contact" in on && people>0 && book==null) repo.files.notices.tryEmit("Kişiler okunamadı, diğerleri hazır")
            app.web.start("to",rows+listOfNotNull(book),if("app" in on) h.apps else emptyList())
            busy=false
        }
    }
}
