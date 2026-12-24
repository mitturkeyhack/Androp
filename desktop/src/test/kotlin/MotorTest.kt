package com.erkamyazilim.androp

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.net.*
import java.nio.file.*
import org.junit.Test
import org.junit.Assert.*

class MotorTest {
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
            assertEquals(Ayar(dir.resolve("a")).current.keys[b.current.id],b.current.trusted[a.current.id]!!.key)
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
            dir.toFile().deleteRecursively()
        }
        Unit
    }
    @Test fun safe() {
        val root=Files.createTempDirectory("safe")
        try {
            val id=Ayar(root).current.id
            assertEquals(id,Ayar(root).current.id)
            Files.writeString(root.resolve("ayar.json"),"{")
            assertTrue(Ayar(root).current.id.matches(idFormat))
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
}
