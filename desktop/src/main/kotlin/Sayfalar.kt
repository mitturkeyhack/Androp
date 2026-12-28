package com.erkamyazilim.androp

import androidx.compose.foundation.interaction.*
import androidx.compose.ui.draw.clip
import java.time.Instant
import java.time.format.DateTimeFormatter
import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import java.awt.Desktop
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import javax.swing.*
import kotlinx.coroutines.*

private val calistirilabilir="exe msi bat cmd com scr ps1 vbs vbe js jse wsf wsh hta lnk url reg jar pif cpl msc appx msix".split(" ").toSet()
fun ac(d:File,klasor:Boolean=false){
    runCatching {
        val masa=Desktop.getDesktop()
        if(klasor && masa.isSupported(Desktop.Action.BROWSE_FILE_DIR)) masa.browseFileDirectory(d)
        else masa.open(if(klasor) d.parentFile else d)
    }.onFailure { JOptionPane.showMessageDialog(null,it.message) }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Kayit(a:Record,kisa:Boolean=false){
    val r=LocalRenk.current
    val dosya=File(a.path)
    val klasor=a.incoming && dosya.extension.lowercase() in calistirilabilir
    val (ikon,c)=when(a.item.kind){
        "image" -> "photo" to Color(0xffffb577)
        "video" -> "play" to Color(0xff9486ff)
        "app" -> "apps" to Color(0xff65deba)
        else -> "doc" to Color(0xff62bbff)
    }
    val kaynak=remember { MutableInteractionSource() }
    val ust by kaynak.collectIsHoveredAsState()
    val odak by kaynak.collectIsFocusedAsState()
    Row(Modifier.fillMaxWidth().height(62.dp).hoverable(kaynak).combinedClickable(
        interactionSource=kaynak,indication=LocalIndication.current,
        onClick={if(kisa) ac(dosya,klasor)},onDoubleClick={ac(dosya,klasor)})
        .padding(horizontal=15.dp),Arrangement.spacedBy(11.dp),Alignment.CenterVertically){
        Box(Modifier.size(32.dp).background(c,RoundedCornerShape(8.dp)),Alignment.Center){Simge(ikon,24.dp,koyu.zemin)}
        Column(Modifier.weight(1f)){
            Y(a.item.name)
            Y("${a.from} · ${boy(a.item.size)}",12,r.soluk,kalin=false)
        }
        if(kisa) Simge("tick",18.dp,r.mavi)
        else if(ust || odak) Tus(L("Klasörde göster","Show in folder"),ikon="folder"){ac(File(a.path),true)}
        else Y(remember(a.time){Instant.ofEpochMilli(a.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))},13,r.soluk)
    }
}
@Composable private fun Ayir(){
    HorizontalDivider(Modifier.padding(horizontal=18.dp),thickness=1.dp,color=LocalRenk.current.kenar)
}
@Composable private fun Grup(t:String,icerik:@Composable ColumnScope.()->Unit){
    val r=LocalRenk.current
    Y(t,12,r.soluk,Modifier.padding(start=8.dp,top=14.dp,bottom=9.dp))
    Column(Modifier.fillMaxWidth().kart(r),content=icerik)
}
@Composable private fun Satir(t:String,alt:String,son:@Composable ()->Unit){
    Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal=18.dp),Arrangement.spacedBy(6.dp),Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Y(t,15)
            Y(alt,12,LocalRenk.current.soluk,kalin=false,satir=2)
        }
        son()
    }
}
@Composable fun Sayfa(i:Int,s:Settings,a:Ayar?,p:List<Peer>){
    val r=LocalRenk.current
    Column(Modifier.fillMaxSize().padding(start=8.dp,end=36.dp,top=16.dp,bottom=16.dp)){
        if(i==1){Kutu(s);return@Column}
        Y(menu[i].second,27,m=Modifier.padding(start=8.dp,bottom=14.dp))
        Row(Modifier.verticalScroll(rememberScrollState()),Arrangement.spacedBy(20.dp)){
            val m=Modifier.weight(1f)
            if(i==2) Cihazlar(m,s,a,p) else Ayarlar(m,s,a)
        }
    }
}
@Composable private fun Kutu(s:Settings){
    val r=LocalRenk.current
    var filtre by remember { mutableStateOf("") }
    var yon by remember { mutableIntStateOf(0) }
    var tur by remember { mutableIntStateOf(-1) }
    val liste=remember(s.history,yon,filtre){s.history.filter { it.incoming==(yon==0) && (it.item.name.contains(filtre,true)||it.from.contains(filtre,true)) }}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Y(L("Gelen kutusu","Inbox"),27,m=Modifier.padding(start=8.dp))
        Row(Modifier.weight(1f).height(42.dp).kart(r).padding(start=12.dp),verticalAlignment=Alignment.CenterVertically){
            Simge("search",18.dp,r.soluk)
            Alan(filtre,Modifier.fillMaxWidth(),L("Ara","Search")){filtre=it}
        }
        Secenek(listOf(L("Alınanlar","Received"),L("Gönderilenler","Sent")),yon,Modifier.width(310.dp)){yon=it}
    }
    Row(Modifier.padding(top=22.dp),Arrangement.spacedBy(12.dp)){
        val adlar=listOf(L("Uygulamalar","Apps"),L("Fotoğraflar","Photos"),L("Videolar","Videos"),L("Belgeler","Documents"))
        listOf("apps","photo","play","doc").forEachIndexed { j,ikon->
            Column(Modifier.weight(1f).height(104.dp).kart(r,if(tur==j)r.secili else r.cam).tikla {tur=if(tur==j)-1 else j}.padding(18.dp),Arrangement.SpaceBetween){
                Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween){
                    Simge(ikon,25.dp,r.mavi)
                    Y(liste.count { it.item.kind==kinds[j] }.toString(),19)
                }
                Y(adlar[j],15)
            }
        }
    }
    val sonuc=liste.filter { tur<0 || it.item.kind==kinds[tur] }
    if(sonuc.isEmpty()){
        Column(Modifier.fillMaxSize(),Arrangement.spacedBy(12.dp,Alignment.CenterVertically),Alignment.CenterHorizontally){
            Damla(64.dp,r.mavi)
            Y(L("Burada henüz dosya yok","No files here yet"),15,r.soluk)
        }
    }else{
        val bugun=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        LazyColumn {
            for(yeni in listOf(true,false)){
                val grup=sonuc.filter { (it.time>=bugun)==yeni }
                if(grup.isEmpty())continue
                item {Y(if(yeni)L("Bugün","Today") else L("Daha önce","Earlier"),18,m=Modifier.padding(8.dp,14.dp))}
                itemsIndexed(grup){j,k->
                    val ust=if(j==0)22.dp else 0.dp
                    val alt=if(j==grup.lastIndex)22.dp else 0.dp
                    Column(Modifier.clip(RoundedCornerShape(ust,ust,alt,alt)).background(r.cam)){
                        if(j>0)Ayir()
                        Kayit(k)
                    }
                }
            }
        }
    }
}
@Composable private fun Cihazlar(m:Modifier,s:Settings,a:Ayar?,p:List<Peer>){
    val r=LocalRenk.current
    var ad by remember(s.name){mutableStateOf(s.name)}
    Column(m){
        Row(Modifier.fillMaxWidth().height(96.dp).kart(r,k=24).padding(horizontal=18.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically){
            Box(Modifier.size(60.dp).background(r.secili,CircleShape),Alignment.Center){Simge("lap",30.dp,r.mavi)}
            Column(Modifier.weight(1f)){
                Y(L("Bu cihaz","This device"),13,r.soluk,Modifier.padding(start=8.dp))
                Alan(ad,Modifier.fillMaxWidth()){ad=it.replace("|","").take(60)}
                Y(if(s.visible)L("Görünür","Visible") else L("Gizli","Hidden"),13,r.mavi,Modifier.padding(start=8.dp))
            }
            if(ad.isNotBlank() && ad!=s.name)Tus(L("Kaydet","Save"),on=true){a?.change { it.copy(name=ad.trim()) }}
        }
        Grup(L("GÜVENİLEN CİHAZLAR","TRUSTED DEVICES")){
            if(s.trusted.isEmpty())Y(L("Henüz güvenilen cihaz yok","No trusted devices yet"),m=Modifier.padding(18.dp))
            s.trusted.entries.forEachIndexed { j,(id,d)->
                if(j>0)Ayir()
                val yakin=p.find { it.id==id }
                Row(Modifier.fillMaxWidth().height(74.dp).padding(horizontal=14.dp),Arrangement.spacedBy(10.dp),Alignment.CenterVertically){
                    Box(Modifier.size(42.dp).background(palet.getOrElse(yakin?.color?:0){palet.first()},CircleShape),Alignment.Center){Y(d.name.take(1),20,koyu.zemin)}
                    Column(Modifier.weight(1f)){
                        Y(d.name,15)
                        Y((if(yakin!=null)L("Yakında","Nearby") else L("Çevrimdışı","Offline"))+" · "+L("Her zaman kabul et","Always accept"),12,r.soluk,satir=2)
                    }
                    Y(L("Unut","Forget"),13,r.mavi,Modifier.tikla { a?.change { it.copy(trusted=it.trusted-id,keys=it.keys-id) }}.padding(5.dp))
                    Salter(d.auto){v->a?.change { it.copy(trusted=it.trusted+(id to d.copy(auto=v))) }}
                }
            }
        }
    }
    Column(m){
        Grup(L("BAĞLAN","CONNECT")){
            listOf(L("Telefonunda Androp’u aç","Open Androp on your phone"),L("Aynı Wi-Fi’ye ya da telefonunun hotspot’una bağlan","Join the same Wi-Fi or your phone’s hotspot"),L("Paylaş ekranında cihazını seç","Select your device on Share")).forEachIndexed { j,t->
                if(j>0)Ayir()
                Row(Modifier.height(84.dp).padding(horizontal=20.dp),Arrangement.spacedBy(14.dp),Alignment.CenterVertically){
                    Y("${j+1}",20,r.mavi)
                    Y(t,15,satir=3)
                }
            }
        }
    }
}
@Composable private fun Ayarlar(m:Modifier,s:Settings,a:Ayar?){
    val r=LocalRenk.current
    val scope=rememberCoroutineScope()
    var baslat by remember { mutableStateOf(false) }
    var mesgul by remember { mutableStateOf(true) }
    LaunchedEffect(a){
        if(win && a!=null)baslat=withContext(Dispatchers.IO){kayitDefteri(null)}
        mesgul=false
    }
    Column(m){
        Grup(L("PAYLAŞIM","SHARING")){
            Satir(L("Görünürlük","Visibility"),L("Yakındaki cihazlar seni görebilir","Nearby devices can see you")){
                Salter(s.visible){v->a?.change { it.copy(visible=v) }}
            }
            Ayir()
            Satir(L("Kayıt yeri","Save folder"),L("Gelen dosyalar buraya iner","Received files go here")){
                Y(File(s.folder).name.ifBlank { s.folder },13,r.mavi,Modifier.widthIn(max=120.dp).tikla {
                    JFileChooser(s.folder).apply {
                        fileSelectionMode=JFileChooser.DIRECTORIES_ONLY
                        if(showOpenDialog(null)==JFileChooser.APPROVE_OPTION) a?.change { it.copy(folder=selectedFile.absolutePath) }
                    }
                }.padding(vertical=12.dp))
            }
        }
        Grup(L("BİLGİSAYAR","COMPUTER")){
            if(win){
                Satir(L("Açılışta başlat","Launch at startup"),L("Simge hep hazır dursun","Keep the tray icon available")){
                    Salter(baslat){v->if(!mesgul){
                        mesgul=true
                        scope.launch {
                            if(withContext(Dispatchers.IO){kayitDefteri(v)})baslat=v
                            else JOptionPane.showMessageDialog(null,L("Başlangıç ayarı değişmedi","Startup setting unchanged"))
                            mesgul=false
                        }
                    }}
                }
                Ayir()
            }
            Satir(s.name,L("Bu cihaz","This device")){Y("Androp "+Ayar::class.java.getResource("/surum.txt")?.readText().orEmpty().trim(),13,r.soluk)}
        }
    }
    Column(m){
        Grup(L("GÖRÜNÜM VE SES","APPEARANCE AND SOUND")){
            Satir(L("Tema","Theme"),L("Uygulama görünümü","Appearance")){
                Secenek(listOf(L("Sistem","System"),L("Açık","Light"),L("Koyu","Dark")),s.theme,Modifier.width(198.dp)){j->a?.change { it.copy(theme=j) }}
            }
            Ayir()
            Satir(L("Renk","Color"),L("Cihaz simgesi","Device icon")){
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    palet.forEachIndexed { j,c->
                        Box(Modifier.size(26.dp).clip(CircleShape).background(c).tikla { a?.change { it.copy(color=j) } },Alignment.Center){
                            if(j==s.color)Simge("tick",18.dp,koyu.zemin)
                        }
                    }
                }
            }
            Ayir()
            Satir(L("Bitiş sesi","Completion sound"),L("Aktarım tamamlanınca","When a transfer finishes")){
                Salter(s.feedback){v->a?.change { it.copy(feedback=v) }}
            }
        }
    }
}
