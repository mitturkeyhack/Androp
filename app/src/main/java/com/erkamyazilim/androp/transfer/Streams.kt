package com.erkamyazilim.androp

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
    @Synchronized fun candidate(row:Item)=entries.any { (k,v) ->
        k.drop(64)==key(row) && v.substringAfterLast('\n').startsWith("${row.size}|")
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
    @Synchronized fun addAll(rows:List<Record>) {
        for(r in rows) {
            val path=r.paths.single()
            entries[key(r.item)]=path+"\n"+stamp(path).orEmpty()
        }
        persist()
    }
    private fun persist() {
        val tmp=File(app.filesDir,"received_index.new")
        tmp.writeText(codec.encodeToString(entries.toMap()))
        check(tmp.renameTo(file))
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
    else if(uri.scheme=="file") File(uri.path!!).delete() else contentResolver.delete(uri,null,null)>0
}.getOrDefault(false)

/** Yarım kalan dosya: nerede, kaç baytı güvende, ne zaman. */
@kotlinx.serialization.Serializable data class Half(val path:String,val offset:Long,val time:Long)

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
    private fun write()=store.edit().clear().putString("rows",codec.encodeToString(rows.toMap())).commit()
    @Synchronized fun mark(row:Item,path:String,offset:Long) {
        if(row.checkpoint.isEmpty()) return
        rows.put(row.checkpoint,Half(path,offset,System.currentTimeMillis()))?.takeIf { it.path!=path }?.let { app.erase(it.path) }
        while(rows.size>5) { val old=rows.minByOrNull { it.value.time }!!; rows.remove(old.key); app.erase(old.value.path) }
        check(write())
    }
    @Synchronized fun restore(row:Item):Pair<String,Long>? {
        val half=rows[row.checkpoint] ?: return null
        if(row.kind!="app" && half.offset in 1..row.size && runCatching {
                app.contentResolver.openFileDescriptor(Uri.parse(half.path),"r")!!.use { it.statSize>=half.offset }
            }.getOrDefault(false)) return half.path to half.offset
        return null
    }
    /** Bu öğelerin önceden inmiş kısmı. */
    fun held(items:List<Item>)=items.distinctBy { it.checkpoint }.sumOf { restore(it)?.second ?: 0L }
    @Synchronized fun holds(path:String)=rows.values.any { it.path==path }
    @Synchronized fun clear(path:String) { if(rows.values.removeAll { it.path==path }) write() }
    /** Üç gün sahipsiz kalan yarım dosya telefonda yer tutmasın. */
    @Synchronized fun expire() {
        val old=rows.filterValues { System.currentTimeMillis()-it.time>259_200_000 }
        if(old.isEmpty()) return
        rows.keys.removeAll(old.keys); write(); old.values.forEach { app.erase(it.path) }
    }
}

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

internal fun Androp.combine(rows:List<Item>):ByteArray?=runCatching {
    val bytes=ByteArray(rows.sumOf { it.size }.toInt())
    var at=0
    for(row in rows) {
        DataInputStream(input(row.sources.first())).use {
            it.readFully(bytes,at,row.size.toInt())
            check(it.read()==-1)
        }
        at+=row.size.toInt()
    }
    bytes
}.getOrNull()
