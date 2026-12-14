package com.faceoslab.app

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.equipment.EquipmentStore
import com.faceoslab.app.equipment.Station
import com.faceoslab.app.report.ReportOptions
import com.faceoslab.app.report.ReportWriter
import java.io.File
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object EquipmentChecks {
    fun run(target: Context) {
        val token = UUID.randomUUID().toString()
        val folder = File(target.cacheDir,token).apply { check(mkdirs()) }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = folder
        }
        val db = "equipment-$token.db"
        val station = Station.SCAN
        val pool = Executors.newFixedThreadPool(2)
        try {
            val faces = FaceStore(context)
            check(faces.enroll("甲",FloatArray(512) { 0.1f }))
            check(faces.enroll("乙",FloatArray(512) { 0.2f }))
            val now = System.currentTimeMillis()
            val reservation = EquipmentStore(context,db).use { store ->
                val people = store.roster()
                val a = people.getValue("甲")
                val b = people.getValue("乙")
                store.reserve(station,"甲",a,0,15,now)
                check(runCatching { store.reserve(Station.PRINT,"甲",a,0,15,now) }.isFailure)
                store.reserve(station,"乙",b,0,30,now)
                val (first,second) = store.snapshot(station).open
                store.claim(station,first.id,"甲","untrained")
                check(store.snapshot(station).current == null)
                store.training(station,b,true)
                check(store.snapshot(station).next == second)
                store.training(station,a,true)
                store.claim(station,second.id,"乙","out-of-order")
                store.claim(station,first.id,"乙","wrong-person")
                store.maintenance(station,true)
                store.claim(station,first.id,"甲","maintenance")
                check(store.snapshot(station).current == null)
                store.maintenance(station,false)
                val barrier = CyclicBarrier(2)
                val attempts = (1..2).map { i ->
                    pool.submit<String> {
                        EquipmentStore(context,db).use {
                            barrier.await(5,TimeUnit.SECONDS)
                            it.claim(station,first.id,"甲","grant-$i")
                        }
                    }
                }
                check(attempts.map { it.get(15,TimeUnit.SECONDS) }.count { it.startsWith("上机成功") } == 1)
                check(runCatching { store.maintenance(station,true) }.isFailure)
                first
            }
            EquipmentStore(context,db).use { store ->
                val live = requireNotNull(store.snapshot(station).current)
                check(live.id == reservation.id)
                store.finish(live.id,true,live.entered+5000)
                val receipt = store.receipt(live.id)
                check(receipt.elapsed(now) == 5000L)
                val row = Bundle().apply {
                    putString("record_id",receipt.verification)
                    putBoolean("passed",true)
                    putString("decision","passed")
                    putString("note",receipt.name)
                    putLong("recorded_at_ms",receipt.entered)
                }
                val pdf = ReportWriter(context,"共享设备使用单","模拟设备测试",ReportOptions()).use {
                    it.equipment(receipt,row)
                    it.save()
                }
                val header = ByteArray(4)
                check(pdf.inputStream().use { it.read(header) } == 4 && String(header) == "%PDF")
                val next = requireNotNull(store.snapshot(station).next)
                check(next.name == "乙")
                store.claim(station,next.id,"乙","second")
                val expired = store.snapshot(station,next.end)
                check(expired.open.isEmpty() && expired.recent.first().state == "到期归还")
                faces.delete("甲")
                faces.enroll("甲",FloatArray(512) { 0.3f })
                check(store.roster().getValue("甲") !in expired.trained)
            }
        } finally {
            pool.shutdownNow()
            target.deleteDatabase(db)
            folder.deleteRecursively()
        }
    }
}
