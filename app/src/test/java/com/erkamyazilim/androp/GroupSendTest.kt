package com.erkamyazilim.androp

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** Telefon yerine geçen sahte motor: her kişinin nasıl davranacağı önceden belli. */
private class FakePort(private val scope:CoroutineScope,private val plan:Map<String,String>):GroupPort {
    override var state=State(peers=plan.keys.map { Peer("e$it",it,0,it) })
    override var ready=true
    override var reason=""
    val got=mutableListOf<String>(); var service=0; val tries=mutableMapOf<String,Int>()
    lateinit var send:GroupSend
    private var job:Job?=null
    override fun link(p:Peer) {
        reason=""; tries.merge(p.id,1,Int::plus)
        assertNull(state.peer)
        state=State(Stage.Pick,p,peers=state.peers)
        job=scope.launch {
            delay(5)
            when(plan[p.id]) {
                "unreachable" -> { reason="Bağlanılamadı"; home(p.id) }
                "stale" -> if(tries[p.id]==1) { reason="Bağlanılamadı"; home(p.id) } else full(p)
                "reject" -> { state=state.copy(stage=Stage.Waiting); delay(10); reason="Kabul etmedi"; home(p.id) }
                "silent" -> state=state.copy(stage=Stage.Waiting)
                "drop" -> { state=state.copy(stage=Stage.Active); delay(5); state=state.copy(stage=Stage.Lost) }
                "wobble" -> { state=state.copy(stage=Stage.Lost); delay(20); full(p) }
                else -> full(p)
            }
        }
    }
    private suspend fun full(p:Peer) {
        assertTrue(send.rows.isNotEmpty())
        state=state.copy(stage=Stage.Active,items=send.rows)
        for(b in 1..4) { state=state.copy(bytes=b*25L); delay(3) }
        got+=p.id; state=state.copy(stage=Stage.Done)
    }
    private fun home(id:String) { state=State(peers=state.peers.filterNot { it.id==id }); scope.launch { delay(8); if(state.peers.none { it.id==id }) state=state.copy(peers=state.peers+Peer("yeni$id",id,0,id)) } }
    override fun drop(id:String) { state=state.copy(peers=state.peers.filterNot { it.id==id }) }
    override fun cancel() { job?.cancel(); state.peer?.let { home(it.id) } }
    override fun reset() { state.peer?.let { home(it.id) } }
    override suspend fun prepare(rows:List<Item>)=rows.map { it.copy(sha256="a".repeat(64)) }
    override fun running(on:Boolean) { service+=if(on) 1 else -1 }
}

