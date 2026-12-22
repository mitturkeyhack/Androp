package com.erkamyazilim.androp

import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.net.*
import java.nio.file.Files

class UpdateTest {
    private val all=ByteArray(300_000) { (it*7 shr 3).toByte() }
    private val hash=sha(all.inputStream())
    /** [cut] bayttan sonra bağlantıyı koparan küçük sunucu. */
    private fun serve(cut:Int=Int.MAX_VALUE,ranges:Boolean=true,body:ByteArray=all,test:(String,MutableList<String>)->Unit) {
        val asked=java.util.Collections.synchronizedList(ArrayList<String>())
        ServerSocket(0,5,InetAddress.getByName("127.0.0.1")).use { s ->
            Thread { runCatching { while(true) s.accept().use { c ->
                val lines=generateSequence(c.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList()
                val from=if(ranges) lines.firstOrNull { it.startsWith("Range") }?.substringAfter("bytes=")?.substringBefore("-")?.toInt() ?: 0 else 0
                asked+="$from"
                val o=c.getOutputStream()
                o.write((if(from>0) "HTTP/1.1 206 P\r\nContent-Range: bytes $from-${body.size-1}/${body.size}\r\n" else "HTTP/1.1 200 OK\r\n").toByteArray())
                o.write("Content-Length: ${body.size-from}\r\nConnection: close\r\n\r\n".toByteArray())
                o.write(body,from,minOf(cut,body.size-from)); o.flush()
            } } }.apply { isDaemon=true }.start()
            test("http://127.0.0.1:${s.localPort}/a.apk",asked)
        }
    }
    private fun temp()=File(Files.createTempDirectory("g").toFile(),"alt/a.apk")
    @Test fun continuesAfterCut() {
        val f=temp()
        serve(cut=120_000) { url,_ -> assertThrows(IOException::class.java) { download(url,f,all.size.toLong(),hash) {} } }
        val have=f.length(); assertTrue(have in 1..120_000)
        serve { url,asked -> var last=0L; download(url,f,all.size.toLong(),hash) { last=it }; assertEquals("$have",asked[0]); assertEquals(all.size.toLong(),last) }
        assertArrayEquals(all,f.readBytes())
        // Hazır dosya yeniden indirilmez.
        download("http://127.0.0.1:1/",f,all.size.toLong(),hash) {}
    }
    @Test fun startsOverWhenServerCannotResume() { val f=temp(); f.parentFile!!.mkdirs(); f.writeBytes(ByteArray(5000)); serve(ranges=false) { url,_ -> download(url,f,all.size.toLong(),hash) {} }; assertArrayEquals(all,f.readBytes()) }
    @Test fun rejectsWrongFile() {
        val f=temp(); serve(body=all.copyOf().also { it[9]=0; it[10]=99 }) { url,_ -> assertThrows(BadDownload::class.java) { download(url,f,all.size.toLong(),hash) {} } }; assertFalse(f.exists())
        serve(body=ByteArray(400_000)) { url,_ -> assertThrows(BadDownload::class.java) { download(url,f,all.size.toLong(),hash) {} } }; assertFalse(f.exists())
    }
    @Test fun onlyNewerValidReleasesCount() {
        fun j(code:Int=20,name:String="2.0.1",sha:String=hash)="""{"code":$code,"name":"$name","size":100,"sha256":"$sha","notes":["a"],"yeni":1}"""
        assertEquals("2.0.1",newer(j(),19)!!.name); assertNull(newer(j(),20)); assertNull(newer(j(),21))
        assertNull(newer(j(name="../x"),1)); assertNull(newer(j(sha="ab"),1)); assertNull(newer("<html>",1)); assertNull(newer("",1))
        assertNotNull(announced(j())); assertNull(announced(j().dropLast(9)))
    }
    @Test fun waterCoversWholeDrop() { assertTrue(waterLine(0f)>=39f); assertTrue(waterLine(1f)<=1f); assertTrue(waterLine(.3f)>waterLine(.6f)) }
}
