package com.faceoslab.app

import android.app.AlertDialog
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.RadioButton
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.equipment.*
import com.faceoslab.app.ui.MainActivity
import java.io.File

/** Disposable emulator only. Exercise UI states with local fixtures, no camera or model results. */
object EquipmentPageChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val db=EquipmentStore(ctx)
        val faces=FaceStore(ctx)
        val names=listOf("小林","陈晨","叶宁","张然","周遥")
        check(db.entries().isEmpty() && faces.names().isEmpty())
        val history=VerificationHistory(ctx).use {it.count()}
        val screen=test.startActivitySync(Intent(ctx,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun ui(block:()->Unit) {
            var failure:Throwable?=null
            test.runOnMainSync {failure=runCatching(block).exceptionOrNull()}
            failure?.let {throw it}
        }
        fun field(obj:Any,key:String)=obj.javaClass.getDeclaredField(key).apply {isAccessible=true}.get(obj)
        val eq=field(screen,"equipment") as EquipmentController
        val root=screen.findViewById<View>(R.id.equipmentPage)
        fun descendants(v:View):List<View> = listOf(v)+if(v is ViewGroup)
            (0 until v.childCount).flatMap {descendants(v.getChildAt(it))} else emptyList()
        fun tap(title:String,parent:View=root) {
            ui {
                val item=descendants(parent).filterIsInstance<Button>().single {it.text==title}
                check(item.isShown && item.isEnabled){title}
                val handled=item.performClick()
                check(if(item is RadioButton)item.isChecked else handled){title}
            }
        }
        fun select(device:Station) {
            ui {
                check(descendants(root).single {it.contentDescription?.startsWith(device.title+" · ")==true}.performClick())
                check(eq.station==device)
            }
        }
        fun waitPage() {
            SystemClock.sleep(650)
            val timeout=SystemClock.elapsedRealtime()+5000
            while(SystemClock.elapsedRealtime()<timeout) {
                var ready=false
                ui {ready=field(eq,"busy")==false}
                if(ready)break
                SystemClock.sleep(100)
            }
            // StationView animates continuously. Wait for the data, not an idle render queue.
            ui {check(field(eq,"busy")==false) {"Equipment data did not settle"}}
            SystemClock.sleep(120)
        }
        fun grab(key:String) {
            waitPage()
            val image=test.uiAutomation.takeScreenshot()
            File(ctx.getExternalFilesDir(null),"station-$key.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            image.recycle()
        }
        try {
            grab("empty")
            tap("录入本人身份")
            ui {
                check(!root.isShown)
                screen.onBackPressedDispatcher.onBackPressed()
                screen.findViewById<Button>(R.id.nav_home).performClick()
            }
            // Finish the returning page's roster read before writing temporary identities.
            waitPage()
            check(field(eq,"busy")==false)
            for((i,n) in names.withIndex())check(faces.enroll(n,FloatArray(512){if(it==i)1f else 0f}))
            val people=db.roster()
            val active=db.reserve(Station.PRINT,names[0],people.getValue(names[0]),0,30,now=System.currentTimeMillis()-660_000L,immediateRecord="fixture-active")
            for(i in 3..4)db.reserve(Station.PRINT,names[i],people.getValue(names[i]),0,60)
            val ready=db.reserve(Station.SCOPE,names[1],people.getValue(names[1]),0,15)
            ui {eq.refresh()}
            grab("overview")
            select(Station.PRINT)
            grab("printer")
            tap("队列 2 人  ›")
            grab("queue")
            ui {eq.back()}
            waitPage()
            tap("查看使用")
            grab("active")
            ui {eq.back()}
            waitPage()
            select(Station.SCOPE)
            grab("scope")
            tap("查看到号申请")
            grab("called")
            ui {eq.back()}
            waitPage()
            select(Station.SCAN)
            tap("设备详情")
            grab("detail")
            ui {
                check(eq.station==Station.SCAN)
                eq.checked(DeviceCheck(DeviceAction.APPLY,Station.SCAN),true,ClaimResult(true,"",null),
                    "fixture-apply",names[2],people.getValue(names[2]))
            }
            waitPage()
            val dialog=field(eq,"options") as AlertDialog
            val box=dialog.window!!.decorView
            tap("15分后",box);tap("30 分钟",box);tap("较高",box)
            grab("apply")
            val submittedAt=System.currentTimeMillis()
            tap("提交申请",box)
            grab("scheduled")
            val application=db.snapshot(Station.SCAN).open.single()
            check(application.priority==2 && application.end-application.start==1800000L)
            check(application.start-900000L in submittedAt..System.currentTimeMillis())
            ui {eq.overview()}
            waitPage()
            select(Station.PRINT)
            tap("查看使用")
            waitPage()
            ui {eq.back()}
            waitPage()
            db.finish(active.id,true,names[0])
            ui {eq.open(active.id)}
            // Let the next person's call notification clear before capturing the receipt.
            waitPage()
            SystemClock.sleep(3500)
            grab("receipt")
            ui {eq.overview()}
            waitPage()
            tap("申请记录  ›")
            grab("records")
            check(screen.findViewById<View>(R.id.equipment_records).isShown)
            check(db.get(ready.id)?.pending==true)
            check(VerificationHistory(ctx).use {it.count()}==history)
        } finally {
            ui {screen.finish()}
            names.forEach {faces.delete(it)}
            db.writableDatabase.delete("booking","name IN (?,?,?,?,?)",names.toTypedArray())
            db.close()
        }
    }
}
