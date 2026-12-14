package com.faceoslab.app.equipment

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.faceoslab.app.data.FaceStore
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Station(val code: String, val title: String, val sample: String) {
    SCAN("A-03","三维扫描仪","青瓷花器"),
    PRINT("B-02","3D 打印机","螺旋灯罩"),
    SCOPE("C-01","数字显微镜","微观样本")
}

data class Booking(
    val id: Long, val station: Station, val name: String, val owner: String,
    val start: Long, val end: Long, val state: String,
    val entered: Long, val returned: Long, val verification: String?
) {
    val active get() = state == "使用中"
    fun eligible(now: Long) = now in start until end
    fun elapsed(now: Long) = if (entered == 0L) 0L else
        ((if (active) minOf(now,end) else returned) - entered).coerceAtLeast(0)
    val slot get() = clock.format(Instant.ofEpochMilli(start))+" – "+clock.format(Instant.ofEpochMilli(end))
    companion object {
        private val clock = DateTimeFormatter.ofPattern("MM/dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"))
        fun duration(ms: Long): String {
            val s = ms.coerceAtLeast(0) / 1000
            return String.format(Locale.ROOT,"%02d:%02d:%02d",s/3600,s/60%60,s%60)
        }
    }
}

data class Board(val people: Map<String,String>, val trained: Set<String>, val open: List<Booking>,
                 val recent: List<Booking>, val offline: Boolean, val now: Long) {
    val current get() = open.firstOrNull { it.active }
    val next get() = open.firstOrNull { !it.active && it.eligible(now) && it.owner in trained && people[it.name]==it.owner }
    fun status(b: Booking) = when {
        b.active -> "使用中"
        people[b.name]!=b.owner -> "登记已变更"
        b.owner !in trained -> "待培训"
        b.start>now -> "未到时段"
        offline -> "设备检修"
        current!=null || b.id!=next?.id -> "排队中"
        else -> "可上机"
    }
}

/** Serialize claims across Activity recreation. The unique index is the last line of defence
 * against duplicate acquisition. Only completed, freshly verified rounds call claim. */
