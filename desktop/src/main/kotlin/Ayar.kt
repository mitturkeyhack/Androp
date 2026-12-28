package com.erkamyazilim.androp

import java.nio.file.*
import java.io.IOException
import java.util.concurrent.*
import java.net.InetAddress
import kotlinx.serialization.*
import kotlinx.coroutines.flow.*

private val home=Path.of(System.getProperty("user.home"))
private fun configDir():Path {
    val os=System.getProperty("os.name")
    return when {
        os.startsWith("Windows") -> System.getenv("APPDATA")?.let { Path.of(it) } ?: home.resolve("AppData/Roaming")
        os.startsWith("Mac") -> home.resolve("Library/Application Support")
        else -> System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let { Path.of(it) } ?: home.resolve(".config")
    }.resolve("Androp")
}

@Serializable data class TrustedDevice(val name:String,val key:String,val auto:Boolean=true)
@Serializable data class Record(val item:Item,val path:String,val from:String,val incoming:Boolean,val time:Long=System.currentTimeMillis())
@Serializable data class Settings(
    val id:String=uuid().take(8),
    val name:String=runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("Androp"),
    val color:Int=0,val folder:String=home.resolve("Downloads/Androp").toString(),
    val theme:Int=0,val feedback:Boolean=true,val visible:Boolean=true,val auto:Boolean=true,
    val trusted:Map<String,TrustedDevice> = emptyMap(),val keys:Map<String,String> = emptyMap(),
    val history:List<Record> = emptyList()
)
internal val idFormat=Regex("[A-Za-z0-9-]{8}")
class Ayar(dir:Path=configDir()):AutoCloseable {
    private val file=dir.resolve("ayar.json")
    private val lock=Any()
    private val timer=ScheduledThreadPoolExecutor(1,{ r->Thread(r,"Ayar").apply { isDaemon=true } }).apply {
        setKeepAliveTime(1,TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    private var pending=false
    private var dirty=false
    private val hook=Thread({ kaydet() },"Ayar kapanış").apply { isDaemon=true }
    private fun oku():Settings {
        if(Files.notExists(file)) return Settings()
        try {
            var n=0
            while(true) {
                val raw=try { Files.readString(file) } catch(e:IOException) {
                    if(n++>=10) throw e
                    Thread.sleep(100)
                    continue
                }
                return codec.decodeFromString<Settings>(raw).also {
                    require(it.id.matches(idFormat) && it.color in 0..5 && Path.of(it.folder).isAbsolute)
                }
            }
        } catch(_:Exception) {
            runCatching { Files.copy(file,file.resolveSibling("ayar.bozuk.json"),StandardCopyOption.REPLACE_EXISTING) }
            return Settings()
        }
    }
    private val data=MutableStateFlow(oku())
    val state=data.asStateFlow()
    val current get()=data.value
    init {
        change { it }
        kaydet()
        Runtime.getRuntime().addShutdownHook(hook)
    }
    @Synchronized fun change(edit:(Settings)->Settings) {
        data.value=edit(current)
        dirty=true
        if(!pending && !timer.isShutdown) {
            pending=true
            timer.schedule({
                synchronized(this) { pending=false }
                kaydet()
            },300,TimeUnit.MILLISECONDS)
        }
    }
    fun kaydet() {
        synchronized(lock) {
            // Kilidi aldıktan sonra en güncel hâli seç.
            val next=synchronized(this) { if(!dirty) return else current }
            try {
                val raw=codec.encodeToString(next)
                var n=0
                while(true) try {
                    val temp=Files.createTempFile(Files.createDirectories(file.parent),"ayar",".tmp")
                    try {
                        Files.writeString(temp,raw)
                        Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                    } finally { runCatching { Files.deleteIfExists(temp) } }
                    synchronized(this) { if(current===next) dirty=false }
                    return
                } catch(e:FileSystemException) {
                    if(n++>=10) throw e
                    Thread.sleep(100)
                }
            } catch(e:Exception) { System.err.println("Ayar kaydedilemedi: $e") }
        }
    }
    override fun close() {
        synchronized(this) { timer.shutdown() }
        kaydet()
        runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
    }
}
