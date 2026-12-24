package com.erkamyazilim.androp

import java.nio.file.*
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
class Ayar(dir:Path=configDir()) {
    private val file=dir.resolve("ayar.json")
    private val data=MutableStateFlow(runCatching {
        codec.decodeFromString<Settings>(Files.readString(file)).also {
            require(it.id.matches(idFormat) && it.color in 0..5 && Path.of(it.folder).isAbsolute)
        }
    }.getOrElse { Settings() })
    val state=data.asStateFlow()
    val current get()=data.value
    init { change { it } }
    @Synchronized fun change(edit:(Settings)->Settings) {
        val next=edit(current)
        val temp=Files.createTempFile(Files.createDirectories(file.parent),"ayar",".tmp")
        try {
            Files.writeString(temp,codec.encodeToString(next))
            Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            data.value=next
        } finally { Files.deleteIfExists(temp) }
    }
}
