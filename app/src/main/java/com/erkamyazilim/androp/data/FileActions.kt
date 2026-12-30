package com.erkamyazilim.androp

import android.app.RecoverableSecurityException
import android.content.IntentSender
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow

val Record.locations get()=if(direction=="sent") sources else paths
val Record.removable get()=locations.isNotEmpty() && (direction=="received" ||
    (item.kind!="app" && !item.name.endsWith(".apk",true) && sources.all { it.startsWith("content://") }))

class FileActions(private val repo:TransferRepository) {
    private val app get()=repo.app
    private val resolver get()=app.contentResolver
    val notices=MutableSharedFlow<String>(extraBufferCapacity=8)
    var selected by mutableStateOf(setOf<Record>())
    var sheet by mutableStateOf(listOf<Record>())
    var pending by mutableStateOf(listOf<Record>())
        private set
    var deadline by mutableLongStateOf(0L)
    /** Geri alma süresi: normalde 5 sn; "işlem için süre" erişilebilirlik ayarı açıksa onun istediği kadar. */
    var grace=5000; private set
    private var timer:Job?=null
    private var response:CompletableDeferred<Boolean>?=null
    var request by mutableStateOf<IntentSender?>(null)
    private val queue=kotlinx.coroutines.sync.Mutex()

    fun answer(ok:Boolean) { response?.complete(ok) }
    private suspend fun confirm(sender:IntentSender):Boolean {
        val result=CompletableDeferred<Boolean>()
        response=result
        request=sender
        return result.await()
    }
    fun undo() {
        timer?.cancel()
        pending=emptyList()
        repo.haptic.play("select")
    }
    private fun success(rows:List<Record>) {
        if(rows.isEmpty()) return
        repo.data.markDeleted(rows)
        notices.tryEmit(L("${mb(rows.sumOf { it.item.size })} yer açıldı","${mb(rows.sumOf { it.item.size })} freed"))
    }
    fun delete(input:List<Record>) {
        val rows=input.filter { it.removable }.distinctBy { it.locations }
        if(rows.isEmpty()) return
        repo.haptic.play("delete")
        selected=emptySet()
        sheet=emptyList()
        repo.scope.launch {
            val ownMedia=withContext(Dispatchers.IO) {
                rows.filter { row ->
                    if(sdk<29 || row.direction!="sent") return@filter false
                    val uri=Uri.parse(row.sources.first())
                    uri.authority==MediaStore.AUTHORITY && runCatching {
                        resolver.query(uri,arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME),null,null,null)?.use {
                            it.moveToFirst() && it.getString(0)==app.packageName
                        }==true
                    }.getOrDefault(false)
                }.toSet()
            }
            schedule(rows,ownMedia)
        }
    }

    private fun schedule(rows:List<Record>,ownMedia:Set<Record>) {
        val ownedPaths=repo.data.history.value.filter { !it.deleted }.map { it.paths }.toSet()
        val (owned,external)=rows.partition { row ->
            row.direction=="received" || row.locations in ownedPaths || row in ownMedia
        }
        if(owned.isNotEmpty()) {
            timer?.cancel()
            pending=(pending+owned).distinctBy { it.locations }
            grace=app.patience(5000)
            deadline=android.os.SystemClock.elapsedRealtime()+grace
            timer=repo.scope.launch {
                delay(grace.toLong())
                val batch=pending
                pending=emptyList()
                committing=committing+batch
                val done=withContext(Dispatchers.IO) { batch.filter { it.locations.all(app::erase) } }
                success(done)
                committing=committing-batch.toSet()
                if(done.size<batch.size) repo.warn(R.string.error)
            }
        }
        if(external.isNotEmpty()) repo.scope.launch {
            queue.lock()
            try { deleteExternal(external) } catch(_:Exception) { repo.warn(R.string.error) }
            finally { queue.unlock() }
        }
    }
    private var committing by mutableStateOf(listOf<Record>())
    fun visible(rows:List<Record>):List<Record> {
        val hidden=(pending+committing).map { it.locations }.toSet()
        return rows.filterNot { it.deleted || it.locations in hidden }
    }
    private suspend fun deleteExternal(rows:List<Record>) {
        val (media,documents)=rows.partition { Uri.parse(it.sources.first()).authority==MediaStore.AUTHORITY }
        for(row in documents) {
            val ok=withContext(Dispatchers.IO) { runCatching {
                DocumentsContract.deleteDocument(resolver,Uri.parse(row.sources.first()))
            }.getOrDefault(false) }
            if(ok) success(listOf(row)) else notices.emit(L("Bu dosya Dosyalar uygulamasından silinmeli","Delete this file in the Files app"))
        }
        if(media.isEmpty()) return
        if(sdk>=30) {
            val uris=media.map { Uri.parse(it.sources.first()) }
            val sender=MediaStore.createDeleteRequest(resolver,uris).intentSender
            if(confirm(sender)) success(media)
        } else for(row in media) {
            val uri=Uri.parse(row.sources.first())
            val ok=try { withContext(Dispatchers.IO) { resolver.delete(uri,null,null)>0 } }
            catch(e:SecurityException) {
                if(sdk==29 && e is RecoverableSecurityException) {
                    if(!confirm(e.userAction.actionIntent.intentSender)) continue
                    withContext(Dispatchers.IO) { resolver.delete(uri,null,null)>0 }
                } else false
            }
            if(ok) success(listOf(row)) else repo.warn(R.string.error)
        }
    }
}
