package com.erkamyazilim.androp

import java.awt.*
import java.awt.image.BufferedImage
import java.net.*
import java.nio.channels.FileChannel
import java.nio.file.*
import java.io.*
import kotlin.concurrent.thread

fun ayarDizini():Path {
    val ev=Path.of(System.getProperty("user.home"))
    return when {
        win->System.getenv("APPDATA")?.let { Path.of(it) }?:ev.resolve("AppData/Roaming")
        System.getProperty("os.name").startsWith("Mac")->ev.resolve("Library/Application Support")
        else->System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let { Path.of(it) }?:ev.resolve(".config")
    }.resolve("Androp")
}
fun kayitDefteri(v:Boolean?)=runCatching {
    val komut=mutableListOf("reg",when(v){true->"add";false->"delete";null->"query"},
        """HKCU\Software\Microsoft\Windows\CurrentVersion\Run""","/v","Androp")
    if(v==true){
        val exe=ProcessHandle.current().info().command().get()
        require(File(exe).name.equals("Androp.exe",true))
        komut+=listOf("/t","REG_SZ","/d","\"$exe\"")
    }
    if(v!=null)komut+="/f"
    ProcessBuilder(komut).redirectErrorStream(true).start().run { inputStream.readBytes();waitFor()==0 }
}.getOrDefault(false)

class Kapi:AutoCloseable {
    private val dosya=Files.createDirectories(ayarDizini()).resolve("kapi")
    private val kilit=FileChannel.open(dosya.resolveSibling("kilit"),StandardOpenOption.CREATE,StandardOpenOption.WRITE)
    private val adres=InetAddress.getByName("127.0.0.1")
    private var sunucu:ServerSocket?=null
    fun ilk(l:List<Path>,ac:(List<Path>)->Unit):Boolean{
        if(kilit.tryLock()==null){
            repeat(30){
                try {
                    val (port,anahtar)=Files.readAllLines(dosya)
                    Socket(adres,port.toInt()).use { s->
                        s.soTimeout=2000
                        DataOutputStream(s.getOutputStream()).apply {
                            writeUTF(anahtar)
                            writeInt(l.size)
                            l.forEach { writeUTF(it.toString()) }
                            flush()
                        }
                        check(s.getInputStream().read()==1)
                    }
                    return false
                }catch(_:Exception){Thread.sleep(100)}
            }
            error(L("Androp yanıt vermiyor","Androp is not responding"))
        }
        val ss=ServerSocket(0,8,adres)
        sunucu=ss
        val anahtar=java.util.UUID.randomUUID().toString()
        Files.writeString(dosya,"${ss.localPort}\n$anahtar")
        thread(isDaemon=true){
            while(!ss.isClosed)runCatching {
                ss.accept().use { s->
                    s.soTimeout=2000
                    val g=DataInputStream(s.getInputStream())
                    require(g.readUTF()==anahtar)
                    val n=g.readInt()
                    require(n in 0..20000)
                    val yollar=List(n){ Path.of(g.readUTF()) }
                    EventQueue.invokeLater { ac(yollar) }
                    s.getOutputStream().write(1)
                }
            }
        }
        return true
    }
    override fun close(){sunucu?.close();kilit.close()}
}
class Tepsi(val a:Ayar,ac:()->Unit,cik:()->Unit):AutoCloseable {
    val gor=CheckboxMenuItem(L("Görünür","Visible"),a.current.visible)
    val simge=runCatching {
        val resim=BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB)
        resim.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
            color=Color(0x4da3ff)
            fillPolygon(intArrayOf(32,9,55),intArrayOf(1,33,33),3)
            fillOval(8,15,48,48)
            color=Color(0x060b16)
            stroke=BasicStroke(5f)
            drawArc(18,25,28,28,20,280)
            fillPolygon(intArrayOf(48,48,35),intArrayOf(21,36,36),3)
            dispose()
        }
        val m=PopupMenu()
        m.add(MenuItem(L("Aç","Open")).apply { addActionListener { ac() } })
        m.add(gor.apply { addItemListener { a.change { it.copy(visible=state) } } })
        m.add(MenuItem(L("Çık","Quit")).apply { addActionListener { cik() } })
        TrayIcon(resim,"Androp",m).apply {
            isImageAutoSize=true
            addActionListener { ac() }
            SystemTray.getSystemTray().add(this)
        }
    }.getOrNull()
    fun bildir(t:String){simge?.displayMessage("Androp",t,TrayIcon.MessageType.INFO)}
    override fun close(){simge?.let { SystemTray.getSystemTray().remove(it) }}
}
