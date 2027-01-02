package com.erkamyazilim.androp

import java.io.*
import java.net.*
import java.security.SecureRandom
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.*

/** Tarayıcıya sunulan dosya. [kind]: photo, video, file, contact. */
class WebItem(val name:String,val bytes:Long,val kind:String,val mime:String,val time:Long,val source:String)
@Serializable data class StoreApp(val name:String,val url:String,val found:Boolean)
@Serializable data class StoreList(val state:String="off",val total:Int=0,val checked:Int=0,val items:List<StoreApp> = emptyList())

/** Sunucunun telefondan istedikleri. Android'e bağlı olmadığı için testte sahtesi kullanılır. */
interface WebHost {
    val phone:String
    val mode:String
    val items:List<WebItem>
    val apps:StoreList
    fun page():ByteArray
    /** Gerçek boyut; dosya okunamıyorsa -1. */
    fun size(item:WebItem):Long
    fun stamp(item:WebItem):String=""
    fun open(item:WebItem,from:Long):InputStream
    fun thumb(item:WebItem):ByteArray?
    fun free():Long
    /** Tam [size] bayt okuyup kaydeder, kaydedilen adı döndürür. */
    fun receive(name:String,size:Long,input:InputStream,from:String,time:Long=0,key:String="",at:Long=0):String
    /** Yarım kalan yüklemeden telefonda duran bayt sayısı. */
    fun have(key:String):Long=0
    fun settled(key:String) {}
    /** Daha önce "hatırla" denmiş tarayıcının adı; tanınmıyorsa null. */
    fun known(token:String):String?=null
    fun remember(token:String,name:String) {}
    fun note(text:String,from:String) {}
}
@Serializable data class WebNote(val id:Int,val text:String,val mine:Boolean)
enum class Access { pending, ok, denied }
data class WebClient(val token:String,val name:String,val code:String,val access:Access,val address:String,val known:Boolean=false)
data class WebStats(val sent:Long=0,val received:Long=0,val files:Int=0,val current:String="",val busy:Boolean=false,val downloaded:Set<Int> = emptySet())

private class Refuse(val status:String,message:String):IOException(message)
private class Request(val method:String,val path:String,val query:Map<String,String>,val headers:Map<String,String>,val input:InputStream,val length:Long)

class WebServer(private val host:WebHost,private val port:Int=8899):Closeable {
    val clients=MutableStateFlow<List<WebClient>>(emptyList())
    val stats=MutableStateFlow(WebStats())
    /** Karşılıklı gönderilen yazı ve bağlantılar. */
    val notes=MutableStateFlow<List<WebNote>>(emptyList())
    /** IP dışında kabul edilen sabit ad (androp.local). */
    @Volatile var alias=""
    @Volatile var lastSeen=now(); private set
    private val random=SecureRandom()
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    private val sockets=ConcurrentHashMap.newKeySet<Socket>()
    private val pool=ThreadPoolExecutor(0,MAX_SOCKETS+2,20,TimeUnit.SECONDS,SynchronousQueue()) { r -> Thread(r,"androp-web").apply { isDaemon=true } }
    private val promised=AtomicLong()
    private val picks=ConcurrentHashMap<String,List<Int>>()
    private val saved=ConcurrentHashMap<String,String>()
    private val denials=ConcurrentHashMap<String,Int>()
    private val sent=AtomicLong()
    private val got=AtomicLong()
    private val turn=Any()
    private var running=0
    private var drawn=0L
    @Volatile private var listener:ServerSocket?=null
    @Volatile private var closed=false
    private fun now()=System.nanoTime()/1000000

