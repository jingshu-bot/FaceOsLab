package com.faceoslab.app

import android.app.Instrumentation
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.camera.view.PreviewView
import com.faceoslab.app.experiment.CameraTrial
import com.faceoslab.app.perf.MetricsRecorder
import com.faceoslab.app.sched.FramePolicy
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Explicit, attended benchmark. Export timings only; never export portraits or identities. */
object ScheduleCameraCapture {
    fun run(test:Instrumentation,phase:String) {
        val ctx=test.targetContext
        val host=launchStudy(test)
        val worker=Executors.newSingleThreadExecutor()
        val repeatStudy=phase!="scheduleCamera"
        val rounds=if(repeatStudy)3 else 1
        val seconds=if(repeatStudy)15 else 10
        val interval=if(phase=="cameraDaily")120L else 0L
        val dir=if(repeatStudy) File(ctx.getExternalFilesDir(null),"peer-"+System.currentTimeMillis()).apply {check(mkdirs())}
            else ctx.getExternalFilesDir(null)
        val headers=listOf("seq","event","t_ns","frame_ns","stage_ms","e2e_ms","cpu_pct","pss_kb")
        val file=File(dir,"schedule-camera-${System.currentTimeMillis()}.csv")
        if(!repeatStudy)file.writeText("policy,"+headers.joinToString(",")+"\n")
        else File(dir,"device.txt").writeText("${android.os.Build.MODEL} v${BuildConfig.VERSION_NAME} $phase intervalMs=$interval seconds=$seconds rounds=$rounds\n")
        var trial:CameraTrial?=null
        try {
            val ready=CompletableFuture<Unit>()
            test.runOnMainSync {
                host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val button=Button(host).apply {
                    text="单人入镜 · 手机保持一臂远\n\n点击开始约 ${rounds*3*(seconds+5)} 秒前摄对照\n"+
                        if(interval==0L)"不限速压力组" else "120 ms 日常采样组"
                    textSize=20f
                    setTextColor(-1)
                    setBackgroundColor(0xff6546a2.toInt())
                    setOnClickListener { ready.complete(Unit) }
                }
                host.setContentView(button)
            }
            android.util.Log.i("ScheduleCamera","ready for tap")
            ready.get(150,TimeUnit.SECONDS)
            repeat(rounds) { r->for(i in 0..2) {
                val p=FramePolicy.entries[(r+i)%3]
                val result=CompletableFuture<MetricsRecorder>()
                test.runOnMainSync {
                    host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val preview=PreviewView(host).apply { implementationMode=PreviewView.ImplementationMode.COMPATIBLE }
                    val hint=TextView(host).apply {
                        textSize=17f; setTextColor(-1); setBackgroundColor(0xdd473077.toInt())
                        setPadding(36,112,36,32); text="单人正脸入镜 · 保持一臂距离"
                    }
                    host.setContentView(FrameLayout(host).apply {
                        addView(preview,-1,-1)
                        addView(hint,-1,-2)
                    })
                    preview.post {
                        if(host.isFinishing || host.isDestroyed || result.isDone) return@post
                        var guidance="正脸居中"
                        trial=CameraTrial(host,worker,preview,LabConfig(detectThreads=p.workers,capacity=2,intervalMs=interval),seconds,
                            {left,_,_,full->
                                val stage=left?.let {"剩余 $it 秒 · 完整 $full 帧"} ?: "预热中"
                                hint.text="${r*3+i+1}/${rounds*3}  ${p.title} · $stage\n$guidance"
                            },{guidance=it},{result.complete(it)},{result.completeExceptionally(IllegalStateException(it))},study=p)
                        trial!!.run()
                    }
                }
                val metrics=result.get(45,TimeUnit.SECONDS)
                if(repeatStudy) {
                    val target=File(dir,"$phase-r${r+1}-${p.name}-live.csv")
                    val keys=headers+listOf("epoch","pid","tid","start_ns","done_ns","sent_ns","recv_ns","callback_ns")
                    target.bufferedWriter().use {out->
                        out.appendLine(keys.joinToString(","))
                        metrics.snapshot().forEach {row->out.appendLine(keys.joinToString(","){row.get(it)?.toString().orEmpty()})}
                    }
                } else file.appendText(metrics.snapshot().joinToString("") { row->
                    p.name+","+headers.joinToString(","){row.get(it)?.toString().orEmpty()}+"\n"
                })
                android.util.Log.i("ScheduleCamera","$p ${metrics.stats()}")
            } }
            android.util.Log.i("ScheduleCamera","export=${dir?.name}")
        } finally {
            test.runOnMainSync { trial?.close(); host.finish() }
            worker.shutdown()
        }
    }
}