class GroupSendTest {
    private fun play(vararg plan:Pair<String,String>,during:suspend (GroupSend,FakePort)->Unit={ _,_ -> }):Pair<GroupSend,FakePort> = runBlocking {
        val port=FakePort(this,plan.toMap()); val send=GroupSend(port,this,1); port.send=send
        send.start(plan.map { Peer("e${it.first}",it.first,0,it.first) },listOf(Item("a",100,"file")))
        during(send,port)
        withTimeout(60_000) { while(send.active) delay(2) }
        coroutineContext.cancelChildren()
        send to port
    }
    @Test fun everyoneReceivesInOrder() {
        val (g,p)=play("a" to "ok","b" to "ok","c" to "ok","d" to "ok")
        assertEquals(listOf("a","b","c","d"),p.got); assertEquals(4,g.state.value!!.done); assertEquals(0,p.service); assertTrue(g.rows.isEmpty())
    }
    @Test fun oneFailureNeverBlocksOthers() {
        val (g,p)=play("a" to "reject","b" to "ok","c" to "unreachable","d" to "ok")
        assertEquals(listOf("b","d"),p.got)
        val t=g.state.value!!.targets
        assertEquals(listOf(Leg.Failed,Leg.Done,Leg.Failed,Leg.Done),t.map { it.leg }); assertEquals("Kabul etmedi",t[0].note); assertEquals(2,p.tries["c"])
    }
    @Test fun staleRecordIsFoundAgain() { val (_,p)=play("a" to "stale","b" to "ok"); assertEquals(listOf("a","b"),p.got) }
    @Test fun shortDropResumes() { val (g,_)=play("a" to "wobble"); assertEquals(1,g.state.value!!.done) }
    @Test fun lastingDropAndSilenceGiveUp() {
        val (g,p)=play("a" to "drop","b" to "silent","c" to "ok")
        assertEquals(listOf("Bağlantı koptu","Cevap vermedi",""),g.state.value!!.targets.map { it.note }); assertEquals(listOf("c"),p.got)
    }
    @Test fun skipMovesOn() {
        val (g,p)=play("a" to "silent","b" to "ok") { s,_ -> delay(60); s.skip() }
        assertEquals("Atlandı",g.state.value!!.targets[0].note); assertEquals(listOf("b"),p.got)
    }
    @Test fun stopEndsEverything() {
        val (g,p)=play("a" to "silent","b" to "ok") { s,_ -> delay(60); s.stop() }
        assertTrue(p.got.isEmpty()); assertTrue(g.state.value!!.targets.all { it.leg==Leg.Failed }); assertEquals(0,p.service)
    }
    @Test fun retrySendsOnlyToMissing() = runBlocking {
        val port=FakePort(this,mapOf("a" to "ok","b" to "unreachable")); val send=GroupSend(port,this,1); port.send=send
        send.start(listOf(Peer("ea","a",0,"a"),Peer("eb","b",0,"b")),listOf(Item("x",100,"file")))
        while(send.active) delay(2)
        send.retry(); while(send.active) delay(2)
        assertEquals(listOf("a"),port.got); assertEquals(1,port.tries["a"]); assertEquals(4,port.tries["b"])
        coroutineContext.cancelChildren()
    }
}
class NoteTest {
    @Test fun linksAreFoundSafely() {
        assertEquals("https://a.com/x?y=1",linkIn("bak (https://a.com/x?y=1).")); assertNull(linkIn("javascript:alert(1)")); assertNull(linkIn("intent://x#Intent;end"))
    }
    @Test fun folderCannotEscape() {
        assertEquals("Okul/Notlar",folderPath("Okul/Notlar")); assertEquals("Okul/Fotoğraflar 2",folderPath("Okul/Fotoğraflar 2"))
        listOf("../../etc","/a/../b","..\\..\\x","a/./b",".gizli/x").forEach { p -> assertFalse(p,folderPath(p).split('/').any { it=="." || it==".." || it.startsWith(".") || it.isEmpty() }) }
        assertEquals("",folderPath("../.."))
    }
    @Test fun packsKeepFoldersTogether() {
        val rows=listOf(Item("1","Okul/Notlar"),Item("x",""),Item("2","Okul/Foto"),Item("3.pdf","Okul"),Item("y",""))
        val p=packs(rows); assertEquals(listOf(3,1,1),p.map { it.items.size }); assertEquals("Okul",p[0].name)
        assertEquals(listOf(3 to "",1 to "PDF",3 to "",1 to "PDF"),papers(p[0].items)); assertEquals(4,papers(emptyList()).size)
    }
    private fun Item(name:String,folder:String)=Item(name,1,"file",folder=folder)
    @Test fun oldVersionsStillUnderstandUs() {
        // 1.7.0'ın tanıdığı alanlarla okunur; yeni alanlar sıradan dosyada hiç yazılmaz.
        val plain=codec.encodeToString(com.erkamyazilim.androp.Item.serializer(),Item("a.txt",3,"file",id="1"))
        assertFalse("folder" in plain || "note" in plain)
        assertEquals("file",codec.decodeFromString(com.erkamyazilim.androp.Item.serializer(),"""{"name":"a","size":1,"kind":"file","id":"1","gelecek":5}""").kind)
    }
    @Test fun dnsAnswersOurNameOnly() {
        val q=Dns.query("androp.local"); assertEquals(false to listOf("androp.local"),Dns.read(q,q.size))
        val a=Dns.answer("androp.local",byteArrayOf(10,0,0,1)); assertEquals(true to listOf("androp.local"),Dns.read(a,a.size))
        assertNull(Dns.read(ByteArray(5),5)); val loop=ByteArray(16); loop[5]=1; loop[12]=0xC0.toByte(); loop[13]=12; assertNull(Dns.read(loop,16))
        repeat(2000) { n -> val b=kotlin.random.Random(n).nextBytes(60); Dns.read(b,60) }
    }
}