    /** Dinlemeye başlar; ağ değişince yeni adresle yeniden çağrılabilir, onaylı cihazlar korunur. */
    private var accepting:Future<*>?=null
    @Synchronized fun listen(ip:InetAddress):String {
        check(!closed)
        val before=listener?.localPort
        listener?.close()
        // Android kapıyı ancak bekleyen accept dönünce bırakır. Beklenmezse Wi‑Fi dönünce adres değişir, açık sayfa telefonu bulamaz.
        runCatching { accepting?.get(1,TimeUnit.SECONDS) }
        fun bind(p:Int):ServerSocket? { val s=ServerSocket(); return try { s.reuseAddress=true; s.bind(InetSocketAddress(ip,p),64); s } catch(e:BindException) { s.close(); if(p==0) throw e; null } }
        val same=before?.let { p -> (0 until 5).firstNotNullOfOrNull { n -> if(n>0) Thread.sleep(100); bind(p) } }
        val server=same ?: (listOf(port)+(port+1..port+9)+0).firstNotNullOfOrNull { bind(it) }!!
        listener=server
        accepting=pool.submit {
            while(!server.isClosed) {
                val socket=try { server.accept() } catch(_:IOException) { if(server.isClosed) break else continue }
                // İzin verilmemiş tek cihaz bütün bağlantıları tutup ötekileri dışarıda bırakamaz.
                val from=socket.inetAddress
                if(sockets.size>=MAX_SOCKETS || sockets.count { it.inetAddress==from }>=MAX_SOCKETS/3 && clients.value.none { it.access==Access.ok && it.address==from?.hostAddress }) { socket.close(); continue }
                sockets.add(socket)
                try { pool.execute { try { serve(socket) } catch(_:StackOverflowError) { /* Dışarıdan gelen istek uygulamayı kapatamaz. */ } finally { sockets.remove(socket); runCatching { socket.close() } } } }
                catch(_:RejectedExecutionException) { sockets.remove(socket); socket.close() }
            }
        }
        return "http://${ip.hostAddress}:${server.localPort}"
    }
    @Synchronized override fun close() {
        closed=true
        listener?.close()
        sockets.forEach { runCatching { it.close() } }
        pool.shutdownNow()
    }
    fun say(text:String) { notes.update { (it+WebNote((it.lastOrNull()?.id ?: 0)+1,text,false)).takeLast(50) } }
    fun forget(name:(String)->Boolean) { clients.update { list -> list.filterNot { name(it.token) } } }
    fun answer(token:String,allow:Boolean,remember:Boolean=false) {
        if(allow && remember) clients.value.firstOrNull { it.token==token }?.let { host.remember(token,it.name) }
        clients.update { list -> list.map { c ->
            if(c.token!=token || c.access!=Access.pending) c else {
                if(allow) lastSeen=now() else denials.merge(c.address,1,Int::plus)
                c.copy(access=if(allow) Access.ok else Access.denied)
            }
        } }
    }

    private fun serve(socket:Socket) {
        try {
            socket.tcpNoDelay=true
            socket.soTimeout=IDLE
            val input=BufferedInputStream(socket.getInputStream(),65536)
            val out=BufferedOutputStream(socket.getOutputStream(),65536)
            while(!closed) {
                input.mark(1)
                val first=input.read()
                // -1: kapandı. 22: tarayıcı önce https denedi; hemen kapatınca http'ye döner.
                if(first<0 || first==22) return
                input.reset()
                val req=try { read(input) } catch(e:Refuse) { Reply(out,false,false).error(e); return }
                val body=Counted(req.input,req.length)
                val reply=Reply(out,req.method=="HEAD",req.headers["connection"]?.lowercase()!="close")
                try { route(Request(req.method,req.path,req.query,req.headers,body,req.length),reply,socket) }
                catch(e:Refuse) { if(reply.started) return; reply.error(e) }
                catch(e:SocketException) { return }
                catch(e:SocketTimeoutException) { return }
                catch(e:Exception) { if(reply.started) return; reply.error(Refuse("500 Internal Server Error",L("Telefon dosyayı işleyemedi","Your phone couldn’t process the file"))) }
                out.flush()
                if(body.left>0) {
                    // Gövdenin kalanı okunmadan kapatılırsa tarayıcı hata açıklamasını göremez.
                    socket.shutdownOutput()
                    socket.soTimeout=2000
                    val sink=ByteArray(65536); val end=now()+4000
                    while(body.left>0 && now()<end && body.read(sink)>=0) { }
                    return
                }
                if(!reply.keep) return
            }
        } catch(_:IOException) { }
    }
    private fun line(input:InputStream):String {
        val bytes=ByteArrayOutputStream(128)
        while(true) {
            val b=input.read()
            if(b<0) throw EOFException()
            if(b==10) return bytes.toString("UTF-8").trimEnd('\r')
            if(bytes.size()>=8192) throw Refuse("431 Request Header Fields Too Large",L("İstek çok uzun","Request too long"))
            bytes.write(b)
        }
    }
    private fun read(input:InputStream):Request {
        val start=line(input).split(' ')
        if(start.size!=3 || !start[1].startsWith("/")) throw Refuse("400 Bad Request",L("Geçersiz istek","Invalid request"))
        val headers=HashMap<String,String>()
        while(true) {
            val l=line(input)
            if(l.isEmpty()) break
            if(headers.size>=64) throw Refuse("431 Request Header Fields Too Large",L("İstek çok uzun","Request too long"))
            headers[l.substringBefore(':').trim().lowercase()]=l.substringAfter(':',"").trim()
        }
        if("transfer-encoding" in headers) throw Refuse("411 Length Required",L("Dosya boyutu bilinmiyor","Unknown file size"))
        val length=headers["content-length"]?.let { it.toLongOrNull()?.takeIf { n -> n>=0 } ?: throw Refuse("400 Bad Request",L("Geçersiz istek","Invalid request")) } ?: 0
        fun plain(s:String)=try { URLDecoder.decode(s.replace("+","%2B"),"UTF-8") } catch(_:IllegalArgumentException) { throw Refuse("400 Bad Request",L("Geçersiz istek","Invalid request")) }
        val query=start[1].substringAfter('?',"").split('&').filter { it.isNotEmpty() }.associate { plain(it.substringBefore('=')) to plain(it.substringAfter('=',"")) }
        return Request(start[0],start[1].substringBefore('?'),query,headers,input,length)
    }

