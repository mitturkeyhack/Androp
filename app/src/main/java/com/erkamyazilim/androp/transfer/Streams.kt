package com.erkamyazilim.androp

import android.content.Context
import android.net.Uri
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.serialization.*

const val BLOCK=4194304
fun Androp.input(path:String)=requireNotNull(contentResolver.openInputStream(Uri.parse(path)))
internal suspend fun digest(row:Item,buf:ByteArray,open:(String)->InputStream):Item {
    val digest=MessageDigest.getInstance("SHA-256")
    var length=0L
    open(row.sources.first()).use {
        while(true) {
            currentCoroutineContext().ensureActive()
            val n=it.read(buf)
            if(n<0) break
            digest.update(buf,0,n)
            length+=n
        }
    }
    return row.copy(size=length,sha256=digest.digest().joinToString("") { "%02x".format(it) })
}
/** Okunamayan dosyaları (silinmiş, yalnızca bulutta duran, izni kalkmış) atlar; diğerleri gönderilebilir kalır. */
suspend fun prepareReadable(rows:List<Item>,step:(Int)->Unit={},sample:(Item)->String?={ null },open:(String)->InputStream):List<Item> {
    val buf=ByteArray(65536)
    return rows.mapIndexedNotNull { i,row ->
        step(i+1)
        if(row.kind=="app") row else try { sample(row)?.let { row.copy(sha256="",mark=it) } ?: digest(row,buf,open) }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { null }
    }
}
suspend fun Androp.prepare(rows:List<Item>,step:(Int)->Unit={})=withContext(Dispatchers.IO) { prepareReadable(rows,step) { input(it) } }
class Received(val app:Androp) {
    private val file=File(app.filesDir,"received_index.json")
    private val entries by lazy { runCatching { codec.decodeFromString<Map<String,String>>(file.readText()) }.getOrDefault(emptyMap()).toMutableMap() }
    @Synchronized fun candidates(rows:List<Item>):List<String> {
        val known=entries.mapTo(hashSetOf()) { (k,v) ->
            k.drop(64) to v.substringAfterLast('\n').substringBefore('|')
        }
        return rows.filter {
            it.kind!="app" && it.sha256.isEmpty() && it.note.isEmpty() && (key(it) to it.size.toString()) in known
        }.map { it.id }
    }
    fun estimate(rows:List<Item>,late:Boolean):List<String> {
        if(!late) return rows.filter(::has).map { it.id }
        fun match(row:Item)=Triple(row.name,row.size,if(row.folder.isEmpty()) "" else folderPath(row.folder))
        val history=app.data.history.value.filter { it.direction=="received" && !it.deleted && it.item.kind!="app" && it.item.note.isEmpty() }
            .groupBy { match(it.item) }
        return rows.filter { row ->
            if(row.kind=="app" || row.sha256.isNotEmpty()) has(row)
            else history[match(row)]?.any { r -> r.paths.any { stamp(it)?.startsWith("${row.size}|")==true } }==true
        }.map { it.id }
    }
    @Synchronized fun has(row:Item):Boolean {
        if(row.note.isNotEmpty()) return false
        if(row.kind=="app") return row.versionCode>=0 && app.version(row.pkg)==row.versionCode
        val key=key(row)
        val entry=entries[key] ?: return false
        val path=entry.substringBefore('\n')
        // Dosya sonradan düzenlenmiş olabilir: değişmediyse hızlıca, değiştiyse içeriğine bakılarak karar verilir.
        val now=stamp(path) ?: return false
        if(!now.startsWith("${row.size}|")) return false
        if(entry.substringAfter('\n',"")==now) return true
        val same=runCatching { app.input(path).use(::sha)==row.sha256 }.getOrDefault(false)
        // Yer bittiyse kayıt yazılamayabilir; sonuç yine doğrudur.
        if(same) runCatching { save(key,path) }
        return same
    }
    private fun stamp(path:String)=runCatching { app.contentResolver.openFileDescriptor(Uri.parse(path),"r")!!.use { fd -> android.system.Os.fstat(fd.fileDescriptor).let { "${it.st_size}|"+if(sdk>=27) "${it.st_mtim}|${it.st_ctim}" else "${it.st_mtime}" } } }.getOrNull()
    // Klasör eksiksiz kurulsun diye dosya başka yerde olsa bile yeniden alınır; yalnızca aynı klasördeki eşi atlanır.
    private fun key(row:Item)=if(row.folder.isEmpty()) row.sha256 else row.sha256+"|"+folderPath(row.folder)+"/"+row.name
    @Synchronized fun add(row:Item,path:String)=save(key(row),path)
    private fun save(key:String,path:String) {
        entries[key]=path+"\n"+stamp(path).orEmpty()
        persist()
    }
    private val readers=Dispatchers.IO.limitedParallelism(4)
    suspend fun addAll(rows:List<Record>)=coroutineScope {
        val values=rows.map { r -> async(readers) {
            val path=r.paths.single()
            path+"\n"+stamp(path).orEmpty()
        } }.awaitAll()
        synchronized(this@Received) {
            rows.forEachIndexed { i,r -> entries[key(r.item)]=values[i] }
            persist()
        }
    }
    private val writer=Dispatchers.IO.limitedParallelism(1)
    private var queued=false
    private fun persist() {
        if(queued) return
        queued=true
        app.scope.launch(writer) {
            delay(500)
            val snapshot=synchronized(this@Received) { queued=false; entries.toMap() }
            // Hata olursa sonraki yazım bütün dizini yeniden dener.
            runCatching {
                val tmp=File(app.filesDir,"received_index.new")
                tmp.writeText(codec.encodeToString(snapshot))
                check(tmp.renameTo(file))
            }
        }
    }
}
fun sha(input:InputStream):String {
    val digest=MessageDigest.getInstance("SHA-256"); val buf=ByteArray(262144)
    while(true) { val n=input.read(buf); if(n<0) break; digest.update(buf,0,n) }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
fun InputStream.seekTo(position:Long) {
    var left=position
    while(left>0) {
        val skipped=skip(left)
        if(skipped>0) left-=skipped else { check(read()!=-1); left-- }
    }
}
fun Androp.erase(path:String)=runCatching {
    val uri=Uri.parse(path)
    if(uri.scheme=="text") true
    else if(uri.scheme=="file") File(uri.path!!).run { delete() || !exists() }
    else when(val count=contentResolver.delete(uri,null,null)) {
        0 -> contentResolver.query(uri,null,null,null,null)?.use { !it.moveToFirst() }==true
        else -> count>0
    }
}.getOrDefault(false)

/** Yayımlanmış dosya artık kullanıcınındır; yalnızca Android 10 ve sonrasında ayırt edilebilir. */
internal fun Context.published(path:String)=sdk>=29 && runCatching {
    contentResolver.query(Uri.parse(path),arrayOf("is_pending"),null,null,null)!!.use { it.moveToFirst() && it.getInt(0)==0 }
}.getOrDefault(false)

/** Yarım kalan dosya: nerede, kaç baytı güvende, ne zaman. */
@kotlinx.serialization.Serializable data class Half(val path:String,val offset:Long,val time:Long,
    val done:List<String> = emptyList(),val sizes:List<Long> = emptyList(),val seal:String="") {
    fun checksum(key:String)=(key+codec.encodeToString(copy(seal=""))).toByteArray().blockSha()
    val total get()=sizes.sum()+offset
    fun files()=if(path.isEmpty()) done else done+path
    fun valid(row:Item,length:(String)->Long):Boolean {
        if(done.size>=row.parts.size || sizes.size!=done.size || files().distinct().size!=files().size) return false
        var left=row.size
        for(i in done.indices) {
            if(sizes[i] !in 1 until left || length(done[i])!=sizes[i]) return false
            left-=sizes[i]
        }
        return if(path.isEmpty()) done.isNotEmpty() && offset==0L
            else offset in 1..left && length(path)>=offset
    }
}

// Konum, dosya diske eşitlendikten sonra kaydedilir. Her dosya kendi özetiyle ayrı tutulur.
class Checkpoints(private val app:Androp) {
    private val store=app.getSharedPreferences("parts",0)
    private val rows by lazy {
        val all=runCatching { codec.decodeFromString<Map<String,Half>>(store.getString("rows",null)!!) }.getOrDefault(emptyMap()).toMutableMap()
        // 1.8.1 ve öncesinin tek kaydı.
        val hash=store.getString("hash",null).orEmpty(); val path=store.getString("path",null)
        if(hash.isNotEmpty() && path!=null) all.getOrPut(hash) { Half(path,store.getLong("offset",0),System.currentTimeMillis()) }
        all
    }
    /** Dosya yayımlandı ama uygulama kaydı silemeden öldü: kayıt eskidir, dosyaya dokunulmaz. */
    private fun stale(half:Half)=half.path.isNotEmpty() && half.seal.isEmpty() && app.published(half.path)
    private fun drop(half:Half)=(if(stale(half)) half.done else half.files()).forEach { app.erase(it) }
    private fun write()=store.edit().clear().putString("rows",codec.encodeToString(rows.toMap())).commit()
    @Synchronized fun mark(row:Item,path:String,offset:Long,done:List<String> = emptyList(),sizes:List<Long> = emptyList()) {
        val key=row.checkpoint
        if(key.isEmpty()) return
        val half=Half(path,offset,System.currentTimeMillis(),done,sizes)
        val old=rows.put(key,if(row.kind=="app") half.copy(seal=half.checksum(key)) else half)
        old?.files()?.minus(half.files().toSet())?.forEach { app.erase(it) }
        while(rows.size>5) {
            val key=rows.minByOrNull { it.value.time }!!.key
            drop(rows.remove(key)!!)
        }
        check(write())
    }
    @Synchronized fun restore(row:Item):Half? {
        val key=row.checkpoint
        val half=rows[key] ?: return null
        if(row.kind=="app" && half.seal!=half.checksum(key)) {
            rows.remove(key)
            write()
            return null
        }
        if(!stale(half) && runCatching { half.valid(row,app::sourceSize) }.getOrDefault(false)) return half
        rows.remove(key)
        write()
        drop(half)
        return null
    }
    /** Bu öğelerin önceden inmiş kısmı. */
    fun held(items:List<Item>)=items.distinctBy { it.checkpoint }.sumOf { restore(it)?.total ?: 0L }
    @Synchronized fun holds(path:String)=rows.values.any { path in it.files() }
    @Synchronized fun clear(path:String) { if(rows.values.removeAll { path in it.files() }) write() }
    /** Üç gün sahipsiz kalan yarım dosya telefonda yer tutmasın. */
    @Synchronized fun expire() {
        val old=rows.filterValues { System.currentTimeMillis()-it.time>259_200_000 }
        if(old.isNotEmpty()) { rows.keys.removeAll(old.keys); write(); old.values.forEach(::drop) }
        // Android 9 ve öncesi: ilk kayıttan önce kapanan uygulamanın sahipsiz parçaları.
        if(sdk<29) File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),"Androp")
            .listFiles { f -> f.name.matches(Regex("[.]androp-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.part")) && System.currentTimeMillis()-f.lastModified()>86_400_000 }
            ?.forEach { if(!holds(Uri.fromFile(it).toString())) it.delete() }
    }
}

