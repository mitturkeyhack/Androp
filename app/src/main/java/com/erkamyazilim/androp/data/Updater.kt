package com.erkamyazilim.androp

import android.content.*
import android.net.*
import android.provider.Settings as SystemSettings
import java.io.*
import java.net.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable

/** Yayın dalındaki duyuru. Yalnızca testi geçen sürüm buraya yazılır. */
@Serializable data class Release(val code:Int=0,val name:String="",val size:Long=0,val sha256:String="",val notes:List<String> = emptyList(),
    /** Yeniliklerin İngilizcesi. */
    val en:List<String> = emptyList()) { val news get()=if(turkish || en.isEmpty()) notes else en }

/** Duyuru bozuk ya da yarım geldiyse null. */
fun announced(text:String):Release? = runCatching { codec.decodeFromString(Release.serializer(),text) }.getOrNull()?.takeIf {
    it.code>0 && Regex("\\d{1,4}(\\.\\d{1,4}){1,3}").matches(it.name) && it.size in 1..200_000_000 && Regex("[0-9a-f]{64}").matches(it.sha256)
}
fun newer(text:String,installed:Int)=announced(text)?.takeIf { it.code>installed }

class BadDownload:IOException(L("İnen dosya doğrulanamadı","Couldn’t verify the download"))

/** Dosyayı indirir; yarım kaldıysa kaldığı yerden sürer. Özeti tutmayan dosya silinir. */
fun download(url:String,file:File,size:Long,sha:String,alive:()->Boolean={ true },progress:(Long)->Unit) {
    file.parentFile?.mkdirs()
    if(file.length()>size) file.delete()
    if(file.length()<size) {
        val from=file.length()
        val c=URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=15000; c.readTimeout=20000
            c.setRequestProperty("Accept-Encoding","identity")
            if(from>0) c.setRequestProperty("Range","bytes=$from-")
            val code=c.responseCode
            if(code==416) { file.delete(); throw IOException("HTTP 416") }
            if(code!=200 && code!=206) throw IOException("HTTP $code")
            // Sunucu baştan gönderiyorsa eldeki kısım kullanılmaz.
            val resumed=code==206 && c.getHeaderField("Content-Range").orEmpty().startsWith("bytes $from-")
            if(code==206 && !resumed) { file.delete(); throw IOException("Range") }
            var got=if(resumed) from else 0L
            FileOutputStream(file,resumed).use { out -> c.inputStream.use { input ->
                val buf=ByteArray(65536)
                while(true) {
                    val n=input.read(buf); if(n<0) break
                    if(!alive()) throw InterruptedIOException()
                    got+=n; if(got>size) break
                    out.write(buf,0,n); progress(got)
                }
            } }
            if(got<size) throw EOFException()
            if(got>size) { file.delete(); throw BadDownload() }
        } finally { c.disconnect() }
    }
    if(file.inputStream().use(::sha)!=sha) { file.delete(); throw BadDownload() }
}

enum class Fetch { none,offer,loading,ready }
data class UpdateState(val release:Release?=null,val phase:Fetch=Fetch.none,val progress:Float=0f,val open:Boolean=false,
    val error:String="",val checking:Boolean=false)

class Updater(private val app:Androp) {
    val state=MutableStateFlow(UpdateState())
    private val store=app.getSharedPreferences("update",0)
    private val dir=File(app.cacheDir,"update")
    private val base="https://raw.githubusercontent.com/mitturkeyhack/Androp/yayin/"
    private var job:Job?=null
    private fun file(r:Release)=File(dir,"Androp-${r.name}-${r.code}.apk")
    /** Play Store'dan kurulduysa güncellemeyi mağaza yapar. */
    private val fromPlay by lazy { runCatching { @Suppress("DEPRECATION") app.packageManager.getInstallerPackageName(app.packageName) }.getOrNull()=="com.android.vending" }

    private var wanted=false
    private var installing=false

