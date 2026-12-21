package com.faceoslab.app

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.equipment.EquipmentStore
import com.faceoslab.app.equipment.ClaimResult
import com.faceoslab.app.equipment.Station
import com.faceoslab.app.equipment.Dispatch
import com.faceoslab.app.equipment.TaskDeadline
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
            check(faces.enroll("甲",FloatArray(512).apply {this[1]=1f}))
            check(faces.enroll("乙",FloatArray(512).apply {this[2]=1f}))
            val original=faces.templates().getValue("甲").single()
            val similar=original.copyOf().apply {this[30]=.2f}
            val other=FloatArray(512).apply {this[31]=1f}
            check(faces.checkPortrait("别名",similar)==FaceStore.Registration.SAME_FACE)
            check(faces.register("别名",listOf(other,other,similar))==FaceStore.Registration.SAME_FACE)
            check(faces.register("甲",listOf(other))==FaceStore.Registration.SAME_NAME)
            check(FaceStore(context).names()==listOf("乙","甲"))
            check(faces.templates().getValue("甲").single().contentEquals(original))
            val simultaneous=CyclicBarrier(2)
            val writes=listOf("别名一","别名二").map { alias ->
                pool.submit<Boolean> {
                    simultaneous.await(5,TimeUnit.SECONDS)
                    FaceStore(context).enroll(alias,other)
                }
            }
            check(writes.count { it.get(10,TimeUnit.SECONDS) }==1)
            faces.delete(faces.names().single { it.startsWith("别名") })
            val now = System.currentTimeMillis()
            val reservation = EquipmentStore(context,db).use { store ->
                val people = store.roster()
                val a = people.getValue("甲")
                val b = people.getValue("乙")
                check(store.snapshot(station,now).policy==Dispatch.Policy.PRIORITY)
                check(runCatching {store.reserve(station,"甲",a,15,15,now,taskDeadline=now+29*TaskDeadline.MINUTE)}.isFailure)
                check(store.entries(now).isEmpty())
                store.reserve(station,"甲",a,0,15,now,taskDeadline=now+30*TaskDeadline.MINUTE)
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
                check(live.taskDeadline==now+30*TaskDeadline.MINUTE && live.priority==3)
                check(store.snapshot(station).open.size==2)
                check(store.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name='offline'",null).use {!it.moveToFirst()})
                check(runCatching {store.finish(live.id,true,"乙",live.entered+2000)}.isFailure)
                store.finish(live.id,true,"甲",live.entered+5000)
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
                faces.enroll("甲",FloatArray(512).apply {this[3]=1f})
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
            // Actual pre-scheduler schema, including a future booking and more than 500 unrelated rows.
            val legacy="legacy-$token.db"
            try {
                val owner=EquipmentStore(context,db).use {it.roster().getValue("甲")}
                context.openOrCreateDatabase(legacy,Context.MODE_PRIVATE,null).use {sql->
                    sql.execSQL("""CREATE TABLE booking(id INTEGER PRIMARY KEY,device TEXT NOT NULL,name TEXT NOT NULL,
                        owner TEXT NOT NULL,starts INTEGER NOT NULL,ends INTEGER NOT NULL,state TEXT NOT NULL,
                        entered INTEGER DEFAULT 0,returned INTEGER DEFAULT 0,verification TEXT UNIQUE)""")
                    sql.execSQL("CREATE UNIQUE INDEX one_session ON booking(device) WHERE state='使用中'")
                    sql.execSQL("INSERT INTO booking VALUES(1,'PRINT','老用户','old',1,10,'已归还',2,9,'old')")
                    sql.execSQL("""WITH RECURSIVE ids(i) AS (SELECT 2 UNION ALL SELECT i+1 FROM ids WHERE i<505)
                        INSERT INTO booking(id,device,name,owner,starts,ends,state)
                        SELECT i,'PRINT','旧申请','old',i,i+1,'已取消' FROM ids""")
                    sql.execSQL("INSERT INTO booking(device,name,owner,starts,ends,state) VALUES('SCAN','甲',?,?,?,'已预约')",
                        arrayOf(owner,now+1000,now+900000))
                    sql.version=3
                }
                check(faces.enroll("丙",FloatArray(512).apply {this[4]=1f}))
                check(faces.enroll("公开样例 · 测试",FloatArray(512).apply {this[5]=1f}))
                EquipmentStore(context,legacy).use {store->
                    val people=store.roster()
                    check("公开样例 · 测试" !in people)
                    check(store.entries(now,true).single().name=="老用户")
                    check(store.entries(now,false,"老用户").single().id==1L)
                    check(store.entries(now,false,"B-02",16).last().id==1L)
                    check(store.snapshot(station,now).next==null)
                    val b=store.reserve(station,"乙",people.getValue("乙"),0,15,now,immediateRecord="direct")
                    check(b.active && b.entered==now && b.verification=="direct")
                    check(runCatching {store.reserve(station,"丙",people.getValue("丙"),0,15,now,immediateRecord="busy")}.isFailure)
                    val c=store.reserve(station,"丙",people.getValue("丙"),0,30,now+2000,taskDeadline=now+40*TaskDeadline.MINUTE)
                    check(c.priority==3)
                    check(store.snapshot(station,now+2000).next?.name=="甲")
                    store.setPolicy(station,Dispatch.Policy.PRIORITY,now+3000)
                    check(store.snapshot(station,now+3000).next?.id==c.id)
                    check(runCatching {store.finish(c.id,false,"甲",now+3200)}.isFailure)
                    store.finish(b.id,true,"乙",now+5000)
                    val board=store.snapshot(station,now+6000)
                    check(board.stats.completed==1 && board.stats.busyMs==5000L)
                    check(board.next?.calledAt==now+5000 && board.state=="等待上机")
                    check(runCatching {store.reserve(station,"乙",people.getValue("乙"),0,15,now+7000,immediateRecord="skip")}.isFailure)
                    store.setPolicy(station,Dispatch.Policy.SHORT,now+8000)
                    check(store.snapshot(station,now+9000).next?.name=="丙")
                }
                EquipmentStore(context,legacy).use {store->
                    val board=store.snapshot(station,now+130000)
                    check(board.policy==Dispatch.Policy.SHORT)
                    val head=requireNotNull(board.next)
                    check(head.name=="甲" && head.calledAt==now+125000)
                    val missed=store.entries(now+130000,false,"丙").single()
                    check(missed.state=="叫号超时" && missed.taskDeadline==now+40*TaskDeadline.MINUTE)
                    check(store.finish(head.id,false,"甲",now+131000).state=="已取消")
                }
            } finally {target.deleteDatabase(legacy)}
            // A real pre-deadline schema must retain manual weights, the called head and the chosen policy.
            val v4="v4-$token.db"
            try {
                val owner=EquipmentStore(context,db).use {it.roster().getValue("甲")}
                context.openOrCreateDatabase(v4,Context.MODE_PRIVATE,null).use {sql->
                    sql.execSQL("""CREATE TABLE booking(id INTEGER PRIMARY KEY,device TEXT,name TEXT,owner TEXT,
                        starts INTEGER,ends INTEGER,state TEXT,entered INTEGER,returned INTEGER,verification TEXT UNIQUE,
                        priority INTEGER,called INTEGER)""")
                    sql.execSQL("CREATE TABLE scheduler(device TEXT PRIMARY KEY,policy TEXT,settled INTEGER)")
                    for(s in Station.entries)sql.execSQL("INSERT INTO scheduler VALUES(?,?,?)",arrayOf(s.name,"FIFO",now))
                    sql.execSQL("INSERT INTO booking VALUES(1,'SCAN','甲',?,?,?,'已预约',0,0,NULL,3,?)",
                        arrayOf(owner,now,now+900000,now))
                    sql.version=4
                }
                EquipmentStore(context,v4).use {store->
                    val board=store.snapshot(station,now+1000)
                    val head=requireNotNull(board.next)
                    check(board.policy==Dispatch.Policy.FIFO && head.priority==3 && head.taskDeadline==null && head.calledAt==now)
                    check(store.readableDatabase.version==5)
                }
            } finally {target.deleteDatabase(v4)}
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
