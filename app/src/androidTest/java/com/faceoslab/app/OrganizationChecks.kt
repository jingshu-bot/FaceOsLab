package com.faceoslab.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.equipment.EquipmentController
import com.faceoslab.app.equipment.EquipmentStore
import com.faceoslab.app.equipment.Station
import com.faceoslab.app.ui.GlassUiController

/** Run only in a disposable emulator. No fabricated inference or successful verification. */
object OrganizationChecks {
    fun run(test: Instrumentation) {
        val context=test.targetContext
        val person="界面流程测试"
        val faces=FaceStore(context)
        check(faces.enroll(person,FloatArray(512) { if(it==4)1f else 0f }))
        var application=-1L
        var activity: Activity?=null
        try {
            application=EquipmentStore(context).use {
                it.reserve(Station.SCAN,person,it.roster().getValue(person),0,15).id
            }
            val before=VerificationHistory(context).use { it.count() }
            activity=test.startActivitySync(Intent().setClassName(context,"com.faceoslab.app.ui.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val screen=activity
            fun field(name: String): Any? {
                val f=screen.javaClass.getDeclaredField(name)
                f.isAccessible=true
                return f.get(screen)
            }
            fun onUi(action: ()->Unit) {
                var failure:Throwable?=null
                test.runOnMainSync {failure=runCatching(action).exceptionOrNull()}
                failure?.let {throw it}
            }
            fun tap(id: Int) {onUi {check(screen.findViewById<View>(id).performClick())};SystemClock.sleep(450)}
            fun current()=(field("glassUi") as GlassUiController).currentPage
            fun descendants(v: View): List<View> = listOf(v)+if(v is ViewGroup)
                (0 until v.childCount).flatMap {descendants(v.getChildAt(it))} else emptyList()
            SystemClock.sleep(1200)
            onUi {
                check(current()=="equipment")
                listOf(R.id.nav_home,R.id.nav_verify,R.id.nav_records,R.id.nav_people,R.id.nav_system)
                    .forEach {check(screen.findViewById<Button>(it).isShown)}
                check(descendants(screen.findViewById(R.id.equipmentPage)).filterIsInstance<TextView>()
                    .none {it.text.contains("培训") || it.text.contains("检修")})
            }
            tap(R.id.nav_people);onUi {check(current()=="people")}
            tap(R.id.nav_system);onUi {
                check(current()=="system")
                listOf(R.id.task_monitor_open,R.id.experiment_open,R.id.dispatch_open,R.id.resource_open,R.id.queue_demo,R.id.crash,R.id.demo_cases)
                    .forEach {check(screen.findViewById<View>(it)!=null)}
                check(descendants(screen.findViewById(R.id.systemPage)).filterIsInstance<TextView>()
                    .none {it.text.contains("检修")})
            }
            fun back() {test.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);SystemClock.sleep(350)}
            tap(R.id.task_monitor_open)
            check(current()=="tasks")
            back()
            check(current()=="system")
            tap(R.id.experiment_open)
            tap(R.id.system_simulation)
            onUi {check(screen.findViewById<View>(R.id.queue_demo).isShown)}
            tap(R.id.system_course)
            onUi {
                check(current()=="experiments" && !screen.findViewById<View>(R.id.nav_system).isShown)
                check(descendants(screen.findViewById(R.id.experimentsPage)).filterIsInstance<TextView>()
                    .any {it.text=="信号量限流"})
            }
            back()
            onUi {check(screen.findViewById<View>(R.id.system_offline).isShown)}
            tap(R.id.system_offline)
            tap(R.id.experiment_history)
            back()
            onUi {check(screen.findViewById<View>(R.id.experiment_pick).isShown)}
            back()
            check(current()=="system")
            tap(R.id.system_history)
            back()
            onUi {check(screen.findViewById<View>(R.id.system_course).isShown)}
            tap(R.id.system_monitor)
            tap(R.id.nav_records);tap(R.id.records_applications)
            onUi {check(screen.findViewById<View>(R.id.equipment_records).isShown)}
            onUi {(field("equipment") as EquipmentController).open(application,"records")}
            SystemClock.sleep(600)
            onUi {
                check(current()=="equipment")
                check(descendants(screen.findViewById(R.id.equipmentPage)).filterIsInstance<TextView>()
                    .any {it.text=="到号提醒"})
            }
            onUi {(field("equipment") as EquipmentController).back()}
            SystemClock.sleep(300);onUi {check(current()=="records")}
            tap(R.id.nav_verify)
            onUi {
                check(screen.findViewById<TextView>(R.id.verify_title).text=="身份核验")
                check(!(field("recognitionRequested") as Boolean))
                check(!screen.findViewById<View>(R.id.stop_recognition).isShown)
                R.id.permission.let { id ->
                    val control=screen.findViewById<Button>(id)
                    val visible=android.graphics.Rect()
                    check(control.getGlobalVisibleRect(visible) && visible.height()==control.height) {
                        "Verification controls must be visible without scrolling"
                    }
                }
            }
            tap(R.id.permission)
            onUi {
                check(field("recognitionRequested") as Boolean)
                val stop=screen.findViewById<Button>(R.id.stop_recognition)
                val bounds=android.graphics.Rect()
                check(stop.isEnabled && stop.getGlobalVisibleRect(bounds) && bounds.height()==stop.height)
                check(!screen.findViewById<Button>(R.id.permission).isShown)
            }
            onUi {
                for(id in listOf(R.id.nav_system,R.id.experiment_open,R.id.system_course)) {
                    check(screen.findViewById<View>(id).performClick())
                }
                check(current()=="experiments" && field("recognitionRequested") as Boolean)
                screen.onBackPressed()
                check(current()=="system" && field("recognitionRequested") as Boolean)
            }
            tap(R.id.nav_verify)
            tap(R.id.stop_recognition)
            onUi {check(!(field("recognitionRequested") as Boolean))}
            check(VerificationHistory(context).use {it.count()}==before)
            onUi {(field("equipment") as EquipmentController).open(application,"records")}
            SystemClock.sleep(500)
            onUi {
                val start=descendants(screen.findViewById(R.id.equipmentPage)).filterIsInstance<Button>()
                    .single {it.text=="开始刷脸上机"}
                check(start.isEnabled);start.performClick()
            }
            SystemClock.sleep(1000)
            onUi {
                check(current()=="verify")
                check(field("booking")!=null)
                check(screen.findViewById<TextView>(R.id.verify_context).text.contains(person))
                check(screen.findViewById<View>(R.id.verification_mode).visibility==View.GONE)
            }
            tap(R.id.stop_recognition)
            onUi {check(current()=="equipment");check(field("booking")==null)}
            check(VerificationHistory(context).use {it.count()}==before)
            EquipmentStore(context).use {
                check(it.get(application)?.pending==true)
                check(it.snapshot(Station.SCAN).current==null)
            }
            // Leave a SCAN application, select PRINT and let both asynchronous snapshots finish.
            fun equipmentButtons()=descendants(screen.findViewById(R.id.equipmentPage)).filterIsInstance<Button>()
            fun press(label: String) {
                val deadline=SystemClock.elapsedRealtime()+5000
                while(SystemClock.elapsedRealtime()<deadline) {
                    var clicked=false
                    onUi {
                        val item=equipmentButtons().singleOrNull {it.isShown && it.text.toString()==label}
                        if(item?.isEnabled==true)clicked=item.performClick()
                    }
                    if(clicked)return
                    SystemClock.sleep(80)
                }
                error("设备页面未出现可点击的按钮：$label")
            }
            onUi {(field("equipment") as EquipmentController).back()}
            SystemClock.sleep(500)
            tap(R.id.nav_home)
            onUi {
                val printer=descendants(screen.findViewById(R.id.equipmentPage)).single {
                    it.contentDescription?.startsWith("3D 打印机 · ")==true
                }
                check(printer.performClick())
            }
            press("设备详情")
            onUi {check((field("equipment") as EquipmentController).station==Station.PRINT)}
            press("立即刷脸使用")
            onUi {
                check(current()=="verify")
                check(screen.findViewById<TextView>(R.id.verify_context).text.contains("3D 打印机"))
            }
            tap(R.id.stop_recognition)
            onUi {check(current()=="equipment" && (field("equipment") as EquipmentController).station==Station.PRINT)}
            press("排队或稍后使用")
            onUi {check(current()=="verify")}
            tap(R.id.stop_recognition)
            check(VerificationHistory(context).use {it.count()}==before)
            check(EquipmentStore(context).use {it.snapshot(Station.PRINT).open.isEmpty()})
            tap(R.id.nav_records);tap(R.id.records_usage)
            onUi {
                check(screen.findViewById<View>(R.id.equipment_records).isShown)
                check(screen.findViewById<View>(R.id.record_verifications).visibility==View.GONE)
            }
        } finally {
            activity?.let {test.runOnMainSync {it.finish()}}
            faces.delete(person)
            if(application>0)EquipmentStore(context).use {store->
                store.writableDatabase.execSQL("DELETE FROM booking WHERE id=?",arrayOf(application))
            }
        }
    }
}
