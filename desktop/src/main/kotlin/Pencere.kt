package com.erkamyazilim.androp

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.*
import java.awt.Frame
import java.awt.Toolkit
import java.awt.FileDialog
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.net.URI
import java.nio.file.*
import kotlinx.coroutines.*

val menu=listOf("drop" to L("Paylaş","Share"),"inbox" to L("Gelen","Inbox"),"phones" to L("Cihazlar","Devices"),"gear" to L("Ayarlar","Settings"))
class Masa(val a:Ayar?=null,val motor:Motor?=null){
    var pencere:Frame?=null
    var al by mutableStateOf(false)
    var sayfa by mutableStateOf(0)
    var yollar by mutableStateOf(emptyList<Path>())
    var hedef by mutableStateOf<Peer?>(null)
    var metin by mutableStateOf<String?>(null)
    var ust by mutableStateOf<Peer?>(null)
    fun sec(l:List<Path>,p:Peer?=hedef){
        sayfa=0
        yollar=l
        hedef=p
        if(p!=null && l.isNotEmpty() && motor?.state?.value?.stage==Stage.Home){
            motor.gonder(p,l){ java.awt.EventQueue.invokeLater { if(yollar.isEmpty())yollar=l } }
            yollar=emptyList()
            hedef=null
        }
    }
    fun dosya(w:Frame){
        FileDialog(w,L("Gönder","Send")).apply {
            isMultipleMode=true
            isVisible=true
            if(files.isNotEmpty()) sec(files.map { it.toPath() })
            dispose()
        }
    }
    fun pano(dogrudan:Boolean){
        val b=Toolkit.getDefaultToolkit().systemClipboard
        if(dogrudan && b.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)){
            sec((b.getData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>().map { it.toPath() })
        }else{
            metin=runCatching { b.getData(DataFlavor.stringFlavor) as String }.getOrDefault("")
            if(dogrudan && !metin.isNullOrBlank()) yaz()
        }
    }
    fun yaz(){
        val yol=Files.createTempFile("Androp-", ".txt")
        Files.writeString(yol,metin!!)
        metin=null
        sec(listOf(yol))
    }
}
@OptIn(ExperimentalComposeUiApi::class)
@Suppress("DEPRECATION","DEPRECATION_ERROR")
@Composable fun Masa.Ekran(s:Settings,d:State,r:Renkler){
    var konum by remember { mutableStateOf(Offset.Zero) }
    var imlec by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(d.peers){if(d.peers.none { it.id==hedef?.id }) hedef=null}
    val tema=if(r.acik) lightColorScheme(primary=r.mavi) else darkColorScheme(primary=r.mavi)
    CompositionLocalProvider(LocalRenk provides r){
        MaterialTheme(colorScheme=tema){
            CompositionLocalProvider(LocalContentColor provides r.yazi){
                Row(Modifier.fillMaxSize().background(r.zemin).onExternalDrag(
                    onDragStart={sayfa=0; imlec=it.dragPosition-konum},
                    onDrag={imlec=it.dragPosition-konum},
                    onDragExit={imlec=null;ust=null},
                    onDrop={
                        val l=(it.dragData as? DragData.FilesList)?.readFiles()?.mapNotNull { u->runCatching { Path.of(URI(u)) }.getOrNull() }
                        if(!l.isNullOrEmpty())sec(l,ust?:hedef)
                        imlec=null
                        ust=null
                    }
                )){
                    Box(Modifier.padding(16.dp).width(84.dp).height(312.dp).kart(r,r.kart,30).padding(6.dp)){
                        val y by animateDpAsState(76.dp*sayfa,tween(sure))
                        Box(Modifier.offset(y=y).fillMaxWidth().height(70.dp).background(r.secili,RoundedCornerShape(26.dp)))
                        Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                        menu.forEachIndexed { i,(ikon,t)->
                            val c=if(i==sayfa)r.mavi else r.soluk
                            Column(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(26.dp)).tikla { sayfa=i },
                                Arrangement.spacedBy(4.dp,Alignment.CenterVertically),Alignment.CenterHorizontally){
                                if(i==0)Damla(24.dp,c) else Simge(ikon,24.dp,c)
                                Y(t,12,c)
                            }
                        }
                    }
                    }
                    Crossfade(sayfa,Modifier.weight(1f),tween(sure)){ ekran->
                    if(ekran!=0) Sayfa(ekran,s,a,d.peers)
                    else Row(Modifier.fillMaxSize()){
                        Box(Modifier.weight(1f).fillMaxHeight(),Alignment.Center){
                            if(d.stage==Stage.Home){
                                Orgu(cihazlar=d.peers,secili=hedef?.id,baglanan=d.peer?.id,imlec=imlec,
                                    sec={sec(yollar,if(hedef?.id==it.id)null else it)},uzerinde={ust=it},
                                    modifier=Modifier.fillMaxSize().onGloballyPositioned { konum=it.positionInRoot() })
                                Row(Modifier.align(Alignment.TopCenter).padding(top=25.dp).background(r.secili,RoundedCornerShape(24.dp)).tikla {
                                    a?.change { it.copy(visible=!it.visible) }
                                }.padding(15.dp,8.dp),Arrangement.spacedBy(8.dp),Alignment.CenterVertically){
                                    Simge("eye",18.dp,r.mavi)
                                    Y(if(s.visible)L("Herkese görünür","Visible to everyone") else L("Gizli","Hidden"),14,r.mavi)
                                }
                                var toplam by remember { mutableStateOf("") }
                                LaunchedEffect(yollar){
                                    val l=yollar
                                    toplam=""
                                    if(l.isNotEmpty()) toplam=withContext(Dispatchers.IO){
                                        runCatching { boy(l.sumOf { path->Files.walk(path).use { ak->ak.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum() } }) }.getOrDefault("—")
                                    }
                                }
                                Row(Modifier.align(Alignment.BottomCenter).padding(bottom=22.dp).kart(r,r.kart).padding(14.dp,8.dp),Arrangement.spacedBy(8.dp),Alignment.CenterVertically){
                                    if(yollar.isNotEmpty()){
                                        Y("${yollar.size} "+L("öğe","items")+" · $toplam\n"+L("Göndermek için cihaza tıkla","Click a device to send"),12,r.soluk,Modifier.weight(1f),satir=2)
                                        Y(L("Vazgeç","Cancel"),13,r.mavi,Modifier.tikla { sec(emptyList(),null) })
                                    }else Y("●  "+(hedef?.name?:L("Dosyaları bir cihaza bırak","Drop files on a device")),13,r.soluk)
                                }
                            }else Akis(d,s)
                        }
                        Column(Modifier.padding(start=20.dp,end=20.dp,top=22.dp).width(292.dp)){
                            if(d.stage==Stage.Home){
                                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                    Tus(L("Gönder","Send"),Modifier.weight(1f).height(52.dp),true,"send"){pencere?.let(::dosya)}
                                    Tus(L("Teslim al","Receive"),Modifier.weight(1f).height(52.dp),ikon="take"){
                                        a?.change { it.copy(visible=true) }
                                        sec(emptyList(),null)
                                        al=true
                                    }
                                }
                                Row(Modifier.padding(vertical=14.dp).fillMaxWidth().height(66.dp).kart(r).tikla { pano(false) }.padding(horizontal=18.dp),Arrangement.spacedBy(16.dp),Alignment.CenterVertically){
                                    Simge("edit",21.dp,r.mavi)
                                    Column { Y(L("Metin, bağlantı ya da pano","Text, link or clipboard"));Y(L("Yaz, yapıştır ve gönder","Type, paste and send"),12,r.soluk) }
                                }
                            }
                            Y(L("SON AKTARIMLAR","RECENT TRANSFERS"),12,r.soluk,Modifier.padding(horizontal=6.dp,vertical=10.dp))
                            Column(Modifier.fillMaxWidth().kart(r)){
                                if(s.history.isEmpty())Y(L("Henüz aktarım yok","No transfers yet"),13,r.soluk,Modifier.padding(16.dp))
                                s.history.take(3).forEachIndexed { i,t->
                                    if(i>0)HorizontalDivider(Modifier.padding(horizontal=16.dp),color=r.kenar)
                                    Kayit(t,true)
                                }
                            }
                        }
                    }
                }
                }
                motor?.let { m->
                    val mesaj by m.uyari.collectAsState()
                    mesaj?.let { t->AlertDialog({m.uyari.value=null},confirmButton={Tus(L("Tamam","OK")){m.uyari.value=null}},
                        text={Text(t)}) }
                }
                if(al && d.stage==Stage.Home) AlertDialog({al=false},confirmButton={Tus(L("Tamam","OK")){al=false}},
                    text={Text(L("Diğer cihazda Gönder’e dokun ve ${s.name} cihazını seç.","Tap Send on the other device and choose ${s.name}."))})
                metin?.let { t->AlertDialog({metin=null},confirmButton={if(t.isNotBlank())Tus(L("Gönder","Send"),on=true){yaz()}},
                    dismissButton={Tus(L("Vazgeç","Cancel")){metin=null}},text={Alan(t,Modifier.height(160.dp).kart(r),tek=false){metin=it}}) }
            }
        }
    }
}
@Composable fun Masa.Akis(d:State,s:Settings){
    val r=LocalRenk.current
    val son=d.stage==Stage.Done
    val teklif=d.stage==Stage.Offer
    val su=son || d.stage==Stage.Active
    val ad=d.peer?.name.orEmpty()
    val hiz=if(son)(d.sessionBytes?:d.bytes).toDouble()/d.seconds.coerceAtLeast(1) else d.speed
    val oran=boy(hiz.toLong())+L("/sn","/s")
    var guven by remember(d.stage){mutableStateOf(false)}
    Box(Modifier.fillMaxSize().padding(vertical=16.dp).kart(r,r.kart,24),Alignment.Center){
        if(su) Girdap(d.progress,!d.incoming,son,when(d.items.firstOrNull()?.kind){"image"->1;"video"->2;else->0},Modifier.fillMaxSize())
        CompositionLocalProvider(LocalRenk provides if(su)koyu else r){
            Column(Modifier.fillMaxWidth().padding(horizontal=22.dp),Arrangement.spacedBy(6.dp),Alignment.CenterHorizontally){
                if(son){
                    Spacer(Modifier.fillMaxHeight(.46f))
                    Y(if(d.incoming)L("Alındı","Received") else L("Gönderildi","Sent"),24,Color.White)
                    Y("${d.items.size} "+L("öğe","items")+" · ${boy(d.total)} · ${d.seconds} "+L("sn","s")+" · $oran")
                }else if(su){
                    val yuzde=kotlin.math.round(100*d.progress).toInt()
                    Y(L("%$yuzde","$yuzde%"),52,Color.White)
                    val yon=when {
                        d.incoming->L("$ad üzerinden alınıyor","Receiving from $ad")
                        ad.endsWith("telefonu")->L("${ad}na gidiyor","Sending to $ad")
                        else->L("Gönderiliyor · $ad","Sending to $ad")
                    }
                    Y(if(d.paused)L("Duraklatıldı","Paused") else yon,16,Color.White)
                    val sn=if(hiz>0)kotlin.math.ceil((d.total-d.bytes)/hiz).toLong() else 0
                    val kalan=if(sn>0)L(" · $sn sn kaldı"," · $sn s left") else ""
                    val toplam=boy(d.total)
                    val miktar=boy(d.bytes).removeSuffix(" "+toplam.substringAfterLast(' '))
                    Y("$miktar / $toplam · $oran$kalan",14,koyu.yazi)
                }else{
                    val renk=palet.getOrElse(d.peer?.color?:0){palet.first()}
                    Box(Modifier.size(76.dp).background(renk,RoundedCornerShape(50)),Alignment.Center){Y(ad.take(1),32,koyu.zemin)}
                    Y(ad,24)
                    val ozet="${d.items.size} "+L("dosya","files")+" · "+boy(d.total)
                    Y(when {
                        teklif->L("$ozet göndermek istiyor","Wants to send $ozet")
                        d.stage==Stage.Lost->L("Bağlantı koptu, yeniden bağlanıyor","Connection lost, reconnecting")
                        d.preparing->L("Hazırlanıyor","Preparing")
                        else->L("Onay bekleniyor","Waiting for approval")
                    },16,r.soluk)
                    if(!teklif)Y(ozet,14,r.soluk)
                    if(d.code.isNotBlank()){
                        Column(Modifier.padding(vertical=10.dp).fillMaxWidth().kart(r).padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Y(L("Telefondaki kod aynı mı?","Does the code match your phone?"),14,r.soluk)
                            Text(d.code.filter(Char::isDigit).chunked(3).joinToString(" "),color=r.mavi,fontFamily=baslik,fontSize=34.sp,letterSpacing=3.sp)
                        }
                    }
                    if(teklif){
                        Y(d.items.joinToString(", ",limit=3){it.name},13,r.soluk)
                        Row(Modifier.fillMaxWidth().height(52.dp),verticalAlignment=Alignment.CenterVertically){
                            Y(L("Bu cihaza her zaman güven","Always trust this device"),m=Modifier.weight(1f))
                            Salter(guven){guven=it}
                        }
                    }
                }
                if(d.skipped.isNotEmpty())Y("${d.skipped.size} "+L("öğe zaten var","already present"))
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(20.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                if(son){
                    Tus(L("Klasörü aç","Open folder")){
                        ac(if(d.incoming) File(s.folder) else File(d.items.firstOrNull()?.sources?.firstOrNull()?:s.folder).parentFile?:File(s.folder))
                    }
                    Tus(L("Bitti","Done"),on=true){motor?.sifirla()}
                }else if(teklif){
                    val m=Modifier.weight(1f).height(52.dp)
                    Tus(L("Reddet","Decline"),m){motor?.reddet()}
                    Tus(L("Kabul et","Accept"),m,true){motor?.kabul(guven)}
                }else{
                    if(su)Tus(if(d.paused)L("Sürdür","Resume") else L("Duraklat","Pause")){motor?.duraklat()}
                    Tus(L("İptal","Cancel")){motor?.iptal()}
                }
            }
        }
    }
}
