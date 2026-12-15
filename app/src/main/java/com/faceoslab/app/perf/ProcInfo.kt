package com.faceoslab.app.perf

import android.os.*
import java.io.File

object ProcInfo {
    data class Sample(val pid:Int,val cpu:Long,val at:Long,val pss:Int,val threads:Int) {
        fun description()="pid=$pid threads=$threads PSS=${pss}KB CPU累计=${cpu}ms"
    }
    fun read(): Sample {
        val cpu = Process.getElapsedCpuTime()
        val threads = File("/proc/self/task").list()?.size ?: -1
        val mem = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        return Sample(Process.myPid(),cpu,Events.now(),mem.totalPss,threads)
    }
}
