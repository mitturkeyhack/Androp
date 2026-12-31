package com.erkamyazilim.androp

import android.net.wifi.WifiManager
import android.os.SystemClock
import com.erkamyazilim.androp.link.Lan
import com.erkamyazilim.androp.link.LanFace
import com.erkamyazilim.androp.link.LanHost
import com.erkamyazilim.androp.link.LanLine
import com.erkamyazilim.androp.link.LinkBroken
import com.erkamyazilim.androp.link.Lobby
import com.erkamyazilim.androp.link.Wire
import kotlinx.coroutines.*

internal fun network(id:String?)=id?.startsWith("ag:")==true
internal fun wired(id:String?)=id==CABLE || network(id)
internal fun safePart(s:String)=s.isNotBlank() && s!="." && s!=".." && s.none { it<' ' || it in "/\\:" }
internal fun Item.safeLan()=safePart(name) && safePart(id) && apkParts.all(::safePart) &&
    (folder.isEmpty() || folder.split('/','\\').all(::safePart)) && sources.isEmpty()

internal fun List<Item>.safeManifest():Boolean {
    var total=0L
    for(row in this) {
        if(!row.safeLan() || row.size !in 0..(Long.MAX_VALUE-total)) return false
        total+=row.size
    }
    return true
}

internal class LanLink(private val repo:TransferRepository) {
    private var task:Job?=null
    private var host:LanHost?=null
    private var calling=""
    private val seen=mutableMapOf<String,Long>()
    private var selected:Wire?=null
    /** Ağdaki biri art arda bağlanıp susarsa hatlar birikip belleği doldurmasın. */
    private val lobby=Lobby<Wire>(4) { it.fail(LinkBroken("Yer kalmadı")) }
    val wire get()=selected?.takeIf { repo.current.connected && network(repo.current.peer?.endpoint) }

    fun sync(on:Boolean) {
        if(!on) {
            task?.cancel(); task=null; host=null; calling=""
            seen.keys.forEach(repo::removePeer); seen.clear()
            return
        }
        if(task?.isActive==true) return
        val state=repo.current
        if(!state.incoming && network(state.peer?.endpoint) && selected==null) calling=state.peer!!.id
        task=repo.scope.launch(Dispatchers.IO) {
            val job=coroutineContext.job
            val lock=runCatching { repo.app.getSystemService(WifiManager::class.java)?.createMulticastLock("Androp")?.apply { acquire() } }.getOrNull()
            try {
                while(isActive) {
                    val h=runCatching { LanHost(
                        me={ repo.config.run { LanFace(id,name,color,"phone") } },
                        peer={ com.erkamyazilim.androp.link.Peer(repo.config.endpoint,"") },
                        seen={ s -> repo.scope.launch(Dispatchers.Main) {
                            if(job.isActive) {
                                val f=s.face; val endpoint="ag:"+f.id
                                if(seen.size<64 || endpoint in seen) {
                                    val fresh=seen.put(endpoint,SystemClock.elapsedRealtime())==null
                                    val p=Peer(endpoint,f.name,f.color,f.id,f.sort)
                                    if(fresh || repo.current.stage==Stage.Home && p !in repo.current.peers) repo.found(p)
                                }
                            }
                        } },
                        line={ l -> repo.scope.launch(Dispatchers.Main) { if(job.isActive) attach(l,job) else l.wire.close() } },
                        lost={ w,_ -> repo.scope.launch(Dispatchers.Main) { lost(w) } }
                    ) }.getOrNull()
                    if(h==null) { delay(1500); continue }
                    try {
                        withContext(Dispatchers.Main) {
                            host=h
                            if(calling.isNotEmpty()) h.call(calling)
                            while(isActive) {
                                delay(500)
                                seen.entries.removeAll { (id,t) ->
                                    (SystemClock.elapsedRealtime()-t>=5000).also { if(it) repo.removePeer(id) }
                                }
                            }
                        }
                    } finally { h.close() }
                }
            } finally { runCatching { lock?.release() } }
        }
    }

    fun join(id:String) {
        if(selected!=null || calling.isNotEmpty() || repo.current.peer?.endpoint!=id || repo.current.incoming) return
        calling=id.removePrefix("ag:")
        host?.call(calling)
    }
    fun leave() {
        host?.hush(); calling=""
        val w=selected ?: return
        selected=null
        w.send(CableLink.LEAVE); w.close()
    }
    private fun lost(w:Wire) {
        lobby.leave(w)
        if(w!==selected) return
        selected=null
        repo.current.peer?.endpoint?.let { if(network(it)) repo.lost(it) }
    }

    private fun attach(l:LanLine,job:Job) {
        val w=l.wire
        val name=w.peer?.name.orEmpty()
        val id=name.substringAfterLast('|')
        val endpoint="ag:$id"
        val p=repo.engine.peer(endpoint,name)?.copy(sort=repo.current.peers.find { it.endpoint==endpoint }?.sort ?: "pc")
        if(!w.alive || p==null || !id.matches(Regex("[A-Za-z0-9-]{8}")) || id==repo.config.id || p.name.isBlank() || p.name.length>60 || p.name.any { it<' ' } || selected!=null) {
            w.send(CableLink.NO); w.close(); return
        }
        val caller=calling==id && repo.current.peer?.endpoint==endpoint && !repo.current.incoming
        val salt=Lan.salt()
        var commit:ByteArray?=null
        var ready=false
        val inbox=repo.cable.Inbox(w,true)
        if(caller) {
            selected=w; calling=""; host?.hush()
            w.send(CableLink.JOIN,Lan.commit(salt))
        }
        else lobby.enter(w)
        var ended=false
        val timer=repo.scope.launch { delay(6000); ended=true; w.close() }
        // Denetim ana iş parçacığında sıralıdır; gövde okuma hattında kalır.
        w.listen { type,b,from,n ->
            if(ready && type in CableLink.TEXT..CableLink.BODY) {
                check(!ended)
                inbox.take(type,b,from,n)
            }
            else runBlocking(Dispatchers.Main) {
                check(w.alive && !ended)
                when {
                    type==CableLink.LEAVE && n==0 || type==CableLink.NO && caller && !ready && n==0 -> {
                        ended=true; timer.cancel(); lost(w); w.close()
                    }
                    !caller && commit==null && type==CableLink.JOIN && n==32 -> {
                        if(!job.isActive || selected!=null || !repo.allow(p,true)) {
                            ended=true; timer.cancel(); w.send(CableLink.NO); w.close()
                        } else {
                            selected=w; lobby.leave(w); commit=b.copyOfRange(from,from+n)
                            w.send(CableLink.YES,salt)
                        }
                    }
                    !ready && selected===w && n==16 && repo.current.peer?.endpoint==endpoint &&
                        type==(if(caller) CableLink.YES else OPEN) -> {
                        val other=b.copyOfRange(from,from+n)
                        if(caller) w.send(OPEN,salt) else check(Lan.kept(checkNotNull(commit),other))
                        repo.engine.link=if(caller) Lan.code(l.binding,salt,other) else Lan.code(l.binding,other,salt)
                        timer.cancel(); ready=true
                        repo.connected(endpoint)
                    }
                    else -> error("Geçersiz ağ iletisi")
                }
            }
        }
    }
    private companion object { const val OPEN=Wire.USER+38 }
}
