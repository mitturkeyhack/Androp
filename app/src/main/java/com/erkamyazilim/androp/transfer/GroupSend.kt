package com.erkamyazilim.androp

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class Leg { Queued, Linking, Asking, Sending, Done, Failed }
data class Target(val peer:Peer,val leg:Leg=Leg.Queued,val progress:Float=0f,val note:String="")
data class Group(val items:List<Item>,val targets:List<Target>,val running:Boolean=true) {
    val done get()=targets.count { it.leg==Leg.Done }
}
/** Çoklu gönderimin aktarım motorundan istedikleri; testte sahtesi kullanılır. */
interface GroupPort {
    val state:State
    val ready:Boolean
    val answeringHashes:Boolean get()=false
    val reason:String
    fun link(p:Peer)
    fun drop(id:String)
    fun cancel()
    fun reset()
    suspend fun prepare(rows:List<Item>):List<Item>
    fun running(on:Boolean)
}

/**
 * Aynı dosyaları birden çok kişiye sırayla, her birine tam hızda gönderir. Nearby'nin hızlı bağlantı türü
 * aynı anda tek cihaza izin verir; bölünmüş hızla hepsine göndermek toplam süreyi kısaltmazdı.
 * Biri reddeder ya da koparsa sıradakine geçilir, sonunda yeniden denenebilir.
 */
class GroupSend(private val port:GroupPort,private val scope:CoroutineScope,private val tick:Long=150) {
    val state=MutableStateFlow<Group?>(null)
    var rows=emptyList<Item>(); private set
    val active get()=state.value?.running==true
    private var job:Job?=null
    private var skipped=false

    fun start(peers:List<Peer>,items:List<Item>) {
        if(active || peers.isEmpty() || items.isEmpty()) return
        rows=emptyList()
        run(Group(items,peers.map { Target(it) }))
    }
    fun retry() {
        val g=state.value ?: return
        if(!g.running) run(g.copy(running=true,targets=g.targets.map { if(it.leg==Leg.Done) it else Target(it.peer) }))
    }
    /** Yalnızca sıradaki kişiyi atlar. */
    fun skip() { if(active) { skipped=true; port.cancel() } }
    fun stop() {
        job?.cancel()
        port.cancel()
        finish()
    }
    fun close() { if(!active) { state.value=null; rows=emptyList() } }

    private fun run(g:Group) {
        state.value=g
        port.running(true)
        job=scope.launch {
            try {
                val ready=if(g.items.all { it.kind=="app" || it.sha256.isNotEmpty() }) g.items else port.prepare(g.items)
                if(ready.isEmpty()) return@launch
                state.update { it?.copy(items=ready) }
                g.targets.forEachIndexed { i,t -> if(t.leg!=Leg.Done) {
                    skipped=false
                    var why=deliver(i,t.peer,ready)
                    // Kayıt eskimiş olabilir: yeniden bulup bir kez daha dene.
                    if(why==UNREACHED && !skipped) { port.drop(t.peer.id); why=deliver(i,t.peer,ready) }
                    set(i) { if(why.isEmpty()) it.copy(leg=Leg.Done,progress=1f,note="") else it.copy(leg=Leg.Failed,note=if(skipped) L("Atlandı","Skipped") else why) }
                } }
            } finally { if(state.value?.running==true) withContext(NonCancellable) { finish() } }
        }
    }
    private fun finish() {
        rows=emptyList()
        state.update { g -> g?.copy(running=false,targets=g.targets.map { if(it.leg==Leg.Done || it.leg==Leg.Failed) it else it.copy(leg=Leg.Failed,note=L("Gönderilmedi","Not sent")) }) }
        port.running(false)
    }
    private fun set(i:Int,f:(Target)->Target) = state.update { g -> g?.copy(targets=g.targets.mapIndexed { k,t -> if(k==i) f(t) else t }) }

    /** Boş dönerse gönderildi, değilse sebebi. */
    private suspend fun deliver(i:Int,peer:Peer,items:List<Item>):String {
        set(i) { it.copy(leg=Leg.Linking,progress=0f,note="") }
        port.reset()
        var waited=0L
        var found:Peer?=null
        while(found==null) {
            if(skipped) return L("Atlandı","Skipped")
            val s=port.state
            if(s.peer==null && s.stage==Stage.Home && port.ready) found=s.peers.firstOrNull { it.id==peer.id }
            if(found==null) { if(waited>200*tick) return L("Yakında bulunamadı","Not found nearby"); delay(tick); waited+=tick }
        }
        rows=items
        port.link(found)
        var asking=0L; var lost=0L
        while(true) {
            val s=port.state
            when {
                s.peer?.id!=peer.id -> { rows=emptyList(); return port.reason.ifEmpty { L("Bağlantı koptu","Connection lost") } }
                s.stage==Stage.Done -> { delay(tick*3); rows=emptyList(); port.reset(); return "" }
                s.stage==Stage.Waiting -> { asking=if(port.answeringHashes) 0L else asking+tick; set(i) { it.copy(leg=Leg.Asking) }; if(asking>600*tick) { rows=emptyList(); port.cancel(); return L("Cevap vermedi","No response") } }
                s.stage==Stage.Active -> { lost=0; set(i) { it.copy(leg=Leg.Sending,progress=s.progress,note="") } }
                s.stage==Stage.Lost -> { lost+=tick; set(i) { it.copy(leg=Leg.Linking,note=L("Yeniden bağlanıyor","Reconnecting")) }; if(lost>200*tick) { rows=emptyList(); port.reset(); return L("Bağlantı koptu","Connection lost") } }
            }
            delay(tick)
        }
    }
    companion object { val UNREACHED get()=L("Bağlanılamadı","Couldn’t connect") }
}
