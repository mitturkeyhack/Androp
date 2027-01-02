package com.erkamyazilim.androp

import java.io.*
import java.net.*
import java.security.MessageDigest
import java.util.concurrent.*
import java.util.zip.*
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*

/** Bellekten dosya sunan sahte telefon. */
class FakeHost(override var mode:String="web",count:Int=30):WebHost {
    override val phone="Galaxy A35"
    override var items=(0 until count).map { WebItem(if(it%3==0) "Çığ & ş $it.jpg" else "IMG.jpg",1000L+it*70001,"photo","image/jpeg",1766400000000,"$it") }
    override var apps=StoreList()
    val got=ConcurrentHashMap<String,ByteArray>()
    var space=10_000_000_000L
    val trusted=ConcurrentHashMap<String,String>(); val notes=java.util.concurrent.CopyOnWriteArrayList<String>()
    override fun known(token:String)=trusted[token]
    override fun remember(token:String,name:String) { trusted[token]=name }
    override fun note(text:String,from:String) { notes+=text }
    @Volatile var modified="1"
    override fun stamp(item:WebItem)=modified
    var broken=setOf<Int>()
    fun data(i:Int)=ByteArray((items[i].bytes).toInt()) { (it*31+i).toByte() }
    override fun page()="<h1>Androp</h1>".toByteArray()
    override fun size(item:WebItem)=if(item.source.toInt() in broken) -1 else item.bytes
    override fun open(item:WebItem,from:Long)=data(item.source.toInt()).inputStream().also { it.skip(from) }
    override fun thumb(item:WebItem)=byteArrayOf(1,2,3)
    override fun free()=space
    val parts=UploadParts<Array<ByteArray>>(); var dropped=0
    override fun have(key:String)=parts.have(key)
    override fun settled(key:String)=parts.settled(key)
    var slow=0L
    override fun receive(name:String,size:Long,input:InputStream,from:String,time:Long,key:String,at:Long):String {
        got[name]=parts.fill(key,at,size,input,{ arrayOf(ByteArray(0)) },{ t,n -> object:ByteArrayOutputStream() {
            init { write(t[0],0,n.toInt()) }
            override fun write(b:ByteArray,off:Int,len:Int) { super.write(b,off,len); t[0]=toByteArray() }
        } },{ dropped++ })[0]
        if(slow>0) Thread.sleep(slow)
        return name
    }
}

class WebServerTest {
    private val host=FakeHost()
    private val server=WebServer(host,0)
    private val base=server.listen(InetAddress.getByName("127.0.0.1"))
    @After fun stop()=server.close()

    private class Answer(val code:Int,val body:ByteArray,val c:HttpURLConnection) { val text get()=body.decodeToString(); val json get()=Json.parseToJsonElement(text).jsonObject }
    private fun call(path:String,cookie:String?=null,post:ByteArray?=null,head:Map<String,String> = mapOf("X-Androp" to "1"),method:String?=null):Answer {
        val c=URL(base+path).openConnection() as HttpURLConnection
        cookie?.let { c.setRequestProperty("Cookie",it) }
        head.forEach { (k,v) -> c.setRequestProperty(k,v) }
        if(method!=null) c.requestMethod=method
        if(post!=null) { c.doOutput=true; c.setFixedLengthStreamingMode(post.size); c.outputStream.use { it.write(post) } }
        val code=c.responseCode
        return Answer(code,(if(code<400) c.inputStream else c.errorStream)?.readBytes() ?: ByteArray(0),c)
    }
    private fun hello(name:String="iPhone",cookie:String?=null)=call("/api/hello",cookie,"""{"name":"$name"}""".toByteArray())
    private fun join():String {
        val cookie=hello().c.getHeaderField("Set-Cookie").substringBefore(';')
        server.answer(cookie.substringAfter('='),true)
        return cookie
    }

