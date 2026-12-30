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
            if(rows.isEmpty()) repo.files.notices.tryEmit(L("Seçilen dosyalar okunamadı","Couldn’t read the selected files")) else app.web.start("web",rows)
        }
    }
    Page {
        EkranBasligi("Androp Web")
        PhotoFlow(Modifier.fillMaxWidth().height(170.dp))
        Text(L("iPhone'a, bilgisayara ya da tablete uygulama kurmadan, tarayıcıdan dosya gönder ve al.","Send and receive files on an iPhone, computer or tablet in a browser. No app needed."),color=muted,fontSize=15.sp,lineHeight=21.sp)
        CamKart({ picker.launch(arrayOf("*/*")) }) {
            Symbol(R.drawable.send,24)
            Column(Modifier.weight(1f)) { Line(L("Dosya gönder","Send files"),size=16); Caption(L("Fotoğraf, video, belge ya da APK seç","Choose photos, videos, documents or APKs")) }
        }
        CamKart({ app.web.start("web",emptyList()) }) {
            Symbol(R.drawable.receive,24)
            Column(Modifier.weight(1f)) { Line(L("Sadece dosya al","Receive files only"),size=16); Caption(L("Karşı taraf sana yükler","The other device uploads to your phone")) }
        }
        Note(L("Dosyalar iki cihaz arasında doğrudan gider, internete çıkmaz. Wi‑Fi yoksa telefon kendi ağını açar.","Files go directly between devices without using the internet. If there’s no Wi‑Fi, your phone creates its own network."))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun WebApproval(web:WebShare) {
    val clients by web.clients.collectAsState()
    val c=clients.firstOrNull { it.access==Access.pending } ?: return
    key(c.token) {
        ModalBottomSheet(onDismissRequest={},sheetState=rememberModalBottomSheetState(true) { it!=SheetValue.Hidden },
            properties=ModalBottomSheetProperties(shouldDismissOnBackPress=false),containerColor=surface,shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=20.dp).navigationBarsPadding(),Arrangement.spacedBy(14.dp),Alignment.CenterHorizontally) {
                var remember by remember { mutableStateOf(false) }
                LinkFlow(remember,c.name)
                Heading(L("${c.name} bağlanmak istiyor","${c.name} wants to connect"),22)
                Note(L("Kod iki ekranda da aynıysa izin ver.","Allow if the codes match on both screens."))
                Text(c.code,Modifier.semantics { contentDescription=c.code.toList().joinToString(" ") },style=title.copy(fontSize=44.sp,letterSpacing=10.sp))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Line(L("Bu cihazı hatırla","Remember this device")); Caption(L("Bir daha kod sorulmaz. Yalnızca kendi bilgisayarında aç.","No code needed next time. Only use this on your own computer.")) }
                    BlueSwitch(remember,L("Bu cihazı hatırla","Remember this device")) { remember=it }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    AnaButon(L("Reddet","Decline"),Modifier.weight(1f),false) { web.answer(c,false) }
                    AnaButon(L("İzin ver","Allow"),Modifier.weight(1f)) { web.answer(c,true,remember) }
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
    val title=when(s.mode) { "to"->L("iPhone'a taşı","Move to iPhone"); "from"->L("iPhone'dan taşı","Move from iPhone"); else->"Androp Web" }
    Page {
        EkranBasligi(title)
        when {
            s.error.isNotEmpty() -> {
                PhotoFlow(Modifier.fillMaxWidth().height(150.dp),s.mode!="web",s.mode=="from")
                Heading(s.error,18)
                AnaButon(L("Yeniden dene","Try again"),Modifier.fillMaxWidth()) { web.connect(s.hotspot) }
                if(!s.hotspot && sdk>=26) AnaButon(L("Telefonun ağını aç","Start phone hotspot"),Modifier.fillMaxWidth(),false) { web.connect(true) }
                if(s.hotspot) AnaButon(L("Bağlı olduğum Wi‑Fi'yi kullan","Use current Wi‑Fi"),Modifier.fillMaxWidth(),false) { web.connect(false) }
                AnaButon(L("Vazgeç","Cancel"),Modifier.fillMaxWidth(),false) { web.stop(); exit() }
            }
            s.url.isEmpty() -> {
                PhotoFlow(Modifier.fillMaxWidth().height(170.dp),s.mode!="web",s.mode=="from")
                Heading(if(s.hotspot) L("Telefonun ağı açılıyor…","Starting hotspot…") else L("Hazırlanıyor…","Preparing…"),20)
                AnaButon(L("Vazgeç","Cancel"),Modifier.fillMaxWidth(),false) { web.stop(); exit() }
            }
            friends.isEmpty() || code -> {
                Connect(web,s)
                if(friends.isNotEmpty()) AnaButon(L("Aktarıma dön","Back to transfer"),Modifier.fillMaxWidth(),false) { code=false }
                else AnaButon(L("Durdur","Stop"),Modifier.fillMaxWidth(),false) { web.stop(); exit() }
            }
            else -> Live(repo,s,friends,{ code=true }) { web.stop(); exit() }
        }
    }
}

@Composable private fun ColumnScope.Connect(web:WebShare,s:WebSession) {
    val other=if(s.mode=="web") L("Diğer cihaz","Other device") else "iPhone"
    var step by rememberSaveable(s.ssid) { mutableIntStateOf(if(s.hotspot) 0 else 1) }
    if(s.hotspot) Segments(listOf(L("1 · Ağa katıl","1 · Join the network"),L("2 · Sayfayı aç","2 · Open the page")),step) { step=it }
    if(s.hotspot && step==0) {
        Heading(L("Önce bu ağa katılsın","Join this network first"),20)
        Code(wifiCode(s.ssid,s.pass))
        Note(if(s.mode=="web") L("Kamerayla kodu okut ve ağa katıl. Bilgisayarda Wi‑Fi listesinden bu ağı seç.","Scan the code with the camera to join. On a computer, select this network in Wi‑Fi settings.") else L("iPhone kamerasını koda tut, çıkan \"Katıl\" yazısına dokun.","Point the iPhone camera at the code and tap “Join”."))
        Group {
            Entry { Symbol(R.drawable.wifi); Column(Modifier.weight(1f)) { Caption(L("Ağ","Network")); SelectionLine(s.ssid) } }
            Entry(1) { Symbol(R.drawable.shield); Column(Modifier.weight(1f)) { Caption(L("Şifre","Password")); SelectionLine(s.pass) } }
        }
        AnaButon(L("Katıldı, devam et","Connected, continue"),Modifier.fillMaxWidth()) { step=1 }
        Note(L("Bu ağ yalnızca aktarım içindir, internet harcamaz. \"İnternet yok\" uyarısı çıkarsa bağlı kal.","This network is for transfers only and uses no data. Stay connected if you see “No internet”."))
    } else {
        Heading(L("$other sayfayı açsın","Open the page on $other"),20)
        Code(s.url+"/")
        SelectionLine((s.name.ifEmpty { s.url }).removePrefix("http://"),20)
        if(s.name.isNotEmpty()) Note(L("Açılmazsa: ","If it doesn’t open: ")+s.url.removePrefix("http://"))
        Note(if(s.mode=="web") L("Kamerayla okut ya da bu adresi tarayıcının adres çubuğuna yaz.","Scan with the camera or type this address in the browser’s address bar.") else L("iPhone kamerasıyla okut, çıkan bağlantıya dokun. Safari'de açılır.","Scan with the iPhone camera and tap the link to open it in Safari."))
        if(!s.hotspot) {
            Note(L("İki cihaz da aynı Wi‑Fi ağında olmalı.","Both devices must be on the same Wi‑Fi network."))
            if(sdk>=26) AnaButon(L("Aynı ağda değiller: telefonun ağını aç","On different networks? Start the phone hotspot"),Modifier.fillMaxWidth(),false) { web.connect(true) }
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
        s.mode=="from" -> if(w.busy) L("Geliyor","Receiving") else if(w.files>0) L("${w.files} dosya geldi","${w.files} file${if(w.files==1) "" else "s"} received") else L("${friends.first().name} bağlandı","${friends.first().name} connected")
        greet -> L("${known?.name} tanındı","${known?.name} recognized")
        w.busy -> L("Aktarılıyor","Transferring")
        all && s.mode=="to" -> L("Hepsi gönderildi","All sent")
        else -> friends.joinToString(L(" ve "," and ")) { it.name }+L(" bağlı"," connected")
    },22)
    if(w.busy) Caption("${mb(speed)}/s · ${w.current}",lines=2)
    else Note(when {
        s.mode=="from" && w.files==0 -> L("Ne taşınacağını iPhone'daki sayfadan seç.","Choose what to move on the iPhone page.")
        s.mode=="to" && w.downloaded.isEmpty() -> L("iPhone'daki sayfada \"İndir\"e dokun.","Tap “Download” on the iPhone page.")
        else -> L("Bitene kadar iki cihazı yakın tut. Ekranı kapatabilirsin.","Keep both devices close until the transfer finishes. You can turn off the screen.")
    })
    Group {
        var n=0
        if(items.isNotEmpty()) {
            Entry(n++) {
                Symbol(R.drawable.send)
                Column(Modifier.weight(1f)) { Line(L("Gönderilen","Sent")); Caption(L("${w.downloaded.size} / ${items.size} dosya · ","${w.downloaded.size} / ${items.size} file${if(items.size==1) "" else "s"} · ")+mb(w.sent)) }
                if(all) Symbol(R.drawable.tick,18)
            }
        }
        if(s.mode!="to") Entry(n++) {
            Symbol(R.drawable.receive)
            Column(Modifier.weight(1f)) { Line(L("Gelen","Received")); Caption(if(w.files==0 && w.received==0L) L("Henüz dosya yok","No files yet") else L("${w.files} dosya · ","${w.files} file${if(w.files==1) "" else "s"} · ")+mb(w.received)) }
        }
        if(store.state!="off") Entry(n++) {
            Symbol(R.drawable.search)
            Column(Modifier.weight(1f)) {
                Line(L("App Store listesi","App Store list"))
                Caption(when(store.state) {
                    "searching" -> L("${store.checked} / ${store.total} uygulama arandı","Checked ${store.checked} / ${store.total} app${if(store.total==1) "" else "s"}")
                    "error" -> L("Arama için internet gerekli","Internet required to search")
                    else -> L("${store.items.count { it.found }} bulundu, ${store.items.count { !it.found }} bulunamadı","${store.items.count { it.found }} found, ${store.items.count { !it.found }} not found")
                })
            }
        }
    }
    if(s.mode!="from") AnaButon(L("Dosya ekle","Add files"),Modifier.fillMaxWidth(),icon=R.drawable.plus) { picker.launch(arrayOf("*/*")) }
    var writing by remember { mutableStateOf(false) }
    if(writing) NoteDialog({ writing=false }) { writing=false; web.say(it); repo.files.notices.tryEmit(L("Metin sayfada göründü","Text is now on the page")) }
    if(s.mode=="web") AnaButon(L("Metin gönder","Send text"),Modifier.fillMaxWidth(),false,icon=R.drawable.edit) { writing=true }
    AnaButon(L("Kodu yeniden göster","Show code again"),Modifier.fillMaxWidth(),false,click=code)
    AnaButon(if(w.busy) L("Durdur","Stop") else L("Bitir","Finish"),Modifier.fillMaxWidth(),false,click=stop)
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
        if(ok) scope.launch { people=withContext(Dispatchers.IO) { app.contactCount() }; if(people>0) on=on+"contact" } else repo.files.notices.tryEmit(L("Kişileri taşımak için izin gerekli","Allow access to move contacts"))
    }
    val h=haul
    Heading(L("Neleri taşıyalım?","What would you like to move?"),22)
    MediaAccess(L("Yalnızca izin verdiğin fotoğraflar taşınır","Only photos you’ve allowed access to will move")) { reload++ }
    if(h==null) { Caption(L("Hazırlanıyor…","Preparing…")); return }
    val docs=h.files+extra
    @Composable fun row(k:String,icon:Int,name:String,detail:String,enabled:Boolean=true,click:()->Unit={ flip(k) }) {
        CamKart(click,k in on && enabled,choice=true) { Symbol(icon); Column(Modifier.weight(1f)) { Line(name); Caption(detail) }; Choice(k in on && enabled) }
    }
    fun sum(rows:List<WebItem>)=L("${rows.size} öğe · ","${rows.size} item${if(rows.size==1) "" else "s"} · ")+mb(rows.sumOf { it.bytes })
    row("photo",R.drawable.photo,L("Fotoğraflar","Photos"),if(h.photos.isEmpty()) L("Fotoğraf bulunamadı","No photos found") else sum(h.photos),h.photos.isNotEmpty())
    row("video",R.drawable.video,L("Videolar","Videos"),if(h.videos.isEmpty()) L("Video bulunamadı","No videos found") else sum(h.videos),h.videos.isNotEmpty())
    row("file",R.drawable.doc,L("Belgeler","Documents"),if(docs.isEmpty()) L("Dokun ve belgeleri seç","Tap to select documents") else sum(docs),docs.isNotEmpty()) { if(docs.isEmpty()) picker.launch(arrayOf("*/*")) else flip("file") }
    if(docs.isNotEmpty()) TextButton({ picker.launch(arrayOf("*/*")) }) { Text(L("Başka belge ekle","Add more documents"),color=blue) }
    row("contact",R.drawable.phone,L("Kişiler","Contacts"),if(people>=0) L("$people kişi","$people contact${if(people==1) "" else "s"}") else L("Dokun ve izin ver","Tap to allow"),people>0) {
        if(people>0) flip("contact") else if(ctx.checkSelfPermission(READ_CONTACTS)==0) scope.launch { people=withContext(Dispatchers.IO) { app.contactCount() }; if(people>0) on=on+"contact" } else contacts.launch(READ_CONTACTS)
    }
    row("app",R.drawable.search,L("Uygulama listesi","App list"),if(h.apps.isEmpty()) L("Uygulama bulunamadı","No apps found") else L("${h.apps.size} uygulamanın App Store karşılığı aranır","Search the App Store for ${h.apps.size} matching app${if(h.apps.size==1) "" else "s"}"),h.apps.isNotEmpty())
    if("app" in on) Note(L("Uygulama adları arama için Apple'a gönderilir ve internet kullanır. Uygulamaları iPhone'da sen indirirsin.","Search sends app names to Apple over the internet. Download the apps yourself on your iPhone."))
    val rows=(if("photo" in on) h.photos else emptyList())+(if("video" in on) h.videos else emptyList())+(if("file" in on) docs else emptyList())
    AnaButon(if(busy) L("Hazırlanıyor…","Preparing…") else L("Devam et","Continue"),Modifier.fillMaxWidth(),enabled=!busy && (rows.isNotEmpty() || "contact" in on && people>0 || "app" in on && h.apps.isNotEmpty())) {
        busy=true
        scope.launch {
            val book=if("contact" in on && people>0) withContext(Dispatchers.IO) { runCatching { app.contactFile() }.getOrNull() } else null
            if("contact" in on && people>0 && book==null) repo.files.notices.tryEmit(L("Kişiler okunamadı, diğerleri hazır","Couldn’t read contacts. Everything else is ready."))
            app.web.start("to",rows+listOfNotNull(book),if("app" in on) h.apps else emptyList())
            busy=false
        }
    }
}
