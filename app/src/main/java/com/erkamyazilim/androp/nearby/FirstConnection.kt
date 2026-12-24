package com.erkamyazilim.androp

internal class FirstConnection(val start:Long) {
    val deadline=start+25000
    var attempts=0; private set
    var error=""; private set
    private var limit=Int.MAX_VALUE
    private var stopped=false
    private var endpoint=""
    var waiting=true; private set

    fun begin(id:String,now:Long,discovered:Boolean=false):Boolean {
        if(stopped || !waiting || now>=deadline || discovered && endpoint==id) return false
        waiting=false
        endpoint=id
        attempts++
        return true
    }
    fun fail(number:Int,reason:String,rejection:Boolean):Long? {
        if(stopped || waiting || number!=attempts) return null
        error=reason
        if(rejection) limit=minOf(limit,attempts+2)
        if(attempts>=limit) { stop(); return 0L }
        waiting=true
        return when(attempts) { 1->600L; 2->1200L; else->2000L }
    }
    fun expire(now:Long)=now>=deadline && stop()
    fun stop():Boolean {
        if(stopped) return false
        stopped=true
        return true
    }
    fun receives(local:String,remote:String)=!stopped && local>remote
}