    @Test fun pageOpensEveryTime() { repeat(3) { assertEquals(200,call("/").code) } }
    @Test fun onlyApprovedRequestsRefreshLastSeen() {
        val start=server.lastSeen
        Thread.sleep(10)
        assertEquals(401,call("/api/items").code)
        assertEquals(start,server.lastSeen)
        val cookie=join()
        val approved=server.lastSeen
        assertTrue(approved>start)
        Thread.sleep(10)
        assertEquals(200,call("/api/state",cookie).code)
        assertTrue(server.lastSeen>approved)
    }
    @Test fun nothingLeaksBeforeApproval() {
        val h=hello()
        val cookie=h.c.getHeaderField("Set-Cookie").substringBefore(';')
        assertEquals("pending",h.json["state"]!!.jsonPrimitive.content)
        assertEquals(server.clients.value.single().code,h.json["code"]!!.jsonPrimitive.content)
        for(c in listOf(null,cookie,"androp=uydurma")) {
            listOf("/api/items","/api/apps").forEach { assertEquals(401,call(it,c).code) }
            listOf("/d/0","/t/0","/zip/photo/1").forEach { assertEquals(404,call(it,c).code) }
            assertEquals(401,call("/api/up?name=a",c,byteArrayOf(1)).code)
        }
        assertFalse("groups" in call("/api/state",cookie).json)
        server.answer(cookie.substringAfter('='),true)
        assertEquals("ok",call("/api/state",cookie).json["state"]!!.jsonPrimitive.content)
        // Aynı cihaz sayfayı yeniden açınca yeniden onay istenmez.
        assertEquals("ok",hello(cookie=cookie).json["state"]!!.jsonPrimitive.content)
        assertEquals(1,server.clients.value.size)
    }
    @Test fun refusedDeviceCannotPester() {
        repeat(3) { server.answer(hello().c.getHeaderField("Set-Cookie").substringBefore(';').substringAfter('='),false) }
        assertEquals("denied",hello().json["state"]!!.jsonPrimitive.content)
    }
    @Test fun manyVisitsNeverLockOut() { val c=(0 until 30).map { join() }; assertEquals(200,call("/api/items",c.last()).code); assertTrue(server.clients.value.size<=12) }
    @Test fun rememberedComputerNeedsNoCode() {
        val h=hello("Dizüstü"); val cookie=h.c.getHeaderField("Set-Cookie").substringBefore(';')
        assertTrue(h.c.getHeaderField("Set-Cookie").contains("Max-Age"))
        server.answer(cookie.substringAfter('='),true,true)
        // Yeni oturum: aynı telefon, sıfırdan sunucu.
        val next=WebServer(host,0); val url=next.listen(InetAddress.getByName("127.0.0.1"))
        fun ask(c:String):String { val u=URL("$url/api/hello").openConnection() as HttpURLConnection; u.setRequestProperty("Cookie",c); u.setRequestProperty("X-Androp","1"); u.doOutput=true; u.outputStream.use { it.write("{}".toByteArray()) }; return u.inputStream.readBytes().decodeToString() }
        assertTrue(ask(cookie).contains("\"known\":true")); assertTrue(ask("androp="+"0".repeat(36)).contains("pending"))
        host.trusted.clear(); next.forget { true }
        assertTrue(ask(cookie).contains("pending")); next.close()
    }
    @Test fun notesGoBothWays() {
        val cookie=join(); server.say("telefondan"); assertEquals(200,call("/api/note",cookie,"{\"text\":\" https://a.com \\n satır\"}".toByteArray()).code)
        assertEquals(listOf("https://a.com \n satır"),host.notes.toList())
        assertEquals(2,call("/api/state",cookie).json["notes"]!!.jsonArray.size)
        assertEquals(400,call("/api/note",cookie,"{\"text\":\"  \"}".toByteArray()).code); assertEquals(401,call("/api/note",null,"{\"text\":\"a\"}".toByteArray()).code)
    }
    @Test fun fixedNameIsAccepted() {
        fun ask(h:String)=Socket("127.0.0.1",URL(base).port).use { s -> s.getOutputStream().write("GET / HTTP/1.1\r\nHost: $h\r\nConnection: close\r\n\r\n".toByteArray()); s.getInputStream().bufferedReader().readLine() }
        assertTrue("403" in ask("androp.local:1")); server.alias="androp.local"; assertTrue("200" in ask("androp.local:1")); assertTrue("403" in ask("kotu.local"))
    }
    @Test fun foreignSitesAreRefused() {
        val cookie=join()
        assertEquals(403,call("/api/pick",cookie,"{}".toByteArray(),emptyMap()).code)
        Socket("127.0.0.1",URL(base).port).use { s ->
            s.getOutputStream().write("GET /api/state HTTP/1.1\r\nHost: kotu.example\r\nCookie: $cookie\r\n\r\n".toByteArray())
            assertTrue(s.getInputStream().bufferedReader().readLine().contains("403"))
        }
    }
    @Test fun httpsAttemptClosesQuickly() {
        Socket("127.0.0.1",URL(base).port).use { s -> s.soTimeout=2000; s.getOutputStream().write(byteArrayOf(22,3,1,0,5,1,2,3)); s.shutdownOutput(); assertEquals(-1,runCatching { s.getInputStream().read() }.getOrDefault(-1)) }
    }
    @Test fun downloadResumesFromMiddle() {
        val cookie=join(); val all=host.data(5)
        val first=call("/d/5",cookie)
        assertArrayEquals(all,first.body)
        for(k in 0..100) { if(server.stats.value.downloaded.isNotEmpty()) break; Thread.sleep(20) }
        assertEquals(setOf(5),server.stats.value.downloaded)
        val rest=call("/d/5",cookie,head=mapOf("Range" to "bytes=1000-","If-Range" to first.c.getHeaderField("ETag")))
        assertEquals(206,rest.code); assertArrayEquals(all.copyOfRange(1000,all.size),rest.body)
        assertEquals("bytes 1000-${all.size-1}/${all.size}",rest.c.getHeaderField("Content-Range"))
        assertEquals(200,call("/d/5",cookie,head=mapOf("Range" to "bytes=1000-","If-Range" to "\"eski\"")).code)
        host.modified="2"
        assertEquals(200,call("/d/5",cookie,head=mapOf("Range" to "bytes=1000-","If-Range" to first.c.getHeaderField("ETag"))).code)
        assertArrayEquals(all.copyOfRange(all.size-10,all.size),call("/d/5",cookie,head=mapOf("Range" to "bytes=-10")).body)
        assertEquals(416,call("/d/5",cookie,head=mapOf("Range" to "bytes=99999999-")).code)
        val head=call("/d/5",cookie,method="HEAD"); assertEquals(0,head.body.size); assertEquals(all.size,head.c.contentLength)
        assertEquals(404,call("/d/999",cookie).code)
    }
    @Test fun zipHoldsEveryFileExactly() {
        val cookie=join(); host.broken=setOf(4)
        val url=call("/api/state",cookie).json["parts"]!!.jsonArray[0].jsonObject["url"]!!.jsonPrimitive.content
        val a=call(url,cookie)
        assertEquals(a.c.contentLengthLong,a.body.size.toLong())
        val file=File.createTempFile("androp",".zip").apply { writeBytes(a.body); deleteOnExit() }
        ZipFile(file).use { z ->
            assertEquals(30,z.size())
            assertEquals(30,z.entries().toList().map { it.name }.toSet().size)
            assertTrue(host.items[4].name in z.getInputStream(z.getEntry("EKSİK DOSYALAR.txt")).readBytes().decodeToString())
            z.getInputStream(z.getEntry("Çığ & ş 3.jpg")).use { assertArrayEquals(host.data(3),it.readBytes()) }
            assertArrayEquals(host.data(2),z.getInputStream(z.getEntry("IMG (2).jpg")).readBytes())
        }
        var n=0
        ZipInputStream(a.body.inputStream()).use { z -> while(z.nextEntry!=null) { z.readBytes(); n++ } }
        assertEquals(30,n)
        if(File("/usr/bin/unzip").exists()) assertEquals(0,ProcessBuilder("unzip","-tqq",file.path).redirectErrorStream(true).start().waitFor())
    }
    @Test fun emptyFileFitsInZip() {
        val out=ByteArrayOutputStream(); val zip=WebZip(listOf(ZipEntryPlan(0,"bos.txt",0,0),ZipEntryPlan(1,"tam.bin",65535,0),ZipEntryPlan(2,"b.bin",65536,0)))
        zip.write(out) { ByteArray(listOf(0,65535,65536)[it]).inputStream() }
        assertEquals(zip.length,out.size().toLong())
        ZipInputStream(out.toByteArray().inputStream()).use { z -> assertEquals(0,z.nextEntry.let { z.readBytes().size }); assertEquals(65535,z.nextEntry.let { z.readBytes().size }); assertEquals(65536,z.nextEntry.let { z.readBytes().size }) }
    }
    @Test fun bigCollectionsAreSplit() {
        host.items=(0 until 5000).map { WebItem("$it.jpg",3_000_000,"photo","image/jpeg",0,"$it") }+WebItem("film.mp4",5_000_000_000,"video","video/mp4",0,"5000")
        val s=call("/api/state",join()).json
        val parts=s["parts"]!!.jsonArray.map { it.jsonObject }
        assertEquals(5001,parts.sumOf { it["count"]!!.jsonPrimitive.int })
        assertTrue(parts.filter { it["kind"]!!.jsonPrimitive.content=="photo" }.all { it["bytes"]!!.jsonPrimitive.long<=300_000_000 })
        assertEquals("/d/5000",parts.last()["url"]!!.jsonPrimitive.content)
    }
    @Test fun uploadKeepsBytesAndSurvivesRetry() {
        val cookie=join(); val big=ByteArray(30_000_000) { (it*7 shr 3).toByte() }
        val head=mapOf("X-Androp" to "1","X-File" to "k1")
        assertEquals("foto ş.jpg",call("/api/up?name=foto%20%C5%9F.jpg",cookie,big,head).json["name"]!!.jsonPrimitive.content)
        fun sha(b:ByteArray)=MessageDigest.getInstance("SHA-256").digest(b)
        assertArrayEquals(sha(big),sha(host.got["foto ş.jpg"]!!))
        host.got.clear()
        assertEquals(200,call("/api/up?name=foto%20%C5%9F.jpg",cookie,big,head).code)
        assertTrue(host.got.isEmpty()); assertEquals(1,server.stats.value.files)
        call("/api/up?name=..%2F..%2Fetc%2Fpasswd",cookie,byteArrayOf(1)); assertEquals(setOf("passwd"),host.got.keys)
        assertEquals(200,call("/api/up?name=bos.txt",cookie,ByteArray(0)).code)
        call("/api/up?name=a+b.txt",cookie,byteArrayOf(1)); assertTrue(host.got.containsKey("a+b.txt"))
    }
    @Test fun cutUploadContinues() {
        val cookie=join(); val all=ByteArray(3_000_000) { (it*13 shr 2).toByte() }
        fun have()=call("/api/up?f=k9",cookie).json
        assertEquals(0L,have()["have"]!!.jsonPrimitive.long)
        // Bağlantı ortada kesilir.
        Socket("127.0.0.1",URL(base).port).use { s ->
            s.getOutputStream().write("POST /api/up?name=film.mp4 HTTP/1.1\r\nHost: 127.0.0.1\r\nCookie: $cookie\r\nX-Androp: 1\r\nX-File: k9\r\nContent-Length: ${all.size}\r\n\r\n".toByteArray())
            s.getOutputStream().write(all,0,1_200_000); s.getOutputStream().flush(); Thread.sleep(400)
        }
        Thread.sleep(200)
        val at=have()["have"]!!.jsonPrimitive.long
        assertEquals(1_200_000L,at)
        fun rest(from:Int)=call("/api/up?name=film.mp4",cookie,all.copyOfRange(from,all.size),mapOf("X-Androp" to "1","X-File" to "k9","X-Offset" to "$from"))
        assertEquals(409,rest(500).code); assertEquals(409,call("/api/up?name=film.mp4",cookie,all,mapOf("X-Androp" to "1","X-File" to "k9")).code)
        assertEquals(200,rest(at.toInt()).code)
        assertArrayEquals(all,host.got["film.mp4"]); assertEquals("true",have()["done"]!!.jsonPrimitive.content); assertEquals(0,host.dropped)
        assertEquals(409,call("/api/up?name=b",cookie,byteArrayOf(1),mapOf("X-Androp" to "1","X-File" to "yok","X-Offset" to "5")).code)
    }
    @Test fun retryWhileSavingMakesNoCopy() {
        val cookie=join(); host.slow=700; val h=mapOf("X-Androp" to "1","X-File" to "k5")
        val first=Thread { call("/api/up?name=a.bin",cookie,ByteArray(5000),h) }.apply { start() }
        Thread.sleep(300)
        assertEquals("-1",call("/api/up?f=k5",cookie).json["have"]!!.jsonPrimitive.content)
        assertEquals(409,call("/api/up?name=a.bin",cookie,ByteArray(5000),h).code)
        first.join(); assertEquals("true",call("/api/up?f=k5",cookie).json["done"]!!.jsonPrimitive.content); assertEquals(1,server.stats.value.files)
    }
    @Test fun fullPhoneExplainsItself() {
        val cookie=join(); host.space=1000
        val a=call("/api/up?name=a.bin",cookie,ByteArray(3_000_000))
        assertEquals(507,a.code); assertTrue(a.text.contains("yer yok"))
    }
    @Test fun oneWayMoveRefusesUploads() { host.mode="to"; assertEquals(403,call("/api/up?name=a",join(),byteArrayOf(1)).code) }
    @Test fun approvalSurvivesNetworkChange() {
        val cookie=join(); val again=server.listen(InetAddress.getByName("127.0.0.2"))
        val c=URL("$again/api/state").openConnection() as HttpURLConnection; c.setRequestProperty("Cookie",cookie)
        assertTrue(c.inputStream.readBytes().decodeToString().contains("\"ok\""))
    }
    /** İzin verilmemiş biri iç içe binlerce ayraç yollayınca uygulama çökmemeli; hata iş parçacığından dışarı kaçarsa Android uygulamayı kapatır. */
    @Test fun deeplyNestedRequestCannotCrash() {
        val escaped=CopyOnWriteArrayList<Throwable>(); val old=Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _,e -> escaped+=e }
        try {
            for(bad in listOf("[","{\"a\":","[{\"a\":")) {
                val code=runCatching { call("/api/hello",post=bad.repeat(250_000/bad.length).toByteArray()).code }.getOrDefault(-1)
                Thread.sleep(200)
                assertEquals(emptyList<String>(),escaped.map { it.javaClass.simpleName }); assertEquals(400,code)
            }
        } finally { Thread.setDefaultUncaughtExceptionHandler(old) }
    }
    /** Ağdaki tek cihaz bütün bağlantıları açık tutup ötekileri dışarıda bırakamaz. */
    @Test fun oneAddressCannotTakeEverySocket() {
        val port=URL(base).port
        val held=(1..60).map { Socket(InetAddress.getByName("127.0.0.1"),port,InetAddress.getByName("127.0.0.2"),0) }
        try { Thread.sleep(300); assertEquals(200,call("/").code) } finally { held.forEach { it.close() } }
    }
    @Test fun impossibleUploadSizeIsRefused() {
        val c=join()
        Socket("127.0.0.1",URL(base).port).use { s ->
            s.soTimeout=5000
            s.getOutputStream().write("POST /api/up?name=a HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Androp: 1\r\nCookie: $c\r\nContent-Length: ${Long.MAX_VALUE}\r\n\r\nabc".toByteArray())
            assertTrue(s.getInputStream().bufferedReader().readLine().contains("507"))
        }
        assertFalse(host.got.containsKey("a"))
    }
    @Test fun manyRequestsAtOnce() {
        val cookie=join(); val pool=Executors.newFixedThreadPool(24)
        val all=(0 until 600).map { n -> pool.submit(Callable { if(n%3==0) call("/d/${n%30}",cookie).body.size.toLong()==host.items[n%30].bytes else call("/t/1",cookie).body.size==3 }) }
        assertTrue(all.all { it.get(60,TimeUnit.SECONDS) }); pool.shutdown()
    }
    /** WEB_SERVE=saniye verilirse gerçek sayfayla açık kalır; tarayıcı denemeleri buna bağlanır. */
    @Test fun serveForBrowsers() {
        val seconds=System.getenv("WEB_SERVE")?.toLongOrNull() ?: return
        val dir=File(System.getenv("WEB_DIR")!!)
        val pics=dir.listFiles { f -> f.name.endsWith(".jpg") }!!.sorted()
        listOf("to" to 8901,"from" to 8902,"web" to 8903).map { (mode,port) ->
            val rows=pics.mapIndexed { i,f -> WebItem(f.name,f.length(),"photo","image/jpeg",f.lastModified(),"$i") }
            val fake=object:WebHost {
                override val phone="Galaxy A35"; override val mode=mode
                override val items=if(mode=="from") emptyList() else rows
                override val apps=if(mode=="to") StoreList("done",3,3,listOf(StoreApp("WhatsApp","https://apps.apple.com/tr/app/id310633997",true),StoreApp("Haritalar","https://apps.apple.com/tr/app/id1",true),StoreApp("Benim Uygulamam","itms-apps://search",false))) else StoreList()
                override fun page()=File(System.getenv("WEB_PAGE")!!).readBytes()
                override fun size(item:WebItem)=item.bytes
                override fun open(item:WebItem,from:Long)=pics[item.source.toInt()].inputStream().also { it.skip(from) }
                override fun thumb(item:WebItem)=pics[item.source.toInt()].readBytes()
                override fun free()=10_000_000_000L
                val parts=UploadParts<File>()
                override fun have(key:String)=parts.have(key)
                override fun settled(key:String)=parts.settled(key)
                override fun receive(name:String,size:Long,input:InputStream,from:String,time:Long,key:String,at:Long):String {
                    File(dir,"kayit.txt").appendText("$name $at $size $time\n")
                    parts.fill(key,at,size,input,{ File(dir,"gelen-$mode-$name").apply { writeBytes(ByteArray(0)) } },{ f,n -> FileOutputStream(f,true).also { it.channel.truncate(n) } }) { it.delete() }
                    return name
                }
            }
            val s=WebServer(fake,port); s.say("Tarif burada: https://androp.app/tarif"); s.listen(InetAddress.getByName("127.0.0.1"))
            Thread { while(true) { Thread.sleep(1500); s.clients.value.filter { it.access==Access.pending }.forEach { s.answer(it.token,true) } } }.apply { isDaemon=true; start() }
            s
        }.also { Thread.sleep(seconds*1000) }.forEach { it.close() }
    }
}