    /** İnen dosya tam, bozulmamış ve gerçekten bu uygulamanın duyurulan sürümü mü? */
    private fun valid(r:Release):Boolean {
        val f=file(r)
        if(f.length()!=r.size || !runCatching { f.inputStream().use(::sha)==r.sha256 }.getOrDefault(false)) return false
        val info=app.packageManager.getPackageArchiveInfo(f.path,0)
        @Suppress("DEPRECATION") return info?.packageName==app.packageName && info.versionCode==r.code
    }
    /** Açılışta sessizce, günde birkaç kez bakar; [asked] ise kullanıcı istemiştir ve sonuç mutlaka söylenir. */
    fun check(asked:Boolean=false) {
        if(fromPlay) { if(asked) say(L("Güncellemeler Play Store'dan gelir","Updates come from Google Play")); return }
        val now=state.value
        if(asked) wanted=true
        if(now.phase==Fetch.loading) { if(asked) state.update { it.copy(open=true) }; wanted=false; return }
        if(now.checking || (!asked && now.phase!=Fetch.none)) return
        val time=System.currentTimeMillis()
        val fresh=!asked && time-store.getLong("checked",0) in 0..21_600_000
        state.update { it.copy(checking=true) }
        app.scope.launch {
            val saved=store.getString("text",null)
            // Süre dolmadıysa internete çıkılmaz, son duyuru kullanılır: inmiş sürüm uygulama kapansa da unutulmaz.
            val got=if(fresh) null else withContext(Dispatchers.IO) { runCatching { read(base+BuildConfig.FEED) }.getOrNull() }?.takeIf { announced(it)!=null }
            if(got!=null) store.edit().putLong("checked",time).putString("text",got).apply()
            val found=(got ?: saved)?.let { newer(it,BuildConfig.VERSION_CODE) }
            val ask=wanted; wanted=false
            if(found!=null) {
                val ready=withContext(Dispatchers.IO) { dir.listFiles()?.filter { it!=file(found) }?.forEach { it.delete() }; valid(found) }
                val quiet=store.getInt("later",0)==found.code && time-store.getLong("laterAt",0) in 0..259_200_000
                val part=(file(found).length().toFloat()/found.size).coerceIn(0f,1f)
                state.value=UpdateState(found,if(ready) Fetch.ready else Fetch.offer,if(ready) 1f else part,ask || !quiet)
            } else {
                state.value=UpdateState()
                if(got!=null) withContext(Dispatchers.IO) { dir.deleteRecursively() }
                if(ask) say(if(got==null) L("Bakılamadı. İnternet bağlantını denetle.","Couldn’t check for updates. Check your internet connection.") else L("Androp güncel","Androp is up to date"))
            }
        }
    }
    private fun say(text:String) { app.repo.files.notices.tryEmit(text) }
    private fun read(url:String):String {
        val c=URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=10000; c.readTimeout=10000; c.useCaches=false
            if(c.responseCode!=200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readNBytesCompat(65536) }.decodeToString()
        } finally { c.disconnect() }
    }
    private fun InputStream.readNBytesCompat(limit:Int):ByteArray { val out=ByteArrayOutputStream(); val b=ByteArray(4096); while(out.size()<limit) { val n=read(b); if(n<0) break; out.write(b,0,n) }; return out.toByteArray() }

    val metered get()=runCatching { app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }.getOrDefault(false)
    /** Kapatılınca aynı sürüm üç gün kendiliğinden açılmaz; Ayarlar'dan her zaman açılır. İndirme sürüyorsa devam eder. */
    fun close() {
        val s=state.value
        s.release?.let { store.edit().putInt("later",it.code).putLong("laterAt",System.currentTimeMillis()).apply() }
        state.update { it.copy(open=false) }
    }
    fun start() {
        val r=state.value.release ?: return
        if(state.value.phase!=Fetch.offer) return
        val target=file(r)
        state.update { it.copy(phase=Fetch.loading,error="",progress=(target.length().toFloat()/r.size).coerceIn(0f,1f)) }
        job=app.scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if(app.cacheDir.usableSpace<r.size*2-target.length()) throw IOException("ENOSPC")
                    var shown=0L
                    download("${base}apk/Androp-${r.name}.apk",target,r.size,r.sha256,{ isActive }) { got ->
                        if(got-shown>65536 || got==r.size) { shown=got; state.update { it.copy(progress=got.toFloat()/r.size) } }
                    }
                    if(!valid(r)) { target.delete(); throw BadDownload() }
                }
                app.repo.haptic.play("done")
                state.update { it.copy(phase=Fetch.ready,progress=1f,open=true) }
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                state.update { it.copy(phase=Fetch.offer,progress=(target.length().toFloat()/r.size).coerceIn(0f,1f),error=when {
                    e is BadDownload -> L("İnen dosya doğrulanamadı, silindi. Yeniden dene.","Couldn’t verify the download, so it was deleted. Try again.")
                    outOfSpace(e) -> L("Telefonda yeterli yer yok.","Not enough space on your phone.")
                    else -> L("Bağlantı koptu. İnen kısım duruyor, kaldığı yerden sürer.","Connection lost. Your progress is saved. The download will pick up where it left off.")
                }) }
            }
        }
    }
    fun install(context:Context) {
        val r=state.value.release ?: return
        if(sdk>=26 && !app.packageManager.canRequestPackageInstalls()) {
            say(L("Androp için izni aç, sonra geri dönüp Kur'a bas","Allow Androp to install apps, then come back and tap Install"))
            runCatching { context.startActivity(Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${app.packageName}"))) }
                .onFailure { say(L("Telefonun ayarlarından Androp için bilinmeyen uygulama iznini aç","Allow Androp to install unknown apps in your phone settings")) }
            return
        }
        // Art arda dokunuş ikinci bir kurulum başlatmasın.
        if(installing) return
        installing=true
        app.scope.launch {
            try {
                // Telefon önbelleği temizlemiş olabilir.
                if(!withContext(Dispatchers.IO) { valid(r) }) { state.update { it.copy(phase=Fetch.offer,progress=0f,error=L("Dosya telefondan silinmiş. Yeniden indir.","The file was deleted. Download it again.")) }; return@launch }
                runCatching { app.installApks(listOf(Uri.fromFile(file(r)).toString())) }.onFailure { say(installError(it.message)) }
                delay(2500)
            } finally { installing=false }
        }
    }
    fun demo(progress:Float) {
        state.value=UpdateState(Release(999,"9.9.9",11_400_000,notes=listOf(L("Güncelleme artık uygulamanın içinden geliyor","You can now update Androp right in the app"),L("Yarım kalan indirme kaldığı yerden sürüyor","Picking up where the download left off"))),
            if(progress<=0f) Fetch.offer else if(progress<1f) Fetch.loading else Fetch.ready,progress,progress<2f)
        if(progress>=2f) state.value=UpdateState()
    }
}
