package com.faceoslab.app.perf

import android.os.*
import android.util.Log

object Events {
    fun now() = SystemClock.elapsedRealtimeNanos()
    fun make(seq: Long, epoch: Long, event: String, note: String = "") = Bundle().apply {
        putLong("seq", seq); putLong("epoch", epoch); putString("event", event)
        putLong("t_ns", now()); putInt("pid", Process.myPid()); putInt("tid", Process.myTid())
        putString("note", note)
    }
    fun log(b: Bundle) { Log.i("FaceOsLab", "seq=${b.getLong("seq")} event=${b.getString("event")} pid=${b.getInt("pid")} tid=${b.getInt("tid")} t=${b.getLong("t_ns")} ${b.getString("note")}") }
    inline fun <T> trace(name: String, block: () -> T): T {
        Trace.beginSection(name)
        return try { block() } finally { Trace.endSection() }
    }
}
