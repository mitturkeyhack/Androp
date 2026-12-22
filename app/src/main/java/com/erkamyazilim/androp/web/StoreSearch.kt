package com.erkamyazilim.androp

import java.net.*
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable

@Serializable private data class StoreAnswer(val results:List<StoreResult> = emptyList())
@Serializable data class StoreResult(val trackName:String="",val bundleId:String="",val trackViewUrl:String="")

private fun plain(s:String)=Normalizer.normalize(s.lowercase(Locale.ROOT).replace('ı','i'),Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
/** Yanlış uygulamayı önermektense "bulunamadı" demek yeğ: yalnızca kimliği ya da adı tutan sonuç kabul edilir. */
fun storeMatch(name:String,pkg:String,results:List<StoreResult>):StoreResult? {
    val want=plain(name)
    if(want.isEmpty()) return null
    return results.firstOrNull { it.bundleId.equals(pkg,true) }
        ?: results.firstOrNull { plain(it.trackName)==want }
        ?: results.firstOrNull { want.length>=3 && plain(it.trackName.split(Regex("\\s*[:|–—(,]\\s*|\\s+-\\s+"),2)[0])==want }
}

/** Uygulamaların App Store karşılığını arar. Apple dakikada yaklaşık 20 aramaya izin verdiği için sırayla gider. */
class StoreSearch(private val scope:CoroutineScope) {
    val state=MutableStateFlow(StoreList())
    private var job:Job?=null
    fun stop() { job?.cancel(); state.value=StoreList() }
    fun start(apps:List<Item>) {
        stop()
        if(apps.isEmpty()) return
        val rows=apps.take(100)
        state.value=StoreList("searching",rows.size)
        job=scope.launch(Dispatchers.IO) {
            val country=Locale.getDefault().country.lowercase(Locale.ROOT).ifEmpty { "tr" }
            var failures=0
            rows.forEach { app ->
                val term=URLEncoder.encode(app.name,"UTF-8")
                var results:List<StoreResult>?=null
                for(attempt in 0..1) {
                    results=ask("https://itunes.apple.com/search?media=software&entity=software&limit=8&country=$country&term=$term")
                    if(results!=null) break
                    if(attempt==0) delay(if(failures>2) 1000 else 15000)
                }
                if(results==null) failures++ else failures=0
                if(failures>=3 && state.value.items.none { it.found }) { state.update { it.copy(state="error") }; return@launch }
                val hit=storeMatch(app.name,app.pkg,results.orEmpty())
                val row=if(hit!=null) StoreApp(app.name,hit.trackViewUrl.substringBefore('?'),true)
                    else StoreApp(app.name,"itms-apps://search.itunes.apple.com/WebObjects/MZSearch.woa/wa/search?media=software&term=$term",false)
                state.update { it.copy(checked=it.checked+1,items=it.items+row) }
                delay(3200)
            }
            state.update { it.copy(state="done") }
        }
    }
    private fun ask(url:String):List<StoreResult>? = runCatching {
        val c=URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=10000; c.readTimeout=10000
            if(c.responseCode!=200) null
            else codec.decodeFromString(StoreAnswer.serializer(),c.inputStream.use { it.readBytes().decodeToString() }).results.filter { it.trackViewUrl.startsWith("https://apps.apple.com/") }
        } finally { c.disconnect() }
    }.getOrNull()
}
