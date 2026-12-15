package com.faceoslab.app.perf

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import java.util.concurrent.Executor

/** CPU counters belong to a PID. A changed binding starts with a fresh baseline. */
class ResourceMeter(private val window:Window,private val worker:Executor) {
    private val main=Handler(Looper.getMainLooper())
    private var cpu=CpuDelta()
    private var generation=0
    private var frames=0
    private var slow=0
    private var attached=false
    private val listener=Window.OnFrameMetricsAvailableListener { _,metrics,_ ->
        val duration=metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val hz=window.decorView.display?.refreshRate ?: 60f
        if(duration>0 && hz>0) {
            frames++
            if(duration>1e9/hz)slow++
        }
    }
    var description="采样中"
        private set
    fun reset(observe:Boolean) {
        generation++;cpu=CpuDelta();frames=0;slow=0
        if(attached)window.removeOnFrameMetricsAvailableListener(listener)
        if(observe)window.addOnFrameMetricsAvailableListener(listener,main)
        attached=observe
    }
    fun sample(service:Bundle,epoch:Long,emit:(Bundle)->Unit) {
        val token=generation
        worker.execute {
            val local=ProcInfo.read()
            main.post {
                if(token!=generation)return@post
                description=local.description()
                val own=cpu.sample(local.pid,local.cpu,local.at)
                val other=service.getInt("pid")
                val remote=if(other==local.pid)0.0 else cpu.sample(other,service.getLong("cpu_ms"),service.getLong("sample_ns"))
                val pss=local.pss+if(other==local.pid)0 else service.getInt("pss_kb")
                emit(Events.make(0,epoch,"resources").apply {
                    if(own!=null && remote!=null)putDouble("cpu_pct",own+remote)
                    putInt("pss_kb",pss);putInt("slow_frames",slow);putInt("ui_frames",frames)
                    putInt("main_pss",local.pss);putInt("ai_pid",other)
                    own?.let { putDouble("main_cpu",it) }
                    if(other!=local.pid && remote!=null)putDouble("ai_cpu",remote)
                })
            }
        }
    }
}