/** Uygulamanın kimliği içerik okunmadan: paket, sürüm ve her parçanın yeri, boyu, tarihi. Bütünlüğü kurarken Android'in imza denetimi doğrular. */
internal fun Androp.apkMark(row:Item)=runCatching {
    val files=row.sources.map { path -> contentResolver.openFileDescriptor(Uri.parse(path),"r")!!.use { android.system.Os.fstat(it.fileDescriptor).let { s -> "$path ${s.st_size} ${s.st_mtime}" } } }
    (listOf(data.settings.value.id,row.pkg,row.versionCode.toString())+files).joinToString("\n").toByteArray().blockSha()
}.getOrDefault("")
internal fun Androp.sample(row:Item):String? {
    if(row.kind=="app" || row.note.isNotEmpty() || row.size<=64L*MIB) return null
    return runCatching {
        contentResolver.openFileDescriptor(Uri.parse(row.sources.first()),"r")!!.use { fd ->
            check(fd.statSize==row.size)
            fingerprint(row.size,row.time) { at,buf ->
                var n=0
                while(n<buf.size) {
                    val read=android.system.Os.pread(fd.fileDescriptor,buf,n,buf.size-n,at+n)
                    check(read>0)
                    n+=read
                }
            }
        }
    }.getOrNull()
}

