package com.faceoslab.app.perf

/** A measurement covers elapsed foreground time, including quiet intervals. */
class PerformanceWindow(val start:Long) {
    private val detections=hashSetOf<Long>()
    private val results=linkedMapOf<Long,Double>()
    private val stages=mutableMapOf<String,MutableList<Double>>()
    private var stop=0L
    fun end(at:Long) { if(stop==0L)stop=at }
    fun add(kind:String,seq:Long,at:Long,frame:Long,ms:Double) {
        if(stop!=0L || at<start || frame<start || seq<=0)return
        if(kind=="detect_end" && !detections.add(seq))return
        if(kind=="display" && at>=frame)results.putIfAbsent(seq,(at-frame)/1e6)
        if(ms.isFinite())stages.getOrPut(kind){mutableListOf()}.add(ms)
    }
    fun snapshot(at:Long): Stats {
        val seconds=((stop.takeIf {it>0} ?: at)-start).coerceAtLeast(0)/1e9
        fun fps(n:Int)=if(seconds>0)n/seconds else null
        fun mean(vararg keys:String)=keys.flatMap {stages[it].orEmpty()}.takeIf{it.isNotEmpty()}?.average()
        val sorted=results.values.sorted()
        fun pct(p:Double)=sorted.getOrNull(kotlin.math.ceil(p*sorted.size).toInt()-1)
        return Stats(seconds,detections.size,results.size,fps(detections.size),fps(results.size),
            sorted.takeIf {it.isNotEmpty()}?.average(),pct(.5),pct(.95),mean("detect_end"),mean("live_pass","live_fail"),mean("recognized"))
    }
    data class Stats(val seconds:Double,val detected:Int,val full:Int,val detectFps:Double?,val fullFps:Double?,
        val latency:Double?,val median:Double?,val p95:Double?,val detect:Double?,val live:Double?,val match:Double?)
}

class CpuDelta {
    private val previous=mutableMapOf<Int,Pair<Long,Long>>()
    fun sample(pid:Int,cpuMs:Long,ns:Long):Double? {
        val old=previous.put(pid,cpuMs to ns) ?: return null
        if(ns<=old.second || cpuMs<old.first)return null
        return (cpuMs-old.first)*1e8/(ns-old.second)
    }
}
