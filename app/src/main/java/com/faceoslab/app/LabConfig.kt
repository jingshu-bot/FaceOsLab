package com.faceoslab.app

import android.os.Bundle
/** Configuration is passed via bind Intent, never read from cross-process preferences. */
data class LabConfig(val dual: Boolean = true, val detectThreads: Int = 1,
    val liveThreads: Int = 1, val capacity: Int = 2, val intervalMs: Long = 120,
    val matchThreshold: Float = 0.60f, val liveThreshold: Float = DEFAULT_LIVE_THRESHOLD,
    val optimized: Boolean = false) {
    fun bundle() = Bundle().apply {
        putBoolean("dual", dual); putInt("detectThreads", detectThreads)
        putInt("liveThreads", liveThreads); putInt("capacity", capacity)
        putLong("intervalMs", intervalMs); putFloat("matchThreshold", matchThreshold)
        putFloat("liveThreshold", liveThreshold); putBoolean("optimized", optimized)
    }
    fun label() = "${if(dual) "dual" else "single"}_d${detectThreads}_l${liveThreads}_q${capacity}_i${intervalMs}_m${matchThreshold}_p${liveThreshold}_${if(optimized) "opt" else "fp32"}"
    companion object {
        const val DEFAULT_LIVE_THRESHOLD = 0.70f
        fun from(b: Bundle) = LabConfig(b.getBoolean("dual", true),
            b.getInt("detectThreads",1).coerceIn(1,4), b.getInt("liveThreads",1).coerceIn(1,2),
            b.getInt("capacity",2).coerceIn(1,8), b.getLong("intervalMs",120).coerceIn(0,1000),
            b.getFloat("matchThreshold",.6f).coerceIn(-1f,1f),
            b.getFloat("liveThreshold",DEFAULT_LIVE_THRESHOLD).coerceIn(0f,1f), b.getBoolean("optimized"))
    }
}