/** Küçük dosyaları tek gövdede toplar. Biri okunamaz ya da boyu değişmişse ondan öncekiler yine tek pakette gider. */
internal fun combine(rows:List<Item>,open:(String)->InputStream):Pair<List<Item>,ByteArray>? {
    val bytes=ByteArray(rows.sumOf { it.size }.toInt())
    var at=0
    var good=0
    for(row in rows) {
        val ok=runCatching {
            DataInputStream(open(row.sources.first())).use {
                it.readFully(bytes,at,row.size.toInt())
                check(it.read()==-1)
            }
        }.isSuccess
        if(!ok) break
        at+=row.size.toInt()
        good++
    }
    return when {
        good==rows.size -> rows to bytes
        good<2 -> null
        else -> rows.take(good) to bytes.copyOf(at)
    }
}

internal suspend fun prepareFast(rows:List<Item>,step:(Int)->Unit,stat:(String)->Long,stamp:(String)->String={ "" },open:(String)->InputStream)=coroutineScope {
    val next=java.util.concurrent.atomic.AtomicInteger()
    var done=0
    val result=arrayOfNulls<Item>(rows.size)
    List(minOf(6,rows.size)) {
        launch(Dispatchers.IO) {
            val buf=ByteArray(65536)
            while(true) {
                ensureActive()
                val i=next.getAndIncrement()
                val row=rows.getOrNull(i) ?: break
                result[i]=try {
                    when {
                        row.kind=="app" -> row
                        row.note.isNotEmpty() -> if(row.sha256.isEmpty()) digest(row,buf,open) else row
                        else -> {
                            val path=row.sources.first()
                            val size=try { stat(path) }
                            catch(e:CancellationException) { throw e }
                            catch(_:Exception) { -1L }
                            when {
                                size<0 -> digest(row,buf,open)
                                row.sha256.isNotEmpty() -> row.copy(size=size)
                                else -> row.copy(size=size,mark=row.metadataMark(size,stamp(path)))
                            }
                        }
                    }
                } catch(e:CancellationException) { throw e } catch(_:Exception) { null }
                synchronized(result) { step(++done) }
            }
        }
    }.joinAll()
    result.filterNotNull()
}

