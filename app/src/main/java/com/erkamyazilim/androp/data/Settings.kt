package com.erkamyazilim.androp

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.*
import java.io.File
import java.io.FileOutputStream
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler

@Serializable data class TrustedDevice(val name:String,val auto:Boolean=true,val seen:Long=0L,
    /** Bu cihaza verilen anahtar; boşsa kimliği doğrulanamaz ve her seferinde sorulur. */
    val key:String="")
@Serializable data class Settings(
    val id:String=uuid().take(8), val name:String=Build.MODEL, val color:Int=0,
    val visible:Long=System.currentTimeMillis()+600000, val auto:Boolean=true,
    val feedback:Boolean=true, val trusted:Map<String,TrustedDevice> = emptyMap(),
    val unread:Boolean=false, val started:Boolean=false,val cool:Boolean=true,val theme:Int=0,
    /** Hatırlanan tarayıcılar: anahtarın özeti -> cihaz. */
    val browsers:Map<String,TrustedDevice> = emptyMap(),
    /** Bize güvenen cihazların verdiği anahtarlar. */
    val keys:Map<String,String> = emptyMap(),
    /** Uygulama kapalıyken görünme: 0 kapalı, 1 güvenilenler, 2 herkes. */
    val back:Int=1,
    /** Telefonları yaklaştırınca tanışma ve duyarlılığı: 0 değecek kadar, 1 normal, 2 uzaktan. */
    val near:Boolean=true,val nearLevel:Int=1,val ownLine:Boolean=true
) {
    val enabled get()=visible>System.currentTimeMillis()
    val endpoint get()="${name.replace('|',' ')}|$color|$id"
}
@Serializable data class Record(val item:Item,val paths:List<String>,val from:String,val time:Long=System.currentTimeMillis(),
    val direction:String=if(paths.isEmpty()) "sent" else "received",
    val sources:List<String> = emptyList(), val deleted:Boolean=false, val text:String="")
private val Context.store by preferencesDataStore("androp",corruptionHandler=ReplaceFileCorruptionHandler { emptyPreferences() })
class Data(val context:Context,val scope:CoroutineScope) {
    private val key=stringPreferencesKey("settings")
    private val file=File(context.filesDir,"history.json")
    val settings=MutableStateFlow(Settings())
    val history=MutableStateFlow<List<Record>>(emptyList())
    val ready=MutableStateFlow(false)
    init {
        scope.launch {
            try {
                var raw:String?=null; var read=false
                for(i in 0..4) {
                    if(runCatching { raw=context.store.data.first()[key] }.isSuccess) { read=true; break }
                    delay(200)
                }
                raw?.let { text -> runCatching { settings.value=codec.decodeFromString<Settings>(text) }
                    // Çözülemeyen ayarın üstüne yazılmadan önce aslı saklanır.
                    .onFailure { runCatching { context.store.edit { it[stringPreferencesKey("settings_bozuk")]=text } } } }
                history.value=withContext(Dispatchers.IO) {
                    val text=runCatching { file.readText() }.getOrNull() ?: return@withContext emptyList<Record>()
                    runCatching { codec.decodeFromString<List<Record>>(text) }.getOrElse {
                        runCatching { file.copyTo(File(context.filesDir,"history.bozuk.json"),overwrite=true) }
                        emptyList()
                    }
                }
                if(read) change { it }
            } finally { ready.value=true }
        }
    }
    fun change(f:(Settings)->Settings) {
        val next=f(settings.value)
        settings.value=next
        scope.launch { runCatching { context.store.edit { it[key]=codec.encodeToString(next) } } }
    }
    private val writer=Dispatchers.IO.limitedParallelism(1)
    @Synchronized fun markDeleted(rows:List<Record>) {
        val targets=rows.map { it.locations }.toSet()
        persist(history.value.map { if(it.locations in targets) it.copy(deleted=true) else it })
    }
    fun record(row:Record)=record(listOf(row))
    @Synchronized fun record(rows:List<Record>) {
        if(rows.any { it.paths.isNotEmpty() }) change { it.copy(unread=true) }
        persist(rows+history.value)
    }
    private var queued=false
    /** Bütün geçmiş yazıldığından art arda gelen kayıtlar tek yazımda birleşir; yer yoksa 5 saniyede bir yeniden denenir. */
    @Synchronized private fun persist(rows:List<Record>) {
        history.value=rows
        if(queued) return
        queued=true
        scope.launch(writer) {
            for(attempt in 0..60) {
                delay(if(attempt==0) 300 else 5000)
                synchronized(this@Data) { queued=false }
                if(runCatching {
                    val tmp=File(context.filesDir,"history.new")
                    FileOutputStream(tmp).use { it.write(codec.encodeToString(history.value).toByteArray()); it.fd.sync() }
                    check(tmp.renameTo(file))
                }.isSuccess) break
            }
        }
    }
}
