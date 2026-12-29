package com.erkamyazilim.androp

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.net.*
import java.nio.file.*
import org.junit.Test
import org.junit.Assert.*

class MotorTest {
    @Test fun names() {
        val pdf="a".repeat(120)+".pdf"
        assertEquals(pdf,temiz(pdf))
        assertEquals("界".repeat(65)+".jpg",temiz("界".repeat(90)+".jpg"))
        val root=Files.createTempDirectory("uzun-klasor")
        try {
            val b=byteArrayOf(1)
            val folder="a".repeat(150)
            val p=Diskte(root).write(Item("belge.txt",1,"file",sha256=b.blockSha(),folder="$folder/ic"),0,0,b,true)!!
            assertEquals("belge.txt",p.fileName.toString())
            assertTrue(root.relativize(p).nameCount>1 && root.relativize(p).getName(0).toString().startsWith("a".repeat(60)))
        } finally { root.toFile().deleteRecursively() }
    }
    private suspend fun Motor.waitFor(stage:Stage)=withTimeout(90000) { state.first { it.stage==stage } }
    @Test fun sockets()=runBlocking {
        val dir=Files.createTempDirectory("androp")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val port=DatagramSocket(0).use { it.localPort }
        fun settings(name:String)=Ayar(dir.resolve(name)).apply {
            change { it.copy(folder=dir.resolve("$name-in").toString()) }
        }
        val a=settings("a")
        val b=settings("b")
        val host=Hat(scope,b,true,port)
        val seeker=Hat(scope,a,false,port,setOf(InetAddress.getByName("127.0.0.1")))
        val pc=Motor(scope,a,seeker)
        val phone=Motor(scope,b,host)
        try {
            val remote=withTimeout(15000) { seeker.peers.first { it.isNotEmpty() }.first { it.id==b.current.id } }
            val local=withTimeout(15000) { host.peers.first { it.isNotEmpty() }.first { it.id==a.current.id } }
            suspend fun reset() {
                pc.sifirla()
                phone.sifirla()
                pc.waitFor(Stage.Home)
                phone.waitFor(Stage.Home)
            }
            suspend fun done() {
                pc.waitFor(Stage.Done)
                phone.waitFor(Stage.Done)
            }
            val big=dir.resolve("big.bin")
            Files.newOutputStream(big).use { out ->
                val random=java.util.Random(123)
                val buf=ByteArray(1000000)
                repeat(300) { random.nextBytes(buf); out.write(buf) }
            }
            pc.gonder(remote,listOf(big))
            phone.waitFor(Stage.Offer)
            assertEquals(pc.code.value,phone.code.value)
            assertEquals(6,pc.code.value.length)
            phone.reddet()
            pc.waitFor(Stage.Home)
            phone.waitFor(Stage.Home)
            pc.gonder(remote,listOf(big))
            phone.waitFor(Stage.Offer)
            val start=System.nanoTime()
            phone.kabul(true)
            done()
            println("300 MB: ${300e9/(System.nanoTime()-start)} MB/sn")
            assertEquals(big.sha(),dir.resolve("b-in/big.bin").sha())
            a.kaydet()
            assertEquals(Ayar(dir.resolve("a")).use { it.current.keys[b.current.id] },b.current.trusted[a.current.id]!!.key)
            reset()
            pc.gonder(remote,listOf(big))
            done()
            assertTrue(phone.state.value.verified)
            assertEquals(1,phone.state.value.skipped.size)
            assertEquals(0L,pc.state.value.sessionBytes)
            reset()
            a.change { it.copy(keys=emptyMap()) }
            pc.gonder(remote,listOf(big))
            assertFalse(phone.waitFor(Stage.Offer).verified)
            phone.reddet()
            pc.waitFor(Stage.Home)
            phone.waitFor(Stage.Home)
            val folder=Files.createDirectories(dir.resolve("set/sub"))
            repeat(400) { Files.write(folder.resolve("$it.txt"),ByteArray(it) { n -> n.toByte() }) }
            phone.gonder(local,listOf(folder.parent))
            pc.waitFor(Stage.Offer)
            pc.kabul(false)
            done()
            repeat(400) { assertEquals(folder.resolve("$it.txt").sha(),dir.resolve("a-in/set/sub/$it.txt").sha()) }
            reset()
            phone.gonder(local,listOf(big))
            pc.waitFor(Stage.Offer)
            pc.kabul(false)
            withTimeout(30000) { pc.state.first { it.safe>80000000 } }
            pc.duraklat()
            withTimeout(5000) { pc.state.first { it.paused } }
            seeker.active!!.wire.fail(java.io.IOException("Kopma"))
            withTimeout(30000) { pc.state.first { it.attempt>0 && it.stage==Stage.Active } }
            pc.duraklat()
            done()
            assertEquals(big.sha(),dir.resolve("a-in/big.bin").sha())
            assertTrue(pc.state.value.sessionBytes!!<350000000)
            reset()
            Files.write(big,byteArrayOf(1),StandardOpenOption.APPEND)
            pc.gonder(remote,listOf(big))
            phone.waitFor(Stage.Offer)
            phone.kabul(false)
            pc.waitFor(Stage.Active)
            pc.iptal()
            phone.waitFor(Stage.Home)
            assertFalse(Files.exists(dir.resolve("b-in/big (1).bin")))
        } finally {
            seeker.close()
            host.close()
            scope.cancel()
            a.close(); b.close()
            dir.toFile().deleteRecursively()
        }
        Unit
    }
    @Test fun safe() {
        val root=Files.createTempDirectory("safe")
        try {
            val id=Ayar(root).use { it.current.id }
            assertEquals(id,Ayar(root).use { it.current.id })
            Files.writeString(root.resolve("ayar.json"),"{")
            val yeni=Ayar(root).use { it.current.id }
            assertTrue(yeni.matches(idFormat))
            assertNotEquals(id,yeni)
            assertEquals("{",Files.readString(root.resolve("ayar.bozuk.json")))
            val d=Diskte(root)
            val b=byteArrayOf(7)
            for(name in listOf("../kacis.txt","CON")) {
                val row=Item(name,1,"file",folder="../..",sha256=b.blockSha())
                val p=d.write(row,0,0,b,true)!!
                assertTrue(p.toRealPath().startsWith(root.toRealPath()))
                assertNotEquals("CON",p.fileName.toString())
                assertEquals(row.sha256,p.sha())
            }
            val row=Item("resume",2,"file",sha256=byteArrayOf(7,7).blockSha())
            d.write(row,0,0,b,false)
            assertEquals(1L,Diskte(root).held(row))
            assertEquals(row.sha256,Diskte(root).write(row,0,1,b,true)!!.sha())
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun ayarlar() {
        val root=Files.createTempDirectory("ayar")
        try {
            Ayar(root).use { a->
                val row=Record(Item("a",1,"file"),"a","b",true)
                a.change { it.copy(history=List(2000){row}) }
                val ms=kotlin.system.measureTimeMillis {
                    repeat(2000){ n->a.change { it.copy(name="ad$n") } }
                }
                assertTrue("$ms ms",ms<1000)
            }
            assertEquals("ad1999",codec.decodeFromString<Settings>(Files.readString(root.resolve("ayar.json"))).name)
        } finally { root.toFile().deleteRecursively() }
    }
    /** Virüs tarayıcı gibi, dosyayı silme/taşıma paylaşımı vermeden kısa süre tutar (yalnız Windows'ta engeller). */
    private fun tut(p:Path,ms:Long)=java.io.RandomAccessFile(p.toFile(),"r").also { f->kotlin.concurrent.thread { Thread.sleep(ms); f.close() } }
    @Test fun kilitli() {
        val root=Files.createTempDirectory("kilit")
        try {
            val b=byteArrayOf(1,2)
            val row=Item("a.bin",2,"file",sha256=b.blockSha())
            val d=Diskte(root)
            d.write(row,0,0,byteArrayOf(1),false)
            val part=Files.newDirectoryStream(root.resolve(".androp"),"*.part").use { it.first() }
            tut(part,800)
            if(System.getProperty("os.name").startsWith("Windows"))
                assertThrows(FileSystemException::class.java) { Files.move(part,root.resolve("x"),StandardCopyOption.ATOMIC_MOVE) }
            assertEquals(row.sha256,d.write(row,0,1,byteArrayOf(2),true)!!.sha())
            Ayar(root).use { a->
                tut(root.resolve("ayar.json"),600)
                a.change { it.copy(name="kilitliyken") }
                a.kaydet()
                assertEquals("kilitliyken",codec.decodeFromString<Settings>(Files.readString(root.resolve("ayar.json"))).name)
            }
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun parcalar() {
        val app=Item("app",2,"app",apkParts=listOf("base.APK","bad.exe"))
        assertFalse(app.gecerliParcalar())
        assertTrue(app.copy(apkParts=listOf("base.APK")).gecerliParcalar())
        val root=Files.createTempDirectory("part")
        try {
            val b=byteArrayOf(1,2)
            val row=Item("a",2,"file",sha256=b.blockSha())
            Diskte(root).write(row,0,0,b,false)
            val old=Files.createFile(root.resolve(".androp/old.part"))
            Files.setLastModifiedTime(old,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()-8*86400000L))
            val d=Diskte(root)
            assertFalse(Files.exists(old))
            assertEquals(1L,d.held(row))
            assertEquals(row.sha256,d.write(row,0,1,byteArrayOf(2),true)!!.sha())
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun uygulama()=runBlocking {
        val root=Files.createTempDirectory("apk")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val port=DatagramSocket(0).use { it.localPort }
        val a=Ayar(root.resolve("a"))
        val b=Ayar(root.resolve("b"))
        b.change { it.copy(folder=root.toString()) }
        val host=Hat(scope,b,true,port)
        val sender=Hat(scope,a,false,port,setOf(InetAddress.getByName("127.0.0.1")))
        val motor=Motor(scope,b,host)
        try {
            withTimeout(45000) {
                val peer=sender.peers.first { it.isNotEmpty() }.first { it.id==b.current.id }
                motor.gonder(peer,List(20001){root.resolve("a/ayar.json")})
                assertEquals(L("Bir seferde en çok 20.000 dosya gönderilebilir","You can send up to 20,000 files at once"),motor.uyari.first { it!=null })
                val row=Item("app",3,"app",pkg="pkg",mark="a".repeat(64),apkParts=listOf("base.apk","split.apk"))
                suspend fun connect(first:Boolean):Oturum {
                    val ready=CompletableDeferred<Oturum>()
                    sender.ready={ready.complete(it)}
                    sender.call(peer.id)
                    val s=ready.await()
                    s.join(false)
                    s.send(Message("hello",deviceId=a.current.id,level=2))
                    assertEquals("hello",s.read().type)
                    s.send(Message("offer","t",items=listOf(row),total=3))
                    if(first){ motor.waitFor(Stage.Offer); motor.kabul(false) }
                    assertEquals("accept",s.read().type)
                    return s
                }
                suspend fun Oturum.chunk(i:Int,at:Long,last:Boolean){
                    val m=read()
                    assertEquals("resume",m.type)
                    assertEquals(i,m.part)
                    assertEquals(at,m.offset)
                    assertEquals(i+at,m.total)
                    val id=m.total+1
                    send(Message("fileMeta","t",payloadId=id,itemId=row.id,partName=row.parts[i],total=1,finalPart=last))
                    stream(id,byteArrayOf(id.toByte()))
                    assertEquals("ack",read().type)
                }
                val s=connect(true)
                s.chunk(0,0,true)
                s.chunk(1,0,false)
                s.wire.fail(java.io.IOException("Kopma"))
                sender.release(s)
                motor.waitFor(Stage.Lost)
                val t=connect(false)
                t.chunk(1,1,true)
                assertEquals("",t.read().itemId)
                t.send(Message("done","t"))
                motor.waitFor(Stage.Done)
                assertEquals(2,b.current.history.size)
                assertFalse(Files.exists(root.resolve("base (1).apk")))
                assertArrayEquals(byteArrayOf(2,3),Files.readAllBytes(root.resolve("split.apk")))
            }
        } finally {
            sender.close(); host.close(); scope.cancel()
            a.close(); b.close()
            root.toFile().deleteRecursively()
        }
        Unit
    }
}
