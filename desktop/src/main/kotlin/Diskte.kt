package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.*
import java.nio.file.*
import java.io.IOException
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.HexFormat
import java.nio.ByteBuffer
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal fun Path.sha():String {
    val md=MessageDigest.getInstance("SHA-256")
    Files.newInputStream(this,NOFOLLOW_LINKS).use { input ->
        val buf=ByteArray(131072)
        while(true) {
            val n=input.read(buf)
            if(n<0) break
            md.update(buf,0,n)
        }
    }
    return HexFormat.of().formatHex(md.digest())
}

internal class FazlaDosya:Exception()
internal fun dosyalar(paths:List<Path>,id:String,atla:()->Unit={})=buildList<Item> {
    for(path in paths) {
        val root=path.toAbsolutePath().normalize()
        Files.walkFileTree(root,object:SimpleFileVisitor<Path>() {
            override fun visitFileFailed(file:Path,exc:IOException):FileVisitResult {
                atla()
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,exc:IOException?):FileVisitResult {
                if(exc!=null) atla()
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(p:Path,attrs:BasicFileAttributes):FileVisitResult {
                if(!attrs.isRegularFile) return FileVisitResult.CONTINUE
                if(!Files.isReadable(p)) { atla(); return FileVisitResult.CONTINUE }
                if(size>=20000) throw FazlaDosya()
                val name=p.fileName.toString()
                val kind=when(name.substringAfterLast('.').lowercase()) {
                    "jpg","jpeg","png","gif","webp","heic","bmp","avif" -> "image"
                    "mp4","mov","mkv","avi","webm","m4v" -> "video"
                    else -> "file"
                }
                val folder=if(root==p) "" else (root.parent ?: root).relativize(p.parent).joinToString("/")
                val row=Item(name,attrs.size(),kind,folder=folder,sources=listOf(p.toString()),time=attrs.lastModifiedTime().toMillis())
                add(row.copy(mark=row.metadataMark(row.size,id)))
                return FileVisitResult.CONTINUE
            }
        })
    }
}

private val reserved=Regex("(?i)CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³]|CONIN\\$|CONOUT\\$")
internal fun temiz(raw:String):String {
    var s=raw.replace(unsafeName,"_").trim(' ','.')
    if(s.isBlank()) return "_"
    if(s.substringBefore('.').trim().matches(reserved) || s.equals("androp",true) && raw.startsWith('.')) s="_$s"
    return shortName(s,200)
}
internal class Diskte(private val root:Path) {
    private fun dir(parent:Path,name:String):Path {
        val p=parent.resolve(name)
        if(Files.notExists(p,NOFOLLOW_LINKS)) Files.createDirectory(p)
        require(Files.isDirectory(p,NOFOLLOW_LINKS) && p.toRealPath().startsWith(root.toRealPath()))
        return p
    }
    private val cache=dir(Files.createDirectories(root),".androp")
    init {
        val cutoff=System.currentTimeMillis()-7*86400000L
        runCatching {
            Files.newDirectoryStream(cache,"*.part").use { files ->
                for(p in files) runCatching {
                    if(Files.isRegularFile(p,NOFOLLOW_LINKS) && Files.getLastModifiedTime(p,NOFOLLOW_LINKS).toMillis()<cutoff)
                        Files.deleteIfExists(p)
                }
            }
        }
    }
    private fun <T> dene(action:()->T):T {
        var n=0
        while(true) try { return action() } catch(e:FileSystemException) {
            if(n++>=20) throw e
            Thread.sleep(150)
        }
    }
    private fun temp(row:Item,part:Int)=cache.resolve(
        ("${row.checkpoint}:${row.size}:$part").toByteArray().blockSha()+".part")
    fun held(row:Item,part:Int=0):Long {
        val p=temp(row,part)
        if(row.checkpoint.isEmpty() || !Files.isRegularFile(p,NOFOLLOW_LINKS)) return 0
        val size=Files.size(p)
        return if(size==row.size && size>0) size-1 else if(size<row.size) size else 0
    }
    fun room()=Files.getFileStore(cache).usableSpace
    private fun target(row:Item,part:Int):Path {
        var base=root
        for(piece in row.folder.split('/','\\').filter { it.isNotBlank() }.take(32)) {
            // Uzun klasör adı ağacı düşürmez, kalan yola sığacak kadar kısalır.
            val left=179-base.toString().length
            if(left<8) break
            val name=temiz(piece).take(left).dropLastWhile { it.isHighSurrogate() || it==' ' || it=='.' }.ifEmpty { "_" }
            base=dir(base,name)
        }
        val raw=temiz(row.parts[part])
        val limit=(235-base.toString().length).coerceAtLeast(16)
        val name=if(raw.length<=limit) raw else {
            val ext=raw.removePrefix(raw.substringBeforeLast('.')).takeIf { it.toByteArray().size<=21 && it.none(Char::isWhitespace) }.orEmpty()
            raw.take((limit-ext.length).coerceAtLeast(2)).dropLastWhile { it.isHighSurrogate() || it==' ' || it=='.' }+ext
        }
        val stem=name.substringBeforeLast('.',name)
        val ext=name.removePrefix(stem)
        var p=base.resolve(name)
        var i=1
        while(Files.exists(p,NOFOLLOW_LINKS)) p=base.resolve("$stem (${i++})$ext")
        return p
    }
    private var writing:Path?=null
    private var written=Written(0)
    // .part uzunluğu son yazılan konumdur. Son özet tüm dosyayı doğrular.
    fun write(row:Item,part:Int,pos:Long,bytes:ByteArray,last:Boolean,
              /** Teklifteki hâli: geçici dosyanın adı buna bağlıdır, sonradan gelen özet adı değiştirmez. */
              key:Item=row):Path? {
        val p=temp(key,part)
        if(pos==0L || writing!=p || written.at!=pos) {
            writing=p
            written=Written(pos)
        }
        Files.newByteChannel(p,StandardOpenOption.CREATE,StandardOpenOption.WRITE,NOFOLLOW_LINKS).use { out ->
            require(out.size()>=pos)
            out.truncate(pos).position(pos)
            val buf=ByteBuffer.wrap(bytes)
            while(buf.hasRemaining()) out.write(buf)
        }
        written.append(pos,bytes)
        if(!last) return null
        writing=null
        if(row.kind!="app" && (written.hash() ?: p.sha())!=row.sha256) {
            Files.delete(p)
            error("Özet uyuşmadı")
        }
        if(row.time>0) dene { Files.setLastModifiedTime(p,FileTime.fromMillis(row.time)) }
        return dene { Files.move(p,target(row,part),StandardCopyOption.ATOMIC_MOVE) }
    }
}
