package com.erkamyazilim.androp

import java.nio.file.*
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

internal fun dosyalar(paths:List<Path>,id:String)=buildList<Item> {
    for(path in paths) {
        val root=path.toAbsolutePath().normalize()
        Files.walk(root).use { stream ->
            stream.filter { Files.isRegularFile(it,NOFOLLOW_LINKS) }.forEach { p ->
                val name=p.fileName.toString()
                val kind=when(name.substringAfterLast('.').lowercase()) {
                    "jpg","jpeg","png","gif","webp","heic","bmp","avif" -> "image"
                    "mp4","mov","mkv","avi","webm","m4v" -> "video"
                    else -> "file"
                }
                val folder=if(root==p) "" else (root.parent ?: root).relativize(p.parent).joinToString("/")
                val row=Item(name,Files.size(p),kind,folder=folder,sources=listOf(p.toString()),time=Files.getLastModifiedTime(p).toMillis())
                add(row.copy(mark=row.metadataMark(row.size,id)))
                require(size<=20000)
            }
        }
    }
}

private val reserved=Regex("(?i)CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³]|CONIN\\$|CONOUT\\$")
internal fun temiz(raw:String):String {
    var s=raw.map { if(it<' ' || it in "<>:\"/\\|?*") '_' else it }.joinToString("").take(100).trim(' ','.')
    while(s.toByteArray().size>200) s=s.dropLast(1)
    if(s.isBlank()) return "_"
    if(s.substringBefore('.').trim().matches(reserved) || s.equals("androp",true) && raw.startsWith('.')) s="_$s"
    return s
}
internal class Diskte(private val root:Path) {
    private fun dir(parent:Path,name:String):Path {
        val p=parent.resolve(name)
        if(Files.notExists(p,NOFOLLOW_LINKS)) Files.createDirectory(p)
        require(Files.isDirectory(p,NOFOLLOW_LINKS) && p.toRealPath().startsWith(root.toRealPath()))
        return p
    }
    private val cache=dir(Files.createDirectories(root),".androp")
    private fun temp(row:Item,part:Int)=cache.resolve(
        ("${row.checkpoint}:${row.size}:$part").toByteArray().blockSha()+".part")
    fun held(row:Item,part:Int=0):Long {
        val p=temp(row,part)
        if(row.checkpoint.isEmpty() || !Files.isRegularFile(p,NOFOLLOW_LINKS)) return 0
        return Files.size(p).takeIf { it in 0 until row.size } ?: 0
    }
    fun room()=Files.getFileStore(cache).usableSpace
    private fun target(row:Item,part:Int):Path {
        var base=root
        for(piece in row.folder.split('/','\\').filter { it.isNotBlank() }.take(32)) {
            val name=temiz(piece)
            if(base.resolve(name).toString().length>180) break
            base=dir(base,name)
        }
        val name=temiz(row.parts[part]).take((235-base.toString().length).coerceAtLeast(16)).trimEnd(' ','.')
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
        if(row.time>0) Files.setLastModifiedTime(p,FileTime.fromMillis(row.time))
        val dest=target(row,part)
        return Files.move(p,dest,StandardCopyOption.ATOMIC_MOVE)
    }
}
