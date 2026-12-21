package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.view.WindowManager
import android.widget.*
import androidx.camera.view.PreviewView
import com.faceoslab.app.ui.MainActivity
import com.faceoslab.app.experiment.CameraTrial
import com.faceoslab.app.perf.MetricsRecorder
import java.io.File
import java.util.concurrent.*

object CameraCapture {
    fun run(test:Instrumentation) {
        val context=test.targetContext
        val activity=test.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val result=CompletableFuture<MetricsRecorder>()
        val disk=Executors.newSingleThreadExecutor()
        var trial:CameraTrial?=null
        try {
            test.runOnMainSync {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val view=PreviewView(activity)
                val hint=TextView(activity).apply { textSize=18f;setTextColor(-1);setBackgroundColor(0xdd473077.toInt());setPadding(36,60,36,40);text="请单人入镜 · 保持正脸" }
                (activity.findViewById<FrameLayout>(android.R.id.content)).apply {
                    addView(view,-1,-1)
                    addView(hint,-1,-2)
                }
                view.post {
                    trial=CameraTrial(activity,disk,view,LabConfig(),10,{left,_,_,full->
                        hint.text="正脸入镜 · "+(left?.let {"剩余 $it 秒 · 完整 $full 帧"}?:"预热中")
                    },{hint.text=it},{result.complete(it)},{result.completeExceptionally(IllegalStateException(it))})
                    trial!!.run()
                }
            }
            val metrics=result.get(42,TimeUnit.SECONDS)
            val file=metrics.export(context)
            file.copyTo(File(context.filesDir,"camera160.csv"),overwrite=true)
            check((metrics.stats()?.full?:0)>0) {"未取得完整身份帧"}
        } finally {
            test.runOnMainSync {trial?.close();activity.finish()}
            disk.shutdown()
        }
    }
}
