package com.erkamyazilim.androp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import java.awt.Dimension
import java.awt.Toolkit
import java.nio.file.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

fun main(args:Array<String>){
    val kip=args.firstOrNull()
    if(kip=="--sinama-ekran"){
        System.setProperty("androp.sakin","true")
        resimler(Path.of(args[1]))
        return
    }
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    var ayar:Ayar?=null
    try {
        if(kip=="--sinama-al" || kip=="--sinama-gonder"){
            val a=if(kip=="--sinama-al") Ayar(ayarDizini().resolve("sinama-al")) else Ayar()
            ayar=a
            Hat(scope,a,hosts=setOfNotNull(System.getenv("ANDROP_ADRES")?.let(java.net.InetAddress::getByName))).use { h->
                val motor=Motor(scope,a,h)
                runBlocking {
                    if(kip=="--sinama-al"){
                        if(!a.current.visible)a.change { it.copy(visible=true) }
                        motor.state.map { it.stage }.distinctUntilChanged().collect {
                            when(it){
                                Stage.Offer->motor.kabul(false)
                                Stage.Done->{sonuc(a,motor.state.value);motor.sifirla()}
                                else->Unit
                            }
                        }
                    }else withTimeout(300000){
                        val p=h.peers.first { it.isNotEmpty() }.first()
                        val bekle=async(start=CoroutineStart.UNDISPATCHED){
                            motor.state.dropWhile { it.stage==Stage.Home }.first { it.stage==Stage.Done || it.stage==Stage.Home }
                        }
                        motor.gonder(p,listOf(Path.of(args[1]).toAbsolutePath()))
                        val d=bekle.await()
                        check(d.stage==Stage.Done){"Aktarım tamamlanamadı"}
                        sonuc(a,d)
                    }
                }
            }
            return
        }
        val l=args.map { Path.of(it).toAbsolutePath() }
        Kapi().use { k->
            val istek=kotlinx.coroutines.channels.Channel<List<Path>>(kotlinx.coroutines.channels.Channel.UNLIMITED)
            if(!k.ilk(l){istek.trySend(it)})return
            val a=Ayar()
            ayar=a
            Hat(scope,a).use { h->
                val masa=Masa(a,Motor(scope,a,h))
                masa.sec(l)
                masa.calistir(istek.receiveAsFlow())
            }
        }
    }finally {scope.cancel();ayar?.close()}
}
private fun sonuc(a:Ayar,d:State){
    val hiz=(d.sessionBytes?:d.bytes)/1048576.0/d.seconds.coerceAtLeast(1)
    for(i in d.items+d.skipped){
        val kayit=a.current.history.find { it.item.id==i.id || (i in d.skipped && it.incoming && it.item.size==i.size && it.item.name==i.name) }?.item
        val sha=kayit?.sha256?.ifEmpty { null }?:i.sha256.ifEmpty { i.sources.firstOrNull()?.let { Path.of(it).sha() }?:"-" }
        println("${if(d.incoming)"ALINDI" else "GÖNDERİLDİ"} ${i.name} ${i.size} $sha ${"%.2f".format(hiz)} MB/sn")
    }
}
private fun Masa.calistir(istek:Flow<List<Path>>)=application(exitProcessOnExit=false){
    val ayar=requireNotNull(a)
    val m=requireNotNull(motor)
    val s by ayar.state.collectAsState()
    val d by m.state.collectAsState()
    var acikMi by remember { mutableStateOf(true) }
    var giris by remember { mutableStateOf(yollar.isEmpty()) }
    val durum=rememberWindowState(width=980.dp,height=620.dp)
    fun getir(){
        acikMi=true
        durum.isMinimized=false
        java.awt.EventQueue.invokeLater { pencere?.apply { toFront();requestFocus() } }
    }
    val tepsi=remember { Tepsi(ayar,::getir){exitApplication()} }
    DisposableEffect(Unit){onDispose { tepsi.close() }}
    LaunchedEffect(s.visible){tepsi.gor.state=s.visible}
    LaunchedEffect(Unit){istek.collect { getir();giris=false;if(it.isNotEmpty())sec(it,null) }}
    LaunchedEffect(d.stage,d.paused){
        if(win && d.stage==Stage.Active && !d.paused) withContext(Dispatchers.IO){
            val robot=runCatching { java.awt.Robot() }.getOrNull() ?: return@withContext
            var onceki=runCatching { java.awt.MouseInfo.getPointerInfo().location }.getOrNull()
            while(isActive){
                delay(50000)
                runCatching {
                    val p=java.awt.MouseInfo.getPointerInfo().location
                    if(p==onceki)robot.mouseMove(p.x,p.y)
                    onceki=p
                }
            }
        }
    }
    LaunchedEffect(d.stage){
        if(d.stage!=Stage.Home){sayfa=0;giris=false;al=false}
        if(d.stage==Stage.Offer){
            if(!acikMi || durum.isMinimized)tepsi.bildir(L("Gelen istek","Incoming request")+" · "+d.peer?.name)
            getir()
        }
        if(d.stage==Stage.Done && s.feedback)Toolkit.getDefaultToolkit().beep()
    }
    val simge=remember { androidx.compose.ui.graphics.painter.BitmapPainter(androidx.compose.ui.res.useResource("androp.png") { androidx.compose.ui.res.loadImageBitmap(it) }) }
    Window(onCloseRequest={
        if(tepsi.simge==null)exitApplication()
        else {
            acikMi=false
            if(ayarDizini().resolve("tepsi").toFile().createNewFile())tepsi.bildir(L("Androp tepside çalışıyor","Androp is running in the tray"))
        }
    },visible=acikMi,state=durum,title="Androp",icon=simge,onPreviewKeyEvent={
        if(it.type==KeyEventType.KeyDown && it.isCtrlPressed && metin==null && d.stage==Stage.Home && sayfa==0){
            when(it.key){
                Key.O->{pencere?.let(::dosya);true}
                Key.V->{pano(true);true}
                else->false
            }
        }else false
    }){
        DisposableEffect(window){pencere=window;window.minimumSize=Dimension(820,560);onDispose { pencere=null }}
        if(acikMi && !durum.isMinimized){
            val r=if(s.theme==2 || s.theme==0 && isSystemInDarkTheme()) koyu else acik
            if(giris)CompositionLocalProvider(LocalRenk provides r){Acilis({giris=false},Modifier.fillMaxSize().background(r.zemin))}
            else Ekran(s,d,r)
        }
    }
}
@OptIn(ExperimentalComposeUiApi::class)
private fun resimler(dir:Path){
    Files.createDirectories(dir)
    val p=listOf(Peer("a","Ece’nin telefonu",3,"a"),Peer("b","Salon tableti",1,"b","tablet"),Peer("c","Mert’in dizüstü",0,"c","pc"))
    val liste=listOf(Item("Sunum.pdf",12L*MIB,"file"),Item("Bayram.jpg",64L*MIB,"image"),Item("Tatil.mp4",412L*MIB,"video"))
    val s=Settings(name="Sadullah’ın bilgisayarı",trusted=p.associate { it.id to TrustedDevice(it.name,"",it!=p.last()) },
        history=liste.mapIndexed { i,t->Record(t,"",p[i].name,true) })
    for(r in listOf(koyu,acik))for(i in 0..6){
        val masa=Masa().apply { sayfa=if(i<4)i else 0 }
        val d=State(stage=when(i){4->Stage.Active;5->Stage.Done;6->Stage.Offer;else->Stage.Home},
            peer=if(i>=4)p.first() else null,peers=p,items=listOf(Item("Sunum.pdf",124L*MIB,"file")),incoming=i==6,
            bytes=(if(i==5)124L else 63L)*MIB,speed=24.0*MIB,seconds=5,code=if(i==6)"345 671" else "")
        val scene=ImageComposeScene(980,574){masa.Ekran(s,d,r)}
        try {
            repeat(4){ frame->
                scene.render(frame*16000000L).close()
                java.awt.EventQueue.invokeAndWait {}
            }
            scene.render(3000000000L).use { img->
                img.encodeToData()!!.use { Files.write(dir.resolve((if(r.acik)"acik" else "koyu")+"-$i.png"),it.bytes) }
            }
        }finally {scene.close()}
    }
}
