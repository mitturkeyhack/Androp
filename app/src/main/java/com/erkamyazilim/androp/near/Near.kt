@file:Suppress("MissingPermission")
package com.erkamyazilim.androp

import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Yanına yaklaşan Androp'u bulur. Ekran açıkken kısık güçle kendi kimliğini yayar, karşınınkinin gücünü ölçer.
 * Bağlantıyı kendisi kurmaz: yalnızca "şu cihaz çok yakın" der.
 */
class Near(private val repo:TransferRepository) {
    /** [level] 0 uzak, 1 değecek kadar yakın. [met]: buluşma oldu, ekran kapatılana dek sürer. */
    data class Now(val id:String="",val level:Float=0f,val met:Boolean=false,val dbm:Int=-127)
    val state=MutableStateFlow(Now())
    private val app get()=repo.app
    private val samples=HashMap<String,ArrayDeque<Pair<Long,Int>>>()
    private var running=false; private var stopping:Job?=null; private var clock:Job?=null
    /** Ana ekran boşta mı? Ayar ya da yazı ekranının üstüne buluşma açılmaz. */
    var calm=false
    private var muted=""; private var mutedAt=0L; private var since=0L; private var greeted=""
    private val bluetooth get()=app.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }

    fun sync(on:Boolean) {
        if(on) { stopping?.cancel(); stopping=null; if(!running) start() }
        // Kısa ekran değişimlerinde tarama kapanıp açılmaz; Android sık başlatmayı engelliyor.
        else if(running && stopping==null) stopping=repo.scope.launch { delay(if(repo.foreground && repo.current.peer==null) 2500 else 0); stop() }
    }
    private fun start() {
        val b=bluetooth ?: return
        running=runCatching {
            announce("")
            b.bluetoothLeScanner.startScan(listOf(ScanFilter.Builder().setManufacturerData(MAKER,byteArrayOf(65,78),byteArrayOf(-1,-1)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),heard)
        }.isSuccess
        if(!running) { stop(); return }
        clock=repo.scope.launch { while(isActive) { measure(); delay(120) } }
    }
    private fun stop() {
        running=false; stopping=null; clock?.cancel(); samples.clear(); since=0
        runCatching { bluetooth?.bluetoothLeAdvertiser?.stopAdvertising(voice) }
        runCatching { bluetooth?.bluetoothLeScanner?.stopScan(heard) }
        if(!state.value.met) state.value=Now()
    }
    /** Kimlik ve varsa buluşulan cihaz yayılır; böylece iki ekran aynı anda buluşur. */
    private fun announce(to:String) {
        val v=bluetooth?.bluetoothLeAdvertiser ?: return
        greeted=to
        v.stopAdvertising(voice)
        v.startAdvertising(AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW).setConnectable(false).build(),
            AdvertiseData.Builder().addManufacturerData(MAKER,byteArrayOf(65,78)+repo.config.id.padEnd(8).toByteArray().copyOf(8)+to.padEnd(8).toByteArray().copyOf(8)).build(),voice)
    }
    private val voice=object:AdvertiseCallback() {
        // Yayın yeri doluysa boşalınca yeniden dener; o arada öbür telefonun yayını yine duyulur.
        override fun onStartFailure(code:Int) { if(code!=ADVERTISE_FAILED_ALREADY_STARTED && code!=ADVERTISE_FAILED_FEATURE_UNSUPPORTED) repo.scope.launch(Dispatchers.Main) { delay(4000); if(running) runCatching { announce(greeted) } } }
    }
    private val heard=object:ScanCallback() {
        // Android taramayı geri çevirirse yayın da kapanır, bir süre sonra yeniden denenir.
        override fun onScanFailed(code:Int) { repo.scope.launch(Dispatchers.Main) { if(running) { stop(); delay(30000); repo.scan() } } }
        override fun onScanResult(type:Int,r:ScanResult) {
            val d=r.scanRecord?.getManufacturerSpecificData(MAKER) ?: return
            if(d.size<18) return
            val id=String(d,2,8).trim(); val to=String(d,10,8).trim(); val rssi=r.rssi
            repo.scope.launch(Dispatchers.Main) {
                if(id==repo.config.id || !running) return@launch
                samples.getOrPut(id) { ArrayDeque() }.apply { addLast(SystemClock.elapsedRealtime() to rssi); while(size>7) removeFirst() }
                if(to==repo.config.id && !state.value.met && id!=muted && state.value.id==id && state.value.level>.45f) meet(id)
            }
        }
    }
    private fun measure() {
        if(state.value.met) return
        val now=SystemClock.elapsedRealtime(); val top=TOP[repo.config.nearLevel.coerceIn(0,2)]
        samples.values.forEach { q -> while(q.isNotEmpty() && now-q.first().first>1600) q.removeFirst() }
        samples.entries.removeAll { it.value.isEmpty() }
        // Ortanca: tek bir sıçrama ne açar ne kapatır.
        val best=samples.mapValues { (_,q) -> q.map { it.second }.sorted().let { it[it.size/2] } }.maxByOrNull { it.value }
        if(muted.isNotEmpty() && (samples[muted]==null && now-mutedAt>2500 || best?.key==muted && best.value<top-13)) muted=""
        if(best==null || best.key==muted) { since=0; if(state.value.level!=0f) state.value=state.value.copy(level=(state.value.level-.12f).coerceAtLeast(0f),dbm=best?.value ?: -127); return }
        if(best.key!=state.value.id) since=0
        val level=((best.value-(top-20))/20f).coerceIn(0f,1f)
        state.value=Now(best.key,level,false,best.value)
        if(level>=1f && (samples[best.key]?.size ?: 0)>=3) { if(since==0L) since=now; if(now-since>=350) meet(best.key) } else since=0
    }
    private fun meet(id:String) { if(!calm) return; since=0; state.value=Now(id,1f,true,state.value.dbm); if(running) runCatching { announce(id) } }
    /** Ekran kapanınca aynı cihaz uzaklaşana dek yeniden açılmaz. */
    fun dismiss() {
        val s=state.value; if(s.id.isEmpty()) return
        muted=s.id; mutedAt=SystemClock.elapsedRealtime(); state.value=Now()
        if(running && greeted.isNotEmpty()) runCatching { announce("") }
    }
    fun demo(id:String,level:Float,met:Boolean) { state.value=Now(id,level,met,-48) }
    private companion object {
        /** Bluetooth'un deneme kimliği; içerik "AN" ile başlar. */
        const val MAKER=0xFFFF
        /** Duyarlılığa göre "değdi" sayılan güç (dBm). */
        val TOP=intArrayOf(-42,-50,-58)
    }
}
