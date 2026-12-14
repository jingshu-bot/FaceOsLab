package com.faceoslab.app

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.equipment.EquipmentStore
import com.faceoslab.app.equipment.ClaimResult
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
        val historyFile = "history-$token.db"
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
                check(store.snapshot(station).next == first)
                check(!store.claim(station,second.id,"乙","out-of-order").granted)
                check(!store.claim(station,first.id,"乙","wrong-person").granted)
                check(store.snapshot(station).current == null)
                val barrier = CyclicBarrier(2)
                val attempts = (1..2).map { i ->
                    pool.submit<ClaimResult> {
                        EquipmentStore(context,db).use {
                            it.writableDatabase // Prepare both handles before racing allocation.
                            barrier.await(5,TimeUnit.SECONDS)
                            it.claim(station,first.id,"甲","grant-$i")
                        }
                    }
                }
                check(attempts.map { it.get(15,TimeUnit.SECONDS) }.count { it.granted } == 1)
                // A legacy v2 device marked offline must retain its active and queued sessions.
                store.writableDatabase.apply {
                    execSQL("CREATE TABLE offline(device TEXT PRIMARY KEY)")
                    execSQL("INSERT INTO offline VALUES('SCAN')")
                    version=2
                }
                first
            }
            EquipmentStore(context,db).use { store ->
                val live = requireNotNull(store.snapshot(station).current)
                check(live.id == reservation.id)
                check(store.snapshot(station).open.size==2)
                check(store.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name='offline'",null).use {!it.moveToFirst()})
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
                check(store.claim(station,next.id,"乙","second").granted)
                val expired = store.snapshot(station,next.end)
                check(expired.open.isEmpty() && expired.recent.first().state == "到期归还")
                faces.delete("甲")
                faces.enroll("甲",FloatArray(512) { 0.3f })
                val oldOwner=reservation.owner
                check(store.roster().getValue("甲")!=oldOwner)
                // A v1.2.0 database keeps its applications and sessions through upgrade.
                val sql=store.writableDatabase
                sql.execSQL("CREATE TABLE training(device TEXT,owner TEXT,PRIMARY KEY(device,owner))")
                sql.execSQL("INSERT INTO training VALUES('SCAN','obsolete')")
                sql.execSQL("CREATE TABLE offline(device TEXT PRIMARY KEY)")
                sql.execSQL("INSERT INTO offline VALUES('SCAN')")
                sql.version=1
            }
            EquipmentStore(context,db).use {store->
                check(store.entries().size==2)
                check(store.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name='training'",null).use {!it.moveToFirst()})
                check(store.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name='offline'",null).use {!it.moveToFirst()})
                check(store.receipt(reservation.id).verification!=null)
            }
            // Upgrade an actual v2 history file, preserving a row with no claimed purpose.
            context.openOrCreateDatabase(historyFile,Context.MODE_PRIVATE,null).use {sql->
                sql.execSQL("CREATE TABLE decisions (id TEXT PRIMARY KEY, recorded_at_ms INTEGER NOT NULL, note TEXT NOT NULL, decision TEXT NOT NULL, passed INTEGER NOT NULL, similarity REAL, score REAL, round_ms REAL, round_id INTEGER, epoch INTEGER, seq INTEGER, details TEXT NOT NULL DEFAULT '{}')")
                sql.execSQL("INSERT INTO decisions(id,recorded_at_ms,note,decision,passed) VALUES('old',1,'旧记录','passed',1)")
                sql.version=2
            }
            VerificationHistory(context,historyFile).use {history->
                check(history.snapshot().single().getString("purpose")=="")
                history.append(Bundle().apply {
                    putString("record_id","new")
                    putLong("recorded_at_ms",now)
                    putString("note","甲");putBoolean("passed",true);putString("decision","passed")
                    putString("purpose","equipment");putLong("booking_id",reservation.id);putString("device","SCAN")
                })
            }
            VerificationHistory(context,historyFile).use {history->
                val record=history.reportRows(0,Long.MAX_VALUE,"all","","new").single()
                check(record.getString("purpose")=="equipment" && record.getLong("booking_id")==reservation.id)
                check(history.count()==2L)
            }
        } finally {
            pool.shutdownNow()
            target.deleteDatabase(db)
            target.deleteDatabase(historyFile)
            folder.deleteRecursively()
        }
    }
}
