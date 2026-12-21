package com.erkamyazilim.androp

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.*
import java.io.File

@Serializable data class TrustedDevice(val name:String,val auto:Boolean=true,val seen:Long=0L)
@Serializable data class Settings(
    val id:String=uuid().take(8), val name:String=Build.MODEL, val color:Int=0,
    val visible:Long=System.currentTimeMillis()+600000, val auto:Boolean=true,
    val feedback:Boolean=true, val trusted:Map<String,TrustedDevice> = emptyMap(),
    val unread:Boolean=false, val started:Boolean=false,val cool:Boolean=true,val theme:Int=0
) {
    val enabled get()=visible>System.currentTimeMillis()
    val endpoint get()="${name.replace('|',' ')}|$color|$id"
}
@Serializable data class Record(val item:Item,val paths:List<String>,val from:String,val time:Long=System.currentTimeMillis())
private val Context.store by preferencesDataStore("androp")
class Data(val context:Context,val scope:CoroutineScope) {
    private val key=stringPreferencesKey("settings")
    private val file=File(context.filesDir,"history.json")
    val settings=MutableStateFlow(Settings())
    val history=MutableStateFlow<List<Record>>(emptyList())
    val ready=MutableStateFlow(false)
    init {
        scope.launch {
            context.store.data.first()[key]?.let { settings.value=codec.decodeFromString<Settings>(it) }
            history.value=withContext(Dispatchers.IO) {
                runCatching { codec.decodeFromString<List<Record>>(file.readText()) }.getOrDefault(emptyList())
            }
            change { it }
            ready.value=true
        }
    }
    fun change(f:(Settings)->Settings) {
        val next=f(settings.value)
        settings.value=next
        scope.launch { context.store.edit { it[key]=codec.encodeToString(next) } }
    }
    private val writer=Dispatchers.IO.limitedParallelism(1)
    fun remove(row:Record) { persist(history.value-row) }
    fun record(row:Record) {
        if(row.paths.isNotEmpty()) change { it.copy(unread=true) }
        persist(listOf(row)+history.value)
    }
    private fun persist(rows:List<Record>) {
        history.value=rows
        scope.launch(writer) {
            val tmp=File(context.filesDir,"history.new")
            runCatching { tmp.writeText(codec.encodeToString(rows)); tmp.renameTo(file) }
        }
    }
}
