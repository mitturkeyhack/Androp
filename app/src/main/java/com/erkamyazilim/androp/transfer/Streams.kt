package com.erkamyazilim.androp

import android.net.Uri
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.serialization.*

const val BLOCK=4194304
fun Androp.input(path:String)=requireNotNull(contentResolver.openInputStream(Uri.parse(path)))
private suspend fun digest(row:Item,buf:ByteArray,open:(String)->InputStream):Item {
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
suspend fun prepareReadable(rows:List<Item>,step:(Int)->Unit={},open:(String)->InputStream):List<Item> {
    val buf=ByteArray(65536)
    return rows.mapIndexedNotNull { i,row ->
        step(i+1)
        if(row.kind=="app") row else try { digest(row,buf,open) }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { null }
    }
}
suspend fun Androp.prepare(rows:List<Item>,step:(Int)->Unit={})=withContext(Dispatchers.IO) { prepareReadable(rows,step) { input(it) } }
class Received(val app:Androp) {
    private val file=File(app.filesDir,"received_index.json")
    private val entries by lazy { runCatching { codec.decodeFromString<Map<String,String>>(file.readText()) }.getOrDefault(emptyMap()).toMutableMap() }
    @Synchronized fun has(row:Item):Boolean {
        if(row.note.isNotEmpty()) return false
        if(row.kind=="app") return row.versionCode>=0 && app.version(row.pkg)==row.versionCode
        val path=entries[key(row)] ?: return false
        return runCatching { app.input(path).close() }.isSuccess
    }
    // Klasör eksiksiz kurulsun diye dosya başka yerde olsa bile yeniden alınır; yalnızca aynı klasördeki eşi atlanır.
    private fun key(row:Item)=if(row.folder.isEmpty()) row.sha256 else row.sha256+"|"+folderPath(row.folder)+"/"+row.name
    @Synchronized fun add(row:Item,path:String) {
        entries[key(row)]=path
        val tmp=File(app.filesDir,"received_index.new")
        tmp.writeText(codec.encodeToString(entries.toMap()))
        check(tmp.renameTo(file))
    }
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

// The file descriptor is synced before the corresponding offset becomes reusable.
class Checkpoints(private val app:Androp) {
    private val store=app.getSharedPreferences("parts",0)
    fun mark(row:Item,part:Int,path:String,offset:Long) {
        check(store.edit().putString("path",path).putLong("offset",offset)
            .putInt("part",part).putString("hash",row.sha256).commit())
    }
    fun restore(row:Item):Pair<String,Long>? {
        val path=store.getString("path",null) ?: return null
        val at=store.getLong("offset",0)
        if(row.kind!="app" && row.sha256.isNotEmpty() && row.sha256==store.getString("hash",null)
            && at in 1 until row.size && runCatching {
                app.contentResolver.openFileDescriptor(Uri.parse(path),"r")!!.use { it.statSize==at }
            }.getOrDefault(false)) return path to at
        return null
    }
    fun clear()=store.edit().clear().apply()
}