/** Dosya yerinde değişirse eski yarım kopya sürdürülmesin. */
internal fun Androp.sourceStamp(path:String)=runCatching { contentResolver.openFileDescriptor(Uri.parse(path),"r")!!.use { android.system.Os.fstat(it.fileDescriptor).st_mtime.toString() } }.getOrDefault("")
internal fun Androp.sourceSize(path:String)=contentResolver.openFileDescriptor(Uri.parse(path),"r")!!.use { it.statSize }

/**
 * Gövdeyi hemen okur; boy [size] ile sonradan öğrenilir (bilinmiyorsa -1). Boy bilinince tek diziye geçilir.
 * Gövde boydan önce biterse [wait] ile boy beklenir.
 */
internal suspend fun gather(input:java.io.InputStream,max:Int,size:()->Int,wait:suspend ()->Unit):ByteArray {
    val parts=ArrayList<ByteArray>(); var have=0
    var ended=false
    while(size()<0 && !ended) {
        val b=ByteArray(65536); var n=0
        while(n<b.size && size()<0) { val r=input.read(b,n,b.size-n); if(r<0) { ended=true; break }; n+=r; check(have+n<=max) { "parça çok büyük" } }
        if(n>0) { parts+=if(n==b.size) b else b.copyOf(n); have+=n }
    }
    if(size()<0) wait()
    val total=size()
    check(total in have..max) { "boy $have/$total" }
    val out=ByteArray(total); var at=0
    for(p in parts) { p.copyInto(out,at); at+=p.size }
    parts.clear()
    while(at<total) { val r=if(ended) -1 else input.read(out,at,total-at); check(r>=0) { "eksik $at/$total" }; at+=r }
    check(ended || input.read()==-1) { "fazla veri" }
    return out
}
