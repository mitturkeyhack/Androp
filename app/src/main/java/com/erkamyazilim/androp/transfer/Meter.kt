@file:Suppress("DEPRECATION","MissingPermission")
package com.erkamyazilim.androp

import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.SystemClock.elapsedRealtime
import androidx.core.app.NotificationCompat
import com.google.android.gms.nearby.connection.BandwidthInfo
import kotlinx.coroutines.*
import java.net.NetworkInterface

class Meter(private val app:Androp) {
    private val data=Measurement()
    private val done=CompletableDeferred<Unit>()
    private var job:Job?=null
    private var start=0L
    private var sent=0L
    private var channel:WifiP2pManager.Channel?=null

    fun quality(value:Int) {
        if(done.isCompleted) return
        val name=when(value) {
            BandwidthInfo.Quality.LOW->"LOW"
            BandwidthInfo.Quality.MEDIUM->"MEDIUM"
            BandwidthInfo.Quality.HIGH->"HIGH"
            else->null
        }
        if(data.quality!=name) {
            data.quality=name
            data.changed=elapsedRealtime()-start
            data.trace+="${data.changed/1000}sn $name"
        }
    }
    fun prepared(ms:Long) { data.prepare=ms }
    fun verified(ms:Long) { data.verify+=ms }
    fun read(ms:Long) { data.read+=ms }
    fun sending() { sent=elapsedRealtime() }
    fun part(size:Long,write:Long=0) {
        if(data.incoming) data.write+=write else data.wire+=elapsedRealtime()-sent
        data.bytes+=size
        data.count++
        data.last=size
    }
    private fun counters() {
        if(Build.VERSION.SDK_INT<31) return
        runCatching {
            val values=mutableMapOf<String,Long>()
            for(net in NetworkInterface.getNetworkInterfaces() ?: return) runCatching {
                if(net.isLoopback) return@runCatching
                val name=net.name
                val rx=TrafficStats.getRxBytes(name)
                val tx=TrafficStats.getTxBytes(name)
                if(rx>=0 && tx>=0) values[name]=rx+tx
            }
            data.traffic.sample(values)
        }
    }
    private fun frequencies() {
        runCatching {
            val info=app.getSystemService(WifiManager::class.java)!!.connectionInfo
            if(info.frequency>0) data.wifi=info.frequency
            if(info.linkSpeed>0) data.speed=info.linkSpeed
        }
        if(Build.VERSION.SDK_INT>=29) runCatching {
            val manager=app.getSystemService(WifiP2pManager::class.java)!!
            val c=channel ?: manager.initialize(app,app.mainLooper,null)?.also { channel=it } ?: return
            manager.requestGroupInfo(c) { group ->
                runCatching { if(!done.isCompleted && group!=null && group.frequency>0) data.direct=group.frequency }
            }
        }
    }
    fun begin(incoming:Boolean,cable:Boolean,total:Long) {
        if(job!=null) return
        data.total=total
        data.incoming=incoming
        data.cable=cable
        start=elapsedRealtime()
        data.changed-=start
        job=app.scope.launch(Dispatchers.IO) {
            runCatching {
                try {
                    if(!cable) {
                        counters()
                        do {
                            frequencies()
                            withTimeoutOrNull(2000) { done.await() }
                            counters()
                            data.trace+="${(elapsedRealtime()-start)/1000}sn ${data.bytes/1000000}MB ${data.wifi ?: 0}/${data.direct ?: 0}"
                        } while(isActive && !done.isCompleted)
                    }
                } finally {
                    if(Build.VERSION.SDK_INT>=27) runCatching { channel?.close() }
                }
                done.await()
                ensureActive()
                val text=report()
                app.manager.notify(if(data.broke.isEmpty()) 34 else 35,NotificationCompat.Builder(app,"transfer").setSmallIcon(R.drawable.drop)
                    .setContentTitle(if(data.broke.isEmpty()) "Hız ölçümü" else "Kopma raporu").setContentText(text.lineSequence().first())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text)).build())
            }
        }
    }
    fun finish() {
        data.duration=elapsedRealtime()-start
        done.complete(Unit)
    }
    fun note(text:String) { data.trace+=text }
    /** Kopma: o ana kadarki ölçümü sebebiyle birlikte bildirir. */
    fun broke(why:String) { data.broke=why; if(job!=null) finish() }
    fun cancel() { job?.cancel() }
    fun report():String=runCatching {
        data.report("${Build.MANUFACTURER} ${Build.MODEL}",BuildConfig.VERSION_NAME)
    }.getOrDefault("bilinmiyor")
}
