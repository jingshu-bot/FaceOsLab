package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import com.faceoslab.app.ai.ImageOps
import com.faceoslab.app.data.*
import com.faceoslab.app.ui.MainActivity
import java.io.File

/** Empty disposable emulator, synthetic histories and vectors. */
object PeoplePageChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val faces=FaceStore(ctx)
        check(Build.HARDWARE in listOf("ranchu","goldfish"))
        check(faces.names().isEmpty() && VerificationHistory(ctx).use {it.count()==0L})
        val screen=test.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val list=screen.findViewById<LinearLayout>(R.id.people_list)
        fun ui(block:()->Unit) {
            var failure:Throwable?=null
            test.runOnMainSync {failure=runCatching(block).exceptionOrNull()}
            failure?.let {throw it}
        }
        fun tap(id:Int)=ui {check(screen.findViewById<View>(id).performClick())}
        fun waitFor(label:String):AccessibilityNodeInfo {
            repeat(40) {
                val match=test.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)?.firstOrNull()
                if(match!=null)return match
                SystemClock.sleep(120)
            }
            error("Missing $label")
        }
        fun back(){test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);SystemClock.sleep(480)}
        fun grab(name:String) {
            test.waitForIdleSync();SystemClock.sleep(500)
            val photo=test.uiAutomation.takeScreenshot()
            File(ctx.getExternalFilesDir(null),"people-$name.png").outputStream().use {
                check(photo.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            photo.recycle()
        }
        fun enroll(name:String,i:Int,n:Int=3) {
            check(faces.enrollMany(name,List(n) {k->FloatArray(512){if(it==i*3+k)1f else 0f}}))
        }
        fun reload() {tap(R.id.nav_home);tap(R.id.nav_people)}
        try {
            tap(R.id.nav_people);waitFor("还没有人员档案");grab("empty")
            enroll("小林",0)
            val image=ctx.assets.open("public_faces/astronaut.jpg").use {BitmapFactory.decodeStream(it)}
            val crop=Bitmap.createScaledBitmap(Bitmap.createBitmap(image,124,2,204,204),112,112,true)
            PersonAvatar.save(ctx,"小林",ImageOps.bytes(crop,false))
            VerificationHistory(ctx).use {db ->
                for((i,name) in listOf("小林","陈晨","周遥","小林同学").withIndex())db.append(Bundle().apply {
                    putLong("recorded_at_ms",System.currentTimeMillis()-i*600000L)
                    putString("record_id","p$i");putString("note",name);putBoolean("passed",true)
                    putString("decision","passed");putString("purpose","standalone")
                })
                check(db.personChecks("小林",0).single().getString("record_id")=="p0")
            }
            reload();waitFor("查看人员档案");grab("solo")
            ui {check(list.getChildAt(0).performClick())}
            waitFor("轻微右转");grab("detail")
            var link=waitFor("查看记录")
            while(!link.isClickable)link=checkNotNull(link.parent)
            check(link.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            waitFor("独立身份核验");back()
            enroll("陈晨",1);enroll("周遥",2);enroll("叶宁",3,1)
            reload();waitFor("共 10 份人脸模板");grab("multi")
            ui {
                check(list.childCount==4)
                val query=screen.findViewById<EditText>(R.id.people_query)
                query.setText("叶");check(list.childCount==1)
                check(list.getChildAt(0).performClick())
            }
            waitFor("未记录");back()
            tap(R.id.enroll);waitFor("开始人脸录入");back()
            waitFor("人员档案")
        } finally {ui {screen.finish()}}
    }
}
