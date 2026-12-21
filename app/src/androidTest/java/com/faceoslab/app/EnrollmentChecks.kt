package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.faceoslab.app.data.FaceStore.Registration
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.ui.MainActivity
import java.io.File

/** Run on a disposable emulator with CAMERA granted. Synthetic model callbacks only. */
object EnrollmentChecks {
    fun run(test: Instrumentation) {
        val ctx=test.targetContext
        val before=VerificationHistory(ctx).use {it.count()}
        val screen=test.startActivitySync(Intent(ctx,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun ui(block:()->Unit) {
            var failure:Throwable?=null
            test.runOnMainSync {failure=runCatching(block).exceptionOrNull()}
            failure?.let {throw it}
        }
        fun field(name:String)=screen.javaClass.getDeclaredField(name).apply {isAccessible=true}.get(screen)
        fun views(v:View=screen.findViewById(R.id.root)):List<View> {
            if(!v.isShown)return emptyList()
            return listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap {views(v.getChildAt(it))} else emptyList()
        }
        fun label(value:String)=views().filterIsInstance<TextView>().single {it.text.toString()==value}
        fun click(id:Int)=screen.findViewById<Button>(id).performClick()
        fun screenshot(name:String) {
            test.waitForIdleSync()
            SystemClock.sleep(450)
            val image=test.uiAutomation.takeScreenshot()
            File(ctx.getExternalFilesDir(null),"registration-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            image.recycle()
        }
        var seq=1000L
        fun event(step:Int,warning:String=Registration.SAME_NAME.warning) {
            val b=Bundle().apply {
                putLong("epoch",field("epoch") as Long)
                putLong("seq",++seq)
                putString("event",if(step in 1..2)"enrollment_progress" else "recognized")
                putInt("enroll_step",step)
                putBoolean("enrollment",true)
                putBoolean("enrolled",step==3)
                putString("note",if(step==0)warning else "录入测试")
            }
            screen.javaClass.getDeclaredMethod("handleEvent",Bundle::class.java)
                .apply {isAccessible=true}.invoke(screen,b)
        }
        fun checkList() {
            check(screen.findViewById<View>(R.id.enroll).isShown)
            check(screen.findViewById<View>(R.id.nav_people).isShown)
            check(views().filterIsInstance<TextView>().none {it.text=="开始人脸录入"})
        }
        fun rejectFace() {
            ui {
                checkList()
                click(R.id.enroll)
                views().filterIsInstance<EditText>().single().setText("另一个姓名")
                views().filterIsInstance<CheckBox>().single().performClick()
                label("开始人脸录入").performClick()
            }
            test.waitForIdleSync()
            ui {
                check(field("frames")!=null)
                event(1);event(2);event(0,Registration.SAME_FACE.warning)
                label(Registration.SAME_FACE.warning)
                check(!screen.findViewById<View>(R.id.peoplePage).isShown)
                check(screen.findViewById<View>(R.id.nav_records).isShown)
                check(field("frames")==null && field("enrollmentLabel")==null)
            }
        }
        try {
            ui {
                click(R.id.nav_people)
                click(R.id.enroll)
                val submit=label("开始人脸录入")
                check(!submit.isEnabled)
                views().filterIsInstance<CheckBox>().single().performClick()
                submit.performClick()
                label("请输入姓名")
                views().filterIsInstance<EditText>().single().setText("未知身份")
                submit.performClick()
                label("该名称由系统保留，请输入其他姓名")
                check(field("recognitionRequested")==false)
                views().filterIsInstance<EditText>().single().apply {setText("小林");clearFocus()}
            }
            screenshot("form")
            ui {label("开始人脸录入").performClick()}
            SystemClock.sleep(1500)
            ui {
                label("请正对摄像头")
                check(field("frames")!=null)
                event(0)
                label(Registration.SAME_NAME.warning)
                check(field("recognitionRequested")==false)
                check(views().filterIsInstance<EditText>().single().text.toString()=="小林")
                views().filterIsInstance<ImageButton>().single {it.contentDescription=="返回"}.performClick()
                checkList()
            }
            rejectFace()
            screenshot("duplicate")
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            test.waitForIdleSync()
            rejectFace()
            ui {
                click(R.id.nav_records)
                check(screen.findViewById<View>(R.id.records_shell).isShown)
                check(views().filterIsInstance<TextView>().none {it.text=="开始人脸录入"})
                click(R.id.nav_people)
                checkList()
            }
            rejectFace()
            ui {click(R.id.nav_people);checkList()}
            rejectFace()
            ui {
                views().filterIsInstance<EditText>().single().setText("小林")
                label("开始人脸录入").performClick()
            }
            SystemClock.sleep(1600)
            ui {event(1);label("请向画面左侧轻转");label("←")}
            screenshot("left")
            ui {event(2);label("请向画面右侧轻转");label("→")}
            screenshot("right")
            ui {
                event(3)
                check(field("recognitionRequested")==false)
                label("身份录入成功")
                label("小林")
            }
            screenshot("done")
            ui {
                label("立即核验").performClick()
                check(screen.findViewById<View>(R.id.nav_verify).isSelected)
                check(field("recognitionRequested")==true && field("enrollmentLabel")==null)
                click(R.id.stop_recognition)
            }
            check(VerificationHistory(ctx).use {it.count()}==before)
        } finally { ui {screen.finish()} }
    }
}
