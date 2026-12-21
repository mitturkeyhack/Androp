package com.erkamyazilim.androp

import java.io.*
import java.net.*
import java.security.SecureRandom
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

private fun InputStream.line():String {
    val bytes=ByteArrayOutputStream()
    while(bytes.size()<8192) {
        val b=read()
        check(b>=0)
        if(b==10) return bytes.toString("UTF-8").trimEnd('\r')
        bytes.write(b)
    }
    error("header")
}

class WebServer(private val app:Androp,private val files:List<Item>):Closeable {
    private val listener=ServerSocket()
    private val sockets=java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    private val token=SecureRandom().nextInt(100000000).toString().padStart(8,'0')
    private val session=uuid()
    private val used=java.util.concurrent.atomic.AtomicBoolean()
    val clients=MutableStateFlow(0)
    val address=MutableStateFlow("")
    override fun close() {
        listener.close()
        sockets.forEach { runCatching { it.close() } }
    }
    suspend fun serve(ip:InetAddress)=withContext(Dispatchers.IO) {
        listener.reuseAddress=true
        listener.bind(InetSocketAddress(ip,8899))
        address.value="http://${ip.hostAddress}:8899/?t=$token"
        while(isActive && !listener.isClosed) {
            val socket=listener.accept()
            sockets.add(socket)
            if(listener.isClosed || sockets.size>8) { sockets.remove(socket); socket.close(); continue }
            launch {
                try { socket.use { handle(it) } } catch(_:IOException) { } catch(_:Exception) { }
                finally { sockets.remove(socket) }
            }
        }
    }
    private suspend fun handle(socket:Socket) {
        socket.soTimeout=20000
        val input=socket.getInputStream().buffered()
        val out=socket.getOutputStream()
        fun header(status:String,extra:String="") {
            out.write(("HTTP/1.1 $status\r\nConnection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n"+extra+"\r\n").toByteArray())
        }
        val (method,path)=input.line().split(" ")
        val headers=mutableMapOf<String,String>()
        for(i in 0..64) {
            val line=input.line()
            if(line.isEmpty()) break
            check(i<64)
            headers[line.substringBefore(':').lowercase()]=line.substringAfter(':').trim()
        }
        if(method=="GET" && path=="/?t=$token" && used.compareAndSet(false,true)) {
            clients.value=1
            return header("303 See Other","Location: /\r\nSet-Cookie: androp=$session; Path=/; HttpOnly; SameSite=Strict\r\n")
        }
        if(!used.get() || "androp=$session" !in headers["cookie"].orEmpty().split("; ") || '?' in path) return header("403 Forbidden")
        if(method=="GET" && path=="/") {
            header("200 OK","Content-Type: text/html; charset=utf-8\r\n")
            val page="""<!doctype html><meta name=viewport content="width=device-width,initial-scale=1">
            <style>body{color:#eaf3ff;background:#060b16;font:16px system-ui;max-width:680px;margin:auto;padding:24px}p,form{background:#16233a;border-radius:18px;padding:18px;overflow-wrap:anywhere}a,button{display:inline-block;border:0;border-radius:14px;background:#4da3ff;color:#04101f;text-decoration:none;padding:12px;margin:8px}</style>
            <h1>Androp</h1>${files.mapIndexed { i,f -> "<p>"+android.text.TextUtils.htmlEncode(f.name)+" · "+mb(f.size)+" <a href='/d/$i'>İndir</a></p>" }.joinToString("")}
            <form method=post action=/upload enctype=multipart/form-data><input type=file name=file required><button>Telefona yükle</button></form>"""
            out.write(page.toByteArray())
        } else if(method=="GET" && path.startsWith("/d/")) {
            val row=files.getOrNull(path.drop(3).toIntOrNull() ?: -1) ?: return header("404 Not Found")
            app.input(row.sources.first()).use {
                header("200 OK","Content-Type: application/octet-stream\r\nContent-Disposition: attachment; filename*=UTF-8''${Uri.encode(row.name)}\r\n")
                it.copyTo(out)
            }
        } else if(method=="POST" && path=="/upload") {
            val length=headers["content-length"]?.toLongOrNull() ?: return header("411 Length Required")
            if(length !in 1..freeSpace) return header("413 Too Large")
            val boundary=headers["content-type"].orEmpty().substringAfter("boundary=","").trim('"')
            require(boundary.length in 1..100)
            var left=length
            fun partLine()=input.line().also { left-=it.toByteArray().size+2 }
            require(partLine()=="--$boundary")
            val name=File(partLine().substringAfter("filename=\"","").substringBefore('"')).name
            require(name.isNotBlank())
            while(partLine().isNotEmpty()) require(length-left<16384)
            val suffix="\r\n--$boundary--".toByteArray()
            val tmp=app.createPart(uuid()+".part")
            try {
                val count=app.contentResolver.openOutputStream(Uri.parse(tmp))!!.use { stream ->
                    copyUpload(input,stream,left,suffix)
                }
                val saved=app.publish(tmp,name)
                withContext(Dispatchers.Main) { app.data.record(Record(Item(name,count,"file"),listOf(saved),"Androp Web")) }
            } catch(e:Exception) { app.erase(tmp); throw e }
            header("303 See Other","Location: /\r\n")
        } else header("404 Not Found")
    }
}

// Some browsers omit CRLF after the closing delimiter. Retain just enough
// bytes for either ending so the file itself can be streamed to storage.
internal fun copyUpload(input:InputStream,out:OutputStream,length:Long,suffix:ByteArray):Long {
    require(length>=suffix.size)
    val tailSize=minOf(length,suffix.size+2L).toInt()
    val size=length-tailSize
    var remain=size
    val buf=ByteArray(65536)
    while(remain>0) {
        val n=input.read(buf,0,minOf(remain,buf.size.toLong()).toInt())
        check(n>0)
        out.write(buf,0,n)
        remain-=n
    }
    val tail=ByteArray(tailSize)
    DataInputStream(input).readFully(tail)
    if(tailSize==suffix.size+2 && tail.copyOf(suffix.size).contentEquals(suffix)
        && tail.last()==10.toByte() && tail[tail.lastIndex-1]==13.toByte()) return size
    val extra=tailSize-suffix.size
    check(tail.copyOfRange(extra,tailSize).contentEquals(suffix))
    out.write(tail,0,extra)
    return size+extra
}