class StoreMatchTest {
    private fun r(name:String,id:String="x.y")=StoreResult(name,id,"https://apps.apple.com/$id")
    @Test fun picksOnlyCertainMatches() {
        val list=listOf(r("WhatsApp Business"),r("WhatsApp Messenger","net.whatsapp.WhatsApp"),r("Spotify: Müzik ve Podcast"),r("İşCep: Bankacılık"),r("Haritalarım"))
        assertEquals("Spotify: Müzik ve Podcast",storeMatch("Spotify","com.spotify.music",list)?.trackName)
        assertEquals("İşCep: Bankacılık",storeMatch("İşCep","com.pozitron.iscep",list)?.trackName)
        assertEquals("WhatsApp Messenger",storeMatch("Baska","net.whatsapp.whatsapp",list)?.trackName)
        assertNull(storeMatch("Harita","a.b",list)); assertNull(storeMatch("","a.b",list))
    }
    @Test fun wifiCodeEscapes()=assertEquals("WIFI:T:WPA;S:Ev\\;1;P:a\\\\b\\:c;;",wifiCode("Ev;1","a\\b:c"))
    @Test fun `ag donunce kapi numarasi degismez`() {
        val first=base.substringAfterLast(':')
        repeat(3) { assertEquals(first,server.listen(InetAddress.getByName("127.0.0.1")).substringAfterLast(':')) }
        assertEquals(200,(java.net.URL(server.listen(InetAddress.getByName("127.0.0.1"))+"/").openConnection() as java.net.HttpURLConnection).responseCode)
    }
}
