package com.erkamyazilim.androp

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
    val (ikon,c)=when(a.item.kind){
        "image" -> "photo" to Color(0xffffb577)
        "video" -> "play" to Color(0xff9486ff)
        "app" -> "apps" to Color(0xff65deba)
        else -> "doc" to Color(0xff62bbff)
    }
    Row(Modifier.fillMaxWidth().height(62.dp).combinedClickable(onClick={if(kisa) ac(File(a.path))},
        onDoubleClick={ac(File(a.path))}).padding(horizontal=15.dp),Arrangement.spacedBy(11.dp),Alignment.CenterVertically){
        Box(Modifier.size(32.dp).background(c,RoundedCornerShape(8.dp)),Alignment.Center){Simge(ikon,24.dp,koyu.zemin)}
        Column(Modifier.weight(1f)){
            Y(a.item.name)
            Y("${a.from} · ${boy(a.item.size)}",12,r.soluk,kalin=false)
        }
        if(kisa) Simge("tick",18.dp,r.mavi)
        else Tus(L("Klasörde göster","Show in folder"),ikon="folder"){ac(File(a.path),true)}
    }
}
@Composable fun Sayfa(i:Int,s:Settings,a:Ayar?,p:List<Peer>){
    val r=LocalRenk.current
    var filtre by remember { mutableStateOf("") }
    var gelen by remember { mutableStateOf(true) }
    var ad by remember(s.name){mutableStateOf(s.name)}
    var baslat by remember { mutableStateOf(win && a!=null && kayitDefteri(null)) }
    LazyColumn(Modifier.fillMaxSize().padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        item { Y(menu[i].second,27) }
        if(i==1){
            item {
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                    OutlinedTextField(filtre,{filtre=it},Modifier.weight(1f),placeholder={Y(L("Ara","Search"))},singleLine=true)
                    Tus(L("Alınan","Received"),on=gelen){gelen=true}
                    Tus(L("Gönderilen","Sent"),on=!gelen){gelen=false}
                }
            }
            val bugun=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val liste=s.history.filter { it.incoming==gelen && (it.item.name.contains(filtre,true)||it.from.contains(filtre,true)) }
            if(liste.isEmpty()) item { Y(L("Kayıt yok","No records"),c=r.soluk) }
            for(yeni in listOf(true,false)){
                val grup=liste.filter { (it.time>=bugun)==yeni }
                if(grup.isNotEmpty()) item { Y(if(yeni)L("BUGÜN","TODAY") else L("DAHA ÖNCE","EARLIER"),12,r.soluk) }
                items(grup){Box(Modifier.kart(r)){Kayit(it)}}
            }
        }else{
            item {
                Row(Modifier.fillMaxWidth().kart(r).padding(16.dp),Arrangement.spacedBy(14.dp),Alignment.CenterVertically){
                    Simge("lap",32.dp,r.mavi)
                    OutlinedTextField(ad,{ad=it.replace("|","").take(60)},Modifier.weight(1f),label={Text(L("Bu cihaz","This device"))},singleLine=true)
                    if(ad.isNotBlank() && ad!=s.name) Tus(L("Kaydet","Save"),on=true){a?.change { it.copy(name=ad.trim()) }}
                    else Y(if(s.visible)L("Görünür","Visible") else L("Gizli","Hidden"),13,r.mavi)
                }
            }
            if(i==2){
                item {Y(L("GÜVENİLEN CİHAZLAR","TRUSTED DEVICES"),12,r.soluk)}
                if(s.trusted.isEmpty()) item {Y(L("Henüz güvenilen cihaz yok","No trusted devices yet"))}
                s.trusted.forEach { (id,d)-> item(id){
                    val yakinda=p.find { it.id==id }
                    Row(Modifier.fillMaxWidth().kart(r).padding(16.dp),Arrangement.spacedBy(14.dp),Alignment.CenterVertically){
                        Box(Modifier.size(44.dp).background(palet[(yakinda?.color?:0)%palet.size],CircleShape),Alignment.Center){Y(d.name.take(1),20,koyu.zemin)}
                        Column(Modifier.weight(1f)){
                            Y(d.name,16)
                            Y(if(yakinda!=null)L("Şimdi yakında","Nearby") else L("Çevrimdışı","Offline"),13,r.mavi)
                        }
                        Y(L("Her zaman kabul et","Always accept"),13)
                        Switch(d.auto,{v->a?.change { it.copy(trusted=it.trusted+(id to d.copy(auto=v))) }})
                        Tus(L("Unut","Forget")){a?.change { it.copy(trusted=it.trusted-id,keys=it.keys-id) }}
                    }
                }}
            }else{
                item {
                    Column(Modifier.fillMaxWidth().kart(r).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Y(L("Renk","Color"),m=Modifier.weight(1f))
                            palet.take(6).forEachIndexed { j,c->
                                Box(Modifier.size(32.dp).background(c,CircleShape).clickable { a?.change { it.copy(color=j) } },Alignment.Center){
                                    if(j==s.color)Simge("tick",20.dp,koyu.zemin)
                                }
                            }
                        }
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Y(L("Tema","Theme"),m=Modifier.weight(1f))
                            listOf(L("Sistem","System"),L("Açık","Light"),L("Koyu","Dark")).forEachIndexed { j,t->Tus(t,on=s.theme==j){a?.change { it.copy(theme=j) }} }
                        }
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Y(s.folder,13,r.soluk,Modifier.weight(1f))
                            Tus(L("Kayıt klasörü","Save folder"),ikon="folder"){
                                JFileChooser(s.folder).apply {
                                    fileSelectionMode=JFileChooser.DIRECTORIES_ONLY
                                    if(showOpenDialog(null)==JFileChooser.APPROVE_OPTION) a?.change { it.copy(folder=selectedFile.absolutePath) }
                                }
                            }
                        }
                        Anahtar(L("Görünür","Visible"),s.visible){v->a?.change { it.copy(visible=v) }}
                        Anahtar(L("Bitiş sesi","Completion sound"),s.feedback){v->a?.change { it.copy(feedback=v) }}
                        if(win) Anahtar(L("Başlangıçta aç","Launch at startup"),baslat){v->
                            if(kayitDefteri(v)) baslat=v else JOptionPane.showMessageDialog(null,L("Başlangıç ayarı değişmedi","Startup setting unchanged"))
                        }
                        Y("Androp "+(Ayar::class.java.getResource("/surum.txt")?.readText()?.trim()?:""),13,r.soluk)
                    }
                }
            }
        }
    }
}
@Composable private fun Anahtar(t:String,v:Boolean,f:(Boolean)->Unit){
    Row(verticalAlignment=Alignment.CenterVertically){Y(t,m=Modifier.weight(1f));Switch(v,f)}
}
