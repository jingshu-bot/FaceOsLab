package com.faceoslab.app.perf

import android.os.*
import java.io.File

object ProcInfo {
    fun summary(): String {
        val cpu = Process.getElapsedCpuTime()
        val threads = File("/proc/self/task").list()?.size ?: -1
        val mem = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        return "pid=${Process.myPid()} threads=$threads PSS=${mem.totalPss}KB CPU累计=${cpu}ms"
    }
}
