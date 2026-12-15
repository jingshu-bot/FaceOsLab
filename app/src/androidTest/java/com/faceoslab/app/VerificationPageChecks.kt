package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import com.faceoslab.app.ai.ImageOps
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.ui.MainActivity
import java.io.File

/** Disposable, empty emulator only. Camera preview is real, inference events are fixtures. */
object VerificationPageChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val name="演示用户"
        check(android.os.Build.MODEL.contains("sdk",true) || android.os.Build.HARDWARE in listOf("ranchu","goldfish"))
        check(VerificationHistory(ctx).use {it.count()}==0L && PersonAvatar.load(ctx,name)==null)
        val screen=test.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun ui(block:()->Unit) {
            var error:Throwable?=null
            test.runOnMainSync { error=runCatching(block).exceptionOrNull() }
            error?.let {throw it}
        }
        fun field(key:String)=screen.javaClass.getDeclaredField(key).apply {isAccessible=true}.get(screen)
        fun view(id:Int)=screen.findViewById<View>(id)
        fun tap(id:Int) {
            val v=view(id)
            check(v.isShown && v.isEnabled && v.performClick())
        }
        fun snap(key:String) {
            SystemClock.sleep(500);test.waitForIdleSync()
            val image=test.uiAutomation.takeScreenshot()
            File(ctx.getExternalFilesDir(null),"verify-$key.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            image.recycle()
        }
        fun sample(i:Int) {
            val b=Bundle().apply {
                putString("event","recognized");putString("note",name)
                putLong("epoch",field("epoch") as Long);putLong("seq",100000L+i)
                putLong("frame_ns",SystemClock.elapsedRealtimeNanos()-(3-i)*200_000_000L)
                putDouble("score",.9);putDouble("similarity",.84)
                putFloatArray("embedding",FloatArray(512){if(it==0)1f else 0f})
            }
            screen.javaClass.getDeclaredMethod("handleEvent",Bundle::class.java).apply {isAccessible=true}.invoke(screen,b)
        }
        try {
            val image=ctx.assets.open("public_faces/astronaut.jpg").use {BitmapFactory.decodeStream(it)}
            val crop=Bitmap.createScaledBitmap(Bitmap.createBitmap(image,124,2,204,204),112,112,true)
            PersonAvatar.save(ctx,name,ImageOps.bytes(crop,false))
            ui {tap(R.id.nav_verify)}
            snap("ready")
            ui {tap(R.id.permission)}
            SystemClock.sleep(1300)
            ui {(field("frames") as AutoCloseable).close()}
            SystemClock.sleep(350)
            ui {
                sample(1);sample(2)
                check(screen.findViewById<TextView>(R.id.verify_state_title).text=="正在确认身份")
                check(view(R.id.stop_recognition).isShown)
            }
            snap("live")
            ui {sample(3)}
            repeat(40) {
                if(!view(R.id.verify_record).isShown)SystemClock.sleep(100)
            }
            snap("passed")
            ui {
                check(!view(R.id.stop_recognition).isShown)
                check(view(R.id.verification_mode).isShown)
                check(view(R.id.verify_record).right<view(R.id.permission).left)
                check(screen.findViewById<TextView>(R.id.verify_state_title).text=="演示用户，核验通过")
                tap(R.id.verify_record)
            }
            SystemClock.sleep(450)
            test.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            SystemClock.sleep(400)
            ui {tap(R.id.permission)}
            SystemClock.sleep(700)
            ui {tap(R.id.stop_recognition)}
            check(VerificationHistory(ctx).use {it.count()}==1L)
        } finally {
            ui {screen.finish()}
            PersonAvatar.delete(ctx,name)
        }
    }
}
