package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.*
import android.view.*
import android.widget.*
import com.faceoslab.app.ai.ImageOps
import com.faceoslab.app.data.*
import com.faceoslab.app.equipment.*
import com.faceoslab.app.ui.MainActivity
import java.io.File

/** Only for a disposable emulator with empty storage. No inference or real identities. */
object RecordPageChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        check(Build.HARDWARE in listOf("ranchu","goldfish") || Build.MODEL.contains("sdk",true))
        val now=System.currentTimeMillis()
        val minute=60_000L
        val faces=FaceStore(ctx)
        EquipmentStore(ctx).use { db ->
            VerificationHistory(ctx).use { history ->
                check(faces.names().isEmpty() && history.count()==0L && db.entries().isEmpty())
                for((i,name) in listOf("小林","陈晨","周遥").withIndex())
                    check(faces.enroll(name,FloatArray(512){if(it==i)1f else 0f}))
                val image=ctx.assets.open("public_faces/astronaut.jpg").use {BitmapFactory.decodeStream(it)}
                val crop=Bitmap.createScaledBitmap(Bitmap.createBitmap(image,124,2,204,204),112,112,true)
                PersonAvatar.save(ctx,"小林",ImageOps.bytes(crop,false))
                val roster=db.roster()
                val returned=db.reserve(Station.SCOPE,"陈晨",roster.getValue("陈晨"),0,30,now-35*minute,immediateRecord="start")
                val active=db.reserve(Station.SCAN,"小林",roster.getValue("小林"),15,30,now-18*minute)
                db.finish(returned.id,true,"陈晨",now-10*minute)
                check(db.claim(Station.SCAN,active.id,"小林","claim",now-3*minute+7000).granted)
                val next=db.reserve(Station.PRINT,"周遥",roster.getValue("周遥"),30,30,now-minute)
                fun add(id:String,ago:Int,purpose:String,b:Booking?=null,pass:Boolean=true) {
                    history.append(Bundle().apply {
                        putString("record_id",id);putLong("recorded_at_ms",now-ago*minute)
                        putString("decision",if(pass)"passed" else "live_failed")
                        putString("note",b?.name ?: "未确认");putBoolean("passed",pass)
                        putString("purpose",purpose);putDouble("round_ms",1273.0)
                        putString("details",if(pass)"""{"version":1,"valid_frames":3,"live_observations":4}"""
                            else """{"version":1,"last_live_score":0.312}""")
                        if(pass){putDouble("score",0.932);putDouble("similarity",0.841)}
                        if(b!=null){putString("device",b.station.name);putLong("booking_id",b.id)}
                    })
                }
                add("start",35,"immediate",returned);add("apply",18,"apply",active)
                add("return",10,"return",returned);add("fail",6,"standalone",pass=false)
                add("claim",3,"equipment",active);add("future",1,"apply",next)
                check(history.totals(now-20*minute,now)==(5L to 4L))
                check(history.applicationChecks(listOf(active.id))[active.id]==now-18*minute)
            }
        }
        val screen=test.startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun ui(block:()->Unit) {
            var failure:Throwable?=null
            test.runOnMainSync {failure=runCatching(block).exceptionOrNull()}
            failure?.let {throw it}
        }
        fun tap(id:Int)=ui {check(screen.findViewById<View>(id).performClick())}
        fun grab(name:String) {
            test.waitForIdleSync();SystemClock.sleep(700)
            val photo=test.uiAutomation.takeScreenshot()
            File(ctx.getExternalFilesDir(null),"records-$name.png").outputStream().use {
                check(photo.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            photo.recycle()
        }
        fun back(){test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);SystemClock.sleep(400)}
        val list=screen.findViewById<LinearLayout>(R.id.records_list)
        fun detail(index:Int) {
            ui {
                val group=list.getChildAt(index) as ViewGroup
                val row=group.getChildAt(group.childCount-1) as ViewGroup
                check(row.getChildAt(row.childCount-1).performClick())
            }
        }
        try {
            tap(R.id.nav_records);grab("list")
            ui {
                check(list.childCount==6)
                val field=screen.findViewById<EditText>(R.id.record_query)
                field.setText("小林");check(list.childCount==2)
                field.setText("无此人");check(screen.findViewById<View>(R.id.records_empty).isShown)
                field.setText("")
            }
            detail(1);grab("pass");back()
            detail(2);grab("fail");back()
            tap(R.id.records_export);grab("export");back()
            tap(R.id.records_applications);grab("requests")
            tap(R.id.records_usage);grab("usage")
            ui {
                val records=screen.findViewById<LinearLayout>(R.id.equipment_records)
                check(records.childCount>=3)
                val card=records.getChildAt(1)
                val visible=android.graphics.Rect()
                check(card.getGlobalVisibleRect(visible) && visible.height()>card.height/2)
                check(card.performClick())
            }
            test.waitForIdleSync();SystemClock.sleep(500)
            ui {check(screen.findViewById<View>(R.id.equipmentPage).isShown)}
            back()
            ui {check(screen.findViewById<View>(R.id.equipment_records).isShown)}
        } finally {ui {screen.finish()}}
    }
}
