package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.faceoslab.app.ui.SchedulingActivity
import com.faceoslab.app.experiment.SchedulingStudy.Load
import com.faceoslab.app.sched.FramePolicy

/** Run only with a disposable test profile. Exercising replay must not need a camera. */
object ScheduleScreenChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val prefs=ctx.getSharedPreferences("schedule_study",0)
        fun open()=test.startActivitySync(Intent(ctx,SchedulingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val seedLegacy=!prefs.contains("replay") && !prefs.contains("csv")
        if(seedLegacy) prefs.edit().putString("replay","""{"rows":[{},{},{},{},{},{},{}]}""")
            .putString("csv","previous").commit()
        var screen=open()
        fun find(v:View,label:String):TextView? {
            if(v is TextView && v.text.toString().contains(label)) return v
            if(v is ViewGroup) for(i in 0 until v.childCount) find(v.getChildAt(i),label)?.let {return it}
            return null
        }
        fun waitFor(label:String,tap:Boolean=false,timeout:Long=3500) {
            val until=SystemClock.elapsedRealtime()+timeout
            do {
                var found=false
                test.runOnMainSync {
                    val btn=find(screen.window.decorView,label)
                    found=btn!=null && btn.isShown && (!tap || btn.performClick())
                }
                if(found)return
                SystemClock.sleep(100)
            } while(SystemClock.elapsedRealtime()<until)
            error("Missing scheduling control: $label")
        }
        try {
            if(seedLegacy) waitFor("导出旧版 CSV")
            val previous=prefs.getString("csv",null)
            waitFor("五轮对照",true)
            waitFor("停止实验",true)
            waitFor("保留上次")
            check(prefs.getString("csv",null)==previous)
            waitFor("突发",true)
            waitFor("低速 6 帧")
            waitFor("快速演示",true)
            waitFor("导出逐帧",timeout=105_000)
            waitFor("逐帧回放")
            waitFor("下一帧",true)
            waitFor("提交 #1")
            waitFor("上一帧",true)
            waitFor("提交 #0")
            val complete=prefs.getString("csv",null)
            check(complete!!.trim().lines().size==1+Load.BURST.timeline.size*FramePolicy.entries.size)
            test.runOnMainSync {screen.finish()}
            test.waitForIdleSync()
            screen=open()
            waitFor("导出逐帧")
            waitFor("固定双线程")
            test.waitForIdleSync()
            val shot=test.uiAutomation.takeScreenshot()
            if(shot!=null) {
                java.io.File(ctx.getExternalFilesDir(null),"scheduler.png").outputStream().use {
                    shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                }
                shot.recycle()
            }
            waitFor("前摄 · 三组",true)
            waitFor("开始前摄对照")
            waitFor("固定图 · 三组",true)
            waitFor("导出逐帧")
            waitFor("五轮对照",true)
            waitFor("停止实验")
        } finally {
            test.runOnMainSync {screen.finish()}
            test.waitForIdleSync()
        }
    }
}