class EquipmentStore(context: Context, file: String = "equipment.db") :
    SQLiteOpenHelper(context.applicationContext,file,null,1) {
    private val faces = FaceStore(context.applicationContext)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE booking(id INTEGER PRIMARY KEY, device TEXT NOT NULL, name TEXT NOT NULL,
            owner TEXT NOT NULL, starts INTEGER NOT NULL, ends INTEGER NOT NULL, state TEXT NOT NULL,
            entered INTEGER DEFAULT 0, returned INTEGER DEFAULT 0, verification TEXT UNIQUE)""")
        db.execSQL("CREATE UNIQUE INDEX one_session ON booking(device) WHERE state='使用中'")
        db.execSQL("CREATE INDEX device_queue ON booking(device,state,starts,id)")
        db.execSQL("CREATE TABLE training(device TEXT,owner TEXT,PRIMARY KEY(device,owner))")
        db.execSQL("CREATE TABLE offline(device TEXT PRIMARY KEY)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    // A deleted name later given to another person must not inherit the previous training.
    fun roster() = faces.templates().filterKeys { it.isNotBlank() && it!="未知身份" }.mapValues { (name,vectors) ->
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(name.toByteArray())
        for (v in vectors) for (x in v) for (shift in 0..24 step 8)
            digest.update((x.toRawBits() ushr shift).toByte())
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun SQLiteDatabase.bookings(where: String, vararg args: String) =
        rawQuery("SELECT id,device,name,owner,starts,ends,state,entered,returned,verification FROM booking WHERE "+where,args).use { c ->
            buildList { while(c.moveToNext()) add(Booking(c.getLong(0),Station.valueOf(c.getString(1)),c.getString(2),
                c.getString(3),c.getLong(4),c.getLong(5),c.getString(6),c.getLong(7),c.getLong(8),c.getString(9))) }
        }

    private fun <T> update(now: Long, action: SQLiteDatabase.()->T): T {
        val db=writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE booking SET state='到期归还', returned=ends WHERE ends<=? AND state='使用中'",arrayOf(now))
            db.execSQL("UPDATE booking SET state='已过期' WHERE ends<=? AND state='已预约'",arrayOf(now))
            val result=db.action()
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }
    private fun SQLiteDatabase.board(s: Station, now: Long): Board {
        val trained=rawQuery("SELECT owner FROM training WHERE device=?",arrayOf(s.name)).use { c ->
            buildSet { while(c.moveToNext()) add(c.getString(0)) }
        }
        val offline=rawQuery("SELECT 1 FROM offline WHERE device=?",arrayOf(s.name)).use { it.moveToFirst() }
        return Board(roster(),trained,
            bookings("device=? AND state IN ('已预约','使用中') ORDER BY starts,id",s.name),
            bookings("device=? AND returned>0 ORDER BY returned DESC,id DESC LIMIT 10",s.name),offline,now)
    }
    fun snapshot(s: Station, now: Long=System.currentTimeMillis())=update(now){ board(s,now) }

    fun reserve(s: Station, name: String, owner: String, delay: Int, minutes: Int, now: Long=System.currentTimeMillis())=update(now) {
        require(delay in listOf(0,15,30,60) && minutes in listOf(15,30,60))
        check(roster()[name]==owner) { "人员资料已变更，请重新选择" }
        val start=now+delay*60000L
        val end=start+minutes*60000L
        val overlap=rawQuery("SELECT 1 FROM booking WHERE owner=? AND state IN ('已预约','使用中') AND starts<? AND ends>?",
            arrayOf(owner,end.toString(),start.toString())).use { it.moveToFirst() }
        check(!overlap) { "该人员已有重叠预约，请选择其他时段" }
        execSQL("INSERT INTO booking(device,name,owner,starts,ends,state) VALUES(?,?,?,?,?,'已预约')",
            arrayOf(s.name,name,owner,start,end))
        "预约成功。多人同时段按开始时间及申请顺序排队"
    }

    fun training(s: Station, owner: String, grant: Boolean)=update(System.currentTimeMillis()) {
        check(owner in roster().values) { "请重新选择已登记人员" }
        if(grant) execSQL("INSERT OR IGNORE INTO training VALUES(?,?)",arrayOf(s.name,owner))
        else execSQL("DELETE FROM training WHERE device=? AND owner=?",arrayOf(s.name,owner))
        if(grant) "已登记本设备的培训资格" else "已撤销后续上机资格"
    }
    fun maintenance(s: Station, offline: Boolean)=update(System.currentTimeMillis()) {
        if(offline) {
            check(board(s,System.currentTimeMillis()).current==null) { "请先归还使用中的设备" }
            execSQL("INSERT OR IGNORE INTO offline VALUES(?)",arrayOf(s.name))
        } else execSQL("DELETE FROM offline WHERE device=?",arrayOf(s.name))
        if(offline) "检修期间暂停分配" else "设备已恢复，队首可重新核验"
    }

    fun claim(s: Station,id: Long,verified: String,record: String,now: Long=System.currentTimeMillis())=update(now) {
        require(record.isNotBlank())
        val view=board(s,now)
        val b=view.open.singleOrNull { it.id==id && !it.active } ?: return@update "预约已失效或已使用"
        when {
            b.name!=verified -> "身份通过，但与预约人不一致，未分配设备"
            view.people[verified]!=b.owner -> "人员登记已变更，请重新预约"
            !b.eligible(now) -> "不在预约时段内"
            b.owner !in view.trained -> "身份通过，缺少本设备培训资格，未分配设备"
            view.offline -> "设备检修中，请稍后再试"
            view.current!=null || view.next?.id!=id -> "前方仍有人使用或等待，请排到后重新刷脸"
            else -> {
                execSQL("UPDATE booking SET state='使用中', entered=?, verification=? WHERE id=? AND state='已预约'",
                    arrayOf(now,record,id))
                "上机成功 · "+verified+" 已获得 "+s.code+" 使用权"
            }
        }
    }
    fun finish(id: Long, active: Boolean, now: Long=System.currentTimeMillis())=update(now) {
        val b=bookings("id=?",id.toString()).single()
        check(if(active) b.active else b.state=="已预约") { "设备状态已变化，请刷新" }
        if(active) {
            execSQL("UPDATE booking SET state='已归还',returned=? WHERE id=?",arrayOf(maxOf(b.entered,now),id))
            "已释放设备 · 用时 "+Booking.duration(b.elapsed(now))
        } else {
            execSQL("UPDATE booking SET state='已取消' WHERE id=?",arrayOf(id))
            "已取消预约"
        }
    }
    fun receipt(id: Long)=readableDatabase.bookings("id=? AND returned>0",id.toString()).single()
}