    private fun route(r:Request,reply:Reply,socket:Socket) {
        // Başka bir sitenin alan adını bu telefona yönlendirip içeriği okumasını engeller.
        val name=r.headers["host"].orEmpty().substringBefore(':')
        if(name!=socket.localAddress.hostAddress && (alias.isEmpty() || !name.equals(alias,true))) throw Refuse("403 Forbidden",L("Adresi telefondaki gibi yaz","Enter the address exactly as shown on your phone"))
        val get=r.method=="GET" || r.method=="HEAD"
        if(!get && r.method!="POST") throw Refuse("405 Method Not Allowed",L("Geçersiz istek","Invalid request"))
        if(!get && r.headers["x-androp"]==null) throw Refuse("403 Forbidden",L("Geçersiz istek","Invalid request"))
        val token=r.headers["cookie"].orEmpty().split(';').map { it.trim() }.firstOrNull { it.startsWith("androp=") }?.substring(7)
        val client=clients.value.firstOrNull { it.token==token }
        if(client?.access==Access.ok) lastSeen=now()
        if(get && r.path=="/") return reply.send(host.page(),"text/html; charset=utf-8","Content-Security-Policy: default-src 'none'; img-src 'self' data: blob:; media-src 'self' blob:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'\r\nX-Frame-Options: DENY\r\n")
        if(!get && r.path=="/api/hello") return hello(r,reply,client,token.orEmpty(),socket.inetAddress.hostAddress.orEmpty())
        if(get && r.path=="/api/state") return reply.json(state(client))
        if(client?.access!=Access.ok) throw Refuse(if(r.path.startsWith("/api/")) "401 Unauthorized" else "404 Not Found",L("Önce telefonda izin ver","Allow access on your phone first"))
        val parts=r.path.trim('/').split('/')
        when {
            get && r.path=="/api/items" -> list(r,reply)
            get && r.path=="/api/apps" -> reply.json(json.encodeToString(host.apps))
            get && parts.size==2 && parts[0]=="t" -> reply.send(host.thumb(item(parts[1])) ?: throw missing(),"image/jpeg","Cache-Control: private, max-age=3600\r\n")
            get && parts.size==2 && parts[0]=="d" -> download(r,reply,parts[1].toIntOrNull() ?: -1)
            get && parts.size==3 && parts[0]=="zip" && parts[1]=="s" -> zip(reply,picks[parts[2]] ?: throw missing(),"Androp secilenler")
            get && parts.size==3 && parts[0]=="zip" -> zip(reply,parts(parts[1]).getOrNull((parts[2].toIntOrNull() ?: 0)-1) ?: throw missing(),"Androp ${TITLES[parts[1]]} ${parts[2]}")
            r.method=="POST" && r.path=="/api/note" -> {
                val text=(body(r)["text"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                if(text.isEmpty()) throw Refuse("400 Bad Request",L("Önce bir şey yaz","Enter some text first"))
                if(text.length>100_000) throw Refuse("413 Content Too Large",L("Yazı çok uzun, dosya olarak gönder","Text too long. Send it as a file."))
                notes.update { (it+WebNote((it.lastOrNull()?.id ?: 0)+1,text,true)).takeLast(50) }
                host.note(text,client.name)
                reply.json("{\"ok\":true}")
            }
            get && r.path=="/api/up" -> {
                val key=client.token+r.query["f"].orEmpty()
                val done=saved[key]
                reply.json(buildJsonObject { put("done",done!=null); put("have",if(done!=null) 0 else host.have(key)) }.toString())
            }
            r.method=="POST" && r.path=="/api/pick" -> pick(r,reply)
            r.method=="POST" && r.path=="/api/up" -> upload(r,reply,client)
            else -> throw missing()
        }
    }
    private fun missing()=Refuse("404 Not Found",L("Dosya bulunamadı","File not found"))
    private fun item(i:String)=i.toIntOrNull()?.let { host.items.getOrNull(it) } ?: throw missing()
    /** İç içe binlerce ayraç, çözümleyicinin yığınını taşırıp uygulamayı çökertir; bizim istekler en çok iki kat derindir. */
    private fun shallow(b:ByteArray):Boolean {
        var depth=0; var text=false; var skip=false
        for(x in b) when {
            skip -> skip=false
            text -> if(x=='\\'.code.toByte()) skip=true else if(x=='"'.code.toByte()) text=false
            x=='"'.code.toByte() -> text=true
            x=='['.code.toByte() || x=='{'.code.toByte() -> if(++depth>16) return false
            x==']'.code.toByte() || x=='}'.code.toByte() -> depth--
        }
        return true
    }
    private fun body(r:Request):JsonObject {
        if(r.length>262144) throw Refuse("413 Content Too Large",L("İstek çok uzun","Request too long"))
        val bytes=ByteArray(r.length.toInt())
        DataInputStream(r.input).readFully(bytes)
        if(!shallow(bytes)) throw Refuse("400 Bad Request",L("Geçersiz istek","Invalid request"))
        return try { json.parseToJsonElement(bytes.decodeToString()).jsonObject } catch(_:Exception) { throw Refuse("400 Bad Request",L("Geçersiz istek","Invalid request")) }
    }

    private fun hello(r:Request,reply:Reply,old:WebClient?,sent:String,address:String) {
        val name=(body(r)["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().filter { it>=' ' }.trim().take(24).ifEmpty { L("Tarayıcı","Browser") }
        if(old!=null && old.access!=Access.denied) return reply.json(state(old))
        // Hatırlanan tarayıcı: kod sorulmadan tanınır.
        if(old==null && sent.length==36) host.known(sent)?.let { who ->
            val c=WebClient(sent,who,"",Access.ok,address,true)
            clients.update { list -> list.filterNot { it.token==sent }+c }
            lastSeen=now()
            return reply.json(state(c))
        }
        if((denials[address] ?: 0)>=3) return reply.json(buildJsonObject { put("state","denied") }.toString())
        val token=ByteArray(18).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        var made:WebClient?=null
        clients.update { list ->
            // Aynı cihaz sayfayı yenilediyse eski bekleyen isteği düşer.
            // Çok sayıda eski onay birikirse en eskisi yer açar.
            val kept=list.filterNot { it.access!=Access.ok && it.address==address }.let { k -> val ok=k.filter { it.access==Access.ok }; k-ok.take((ok.size-11).coerceAtLeast(0)).toSet() }
            if(kept.count { it.access==Access.pending }>=4) return@update list
            var code:String
            do code=(100+random.nextInt(900)).toString() while(kept.any { it.code==code })
            kept+WebClient(token,name,code,Access.pending,address).also { made=it }
        }
        reply.json(state(made ?: throw Refuse("429 Too Many Requests",L("Çok fazla cihaz bağlanmaya çalışıyor","Too many devices are trying to connect"))),"Set-Cookie: androp=$token; Path=/; Max-Age=31536000; HttpOnly; SameSite=Lax\r\n")
    }
    private fun state(c:WebClient?)=buildJsonObject {
        put("state",c?.access?.name ?: "none")
        if(c==null) return@buildJsonObject
        put("code",c.code); put("mode",host.mode); put("phone",host.phone)
        if(c.access!=Access.ok) return@buildJsonObject
        val items=host.items
        put("known",c.known)
        put("notes",json.encodeToJsonElement(notes.value))
        put("rev",items.size)
        putJsonArray("groups") { KINDS.forEach { k -> val g=items.filter { it.kind==k }; if(g.isNotEmpty()) addJsonObject { put("kind",k); put("count",g.size); put("bytes",g.sumOf { it.bytes }) } } }
        putJsonArray("parts") { KINDS.forEach { k -> parts(k).forEachIndexed { n,p -> addJsonObject {
            put("kind",k); put("part",n+1); put("count",p.size); put("bytes",p.sumOf { items[it].bytes }); put("url",if(p.size==1) "/d/${p[0]}" else "/zip/$k/${n+1}")
        } } } }
        put("apps",host.apps.let { a -> buildJsonObject { put("state",a.state); put("total",a.total); put("checked",a.checked) } })
    }.toString()
    @Volatile private var cut:Pair<Int,Map<String,List<List<Int>>>>?=null
    /** Bir türü, iPhone'un rahat açacağı büyüklükte parçalara böler. Büyük videolar tek başına iner. */
    private fun parts(kind:String):List<List<Int>> {
        val items=host.items
        cut?.let { if(it.first==items.size) return it.second[kind].orEmpty() }
        val map=KINDS.associateWith { k ->
            val out=ArrayList<List<Int>>(); var now=ArrayList<Int>(); var bytes=0L
            fun flush() { if(now.isNotEmpty()) out+=now; now=ArrayList(); bytes=0 }
            items.forEachIndexed { i,x -> if(x.kind==k) {
                if(x.bytes>PART) out+=listOf(i) else {
                    if(bytes+x.bytes>PART || now.size>=PART_COUNT) flush()
                    now+=i; bytes+=x.bytes
                }
            } }
            flush(); out
        }
        cut=items.size to map
        return map[kind].orEmpty()
    }
    private fun list(r:Request,reply:Reply) {
        val kind=r.query["kind"].orEmpty()
        val rows=host.items.withIndex().filter { kind.isEmpty() || it.value.kind==kind }
        val from=(r.query["from"]?.toIntOrNull() ?: 0).coerceAtLeast(0); val n=(r.query["n"]?.toIntOrNull() ?: 60).coerceIn(1,200)
        reply.json(buildJsonObject {
            put("total",rows.size)
            putJsonArray("items") { rows.drop(from).take(n).forEach { (i,x) -> addJsonObject { put("i",i); put("name",x.name); put("bytes",x.bytes); put("kind",x.kind) } } }
        }.toString())
    }
    private fun pick(r:Request,reply:Reply) {
        val count=host.items.size
        val ids=(body(r)["items"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.filter { it in 0 until count }.distinct()
        if(ids.isEmpty()) throw Refuse("400 Bad Request",L("Önce dosya seç","Select files first"))
        if(ids.size>500) throw Refuse("413 Content Too Large",L("Tek seferde en çok 500 dosya seçilebilir","Select up to 500 files at a time"))
        if(ids.size>1 && ids.sumOf { host.items[it].bytes }>PICK) throw Refuse("413 Content Too Large",L("Seçilenler 2 GB'ı geçiyor, daha az dosya seç","Selection exceeds 2 GB. Select fewer files."))
        val url=if(ids.size==1) "/d/${ids[0]}" else {
            if(picks.size>=64) picks.clear()
            uuid().take(8).let { picks[it]=ids; "/zip/s/$it" }
        }
        reply.json(buildJsonObject { put("url",url) }.toString())
    }
    private fun attachment(name:String,inline:Boolean=false):String {
        val safe=name.map { if(it in ' '..'~' && it !in "\"\\%;") it else '_' }.joinToString("")
        return "Content-Disposition: ${if(inline) "inline" else "attachment"}; filename=\"$safe\"; filename*=UTF-8''${URLEncoder.encode(name,"UTF-8").replace("+","%20")}\r\n"
    }
    private fun download(r:Request,reply:Reply,index:Int) {
        val item=host.items.getOrNull(index) ?: throw missing()
        val size=host.size(item)
        if(size<0) throw missing()
        val stamp=host.stamp(item).replace(Regex("[^a-zA-Z0-9._-]"),"_")
        val tag="\"$index-$size-${item.time}-$stamp\""
        val inline=r.query["v"]=="1" && (item.mime.startsWith("image/") && "svg" !in item.mime || item.mime.startsWith("video/")) || item.kind=="contact"
        val head="Accept-Ranges: bytes\r\nETag: $tag\r\nCache-Control: private, max-age=600\r\n"+attachment(item.name,inline)
        var from=0L; var to=size-1; var part=false
        val range=r.headers["range"]?.takeIf { it.startsWith("bytes=") && ',' !in it && (r.headers["if-range"] ?: tag)==tag }
        if(range!=null) {
            val a=range.substring(6).substringBefore('-').toLongOrNull(); val b=range.substringAfter('-').toLongOrNull()
            if(a!=null) { from=a; if(b!=null) to=minOf(b,size-1) } else if(b!=null) from=maxOf(0,size-b)
            if(a!=null || b!=null) {
                if(from>to || from>=size) return reply.head("416 Range Not Satisfiable","text/plain",0,"Content-Range: bytes */$size\r\n")
                part=true
            }
        }
        val n=to-from+1
        val extra=head+if(part) "Content-Range: bytes $from-$to/$size\r\n" else ""
        if(reply.quiet) return reply.head(if(part) "206 Partial Content" else "200 OK",item.mime,n,extra)
        host.open(item,from).use { input ->
            reply.head(if(part) "206 Partial Content" else "200 OK",item.mime,n,extra)
            busy(item.name) {
                val buf=ByteArray(131072); var left=n
                while(left>0) {
                    val k=input.read(buf,0,minOf(left,buf.size.toLong()).toInt())
                    if(k<0) throw EOFException()
                    reply.out.write(buf,0,k); left-=k; moved(sent,k)
                }
                reply.out.flush()
            }
        }
        if(to==size-1 && !inline) stats.update { it.copy(downloaded=it.downloaded+index) }
    }
    private fun zip(reply:Reply,ids:List<Int>,name:String) {
        val items=host.items
        val lost=ArrayList<String>()
        var plan=ids.mapNotNull { i -> val x=items[i]; val size=host.size(x); if(size<0) { lost+=x.name; null } else ZipEntryPlan(i,x.name,size,x.time) }
        if(plan.isEmpty()) throw missing()
        // Okunamayanlar sessizce kaybolmasın: adları zip'in içindeki listede durur.
        val note=(L("Bu ${lost.size} dosya telefonda okunamadı, zip'e giremedi:\r\n\r\n","Couldn’t read ${lost.size} file${if(lost.size==1) "" else "s"} on the phone. Excluded from the ZIP:\r\n\r\n")+lost.joinToString("\r\n")+"\r\n").toByteArray()
        if(lost.isNotEmpty()) plan=listOf(ZipEntryPlan(-1,"EKSİK DOSYALAR.txt",note.size.toLong(),System.currentTimeMillis()))+plan
        val zip=WebZip(plan)
        reply.head("200 OK","application/zip",zip.length,"Cache-Control: no-store\r\n"+attachment("$name.zip"))
        if(reply.quiet) return
        busy(name) {
            zip.write(object:FilterOutputStream(reply.out) {
                override fun write(b:ByteArray,off:Int,len:Int) { out.write(b,off,len); moved(sent,len) }
                override fun write(b:Int) { out.write(b) }
            }) { if(it<0) note.inputStream() else host.open(items[it],0) }
            reply.out.flush()
        }
        stats.update { it.copy(downloaded=it.downloaded+plan.map { p -> p.index }.filter { i -> i>=0 }) }
    }
    private fun upload(r:Request,reply:Reply,client:WebClient) {
        if(host.mode=="to") throw Refuse("403 Forbidden",L("Bu bağlantı yalnızca telefondan göndermek için","This connection only supports sending from the phone"))
        if("content-length" !in r.headers) throw Refuse("411 Length Required",L("Dosya boyutu bilinmiyor","Unknown file size"))
        val name=File(r.query["name"].orEmpty().replace('\\','/')).name.filter { it>=' ' }.trim().ifEmpty { "dosya" }
        // Yanıt yolda kaybolup dosya yeniden gönderilirse ikinci kopya oluşmasın.
        val key=r.headers["x-file"]?.takeIf { it.length in 1..64 }?.let { client.token+it }
        fun ok(saved:String)=reply.json(buildJsonObject { put("ok",true); put("name",saved) }.toString())
        saved[key ?: ""]?.let { done -> val sink=ByteArray(65536); while(r.input.read(sink)>=0) { }; return ok(done) }
        val at=r.headers["x-offset"]?.toLongOrNull()?.takeIf { it>0 && key!=null } ?: 0
        val time=r.headers["x-time"]?.toLongOrNull() ?: 0
        // Aynı anda gelen dosyaların henüz yazılmamış kısmı da hesaba katılır.
        val left=AtomicLong(r.length)
        val free=host.free()
        // Önce tek başına bakılır: toplanınca taşan boyut denetimi aşmasın.
        if(r.length>free) throw Refuse("507 Insufficient Storage",L("Telefonda yeterli yer yok","Not enough space on your phone"))
        if(promised.addAndGet(r.length)+SPARE>free) { promised.addAndGet(-r.length); throw Refuse("507 Insufficient Storage",L("Telefonda yeterli yer yok","Not enough space on your phone")) }
        try {
        if(r.headers["expect"]?.lowercase()=="100-continue") { reply.out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); reply.out.flush() }
        val done=busy(name) {
            host.receive(name,at+r.length,object:FilterInputStream(r.input) {
                override fun read(b:ByteArray,off:Int,len:Int)=super.read(b,off,len).also { if(it>0) { moved(got,it); left.addAndGet(-it.toLong()); promised.addAndGet(-it.toLong()) } }
            },client.name,time,key.orEmpty(),at)
        }
        if(key!=null) saved[key]=done
        stats.update { it.copy(files=it.files+1) }
        ok(done)
        } catch(e:StalePart) { throw Refuse("409 Conflict",L("Aktarım yeniden eşitleniyor","Resyncing transfer")) }
        catch(e:Exception) { if(outOfSpace(e)) throw Refuse("507 Insufficient Storage",L("Telefonda yer bitti. Yer açıp yeniden dene, kaldığı yerden sürer.","Your phone is out of space. Free up space and try again to pick up where you left off.")); throw e }
        finally { promised.addAndGet(-left.get()); host.settled(key.orEmpty()) }
    }

    private inline fun <T> busy(name:String,work:()->T):T {
        // Sayaç ile görünen durum birlikte değişir; biri biterken başlayan öteki aktarım boşta görünmesin.
        synchronized(turn) { running++; stats.update { it.copy(current=name,busy=true) } }
        try { return work() } finally {
            synchronized(turn) { val more=--running>0; stats.update { it.copy(sent=sent.get(),received=got.get(),busy=more) } }
            lastSeen=now()
        }
    }
    private fun moved(count:AtomicLong,n:Int) {
        count.addAndGet(n.toLong())
        val t=now()
        if(t-drawn>200) { drawn=t; lastSeen=t; stats.update { it.copy(sent=sent.get(),received=got.get()) } }
    }

    private inner class Reply(val out:OutputStream,val quiet:Boolean,var keep:Boolean) {
        var started=false
        fun head(status:String,type:String,length:Long,extra:String="") {
            started=true
            out.write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\nConnection: ${if(keep) "keep-alive" else "close"}\r\n"+
                "X-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nCross-Origin-Resource-Policy: same-origin\r\n"+
                (if("Cache-Control" in extra) "" else "Cache-Control: no-store\r\n")+extra+"\r\n").toByteArray())
        }
        fun send(bytes:ByteArray,type:String,extra:String="",status:String="200 OK") { head(status,type,bytes.size.toLong(),extra); if(!quiet) out.write(bytes) }
        fun json(text:String,extra:String="")=send(text.toByteArray(),"application/json; charset=utf-8",extra)
        fun error(e:Refuse) { keep=false; send(buildJsonObject { put("error",e.message) }.toString().toByteArray(),"application/json; charset=utf-8",status=e.status); out.flush() }
    }
    private class Counted(private val input:InputStream,var left:Long):InputStream() {
        override fun read():Int { if(left<=0) return -1; val b=input.read(); if(b<0) throw EOFException(); left--; return b }
        override fun read(b:ByteArray,off:Int,len:Int):Int {
            if(len==0) return 0
            if(left<=0) return -1
            val n=input.read(b,off,minOf(len.toLong(),left).toInt())
            if(n<0) throw EOFException()
            left-=n
            return n
        }
    }
    companion object {
        private const val MAX_SOCKETS=48
        private const val IDLE=25000
        private const val PART=300_000_000L
        private const val PART_COUNT=400
        private const val PICK=2_000_000_000L
        private const val SPARE=50_000_000L
        val KINDS=listOf("photo","video","file","contact")
        private val TITLES=mapOf("photo" to "fotograflar","video" to "videolar","file" to "belgeler","contact" to "kisiler")
    }
}
