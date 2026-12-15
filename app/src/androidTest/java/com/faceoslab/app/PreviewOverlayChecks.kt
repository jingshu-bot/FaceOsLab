package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.faceoslab.app.ai.ScrfdDetector
import com.faceoslab.app.camera.DetectionFrame
import com.faceoslab.app.ui.MainActivity
import com.faceoslab.app.ui.OverlayView
import com.faceoslab.app.ui.VerificationPanel
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** A public still behind the actual overlay, without registering or verifying anyone. */
object PreviewOverlayChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val photo=ctx.assets.open("public_faces/astronaut.jpg").use { BitmapFactory.decodeStream(it) }
        val input=Bitmap.createBitmap(photo,116,0,252,244)
        val detector=ScrfdDetector(ctx)
        val frame=try {
            val start=SystemClock.elapsedRealtimeNanos()
            val faces=detector.detect(input)
            DetectionFrame(1,input.width,input.height,faces,(SystemClock.elapsedRealtimeNanos()-start)/1e6)
        } finally { detector.close() }
        val face=frame.faces.single()
        val activity=test.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun ui(block:()->Unit) {
            var failure:Throwable?=null
            test.runOnMainSync { failure=runCatching(block).exceptionOrNull() }
            failure?.let { throw it }
        }
        val panel=activity.javaClass.getDeclaredField("panel").apply { isAccessible=true }.get(activity) as VerificationPanel
        val overlay=activity.findViewById<OverlayView>(R.id.overlay)
        val timing=activity.findViewById<TextView>(R.id.verify_local)
        try {
            ui {
                activity.findViewById<View>(R.id.nav_verify).performClick()
                val parent=overlay.parent as FrameLayout
                val still=ImageView(activity).apply {
                    setImageBitmap(input)
                    scaleType=ImageView.ScaleType.CENTER_CROP
                    scaleX=-1f
                    contentDescription="公开图片检测测试"
                }
                parent.addView(still,parent.indexOfChild(overlay),FrameLayout.LayoutParams(-1,-1))
                panel.controls(true,false,null,false,null,null)
                panel.message("公开图片检测测试","仅检查绘制位置，不进行身份核验",0,0)
            }
            test.waitForIdleSync()
            ui {
                val w=overlay.width
                val h=overlay.height
                val scale=maxOf(w.toFloat()/input.width,h.toFloat()/input.height)
                fun x(a:Float)=(w/2f+(input.width/2f-a)*scale).roundToInt()
                fun y(b:Float)=(h/2f+(b-input.height/2f)*scale).roundToInt()
                val pixels=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                fun render() { pixels.eraseColor(0);overlay.draw(Canvas(pixels)) }
                fun marked(a:Float,b:Float)=pixels.getPixel(x(a),y(b))==0xff67ffdc.toInt()
                panel.showDetection(frame)
                render()
                check(timing.isShown && timing.text==String.format(Locale.ROOT,"检测 %.1f ms",frame.ms))
                check(marked(face.left,(face.top+face.bottom)/2))
                for(k in 0 until 10 step 2)check(marked(face.kps[k],face.kps[k+1])) { "Landmark ${k/2} missing" }
                panel.showDetection(frame.copy(faces=emptyList()))
                render()
                check(!marked(face.kps[4],face.kps[5]))
                pixels.recycle()
                panel.showDetection(frame)
            }
            // The main looper can be idle before the new overlay has reached the display.
            SystemClock.sleep(400)
            val shot=test.uiAutomation.takeScreenshot()
            ui { check(timing.text.contains("ms")) { "Detection expired before screenshot" } }
            File(ctx.getExternalFilesDir(null),"preview-overlay.png").outputStream().use {
                check(shot.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            shot.recycle()
            SystemClock.sleep(1600)
            ui { check(!timing.text.contains("ms")) }
        } finally {
            ui { activity.finish() }
        }
    }
}
