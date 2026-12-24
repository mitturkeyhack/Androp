package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.CableManager
import com.erkamyazilim.androp.link.Wire
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom

/** Kabloyla bağlı cihazın bağlantı adı. */
const val CABLE="kablo"

/**
 * Aktarım motorunun kablo ayağı. Ekran açıkken hattı kurar; Nearby'nin yaptığı işi (bağlan, ileti, blok, ayrıl) USB üzerinden yapar.
 * Kablo çıkınca motor kopma görür ve aynı cihaz yakındaysa kablosuz, geri takılırsa yine kablodan sürdürür.
 */
class CableLink(private val repo:TransferRepository) {
    /** [old]: bu cihaz eski telefon mu (gönderecek)? Seçilmediyse null. [clash]: iki cihazda da "eski" seçili. */
    data class Room(val open:Boolean=false,val old:Boolean?=null,val ready:Boolean=false,val peer:Peer?=null,val clash:Boolean=false,val step:CableManager.State=CableManager.State())
    val room=MutableStateFlow(Room())
    private var manager:CableManager?=null
    private var watch:Job?=null
    private var wire:Wire?=null
    private var salt=ByteArray(0)
    private var leaving=false
    val journal get()=manager?.journal?.toString().orEmpty()

    fun open(old:Boolean?) {
        if(room.value.open) { role(old); return }
        room.value=Room(true,old)
        val m=CableManager(repo.app) { com.erkamyazilim.androp.link.Peer(repo.config.endpoint,"${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}, Androp ${BuildConfig.VERSION_NAME}") }
        manager=m; m.focused=repo.foreground; m.start()
        repo.scan()
        watch=repo.scope.launch { m.state.collect { s ->
            val w=m.wire
            if(wire!=null && w!==wire) detach()
            room.update { it.copy(step=s) }
            if(s.step==CableManager.Step.Ready && w!=null && wire==null) attach(w)
        } }
    }
    fun role(old:Boolean?) { room.update { it.copy(old=old,clash=false) }; if(old==false) wire?.send(TAKE); begin() }
    fun retry() { manager?.retry() }
    private var idle:Job?=null
    /** Uygulama arkaya alınıp unutulursa kablo dinlemesi pil harcamasın. */
    fun hidden(on:Boolean) { idle?.cancel(); if(on && room.value.open) idle=repo.scope.launch { delay(90000); if(repo.current.stage==Stage.Home && repo.current.peer==null) close() } }
    fun focus(on:Boolean) { manager?.focused=on }
    fun close() {
        if(!room.value.open) return
        watch?.cancel(); watch=null
        manager?.stop(); manager=null
        detach()
        room.value=Room()
        repo.scan()
    }
    /** Hat kuruldu; sınamada soket üzerinden de çağrılır. */
    fun attach(w:Wire) {
        val p=repo.engine.peer(CABLE,w.peer?.name.orEmpty()) ?: run { w.close(); return }
        wire=w
        w.turbo=true
        room.update { it.copy(ready=true,peer=p) }
        w.listen(Inbox())
        repo.cableReady(p)
        if(room.value.old==false) w.send(TAKE)
        begin()
    }
    fun detach() {
        if(wire==null) return
        wire=null
        room.update { it.copy(ready=false) }
        repo.lost(CABLE)
    }
    private fun begin() { val r=room.value; if(r.ready && r.old==true && r.peer!=null) repo.chooseCable(r.peer) }

    /** Takılı cihaz, konuşulan cihaz mı? Kopan aktarım başka telefona gitmesin. */
    private fun same()=room.value.peer?.id.let { it!=null && it==repo.current.peer?.id }
    fun join() { val w=wire ?: return; if(!same()) return; salt=ByteArray(16).also(SecureRandom()::nextBytes); w.send(JOIN,salt) }
    fun leave() { if(!leaving) wire?.send(LEAVE) }
    fun text(json:String) { wire?.send(TEXT,json.encodeToByteArray()) }
    suspend fun send(id:Long,bytes:ByteArray,line:Wire?=null)=withContext(Dispatchers.IO) {
        val w=line ?: wire ?: return@withContext
        try {
            w.stream(START) { it.putLong(id).putInt(bytes.size) }
            var at=0; var told=0L
            while(at<bytes.size) {
                ensureActive()
                w.stream(BODY) { val n=minOf(it.remaining(),bytes.size-at); it.put(bytes,at,n); at+=n }
                val now=System.currentTimeMillis()
                if(now-told>=200) { told=now; progress(id,at,bytes.size,line) }
            }
        } catch(e:java.io.IOException) { /* kopma detach ile bildirilir */ }
    }
    private fun currentLine(line:Wire?)=if(line==null) repo.current.peer?.endpoint==CABLE else repo.line?.wire===line || repo.lan.wire===line
    private fun progress(id:Long,at:Int,size:Int,line:Wire?) { repo.scope.launch(Dispatchers.Main) { if(currentLine(line)) repo.update(PayloadTransferUpdate.Builder().setPayloadId(id).setBytesTransferred(at.toLong()).setTotalBytes(size.toLong()).setStatus(PayloadTransferUpdate.Status.IN_PROGRESS).build()) } }
    private fun code(a:ByteArray,b:ByteArray)=MessageDigest.getInstance("SHA-256").run { update("androp-kablo".toByteArray()); update(a); digest(b) }

