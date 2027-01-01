package com.erkamyazilim.androp

import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

/**
 * Yalnızca geliştirme sürümünde: iki aktarım motorunu aynı telefonda birbirine bağlar ve gerçek depolamayla
 * kopma, yer bitmesi, yineleme ve güven akışlarını baştan sona çalıştırır. Radyo dışındaki her şey gerçektir.
 */
suspend fun Androp.selfTest():String {
    if(!BuildConfig.DEBUG) return ""
    val log=ArrayList<String>()
    val begun=System.currentTimeMillis()
    val a=TransferRepository(this); val b=TransferRepository(this)
    a.engine.loop=b; b.engine.loop=a
    a.foreground=true; b.foreground=true; b.permitted=true
    val me=data.settings.value.id
    val before=data.settings.value
    data.change { it.copy(visible=Long.MAX_VALUE,started=true) }
    val dir=File(cacheDir,"sinama").apply { deleteRecursively(); mkdirs() }
    fun make(name:String,size:Int,kind:String="file",time:Long=0):Item {
        val f=File(dir,name)
        f.outputStream().buffered().use { o -> val r=java.util.Random(); val buf=ByteArray(65536); var left=size; while(left>0) { r.nextBytes(buf); val n=minOf(left,buf.size); o.write(buf,0,n); left-=n } }
        return Item(name,size.toLong(),kind,sources=listOf(Uri.fromFile(f).toString()),time=time)
    }
    fun link(code:Byte) { val l=ByteArray(32) { code }; a.engine.link=l; b.engine.link=l }
    suspend fun join(rows:List<Item>,code:Byte=1) {
        a.reset(); b.reset(); delay(100); link(code)
        a.shared.value=rows
        a.state.value=State(Stage.Pick,Peer("uç-b","B",0,me)); b.state.value=State(peer=Peer("uç-a","A",0,me),incoming=true)
        b.connected("uç-a"); a.connected("uç-b")
    }
    suspend fun wait(what:String,ms:Long=90000,test:()->Boolean) { if(withTimeoutOrNull(ms) { while(!test()) delay(20); true }==null) error("$what olmadı (A ${a.current.stage}, B ${b.current.stage}, ${b.current.safe}/${b.current.total}, boş ${freeSpace/1048576} MB)") }
    fun last(name:String)=data.history.value.first { it.item.name==name && it.direction=="received" }
    suspend fun same(name:String)=withContext(Dispatchers.IO) { input(last(name).paths[0]).use(::sha)==File(dir,name).inputStream().use(::sha) }
    suspend fun step(title:String,run:suspend ()->String) {
        val began=SystemClock.elapsedRealtime()
        log+=try { "GEÇTİ $title: "+run() } catch(e:CancellationException) { throw e } catch(e:Throwable) { "KALDI $title: $e" }
        // Yarıda kesilse de nereye kadar gelindiği görülsün.
        log[log.lastIndex]+=" · ${(SystemClock.elapsedRealtime()-began)/1000} sn"
        withContext(Dispatchers.IO) { File(getExternalFilesDir(null),"sinama.txt").writeText(log.joinToString("\n")+"\n") }
        a.engine.loop=b; b.engine.loop=a; b.room={ freeSpace }
    }
    step("dosya adları") {
        withContext(Dispatchers.IO) {
            val long="界".repeat(90)+".txt"
            val paths=mutableListOf<String>()
            try {
                val names=listOf("IMG (1).jpg","tatil 🌊.txt",long,long).mapIndexed { i,name ->
                    val part=createPart(uuid()+".part")
                    paths+=part
                    contentResolver.openOutputStream(Uri.parse(part))!!.use { it.write(byteArrayOf(1,2,i.toByte())) }
                    val path=publish(part,name)
                    paths[i]=path
                    val uri=Uri.parse(path)
                    val real=if(uri.scheme=="file") File(uri.path!!).name else
                        contentResolver.query(uri,arrayOf("_display_name"),null,null,null)!!.use { check(it.moveToFirst()); it.getString(0) }
                    check(real.endsWith("."+name.substringAfterLast('.')))
                    real
                }
                check("IMG (1)" in names[0] && "tatil 🌊" in names[1] && names[2]!=names[3])
                paths.forEachIndexed { i,path -> check(input(path).use { it.readBytes() }.contentEquals(byteArrayOf(1,2,i.toByte()))) }
                names.joinToString()
            } finally { paths.forEach { erase(it) } }
        }
    }
    step("silinmiş dosya") {
        withContext(Dispatchers.IO) {
            val path=createPart(uuid()+".part")
            val uri=Uri.parse(path)
            try {
                contentResolver.openOutputStream(uri)!!.use { it.write(1) }
                if(uri.scheme=="file") check(File(uri.path!!).delete()) else check(contentResolver.delete(uri,null,null)>0)
            } finally { check(erase(path)) }
            "tamam"
        }
    }
    step("kendi hattımız, 200 MB ve sürdürme") {
        a.engine.loopLine=true; b.engine.loopLine=true
        val row=withContext(Dispatchers.IO) { make("s-hat-${uuid()}.bin",200_000_000) }
        join(listOf(row))
        wait("hat") { b.current.stage==Stage.Offer }
        val first=checkNotNull(a.line?.wire)
        check(b.line?.wire!=null)
        b.accept(false)
        wait("ilerleme") { b.current.safe>8_000_000 }
        a.radioLost("uç-b"); b.radioLost("uç-a")
        val at=b.current.safe
        wait("Nearby olmadan ilerleme") { b.current.safe>at }
        check(a.line?.wire===first)
        a.line!!.cut()
        wait("kopma") { a.current.stage==Stage.Lost && b.current.stage==Stage.Lost }
        val safe=b.current.safe
        delay(250); link(32)
        b.connected("uç-a"); a.connected("uç-b")
        wait("sürme") { b.current.stage==Stage.Active }
        check(b.current.safe>=safe && a.line?.wire!=null && a.line?.wire!==first)
        wait("bitiş",240000) { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        wait("hat kapanışı") { a.line==null && b.line==null }; check(same(row.name)); erase(last(row.name).paths[0]); File(dir,row.name).delete()
        "$safe bayttan sürdü"
    }
    step("hat iptali") {
        a.engine.loopLine=true; b.engine.loopLine=true
        join(listOf(withContext(Dispatchers.IO) { make("s-iptal-${uuid()}.bin",25000000) }))
        wait("teklif") { b.current.stage==Stage.Offer }
        val x=checkNotNull(a.line?.wire); val y=checkNotNull(b.line?.wire)
        a.cancel()
        wait("kapanış") { b.current.stage==Stage.Home && !x.alive && !y.alive }
        check(a.line==null && b.line==null)
        check(withContext(Dispatchers.IO) { x.freed(3000) && y.freed(3000) })
        "iki uç kapandı"
    }
    step("hat kurulamadı, Nearby") {
        a.engine.loopLine=false; b.engine.loopLine=false
        val row=withContext(Dispatchers.IO) { make("s-yedek-${uuid()}.bin",25000000) }
        join(listOf(row))
        wait("teklif") { b.current.stage==Stage.Offer }
        check(a.line==null && b.line==null && a.calm && b.calm)
        b.accept(false)
        wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        check(same(row.name))
        "içerik aynı"
    }
    a.engine.loopLine=null; b.engine.loopLine=null
    val old=1561975200000L
    step("üç dosya") {
        val rows=withContext(Dispatchers.IO) { listOf(make("s-buyuk.bin",90_000_000),make("s-bos.txt",0),make("s-foto.jpg",400_000,"image",old)) }
        join(rows); wait("teklif") { b.current.stage==Stage.Offer }
        val t=SystemClock.elapsedRealtime(); b.accept(false); wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        val ms=SystemClock.elapsedRealtime()-t
        check(same("s-buyuk.bin") && same("s-bos.txt") && same("s-foto.jpg")) { "içerik farklı" }
        delay(1500)
        val seen=withContext(Dispatchers.IO) { contentResolver.openFileDescriptor(Uri.parse(last("s-foto.jpg").paths[0]),"r")!!.use { android.system.Os.fstat(it.fileDescriptor).st_mtime } }
        check(sdk<26 || seen==old/1000) { "tarih $seen" }
        "$ms ms, tarih korundu"
    }
    step("yarış") {
        val out=ArrayList<String>()
        for(e in listOf(a.engine,b.engine)) { e.rate=40_000_000; e.lag=12 }
        try { for((title,make) in listOf<Pair<String,()->List<Item>>>(
            "250 MB tek dosya" to { listOf(make("s-yt-${uuid()}.bin",250_000_000)) },
            "300 küçük dosya" to { val id=uuid(); (0 until 300).map { make("s-yk-$id-$it.jpg",60_000+it*500) } },
            "250 MB tek dosya" to { listOf(make("s-yt-${uuid()}.bin",250_000_000)) })) {
            val rows=withContext(Dispatchers.IO) { make() }
            val t=SystemClock.elapsedRealtime()
            join(rows); wait("teklif") { b.current.stage==Stage.Offer }
            val asked=SystemClock.elapsedRealtime()-t
            b.accept(false); wait("bitiş",240000) { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
            out+="$title: teklif $asked ms, toplam ${SystemClock.elapsedRealtime()-t} ms"
            withContext(Dispatchers.IO) { rows.forEach { File(dir,it.name).delete() } }
        } } finally { for(e in listOf(a.engine,b.engine)) { e.rate=0; e.lag=0 } }
        out.joinToString(" | ")
    }
    step("yineleme") {
        val rows=listOf("s-buyuk.bin","s-foto.jpg").map { n -> last(n).item.copy(sources=listOf(Uri.fromFile(File(dir,n)).toString())) }
        delay(500)
        withContext(Dispatchers.IO) { contentResolver.openFileDescriptor(Uri.parse(last("s-foto.jpg").paths[0]),"rw")!!.use { fd -> android.system.Os.pwrite(fd.fileDescriptor,byteArrayOf(1,2,3,4,5,6,7,8),0,8,100) } }
        join(rows); wait("teklif") { b.current.stage==Stage.Offer }
        check(b.current.skipped.map { it.name }==listOf("s-buyuk.bin")) { "atlanan ${b.current.skipped.map { it.name }}" }
        b.cancel(); wait("ret") { a.current.stage==Stage.Home }
        "düzenlenen dosya atlanmadı, değişmeyen atlandı"
    }
    step("hata sonrası devam") {
        val row=withContext(Dispatchers.IO) { make("s-yarim.bin",80_000_000) }
        join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
        wait("ilerleme") { b.current.safe>8_000_000 }; a.fail(); wait("durma") { b.current.stage==Stage.Home }
        join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }
        var from=-1L
        val watch=scope.launch { b.state.collect { if(from<0 && it.stage==Stage.Active && it.safe>0) from=it.safe } }
        b.accept(false); wait("bitiş") { b.current.stage==Stage.Done }; watch.cancel()
        check(from>=4_000_000 && same("s-yarim.bin")) { "başlangıç $from" }
        "$from bayttan sürdü"
    }
    step("iki yarım dosya") {
        val rows=withContext(Dispatchers.IO) { listOf(make("s-y1.bin",60_000_000),make("s-y2.bin",60_000_000)) }
        for(row in rows) { join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false); wait("ilerleme") { b.current.safe>8_000_000 }; a.fail(); wait("durma") { b.current.stage==Stage.Home } }
        join(rows); wait("teklif") { b.current.stage==Stage.Offer }
        var got=0L; val watch=scope.launch { var last=0L; b.state.collect { if(it.stage==Stage.Active) { if(it.safe-last>17_000_000 || (last==0L && it.safe>0)) got++; last=it.safe } } }
        b.accept(false); wait("bitiş") { b.current.stage==Stage.Done }; watch.cancel()
        check(same("s-y1.bin") && same("s-y2.bin")); "ikisi de tamam"
    }
    step("parçalı büyük uygulama") {
        val id=uuid(); val sizes=listOf("base.apk" to 155_500_000,"split_a.apk" to 21_000,"split_b.apk" to 90_000_000,"split_c.apk" to 1)
        val files=withContext(Dispatchers.IO) { sizes.map { (n,size) -> make("s-$id-$n",size) } }
        val row=Item("Sınama",sizes.sumOf { it.second.toLong() },"app",pkg="sinama.yok",versionCode=1,apkParts=sizes.map { it.first },sources=files.map { it.sources[0] })
        join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
        wait("ilk parça") { b.current.safe>=155_500_000 }
        a.engine.loop=null; b.engine.loop=null; a.lost("uç-b"); b.lost("uç-a"); val safe=b.current.safe; delay(300)
        a.engine.loop=b; b.engine.loop=a; link(31)
        a.state.value=a.current.copy(peer=Peer("uç-b","B",0,me)); b.state.value=b.current.copy(peer=Peer("uç-a","A",0,me))
        b.connected("uç-a"); a.connected("uç-b"); wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        val got=last("Sınama"); check(got.paths.size==4)
        withContext(Dispatchers.IO) { got.paths.forEachIndexed { i,p -> check(input(p).use(::sha)==File(dir,"s-$id-${sizes[i].first}").inputStream().use(::sha)) { "parça $i farklı" } } }
        "$safe bayttan sürdü, dört parça aynı"
    }
    step("uygulamayı yeniden gönderme") {
        val id=uuid()
        val files=withContext(Dispatchers.IO) {
            listOf(20,96,24,1).mapIndexed { i,n -> make("s-$id-$i.apk",n*MIB) }
        }
        val row=Item("Sınama-$id",files.sumOf { it.size },"app",pkg="sinama.yok",versionCode=1,
            apkParts=files.map { it.name },sources=files.map { it.sources.single() })
        suspend fun send(app:Item):Long {
            join(listOf(app))
            wait("teklif") { b.current.stage==Stage.Offer }
            b.accept(false)
            return withTimeout(20000) { b.state.first { it.safe>0 }.safe }
        }
        suspend fun cut():Long {
            wait("ikinci parça") { b.current.safe>40L*MIB }
            b.pause(true)
            val at=b.current.safe
            check(at<116L*MIB)
            b.reset(true); a.reset(true)
            return at
        }
        send(row)
        cut()
        val next=row.copy(versionCode=2)
        check(send(next)<=MAX_BLOCK)
        val at=cut()
        val from=send(next)
        check(from in at until 116L*MIB)
        wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        val got=last(row.name).paths
        check(got.size==4)
        withContext(Dispatchers.IO) {
            got.zip(row.sources).forEach { (p,q) -> check(input(p).use(::sha)==input(q).use(::sha)) }
        }
        send(row)
        b.reset(false); a.reset(false)
        "$from bayttan sürdü, sürüm değişince baştan başladı"
    }
    step("kopma") {
        val row=withContext(Dispatchers.IO) { make("s-kopan.bin",80_000_000) }
        join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
        wait("ilerleme") { b.current.safe>8_000_000 }
        a.engine.loop=null; b.engine.loop=null; a.lost("uç-b"); b.lost("uç-a"); val safe=b.current.safe; delay(300)
        a.engine.loop=b; b.engine.loop=a; link(2)
        a.state.value=a.current.copy(peer=Peer("uç-b","B",0,me)); b.state.value=b.current.copy(peer=Peer("uç-a","A",0,me))
        b.connected("uç-a"); a.connected("uç-b"); wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        check(same("s-kopan.bin")); "$safe bayttan sürdü"
    }
    step("son selam kaybolunca") {
        for((n,type) in listOf("done","finished").withIndex()) {
            val row=withContext(Dispatchers.IO) { make("s-selam$n.bin",3_000_000) }
            join(listOf(row)); a.engine.mute=type; b.engine.mute=type
            wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
            wait("son bayt") { a.current.safe==a.current.total && b.current.safe==b.current.total && a.current.total>0 }; delay(500)
            if(a.current.stage==Stage.Active) a.lost("uç-b")
            if(b.current.stage==Stage.Active) b.lost("uç-a")
            a.engine.mute=null; b.engine.mute=null
            wait("bitiş",3000) { a.current.stage==Stage.Done && b.current.stage==Stage.Done }; check(same(row.name))
        }
        "iki uç da bitti dedi"
    }
    step("yayımdan sonra kapanma") {
        val name="s-kapanan-${uuid()}.bin"; val row=withContext(Dispatchers.IO) { make(name,40_000_000) }
        join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false); wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        withContext(Dispatchers.IO) {
            val path=last(name).paths[0]; val sealed=row.copy(sha256=File(dir,name).inputStream().use(::sha))
            // Uygulama, dosyayı yayımlayıp kaydı silemeden ölmüş gibi. Android 9 ve öncesinde yayımlanan dosyanın yolu değişir, kayıt onu göstermez.
            val half=if(sdk>=29) path else Uri.fromFile(File(Uri.parse(path).path!!).resolveSibling(".androp-${uuid()}.part")).toString()
            Checkpoints(this@selfTest).mark(sealed,half,33_554_432)
            check(Checkpoints(this@selfTest).restore(sealed)==null) { "bitmiş dosya yarım sanıldı" }
            if(sdk>=29) Checkpoints(this@selfTest).mark(sealed,path,33_554_432)
            val other=Checkpoints(this@selfTest); repeat(6) { other.mark(row.copy(sha256="%064d".format(it)),"content://yok/$it",1) }
            other.clear(path); repeat(6) { other.clear("content://yok/$it") }
        }
        check(same(name)); "dosya yerinde"
    }
    suspend fun interruptWrite(cut:()->Unit) {
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        b.beforeWrite={ entered.complete(Unit); release.await() }
        try {
            withTimeout(20000) { entered.await() }
            delay(kotlin.random.Random.nextLong(1,60))
            cut()
        } finally { b.beforeWrite=null; release.complete(Unit) }
    }
    step("çok dosya hazırlık") {
        val rows=withContext(Dispatchers.IO) { List(2000) { make("s-fast-$it",32) } }
        val reads=java.util.concurrent.atomic.AtomicInteger()
        val start=SystemClock.elapsedRealtime()
        val ready=prepareFast(rows,{},this::sourceSize) { reads.incrementAndGet(); input(it) }
        val ms=SystemClock.elapsedRealtime()-start
        check(reads.get()==0 && ready.size==2000 && ready.all { it.mark.length==64 && it.sha256.isEmpty() })
        "$ms ms"
    }
    if(sdk>=30) step("kayıt ölçümü") {
        val n=256; val body=ByteArray(60_000) { it.toByte() }; val out=StringBuilder()
        suspend fun <T> par(w:Int,rows:List<T>,f:(T)->Unit)=withContext(Dispatchers.IO.limitedParallelism(w)) { rows.map { launch { f(it) } }.joinAll() }
        fun values(name:String)=android.content.ContentValues().apply { put("_display_name",name); put("mime_type",mime(name)); put("relative_path","Download/Androp/"); put("is_pending",1) }
        val table=android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
        fun write(u:android.net.Uri,sync:Boolean) { contentResolver.openFileDescriptor(u,"rwt")!!.let { fd -> android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd).use { it.write(body); if(sync) it.fd.sync() } } }
        suspend fun run(name:String,f:suspend (String)->List<android.net.Uri>) { val t=SystemClock.elapsedRealtime(); val l=f(uuid()); out.append("$name=${SystemClock.elapsedRealtime()-t}ms "); withContext(Dispatchers.IO) { par(8,l) { contentResolver.delete(it,null,null) } } }
        fun old(id:String,w:Int,sync:Boolean):suspend ()->List<android.net.Uri> = {
            val l=java.util.Collections.synchronizedList(mutableListOf<android.net.Uri>())
            for(batch in (0 until n).chunked(w)) { val u=java.util.Collections.synchronizedList(mutableListOf<android.net.Uri>())
                par(w,batch) { i -> val x=android.net.Uri.parse(createPart("$id-$i.jpg")); u+=x; write(x,sync) }
                par(w,u.toList()) { publishPart(it.toString(),1_700_000_000_000L) {} }; l+=u }
            l.toList()
        }
        fun bulk(id:String,w:Int,sync:Boolean,stamps:Boolean):suspend ()->List<android.net.Uri> = {
            val t0=SystemClock.elapsedRealtime()
            val u=withContext(Dispatchers.IO) { contentResolver.applyBatch("media",ArrayList((0 until n).map { android.content.ContentProviderOperation.newInsert(table).withValues(values("$id-$it.jpg")).build() })).map { it.uri!! } }
            val t1=SystemClock.elapsedRealtime(); par(w,u) { write(it,sync) }; val t2=SystemClock.elapsedRealtime()
            withContext(Dispatchers.IO) { contentResolver.applyBatch("media",ArrayList(u.map { android.content.ContentProviderOperation.newUpdate(it).withValue("is_pending",0).build() })) }
            val t3=SystemClock.elapsedRealtime(); if(stamps) par(w,u) { stamp(it.toString(),1_700_000_000_000L) {} }
            out.append("[aç ${t1-t0} yaz ${t2-t1} yayım ${t3-t2} tarih ${SystemClock.elapsedRealtime()-t3}] "); u
        }
        val dir=File(android.os.Environment.getExternalStoragePublicDirectory("Download"),"Androp").apply { mkdirs() }
        suspend fun direct(name:String,w:Int,rename:Boolean) {
            val id=uuid(); val t=SystemClock.elapsedRealtime(); val files=java.util.Collections.synchronizedList(mutableListOf<File>())
            par(w,(0 until n).toList()) { i -> val end=File(dir,"$id-$i.jpg"); val f=if(rename) File(dir,".$id-$i.part") else end
                java.io.FileOutputStream(f).use { it.write(body); it.fd.sync() }; if(rename) check(f.renameTo(end)); end.setLastModified(1_700_000_000_000L); files+=end }
            val t1=SystemClock.elapsedRealtime(); val left=java.util.concurrent.CountDownLatch(n); val uris=java.util.concurrent.atomic.AtomicInteger()
            android.media.MediaScannerConnection.scanFile(this@selfTest,files.map { it.path }.toTypedArray(),null) { _,u -> if(u!=null) uris.incrementAndGet(); left.countDown() }
            withContext(Dispatchers.IO) { left.await(60,java.util.concurrent.TimeUnit.SECONDS) }
            out.append("$name=${t1-t}ms tarama=${SystemClock.elapsedRealtime()-t1}ms uri=${uris.get()} "); withContext(Dispatchers.IO) { files.forEach { it.delete() } }
        }
        repeat(2) { run("eski4") { old(it,4,true)() }; direct("düz4",4,false); direct("düz8",8,false); direct("düz8-adla",8,true) }
        android.util.Log.d("AndropOlcum",out.toString()); out.toString()
    }
    var repeatRows=emptyList<Item>()
    step("küçük dosyalar") {
        val prefix=uuid()
        val rows=withContext(Dispatchers.IO) {
            (0 until 300).map { i ->
                make("$prefix-$i.bin",if(i==0) 0 else (1+i%200)*1024)
                    .copy(folder=if(i in 0..1) "Okul/$i" else "")
            }
        }
        join(rows); wait("teklif") { b.current.stage==Stage.Offer }
        val start=SystemClock.elapsedRealtime()
        b.accept(false)
        wait("ilk paket") { b.current.safe>=b.current.total/3 }
        interruptWrite {
            a.engine.loop=null; b.engine.loop=null
            a.lost("uç-b"); b.lost("uç-a")
            link(26)
            a.engine.loop=b; b.engine.loop=a
            b.connected("uç-a"); a.connected("uç-b")
        }
        wait("bitiş",180000) { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        val ms=SystemClock.elapsedRealtime()-start
        repeatRows=rows
        check(a.packs>0 && b.packs>0)
        for(direction in listOf("sent","received")) {
            val records=data.history.value.filter { it.direction==direction && it.item.name.startsWith(prefix) }
            check(records.size==300 && records.map { it.item.name }.toSet()==rows.map { it.name }.toSet())
        }
        check(rows.all { same(it.name) })
        "$ms ms"
    }
    step("paketteki bozuk dosya") {
        // Onaydan sonra sonuncunun boyu değişirse öncekiler tek tek değil, yine paketle gider.
        val id=uuid(); val rows=withContext(Dispatchers.IO) { (0 until 40).map { make("s-bz-$id-$it.bin",2000+it) } }
        join(rows); wait("teklif") { b.current.stage==Stage.Offer }
        withContext(Dispatchers.IO) { contentResolver.openOutputStream(android.net.Uri.parse(rows.last().sources.first()),"wa")!!.use { it.write(1) } }
        b.accept(false)
        wait("bitiş",20000) { a.current.stage==Stage.Home && b.current.stage==Stage.Home }
        check(data.history.value.count { it.direction=="received" && it.item.name.startsWith("s-bz-$id") }==39) { "gelen sayısı" }
        "39 sağlam dosya"
    }
    step("aynı adlı küçükler") {
        // Aynı pakette ve sonraki gönderimde aynı ad: hiçbiri ötekinin üstüne yazılmaz, geçici adla kalmaz.
        val id=uuid(); val paths=mutableListOf<String>(); val shas=mutableListOf<String>()
        repeat(2) { n ->
            val rows=withContext(Dispatchers.IO) { (0 until 5).map { make("s-es-$n-$it.bin",3000+it).copy(name="es-$id.bin",folder="Okul") } }
            shas+=withContext(Dispatchers.IO) { rows.map { input(it.sources.single()).use(::sha) } }
            join(rows); wait("teklif") { b.current.stage==Stage.Offer }
            b.accept(false)
            wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
            paths+=data.history.value.filter { it.direction=="received" && it.item.name=="es-$id.bin" }.map { it.paths.single() }.filter { it !in paths }
        }
        withContext(Dispatchers.IO) {
            check(paths.size==10 && paths.map { input(it).use(::sha) }.sorted()==shas.sorted())
            val names=paths.mapNotNull { p -> if(sdk<29) null else contentResolver.query(Uri.parse(p),arrayOf("_data","is_pending"),null,null,null)!!.use { it.moveToFirst(); check(it.getInt(1)==0); it.getString(0) } }
            check(names.toSet().size==names.size && names.none { ".pending" in it } && names.all { "/Androp/Okul/" in it }) { names.toString() }
        }
        "10 ayrı dosya"
    }
    step("hashInfo partileri") {
        join(repeatRows)
        wait("teklif") { b.current.stage==Stage.Offer }
        check(b.batches>=2 && b.current.skipped.size==300)
        val count=b.batches
        b.cancel()
        "$count parti"
    }
    step("level 1") {
        b.level=1
        try {
            val rows=withContext(Dispatchers.IO) { listOf(make("s-one",123),make("s-large",65*MIB)) }
            join(rows)
            wait("teklif") { b.current.stage==Stage.Offer }
            check(b.current.items.first().sha256.length==64 && b.current.items.last().mark.length==64)
            b.accept(false)
            wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
            check(rows.all { same(it.name) })
        } finally { b.level=2 }
        "küçük ve büyük"
    }
    step("beklemesiz teklif") {
        val row=withContext(Dispatchers.IO) { make("s-mark.bin",150*MIB) }
        val small=withContext(Dispatchers.IO) { make("s-mark-small",511) }
        suspend fun offer() {
            join(listOf(small,row))
            wait("teklif") { b.current.stage==Stage.Offer }
            check(a.current.items.size==2 && a.current.items.all { it.sha256.isEmpty() && it.mark.length==64 })
        }
        offer()
        b.accept(false)
        wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        val hash=withContext(Dispatchers.IO) { input(row.sources.single()).use(::sha) }
        check(same(row.name) && last(row.name).item.sha256==hash)
        check(data.history.value.first { it.direction=="sent" && it.item.name==row.name }.item.sha256==hash)
        offer()
        check(b.current.skipped.size==2)
        b.cancel(); wait("ret") { a.current.stage==Stage.Home }
        withContext(Dispatchers.IO) {
            java.io.RandomAccessFile(File(dir,row.name),"rw").use {
                val at=row.size/2
                it.seek(at)
                val value=it.read()
                it.seek(at)
                it.write(value xor 1)
            }
        }
        offer()
        check(b.current.items.single().name==row.name && b.current.skipped.single().name==small.name)
        b.cancel(); wait("ret") { a.current.stage==Stage.Home }
        "tam özetle ayırt edildi"
    }
    step("eski sürüm") {
        a.level=0
        try {
            for((sender,receiver) in listOf(a to b,b to a)) {
                val rows=withContext(Dispatchers.IO) {
                    listOf(100,200,65*MIB).map { make("s-eski-${sender.level}-$it.bin",it) }
                }
                a.reset(); b.reset(); delay(100); link(27)
                sender.shared.value=rows
                sender.state.value=State(Stage.Pick,Peer("uç-b","B",0,me))
                receiver.state.value=State(peer=Peer("uç-a","A",0,me),incoming=true)
                receiver.connected("uç-a"); sender.connected("uç-b")
                wait("teklif") { receiver.current.stage==Stage.Offer }
                check(receiver.current.items.size==3 && receiver.current.items.all { it.mark.isEmpty() && it.sha256.length==64 })
                receiver.accept(false)
                wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
                check(a.packs==0 && b.packs==0 && rows.all { same(it.name) })
            }
        } finally { a.level=2 }
        "iki yön"
    }
    step("yazarken üç kopma") {
        val row=withContext(Dispatchers.IO) { prepare(listOf(make("s-uc.bin",160_000_000))) }
        join(row); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
        repeat(3) { n ->
            val safe=b.current.safe
            interruptWrite {
                a.engine.loop=null; b.engine.loop=null
                a.lost("uç-b"); b.lost("uç-a")
                link((10+n).toByte())
                a.engine.loop=b; b.engine.loop=a
                b.connected("uç-a"); a.connected("uç-b")
            }
            wait("devam") { b.current.stage==Stage.Active && b.current.safe>safe }
        }
        wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        check(same("s-uc.bin")); "üç kez sürdü"
    }
    step("yazarken sıfırlama ve hemen teklif") {
        val row=withContext(Dispatchers.IO) { prepare(listOf(make("s-sifir.bin",80_000_000))) }
        join(row); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
        var from=0L
        interruptWrite {
            from=b.current.bytes
            check(from>0)
            b.reset(true); a.reset()
            link(14)
            a.shared.value=row
            a.state.value=State(Stage.Pick,Peer("uç-b","B",0,me))
            b.state.value=State(peer=Peer("uç-a","A",0,me),incoming=true)
            b.connected("uç-a"); a.connected("uç-b")
        }
        wait("teklif") { b.current.stage==Stage.Offer }
        b.accept(false)
        val first=withTimeout(20000) { b.state.first { it.safe>0 } }
        check(first.safe>=from && first.safe==first.bytes)
        wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        check(same("s-sifir.bin")); "${first.safe} bayttan sürdü"
    }
    // Kablo: gerçek hat ve motor, USB yerine çekirdek soketi. Ortada kopar, kablodan sürer; sonra kopup kablosuz sürer.
    suspend fun wires():Pair<com.erkamyazilim.androp.link.Wire,com.erkamyazilim.androp.link.Wire> = withContext(Dispatchers.IO) {
        val x=java.io.FileDescriptor(); val y=java.io.FileDescriptor(); android.system.Os.socketpair(android.system.OsConstants.AF_UNIX,android.system.OsConstants.SOCK_STREAM,0,x,y)
        fun end(f:java.io.FileDescriptor)=com.erkamyazilim.androp.link.Wire(com.erkamyazilim.androp.link.AccessoryPipe(android.os.ParcelFileDescriptor.dup(f)),com.erkamyazilim.androp.link.Peer(data.settings.value.endpoint,"sınama"),20000) {}
        val w1=end(x); val w2=end(y); android.system.Os.close(x); android.system.Os.close(y); w1.start(); w2.start(); check(w1.await(20000) && w2.await(20000)); w1 to w2
    }
    fun cut(w:Pair<com.erkamyazilim.androp.link.Wire,com.erkamyazilim.androp.link.Wire>) { val e=com.erkamyazilim.androp.link.LinkBroken("sınama"); w.first.fail(e); w.second.fail(e); a.cable.detach(); b.cable.detach() }
    step("kablo") {
        a.reset(); b.reset(); delay(100); a.shared.value=withContext(Dispatchers.IO) { listOf(make("s-kablo.bin",80_000_000),make("s-kablobos.txt",11),make("s-kablokucuk.jpg",300_000,"image",old)) }
        var w=wires(); b.cable.attach(w.second); a.cable.role(true); a.cable.attach(w.first)
        wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false); val t=SystemClock.elapsedRealtime()
        wait("ilerleme") { b.current.safe>8_000_000 }; cut(w); wait("kopma") { a.current.stage==Stage.Lost && b.current.stage==Stage.Lost }; val one=b.current.safe
        w=wires(); b.cable.attach(w.second); a.cable.attach(w.first); wait("yeniden") { b.current.safe>one+8_000_000 }
        cut(w); wait("ikinci kopma") { a.current.stage==Stage.Lost && b.current.stage==Stage.Lost }; val two=b.current.safe; delay(200)
        link(9); a.state.value=a.current.copy(peer=Peer("uç-b","B",0,me)); b.state.value=b.current.copy(peer=Peer("uç-a","A",0,me)); b.connected("uç-a"); a.connected("uç-b")
        wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        check(same("s-kablo.bin") && same("s-kablobos.txt") && same("s-kablokucuk.jpg")) { "içerik farklı" }
        // Kablodayken durdurma, sonra aynı hattan yeniden bağlanma.
        a.reset(); b.reset(); delay(200); a.shared.value=withContext(Dispatchers.IO) { listOf(make("s-kablo2.bin",30_000_000)) }
        w=wires(); b.cable.attach(w.second); a.cable.attach(w.first); wait("teklif 2") { b.current.stage==Stage.Offer }; b.cancel(); wait("ret") { a.current.stage==Stage.Home && b.current.stage==Stage.Home }; delay(300)
        a.shared.value=withContext(Dispatchers.IO) { listOf(make("s-kablo3.bin",30_000_000)) }; a.cable.role(true); wait("teklif 3") { b.current.stage==Stage.Offer }; b.accept(false)
        wait("bitiş 3") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }; check(same("s-kablo3.bin")); cut(w); a.cable.role(null)
        "$one bayttan kabloyla, $two bayttan kablosuz sürdü, ret ve yeniden bağlanma tamam · ${SystemClock.elapsedRealtime()-t} ms"
    }
    // Kendi şifreli ağ hattımız: Google olmadan, TCP üstünden bütün motor. Kopar, yeni anahtarla yeniden kurulur ve sürer.
    step("ağ hattı") {
        suspend fun net():Pair<com.erkamyazilim.androp.link.Wire,com.erkamyazilim.androp.link.Wire> = withContext(Dispatchers.IO) {
            val key=ByteArray(32).also(java.security.SecureRandom()::nextBytes); val here=java.net.InetAddress.getLoopbackAddress()
            val server=com.erkamyazilim.androp.link.NetLink(); val client=com.erkamyazilim.androp.link.NetLink()
            val port=server.serve(key); val x=client.connect(listOf(here),port,key); val y=server.accept()
            fun end(p:com.erkamyazilim.androp.link.Pipe)=com.erkamyazilim.androp.link.Wire(p,com.erkamyazilim.androp.link.Peer(data.settings.value.endpoint,"sınama"),20000) {}
            val w1=end(x); val w2=end(y); w1.start(); w2.start(); check(w1.await(20000) && w2.await(20000)); w1 to w2
        }
        a.reset(); b.reset(); delay(200)
        val id=uuid(); val rows=withContext(Dispatchers.IO) { listOf(make("s-ag-$id.bin",200_000_000))+(0 until 40).map { make("s-ag-$id-$it.jpg",50_000+it*1000) } }
        a.shared.value=rows; var w=net(); b.cable.attach(w.second); a.cable.role(true); a.cable.attach(w.first)
        wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false); val t=SystemClock.elapsedRealtime()
        wait("ilerleme") { b.current.safe>50_000_000 }; cut(w); wait("kopma") { a.current.stage==Stage.Lost && b.current.stage==Stage.Lost }; val from=b.current.safe
        w=net(); b.cable.attach(w.second); a.cable.attach(w.first); wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        val ms=SystemClock.elapsedRealtime()-t; check(rows.all { same(it.name) }) { "içerik farklı" }; cut(w); a.cable.role(null)
        "${rows.sumOf { it.size }/1000000} MB, $from bayttan sürdü, $ms ms"
    }
    step("hız") {
        val space=freeSpace/1048576
        // Önceki adımların dosyaları emülatörün diskini doldurmasın.
        withContext(Dispatchers.IO) { dir.listFiles()?.forEach { it.delete() }; data.history.value.filter { it.direction=="received" && it.item.name.startsWith("s-") }.flatMap { it.paths }.forEach { erase(it) } }
        val full=b.limit; val times=ArrayList<String>()
        try { for((n,cap) in listOf(BLOCK,full,BLOCK,full).withIndex()) {
            b.limit=cap
            val row=withContext(Dispatchers.IO) { prepare(listOf(make("s-hiz$n.bin",120_000_000))) }
            join(row); wait("teklif") { b.current.stage==Stage.Offer }
            val t=SystemClock.elapsedRealtime(); b.accept(false); wait("bitiş") { b.current.stage==Stage.Done }
            times+="${cap/1048576} MB parça ${SystemClock.elapsedRealtime()-t} ms"
        } } finally { b.limit=full }
        times.joinToString(", ")+", boş alan $space -> ${freeSpace/1048576} MB"
    }
    step("vazgeçip baştan gönderme") {
        a.engine.loopLine=true; b.engine.loopLine=true
        val row=withContext(Dispatchers.IO) { make("s-vazgec-${uuid()}.bin",90_000_000) }
        join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
        wait("ilerleme") { b.current.safe>30_000_000 }
        // Gönderen kapanıyor; vazgeçme iletisi alana ulaşmıyor.
        val own=a.current.peer!!; a.engine.loop=null; a.line?.cut(); a.reset(true); b.lost("uç-a"); wait("kopuk") { b.current.stage==Stage.Lost }
        val kept=b.current.safe; delay(500); a.engine.loop=b; b.engine.loop=a; link(41)
        a.shared.value=listOf(row); a.state.value=State(Stage.Pick,own); b.connected("uç-a"); a.connected("uç-b")
        wait("yeni istek") { b.current.stage==Stage.Offer }; b.accept(false)
        val from=withTimeout(20000) { b.state.first { it.stage==Stage.Active && it.safe>0 }.safe }
        wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }; check(same(row.name)); check(from>=kept) { "$from<$kept" }
        a.engine.loopLine=null; b.engine.loopLine=null
        "ilk istekte $from bayttan sürdü"
    }
    step("yer bitmesi") {
        val row=withContext(Dispatchers.IO) { make("s-dolu.bin",80_000_000) }
        join(listOf(row)); wait("teklif") { b.current.stage==Stage.Offer }; b.accept(false)
        wait("ilerleme") { b.current.safe>8_000_000 }; b.room={ 0 }
        wait("bekleme") { b.current.full && a.current.full && a.current.paused }
        val safe=b.current.safe; a.pause(false); delay(400); wait("yine bekleme") { b.current.full }
        b.room={ freeSpace }; b.pause(false); wait("bitiş") { a.current.stage==Stage.Done && b.current.stage==Stage.Done }
        check(same("s-dolu.bin")); "$safe baytta bekledi, silinmeden bitti"
    }
    step("hizmeti açılmadan kapatma") {
        // Android, bildirimini göstermeden durdurulan ön plan hizmeti yüzünden uygulamayı çökertir.
        repeat(5) { repo.guard(true); repo.reset(); delay(400) }
        delay(2000)
        check(!repo.serving && manager.activeNotifications.none { it.id==1 }) { "hizmet açık kaldı" }
        repo.guard(true); delay(1500); check(repo.serving) { "hizmet açılmadı" }
        repo.reset(); delay(1500); check(!repo.serving && manager.activeNotifications.none { it.id==1 }) { "hizmet kapanmadı" }
        "5 kez hemen kapatıldı, sonra açılıp kapandı"
    }
    step("güven") {
        suspend fun offer(code:Byte):Stage { val row=withContext(Dispatchers.IO) { make("s-guven$code.bin",2000) }; join(listOf(row),code); wait("teklif") { b.current.stage!=Stage.Home }; delay(200); return b.current.stage }
        data.change { it.copy(auto=true,trusted=it.trusted+(me to TrustedDevice("A")),keys=emptyMap()) }
        check(offer(3)==Stage.Offer && !b.current.verified) { "anahtarsız kabul edildi" }
        b.accept(true); wait("bitiş") { a.current.stage==Stage.Done }
        check(offer(4)!=Stage.Offer && b.current.verified) { "doğru anahtar tanınmadı" }
        wait("bitiş") { a.current.stage==Stage.Done }
        data.change { it.copy(keys=mapOf(me to newKey())) }
        check(offer(5)==Stage.Offer && !b.current.verified) { "taklitçi kabul edildi" }
        "sahte kimlik soruldu, gerçek cihaz tanındı"
    }
    step("uygulama kapalıyken") {
        var app0=false
        suspend fun offer(code:Byte):Stage { val row=withContext(Dispatchers.IO) { make("s-arka$code.bin",2000) }; a.reset(); b.reset(); delay(100); link(code); a.shared.value=listOf(row); a.state.value=State(Stage.Pick,Peer("uç-b","B",0,me)); if(!b.allow(Peer("uç-a","A",0,me),true)) return Stage.Home; b.connected("uç-a"); a.connected("uç-b"); delay(1500); return b.current.stage }
        b.permitted=false; b.foreground=false; app0=standby; standby=true
        val key=newKey(); data.change { it.copy(back=BACK_TRUSTED,auto=true,trusted=mapOf(me to TrustedDevice("A",key=key)),keys=mapOf(me to newKey())) }
        check(offer(6)==Stage.Home) { "taklitçi ${b.current.stage}" }
        data.change { it.copy(keys=mapOf(me to key)) }
        val got=offer(7); check(got==Stage.Done || got==Stage.Active) { "güvenilen $got" }
        data.change { it.copy(auto=false) }
        check(offer(8)==Stage.Offer) { "elle onay ${b.current.stage}" }
        val asked=manager.activeNotifications.any { it.id==2 }
        b.accept(false); wait("bitiş") { b.current.stage==Stage.Done || b.current.stage==Stage.Home }
        b.permitted=true; b.foreground=true; standby=app0
        "taklitçi sessizce geri çevrildi, güvenilen alındı, bildirim=$asked"
    }
    a.reset(); b.reset(); a.engine.loop=null; b.engine.loop=null
    data.change { it.copy(auto=before.auto,trusted=before.trusted,keys=before.keys,back=before.back,visible=before.visible,started=before.started) }
    val mine=data.history.value.filter { it.time>=begun && it.from in listOf("A","B") }
    withContext(Dispatchers.IO) { mine.flatMap { it.paths }.forEach { erase(it) }; dir.deleteRecursively() }
    data.markDeleted(mine)
    return log.joinToString("\n")
}
