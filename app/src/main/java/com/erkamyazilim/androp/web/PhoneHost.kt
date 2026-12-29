@file:Suppress("DEPRECATION")
package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.*
import android.content.ContentUris
import android.content.ContentValues
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.*
import android.provider.ContactsContract
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import java.io.*
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Semaphore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

private fun Androp.webDir()=File(cacheDir,"web").apply { mkdirs() }

/** Galerideki fotoğraflar ya da videolar, yeniden eskiye. */
fun Androp.webMedia(kind:String):List<WebItem> = buildList {
    val uri=if(kind=="photo") MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    contentResolver.query(uri,arrayOf("_id","_display_name","_size","mime_type","date_modified"),null,null,"date_added DESC")?.use { c ->
        while(c.moveToNext()) {
            val size=c.getLong(2)
            if(size<=0) continue
            val name=c.getString(1) ?: continue
            add(WebItem(name,size,kind,c.getString(3) ?: mime(name),c.getLong(4)*1000,ContentUris.withAppendedId(uri,c.getLong(0)).toString()))
        }
    }
}
/** Dosya seçiciden gelenler. Boyutu bilinmeyen bulut dosyaları önce telefona alınır. */
fun Androp.webDocuments(uris:List<Uri>):List<WebItem> = uris.mapNotNull { uri -> runCatching {
    runCatching { contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    val item=document(uri) ?: return@runCatching null
    val size=runCatching { contentResolver.openFileDescriptor(uri,"r")?.use { it.statSize } }.getOrNull() ?: -1
    val type=contentResolver.getType(uri) ?: mime(item.name)
    val kind=when { type.startsWith("image/") -> "photo"; type.startsWith("video/") -> "video"; else -> "file" }
    val time=item.time.takeIf { it>0 } ?: System.currentTimeMillis()
    if(size>=0) WebItem(item.name,size,kind,type,time,uri.toString()) else {
        val copy=File(webDir(),uuid())
        try { contentResolver.openInputStream(uri)!!.use { i -> copy.outputStream().use { i.copyTo(it,262144) } } } catch(e:Exception) { copy.delete(); throw e }
        WebItem(item.name,copy.length(),kind,type,time,Uri.fromFile(copy).toString())
    }
}.getOrNull() }
fun Androp.webItem(item:Item)=WebItem(item.name.let { if(item.kind=="app") "$it.apk" else it },item.size,
    when(item.kind) { "image"->"photo"; "video"->"video"; else->"file" },mime(if(item.kind=="app") "a.apk" else item.name),item.time.takeIf { it>0 } ?: System.currentTimeMillis(),item.sources.first())

fun Androp.contactCount()=runCatching { contentResolver.query(ContactsContract.Contacts.CONTENT_URI,arrayOf("_id"),null,null,null)?.use { it.count } }.getOrNull() ?: 0
/** Rehberi iPhone'un tek dokunuşla ekleyebildiği tek bir vCard dosyasına yazar. */
fun Androp.contactFile():WebItem? {
    val keys=contentResolver.query(ContactsContract.Contacts.CONTENT_URI,arrayOf("lookup"),null,null,null)?.use { c -> buildList { while(c.moveToNext()) c.getString(0)?.let(::add) } }.orEmpty()
    if(keys.isEmpty()) return null
    val file=File(webDir(),"kisiler.vcf")
    fun copy(uri:Uri,out:OutputStream) {
        val bytes=contentResolver.openAssetFileDescriptor(uri,"r")!!.use { it.createInputStream().readBytes() }
        out.write(bytes)
    }
    file.outputStream().buffered().use { out ->
        keys.chunked(40).forEach { some ->
            runCatching { copy(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI,Uri.encode(some.joinToString(":"))),out) }
                .onFailure { some.forEach { k -> runCatching { copy(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI,k),out) } } }
        }
    }
    if(file.length()==0L) return null
    return WebItem("${keys.size} kişi.vcf",file.length(),"contact","text/x-vcard",System.currentTimeMillis(),Uri.fromFile(file).toString())
}

class PhoneHost(private val app:Androp,override val mode:String,first:List<WebItem>,private val store:StateFlow<StoreList>):WebHost {
    val list=MutableStateFlow(first)
    override val items get()=list.value
    override val phone get()=app.data.settings.value.name
    override val apps get()=store.value
    private val html by lazy { app.assets.open("web.html").use { it.readBytes() } }
    override fun page()=html
    override fun free()=freeSpace

    override fun size(item:WebItem)=runCatching { app.contentResolver.openFileDescriptor(Uri.parse(item.source),"r")!!.use { it.statSize } }.getOrDefault(-1L)
    override fun stamp(item:WebItem)=runCatching {
        app.contentResolver.openFileDescriptor(Uri.parse(item.source),"r")!!.use { fd ->
            val s=android.system.Os.fstat(fd.fileDescriptor)
            if(sdk>=27) "${s.st_mtim.tv_sec}.${s.st_mtim.tv_nsec}" else s.st_mtime.toString()
        }
    }.getOrDefault("")
    override fun open(item:WebItem,from:Long):InputStream {
        val stream=ParcelFileDescriptor.AutoCloseInputStream(app.contentResolver.openFileDescriptor(Uri.parse(item.source),"r") ?: throw FileNotFoundException())
        try { if(from>0) stream.channel.position(from) } catch(e:Exception) { stream.close(); throw e }
        return stream
    }