    internal inner class Inbox(private val line:Wire?=null,private val lan:Boolean=false):Wire.Inbox {
        private var id=0L; private var block=ByteArray(0); private var at=0; private var told=0L
        private val mine=wire
        private fun main(run:()->Unit) { if(lan) return runBlocking(Dispatchers.Main) { check(currentLine(line)); run() }; repo.scope.launch(Dispatchers.Main) { if(line==null && wire===mine || line!=null && currentLine(line)) run() } }
        override fun take(type:Int,data:ByteArray,from:Int,size:Int) {
            if(line!=null && type !in TEXT..BODY) return
            if(lan) when(type) {
                TEXT -> check(size in 1..512*22000)
                START -> check(size==12 && block.isEmpty())
                BODY -> check(size in 1..(block.size-at))
            }
            when(type) {
                TEXT -> { val m=runCatching { codec.decodeFromString<Message>(String(data,from,size)) }; main { if(line!=null || repo.current.peer?.endpoint==CABLE) m.fold(repo::receive) { repo.fail() } } }
                START -> { val b=ByteBuffer.wrap(data,from,size); id=b.getLong(); val n=b.getInt(); if(lan) main { check(repo.expects(id,n)) }; block=if(n in 0..MAX_BLOCK) ByteArray(n) else ByteArray(0); at=0; if(n==0) done() }
                BODY -> if(at+size<=block.size) {
                    System.arraycopy(data,from,block,at,size); at+=size
                    if(at==block.size) done() else { val now=System.currentTimeMillis(); if(now-told>=200) { told=now; progress(id,at,block.size,line) } }
                }
                JOIN -> { val theirs=data.copyOfRange(from,from+size); main {
                    val p=room.value.peer
                    if(p!=null && repo.allow(p,true)) {
                        val own=ByteArray(16).also(SecureRandom()::nextBytes)
                        repo.engine.link=code(theirs,own); wire?.send(YES,theirs+own); repo.connected(CABLE)
                    } else { wire?.send(NO); if(room.value.old==true && repo.current.stage in listOf(Stage.Home,Stage.Pick)) room.update { it.copy(clash=true) } }
                } }
                YES -> { val all=data.copyOfRange(from,from+size); main {
                    // Yalnızca bekleyen isteğin yanıtı, bir kez.
                    if(salt.size==16 && all.size==32 && all.copyOf(16).contentEquals(salt)) {
                        val own=salt; salt=ByteArray(0)
                        if(!repo.current.connected) { room.value.peer?.let(repo::adopt); if(repo.current.peer?.endpoint==CABLE && same()) { repo.engine.link=code(own,all.copyOfRange(16,32)); repo.connected(CABLE) } }
                    }
                } }
                // Öteki cihaz "yeni telefon" oldu: bu cihaz eskiyse bağlanmayı yeniden dener.
                TAKE -> main { if(room.value.old==true && repo.current.stage==Stage.Home && repo.current.peer==null) { room.update { it.copy(clash=false) }; begin() } }
                NO -> main { salt=ByteArray(0); if(room.value.old==true && repo.current.stage==Stage.Pick) room.update { it.copy(clash=true) }; if(!repo.current.connected) quietly() }
                // Bağlanma sürerken gelen ayrılma önceki oturumdandır.
                LEAVE -> main { if(repo.current.connected) quietly() }
            }
        }
        private fun done() { val i=id; val b=block; block=ByteArray(0); at=0; main { repo.block(i,b) } }
        /** Karşı taraf ayrıldı: aynısını ona geri göndermeden bırak. */
        private fun quietly() { leaving=true; try { repo.lost(CABLE) } finally { leaving=false } }
    }
    fun demo(open:Boolean,old:Boolean?) { room.value=Room(open,old,true,Peer(CABLE,"Galaxy Tab S10 FE",2,"demo"),step=if(old==null) CableManager.State(CableManager.Step.Plugged) else CableManager.State(CableManager.Step.Ready)) }
    internal companion object {
        const val TEXT=Wire.USER+30; const val START=Wire.USER+31; const val BODY=Wire.USER+32; const val JOIN=Wire.USER+33; const val YES=Wire.USER+34; const val NO=Wire.USER+35; const val LEAVE=Wire.USER+36; const val TAKE=Wire.USER+37
    }
}
