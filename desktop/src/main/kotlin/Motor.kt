package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.Lan as Ag
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.FileInputStream
import java.nio.file.*

internal fun Item.gecerliParcalar()=kind!="app" || parts.all { it.endsWith(".apk",true) }

class Motor(scope:CoroutineScope,private val ayar:Ayar,private val hat:Hat) {
    private val work=CoroutineScope(scope.coroutineContext+Dispatchers.Default.limitedParallelism(1))
    val uyari=MutableStateFlow<String?>(null)
    private val status=MutableStateFlow(State())
    val state=status.asStateFlow()
    private var now:State
        get()=status.value
        set(value) { status.value=value }
    private val digits=MutableStateFlow("")
    val code=digits.asStateFlow()
    private var job:Job?=null
    private var timeout:Job?=null
    private var line:Oturum?=null
    private var offer=CompletableDeferred<Boolean>()
    private var transfer=""
    private var manifest=listOf<Item>()
    private var disk:Diskte?=null
    /** Klasörün bulunduğu diskteki boş yer. */
    internal var yer:(Diskte)->Long={ it.room() }
    private var part=0
    private var prior=0L
    private var completed=0
    private var sent=0L
    private var started=0L
    private var level=0
    private var limit=BLOCK
    private val writes=WriteQueue(work)
    private val hashes=mutableMapOf<String,String>()
    private val peer get()=now.peer!!
    private val items get()=now.items
    private val late get()=level>=2
    private var needProof=false
    init {
        work.launch { hat.peers.collect { now=now.copy(peers=it) } }
        hat.ready={ s -> work.launch {
            if(line!=null || now.stage !in listOf(Stage.Home,Stage.Waiting,Stage.Lost) ||
                now.peer?.id?.let { it!=s.peer.id }==true || now.preparing) hat.release(s)
            else connect(s)
        } }
    }
    private fun clear() {
        timeout?.cancel()
        job?.cancel()
        hat.release(line)
        line=null
        digits.value=""
        transfer=""
        completed=0
        part=0
        prior=0
        sent=0
        started=0
        needProof=false
        hashes.clear()
        manifest=emptyList()
        disk=null
        now=State(peers=hat.peers.value)
    }
    private fun deadline(ms:Long) {
        timeout?.cancel()
        timeout=work.launch { delay(ms); clear() }
    }
    private fun bitti(s:Oturum?) {
        timeout?.cancel()
        now=now.copy(stage=Stage.Done,code="",connected=false,speed=0.0,sessionBytes=sent)
        digits.value=""
        hat.release(s)
        line=null
    }
    fun gonder(peer:Peer,paths:List<Path>,geri:()->Unit={}) {
        work.launch {
            if(now.stage!=Stage.Home || line!=null) return@launch
            now=now.copy(stage=Stage.Waiting,peer=peer,preparing=true)
            job=work.launch {
                try {
                    var n=0
                    manifest=withContext(Dispatchers.IO) { dosyalar(paths,ayar.current.id) { n++ } }
                    require(manifest.isNotEmpty())
                    if(n>0) uyari.value=L("$n öğe okunamadı, atlandı","$n items couldn't be read and were skipped")
                    transfer=uuid()
                    now=now.copy(items=manifest,preparing=false)
                    deadline(60000)
                    hat.call(peer.id)
                } catch(e:CancellationException) { throw e } catch(e:Exception) {
                    clear()
                    geri()
                    uyari.value=if(e is FazlaDosya) L("Bir seferde en çok 20.000 dosya gönderilebilir","You can send up to 20,000 files at once")
                        else L("Dosyalar okunamadı","Couldn't read the files")
                }
            }
        }
    }
    fun kabul(guven:Boolean) { work.launch { if(now.stage==Stage.Offer) offer.complete(guven) } }
    fun reddet()=iptal()
    fun iptal() {
        work.launch {
            if(now.connected) line?.send(Message(if(now.stage==Stage.Offer) "reject" else "cancel",transfer))
            clear()
        }
    }
    fun sifirla()=iptal()
    fun duraklat() {
        work.launch {
            if(now.stage==Stage.Active) {
                now=now.copy(paused=!now.paused,speed=0.0,full=false)
                line?.send(Message(if(now.paused) "pause" else "continue",transfer))
            }
        }
    }
    private fun connect(s:Oturum) {
        line=s
        val retry=now.stage==Stage.Lost
        val incoming=now.peer==null || now.incoming
        now=now.copy(peer=s.peer,incoming=incoming)
        job=work.launch {
            try {
                val cfg=ayar.current
                val link=withTimeoutOrNull(10000) { s.join(incoming) } ?: throw Kopuk()
                digits.value=Ag.digits(link)
                now=now.copy(connected=true)
                s.send(Message("hello",deviceId=cfg.id,name=cfg.name,color=cfg.color,level=2,block=blockLimit(),
                    proof=if(incoming) "" else proof(cfg.keys[peer.id].orEmpty(),link,cfg.id)))
                val hello=withTimeoutOrNull(15000) { s.read() } ?: throw Kopuk()
                require(hello.type=="hello" && hello.deviceId==peer.id && hello.net==0 && hello.block in 0..MAX_BLOCK)
                val trusted=cfg.trusted[peer.id]
                val verified=incoming && proven(trusted?.key.orEmpty(),link,peer.id,hello.proof)
                if(needProof && !verified) throw Kopuk()
                if(retry && late) require(hello.level>=2)
                level=hello.level.coerceIn(0,2)
                limit=if(hello.block>0) minOf(blockLimit(),hello.block) else BLOCK
                require(limit>=MIB)
                now=now.copy(verified=verified,code=if(verified) "" else digits.value)
                if(verified) digits.value=""
                if(!retry) deadline(300000)
                writes.drain()
                if(incoming) s.receiveOffer(retry,verified && cfg.auto && trusted?.auto==true)
                else s.sendOffer(retry)
                timeout?.cancel()
                if(started==0L) started=System.nanoTime()
                val base=items.take(completed).sumOf { it.size }+(if(incoming) prior else 0L)
                now=now.copy(stage=Stage.Active,bytes=base,safe=base)
                if(incoming) s.download(base) else s.upload(base)
                bitti(s)
            } catch(e:CancellationException) { throw e }
            catch(_:Kopuk) {
                val hepsi=now.stage==Stage.Active && items.isNotEmpty() && completed==items.size
                if(now.stage !in listOf(Stage.Active,Stage.Lost)) clear()
                // Her dosya onaylandı, yalnızca son selam yolda kayboldu: aktarım bitmiştir.
                else if(hepsi && !incoming) bitti(s)
                else {
                    // Alıcıda son onay yolda kalmış olabilir: gönderen dönüp sorabilsin diye kısa süre beklenir, sonra bitmiş sayılır.
                    if(hepsi) { timeout?.cancel(); timeout=work.launch { delay(15000); bitti(null) } }
                    else if(now.stage==Stage.Active) deadline(600000)
                    needProof=needProof || now.verified
                    now=now.copy(stage=Stage.Lost,code="",connected=false,verified=false,speed=0.0,attempt=now.attempt+1)
                    digits.value=""
                    hat.release(s)
                    line=null
                    if(!incoming) hat.call(peer.id)
                }
            } catch(_:Vazgecti) { clear() }
            catch(e:Exception) {
                System.err.println("Aktarım: ${e.stackTraceToString().take(900)}")
                s.send(Message("cancel",transfer))
                clear()
            }
        }
    }
    private suspend fun Oturum.expect(vararg types:String):Message {
        while(true) {
            val m=read()
            require(m.transferId==transfer || "offer" in types && m.type in listOf("offer","preview","pkgQuery"))
            when(m.type) {
                "cancel","reject" -> throw Vazgecti()
                "pause","continue" -> {
                    require(now.stage==Stage.Active)
                    now=now.copy(paused=m.type=="pause",full=m.name=="full",speed=0.0)
                }
                else -> { require(m.type in types); return m }
            }
        }
    }
    private suspend fun Oturum.unpaused() {
        while(now.paused) {
            withTimeoutOrNull(100) {
                val m=read()
                require(m.transferId==transfer)
                if(m.type=="cancel") throw Vazgecti()
                require(m.type=="continue" || m.type=="pause")
                now=now.copy(paused=m.type=="pause",full=false)
            }
        }
    }
    private suspend fun hash(row:Item)=hashes[row.id] ?: withContext(Dispatchers.IO) {
        Path.of(row.sources.first()).sha()
    }.also { hashes[row.id]=it }
    private suspend fun Oturum.sendOffer(retry:Boolean) {
        if(!retry && !late) manifest=manifest.map { it.copy(sha256=hash(it),mark="") }
        send(Message("offer",transfer,items=manifest,total=manifest.sumOf { it.size }))
        var m=expect("accept","hashQuery")
        if(m.type=="hashQuery") {
            require(!retry && late && m.skip.distinct().size==m.skip.size)
            val rows=manifest.associateBy { it.id }
            for(batch in m.skip.chunked(200)) send(Message("hashInfo",transfer,hashes=batch.associateWith { hash(rows.getValue(it)) }))
            m=expect("accept")
        }
        val skip=m.skip.toSet()
        val keep=manifest.filterNot { it.id in skip }
        require(manifest.size-keep.size==m.skip.size && skip.size==m.skip.size)
        require(!retry || skip==now.skipped.map { it.id }.toSet())
        require((retry || m.completed.isEmpty()) && m.completed.size>=completed && m.completed.size<=keep.size)
        require(keep.take(m.completed.size).map { it.id }.toSet()==m.completed.toSet())
        // Telefon kaydetmiş ama onayı yolda kaybolmuş dosyalar da gönderilenlerde görünsün.
        val kurtulan=keep.subList(completed,m.completed.size).map { it.copy(sha256=hashes[it.id] ?: it.sha256) }
        completed=m.completed.size
        if(kurtulan.isNotEmpty()) record(kurtulan,kurtulan.map { it.sources.first() })
        if(m.key.matches(shaPattern)) {
            val id=peer.id
            withContext(Dispatchers.IO) { ayar.change { it.copy(keys=it.keys+(id to m.key)) }; ayar.kaydet() }
        }
        now=now.copy(items=keep,skipped=manifest.filter { it.id in skip },paused=m.paused)
    }
    private suspend fun Oturum.receiveOffer(retry:Boolean,auto:Boolean) {
        var m=expect("offer","pkgQuery","preview")
        while(m.type!="offer") {
            require(!retry && m.packages.size<=80)
            send(if(m.type=="pkgQuery") Message("pkgInfo") else Message("estimate"))
            m=expect("offer","pkgQuery","preview")
        }
        var key=""
        if(retry) require(m.transferId==transfer && m.items==manifest)
        else {
            require(m.transferId.length in 1..128 && m.items.size in 1..20000)
            transfer=m.transferId
            manifest=m.items
            require(manifest.distinctBy { it.id }.size==manifest.size)
            var total=0L
            for(r in manifest) {
                require(r.id.length in 1..128 && r.kind in kinds && r.size>=0 && r.parts.size<=256 && r.gecerliParcalar())
                require(r.kind=="app" || r.apkParts.isEmpty() && (r.sha256.matches(shaPattern) ||
                    level>0 && r.sha256.isEmpty() && r.mark.matches(shaPattern) && r.note.isEmpty()))
                total=Math.addExact(total,r.size)
            }
            require(total==m.total)
            val cfg=ayar.current
            val files=withContext(Dispatchers.IO) { Diskte(Path.of(cfg.folder)) }
            disk=files
            val known=cfg.history.filter { it.incoming && it.item.sha256.isNotEmpty() }
            fun Item.match()=size to if(folder.isEmpty()) "" else "$folder/$name"
            val candidates=known.groupBy { it.item.match() }
            val ids=manifest.filter { it.kind!="app" && it.sha256.isEmpty() && it.match() in candidates }.map { it.id }
            if(ids.isNotEmpty()) {
                send(Message("hashQuery",transfer,skip=ids))
                val reply=HashReply(ids)
                while(reply.values.size<ids.size) reply.add(expect("hashInfo").hashes,late)
                hashes.putAll(reply.values)
            }
            val skip=withContext(Dispatchers.IO) {
                manifest.filter { r ->
                    val sha=hashes[r.id] ?: r.sha256
                    candidates[r.match()].orEmpty().any { it.item.sha256==sha && runCatching { Path.of(it.path).sha()==sha }.getOrDefault(false) }
                }.toSet()
            }
            val keep=manifest.filterNot { it in skip }
            require(withContext(Dispatchers.IO) { keep.sumOf { it.size }-keep.distinctBy { it.checkpoint }.sumOf { files.held(it) }<=files.room() })
            offer=CompletableDeferred()
            now=now.copy(stage=Stage.Offer,items=keep,skipped=skip.toList())
            if(!auto) {
                val trust=decision(offer)
                if(trust) {
                    key=newKey()
                    val p=peer
                    withContext(Dispatchers.IO) { ayar.change { it.copy(trusted=it.trusted+(p.id to TrustedDevice(p.name,key))) }; ayar.kaydet() }
                    needProof=true
                }
            }
        }
        send(Message("accept",transfer,paused=now.paused,key=key,completed=items.take(completed).map { it.id },skip=now.skipped.map { it.id }))
    }
    private fun progress(offset:Long,n:Long) {
        sent+=n
        val elapsed=(System.nanoTime()-started).coerceAtLeast(1)
        now=now.copy(bytes=offset,safe=offset,sessionBytes=sent,seconds=elapsed/1_000_000_000,speed=sent*1e9/elapsed)
    }
    private suspend fun record(rows:List<Item>,paths:List<String>) {
        val records=rows.mapIndexed { i,r -> Record(r,paths[i],peer.name,now.incoming) }
        withContext(Dispatchers.IO) { ayar.change { it.copy(history=(records+it.history).take(20000)) } }
    }
    private suspend fun Oturum.upload(base:Long) {
        val reader=ReadAhead(work,::FileInputStream)
        var offset=base
        var block=minOf(BLOCK,limit)
        var id=0L
        var position=-1L
        var digest:Deferred<Result<String>>?=null
        try {
            while(true) {
                val request=expect("resume")
                val row=items.getOrNull(completed) ?: break
                val at=request.offset
                require(request.itemId==row.id && request.part==0 && at in 0..row.size)
                if(position<0) offset+=at else require(position==at)
                require(request.total==offset)
                progress(offset,0)
                unpaused()
                val batch=if(level>0 && at==0L) packRows(items,completed,limit,late=late) else emptyList()
                val path=row.sources.first()
                if(batch.isEmpty() && late && (at>0 || row.size>block) && digest==null)
                    digest=work.async(Dispatchers.IO) { runCatching { Path.of(path).sha() } }
                val (bytes,last)=if(batch.isEmpty()) reader.take(path,at,block,limit) {} else withContext(Dispatchers.IO) {
                    val b=ByteArray(batch.sumOf { it.size }.toInt())
                    var pos=0
                    for(r in batch) {
                        FileInputStream(r.sources.first()).use { input ->
                            require(input.readNBytes(b,pos,r.size.toInt()).toLong()==r.size && input.read()==-1)
                        }
                        pos+=r.size.toInt()
                    }
                    b to true
                }
                val n=bytes.size.toLong()
                if(batch.isEmpty()) require(at+n<=row.size && last==(at+n==row.size))
                val sha=if(last && late && batch.isEmpty()) digest?.await()?.getOrThrow() ?: withContext(Dispatchers.Default) { bytes.blockSha() } else ""
                val rows=if(batch.isEmpty()) listOf(row.copy(sha256=sha.ifEmpty { row.sha256 })) else withContext(Dispatchers.Default) {
                    var pos=0
                    batch.map { r -> r.copy(sha256=bytes.blockSha(pos,r.size.toInt())).also { pos+=r.size.toInt() } }
                }
                val pack=if(batch.isEmpty()) emptyList() else if(late) rows.map { Slice(it.id,it.size,it.sha256) } else batch.slices()
                val start=System.nanoTime()
                id++
                send(Message("fileMeta",transfer,payloadId=id,itemId=row.id,partName=row.name,total=n,finalPart=last,sha=sha,pack=pack))
                stream(id,bytes)
                val ack=expect("ack")
                require(ack.payloadId==id && ack.total==n)
                offset+=n
                progress(offset,n)
                position=at+n
                if(last) {
                    completed+=rows.size
                    position=-1
                    digest=null
                    record(rows,rows.map { it.sources.first() })
                } else block=nextBlock(block,(System.nanoTime()-start)/1000000,limit)
            }
            send(Message("done",transfer))
            expect("finished")
        } finally { reader.close(); digest?.cancel() }
    }
    /** Disk doluysa telefona duraklattırır, yer açılınca kendiliğinden sürdürür. */
    private suspend fun Oturum.yerBekle(files:Diskte,need:Long) {
        suspend fun dolu(pay:Long)=withContext(Dispatchers.IO) { yer(files) }<need+pay
        if(!dolu(0)) return
        uyari.value=L("Bilgisayarda yer kalmadı. Yer açılınca aktarım kendiliğinden sürer.","Your computer is out of space. The transfer will continue once you free some up.")
        do {
            if(!now.paused || !now.full) {
                now=now.copy(paused=true,full=true,speed=0.0)
                send(Message("pause",transfer,name="full"))
            }
            withTimeoutOrNull(1000) {
                val m=read()
                require(m.transferId==transfer)
                if(m.type=="cancel") throw Vazgecti()
                require(m.type=="pause" || m.type=="continue")
                now=now.copy(paused=m.type=="pause")
            }
        } while(dolu(MIB.toLong()))
        now=now.copy(paused=false,full=false)
        send(Message("continue",transfer))
    }
    private suspend fun Oturum.download(base:Long) {
        val files=disk!!
        var offset=base
        var pos=0L
        while(true) {
            val row=items.getOrNull(completed)
            if(row!=null) {
                unpaused()
                if(pos==0L) {
                    pos=withContext(Dispatchers.IO) { files.held(row,part) }
                    offset+=pos
                    progress(offset,0)
                }
            }
            send(Message("resume",transfer,itemId=row?.id.orEmpty(),part=part,offset=pos,total=offset))
            if(row==null) break
            val m=expect("fileMeta")
            require(m.itemId==row.id && m.partName==row.parts[part] && m.total in 0..limit.toLong())
            val batch=if(m.pack.isEmpty()) emptyList() else {
                require(level>0 && pos==0L && part==0)
                m.checkedPack(items,completed,limit,late)
            }
            if(batch.isEmpty()) {
                val left=row.size-prior-pos
                require(m.total<=left && (m.finalPart || m.total>0))
                if(m.finalPart && part==row.parts.lastIndex) require(m.total==left)
            }
            val rows=batch.ifEmpty { listOf(row.copy(sha256=row.sha256.ifEmpty { m.sha })) }
            if(m.finalPart) for(r in rows) if(r.kind!="app") {
                require(r.sha256.matches(shaPattern) && (hashes[r.id] ?: r.sha256)==r.sha256)
            }
            val bytes=bytes(m) { control ->
                require(control.transferId==transfer)
                if(control.type=="cancel") throw Vazgecti()
                require(control.type=="pause" || control.type=="continue")
                now=now.copy(paused=control.type=="pause",speed=0.0)
            }
            val paths=mutableListOf<String>()
            val starts=rows.runningFold(0) { n,r -> n+r.size.toInt() }
            val index=part
            val at=pos
            val first=completed
            fun left()=if(batch.isEmpty()) m.total else (bytes.size-starts[paths.size]).toLong()
            try {
                while(true) {
                    yerBekle(files,left())
                    val result=CompletableDeferred<Unit>()
                    writes.add {
                        try { result.complete(
                            withContext(Dispatchers.IO) {
                                for(i in paths.size..rows.lastIndex) {
                                    val data=if(batch.isEmpty()) bytes else bytes.copyOfRange(starts[i],starts[i+1])
                                    paths+=files.write(rows[i],index,at,data,m.finalPart,items[first+i])?.toString().orEmpty()
                                }
                            }
                        ) } catch(e:Exception) { result.completeExceptionally(e) }
                    }
                    try { result.await(); break } catch(e:java.io.IOException) {
                        // Disk yazarken dolduysa aktarım ölmez: yer açılınca kalan yerden yazılır.
                        if(withContext(Dispatchers.IO) { yer(files) }>=left()+MIB) throw e
                    }
                }
            } catch(e:Exception) {
                if(paths.isNotEmpty() && batch.isNotEmpty()) {
                    withContext(NonCancellable) { record(rows.take(paths.size),paths) }
                    if(e !is CancellationException) completed+=paths.size
                }
                throw e
            }
            offset+=m.total
            pos+=m.total
            if(m.finalPart) {
                record(rows,paths)
                prior+=pos
                pos=0
                if(++part==row.parts.size) { part=0; prior=0; completed+=rows.size }
            }
            progress(offset,m.total)
            send(Message("ack",transfer,total=m.total,payloadId=m.payloadId))
        }
        expect("done")
        send(Message("finished",transfer))
    }
}