    private val small=object:LruCache<String,ByteArray>(16_000_000) { override fun sizeOf(key:String,value:ByteArray)=value.size }
    private val turns=Semaphore(4)
    override fun thumb(item:WebItem):ByteArray? {
        if(item.kind!="photo" && item.kind!="video") return null
        small[item.source]?.let { return it }
        turns.acquire()
        try {
            val uri=Uri.parse(item.source)
            val bitmap=runCatching {
                if(sdk>=29) app.contentResolver.loadThumbnail(uri,Size(320,320),null)
                else if(item.kind=="photo") MediaStore.Images.Thumbnails.getThumbnail(app.contentResolver,ContentUris.parseId(uri),MediaStore.Images.Thumbnails.MINI_KIND,null)
                else MediaStore.Video.Thumbnails.getThumbnail(app.contentResolver,ContentUris.parseId(uri),MediaStore.Video.Thumbnails.MINI_KIND,null)
            }.getOrNull() ?: return null
            val out=ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG,78,out)
            bitmap.recycle()
            return out.toByteArray().also { small.put(item.source,it) }
        } finally { turns.release() }
    }

    override fun known(token:String)=app.data.settings.value.browsers[fingerprint(token)]?.name?.also { app.scope.launch { touch(token,it) } }
    override fun remember(token:String,name:String) { app.scope.launch { touch(token,name) } }
    private fun touch(token:String,name:String)=app.data.change { it.copy(browsers=it.browsers+(fingerprint(token) to TrustedDevice(name,seen=System.currentTimeMillis()))) }
    override fun note(text:String,from:String) {
        app.scope.launch {
            val row=Record(Item(if(linkIn(text)!=null) L("Bağlantı","Link") else L("Metin","Text"),text.toByteArray().size.toLong(),"file",note=text.replace(Regex("\\s+")," ").take(140)),listOf("text:"+uuid()),from,text=text)
            app.data.record(row)
            app.repo.reading.value=row
            app.repo.haptic.play("found")
        }
    }

    private val fresh=ConcurrentLinkedQueue<Record>()
    @Volatile private var flushing=false
    private class Spot(val path:String,val file:File?=null)
    private val parts=UploadParts<Spot>()
    private fun drop(s:Spot) { runCatching { if(s.file!=null) s.file.delete() else app.contentResolver.delete(Uri.parse(s.path),null,null) } }
    override fun have(key:String)=parts.have(key)
    override fun settled(key:String)=parts.settled(key)
    /** Oturum kapanınca yarım yüklemeler telefonda yer tutmasın. */
    fun discard()=parts.clear(::drop)
    override fun receive(name:String,size:Long,input:InputStream,from:String,time:Long,key:String,at:Long):String {
        val clean=shortName(name.replace(unsafeName,"_").trimStart('.').trimEnd('.',' ')).ifBlank { "dosya" }
        val type=mime(clean)
        fun fill(create:()->Spot)=parts.fill(key,at,size,input,create,{ s,from ->
            if(s.file!=null) FileOutputStream(s.file,true).also { it.channel.truncate(from) }
            else ParcelFileDescriptor.AutoCloseOutputStream(app.contentResolver.openFileDescriptor(Uri.parse(s.path),"rw") ?: throw IOException()).also { it.channel.truncate(from).position(from) }
        },::drop)
        val (path,saved)=if(sdk>=29) {
            // Ad baştan verilir: aynı adlı ikinci fotoğraf öncekinin üstüne yazılmaz, sistem numara ekler.
            fun create(base:Uri,dir:String)=app.contentResolver.insert(base,ContentValues().apply { put("_display_name",clean); put("mime_type",type); put("relative_path","$dir/Androp"); put("is_pending",1) })
            val target=Uri.parse(fill { Spot((runCatching { when {
                type.startsWith("image/") -> create(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"Pictures")
                type.startsWith("video/") -> create(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,"Movies")
                else -> null
            } }.getOrNull() ?: create(MediaStore.Downloads.EXTERNAL_CONTENT_URI,"Download") ?: throw IOException()).toString()) }.path)
            try {
                check(app.contentResolver.update(target,ContentValues().apply { put("is_pending",0) },null,null)>0)
            } catch(e:Exception) { runCatching { app.contentResolver.delete(target,null,null) }; throw e }
            app.stamp(target.toString(),time)
            val real=app.contentResolver.query(target,arrayOf("_display_name"),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null }
            target.toString() to (real ?: clean)
        } else {
            val kind=when { type.startsWith("image/") -> Environment.DIRECTORY_PICTURES; type.startsWith("video/") -> Environment.DIRECTORY_MOVIES; else -> Environment.DIRECTORY_DOWNLOADS }
            val dir=File(Environment.getExternalStoragePublicDirectory(kind),"Androp").apply { mkdirs() }
            val part=fill { Spot("",File(dir,".${uuid()}.part")) }.file!!
            val final=try { movePart(part,dir,clean) } catch(e:Exception) { part.delete(); throw e }
            if(time>0) final.setLastModified(time)
            MediaScannerConnection.scanFile(app,arrayOf(final.path),null,null)
            Uri.fromFile(final).toString() to final.name
        }
        fresh.add(Record(Item(saved,size,when { type.startsWith("image/") -> "image"; type.startsWith("video/") -> "video"; else -> "file" }),listOf(path),from))
        // Yüzlerce dosya gelirken geçmişi her dosyada baştan yazma.
        if(!flushing) { flushing=true; app.scope.launch { delay(1500); flush() } }
        return saved
    }
    fun flush() {
        flushing=false
        val rows=generateSequence { fresh.poll() }.toList()
        if(rows.isNotEmpty()) app.data.record(rows.reversed())
    }
}
/** Anahtarın kendisi değil yalnızca özeti saklanır. */
fun fingerprint(token:String)=java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
fun Androp.clearWebCache() { runCatching { webDir().deleteRecursively() } }
