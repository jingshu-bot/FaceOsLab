package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.faceoslab.app.ui.MainActivity
import com.faceoslab.app.ui.SchedulingActivity
import com.faceoslab.app.experiment.SchedulingStudy
import com.faceoslab.app.sched.FramePolicy
import java.io.File

internal fun launchStudy(test: Instrumentation): SchedulingActivity {
    // Launch the regular app from the foreground first, then open its internal study.
    val mainMonitor=test.addMonitor(MainActivity::class.java.name,null,false)
    android.util.Log.i("ScheduleStudy","waiting for foreground launch")
    val main=try { requireNotNull(mainMonitor.waitForActivityWithTimeout(30000)) }
        finally { test.removeMonitor(mainMonitor) }
    test.waitForIdleSync()
    val monitor=test.addMonitor(SchedulingActivity::class.java.name,null,false)
    test.runOnMainSync { main.startActivity(Intent(main,SchedulingActivity::class.java)) }
    val host=try { monitor.waitForActivityWithTimeout(10000) as SchedulingActivity }
        finally { test.removeMonitor(monitor) }
    test.waitForIdleSync()
    return host
}

object SchedulingChecks {
    fun run(test: Instrumentation) = measure(test, null)

    fun foreground(test: Instrumentation) {
        val host = launchStudy(test)
        try {
            lateinit var label: TextView
            test.runOnMainSync {
                host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                label = TextView(host).apply {
                    gravity = Gravity.CENTER
                    text = "准备固定图片测试…"
                    textSize = 20f
                    setTextColor(0xff453578.toInt())
                    setBackgroundColor(0xfff5f2ff.toInt())
                }
                host.setContentView(label)
            }
            measure(test, label)
        } finally {
            test.runOnMainSync { host.finish() }
        }
    }

    private fun measure(test: Instrumentation, label: TextView?) {
        val ctx=test.targetContext
        val results=SchedulingStudy.Load.entries.flatMap { load->
            val repeats=if(load==SchedulingStudy.Load.HIGH) 5 else 3
            val runs=SchedulingStudy.run(ctx,repeats,load,{ false }) {i,n,p->
                label?.post {
                    label.text = "固定图片测试 · $load  $i/$n\n\n$p · " + p.title + "\n\n无需入镜，请保持本页"
                }
                android.util.Log.i("ScheduleStudy","$load $i/$n ${p.name}")
            }
            for(p in FramePolicy.entries) {
                val group=runs.filter {it.policy==p}
                check(group.size==repeats)
                val s=SchedulingStudy.Stats(group)
                check(s.done+s.skipped+s.evicted+s.rejected==s.total)
                if(p!=FramePolicy.LATEST) check(s.evicted==0)
                if(p!=FramePolicy.DUAL) check(s.skipped==0)
                check(group.all {round->round.frames.all {it.workers==p.workers}})
            }
            runs
        }
        File(ctx.getExternalFilesDir(null),"schedule.csv").writeText(
            SchedulingStudy.HEADER+"\n"+results.joinToString("\n") {it.csv()}+"\n")
    }
}
