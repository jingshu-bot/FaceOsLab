package com.faceoslab.app.equipment

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.faceoslab.app.data.FaceStore
import java.security.MessageDigest

/** Transactions and the partial unique index serialize allocation across independent handles. */
class EquipmentStore(context: Context,file: String="equipment.db") :
    SQLiteOpenHelper(context.applicationContext,file,null,2) {
    private val faces=FaceStore(context.applicationContext)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE booking(id INTEGER PRIMARY KEY, device TEXT NOT NULL, name TEXT NOT NULL,
            owner TEXT NOT NULL, starts INTEGER NOT NULL, ends INTEGER NOT NULL, state TEXT NOT NULL,
            entered INTEGER DEFAULT 0, returned INTEGER DEFAULT 0, verification TEXT UNIQUE)""")
        db.execSQL("CREATE UNIQUE INDEX one_session ON booking(device) WHERE state='使用中'")
        db.execSQL("CREATE INDEX device_queue ON booking(device,state,starts,id)")
        db.execSQL("CREATE TABLE offline(device TEXT PRIMARY KEY)")
    }
    override fun onUpgrade(db: SQLiteDatabase,old: Int,new: Int) {
        if(old<2) db.execSQL("DROP TABLE IF EXISTS training")
    }
    fun roster()=faces.templates().filterKeys { it.isNotBlank() && it!="未知身份" }.mapValues { (name,vectors) ->
        val digest=MessageDigest.getInstance("SHA-256")
        digest.update(name.toByteArray())
        for(v in vectors) for(x in v) for(shift in 0..24 step 8)
            digest.update((x.toRawBits() ushr shift).toByte())
        digest.digest().joinToString("") { "%02x".format(it) }
    }
    private fun SQLiteDatabase.bookings(where: String,vararg args: String)=
        rawQuery("SELECT id,device,name,owner,starts,ends,state,entered,returned,verification FROM booking WHERE "+where,args).use { c ->
            buildList { while(c.moveToNext()) add(Booking(c.getLong(0),Station.valueOf(c.getString(1)),c.getString(2),
                c.getString(3),c.getLong(4),c.getLong(5),c.getString(6),c.getLong(7),c.getLong(8),c.getString(9))) }
        }
    private fun <T> update(now: Long,action: SQLiteDatabase.()->T): T {
        val db=writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE booking SET state='到期归还',returned=ends WHERE ends<=? AND state='使用中'",arrayOf(now))
            db.execSQL("UPDATE booking SET state='已过期' WHERE ends<=? AND state='已预约'",arrayOf(now))
            val result=db.action()
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }
    private fun SQLiteDatabase.board(s: Station,now: Long,people: Map<String,String> = roster()): Board {
        val offline=rawQuery("SELECT 1 FROM offline WHERE device=?",arrayOf(s.name)).use { it.moveToFirst() }
        return Board(people,bookings("device=? AND state IN ('已预约','使用中') ORDER BY starts,id",s.name),
            bookings("device=? AND returned>0 ORDER BY returned DESC,id DESC LIMIT 100",s.name),offline,now)
    }
    fun snapshot(s: Station,now: Long=System.currentTimeMillis())=update(now){board(s,now)}
    fun boards(now: Long=System.currentTimeMillis())=update(now) {
        val people=roster()
        Station.entries.associateWith { board(it,now,people) }
    }
    fun entries(now: Long=System.currentTimeMillis())=update(now) {
        bookings("1=1 ORDER BY starts DESC,id DESC LIMIT 500")
    }
    fun get(id: Long,now: Long=System.currentTimeMillis())=update(now) {
        bookings("id=?",id.toString()).singleOrNull()
    }
    fun reserve(s: Station,name: String,owner: String,delay: Int,minutes: Int,now: Long=System.currentTimeMillis())=update(now) {
        require(delay in listOf(0,15,30,60) && minutes in listOf(15,30,60))
        check(roster()[name]==owner) { "人员资料已变更，请重新选择" }
        check(!board(s,now).offline) { "设备检修中，恢复后才能提交申请" }
        val start=now+delay*60000L
        val end=start+minutes*60000L
        val overlap=rawQuery("SELECT 1 FROM booking WHERE owner=? AND state IN ('已预约','使用中') AND starts<? AND ends>?",
            arrayOf(owner,end.toString(),start.toString())).use {it.moveToFirst()}
        check(!overlap) { "该人员已有重叠申请，请选择其他时段" }
        execSQL("INSERT INTO booking(device,name,owner,starts,ends,state) VALUES(?,?,?,?,?,'已预约')",
            arrayOf(s.name,name,owner,start,end))
        val id=rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst();it.getLong(0) }
        bookings("id=?",id.toString()).single()
    }
    fun maintenance(s: Station,offline: Boolean)=update(System.currentTimeMillis()) {
        if(offline) {
            check(board(s,System.currentTimeMillis()).current==null) { "请先归还使用中的设备" }
            execSQL("INSERT OR IGNORE INTO offline VALUES(?)",arrayOf(s.name))
        } else execSQL("DELETE FROM offline WHERE device=?",arrayOf(s.name))
        if(offline) "检修期间暂停申请与上机分配" else "设备已恢复，队首可重新刷脸上机"
    }
    fun claim(s: Station,id: Long,verified: String,record: String,now: Long=System.currentTimeMillis())=update(now) {
        require(record.isNotBlank())
        val view=board(s,now)
        val b=bookings("id=? AND device=?",id.toString(),s.name).singleOrNull()
            ?: return@update ClaimResult(false,"申请不存在，未分配设备",null)
        val reason=when {
            !b.pending -> "申请已失效或已使用"
            b.name!=verified -> "身份通过，但与申请人不一致"
            view.people[verified]!=b.owner -> "人员登记已变更，请重新申请"
            view.status(b)!="可上机" -> view.reason(b)
            else -> null
        }
        if(reason!=null) ClaimResult(false,reason,b)
        else {
            val used=rawQuery("SELECT 1 FROM booking WHERE verification=?",arrayOf(record)).use {it.moveToFirst()}
            if(used) return@update ClaimResult(false,"本次核验结果已使用，请从申请重新核验",b)
            execSQL("UPDATE booking SET state='使用中',entered=?,verification=? WHERE id=? AND state='已预约'",
                arrayOf(now,record,id))
            ClaimResult(true,"已获得 "+s.code+" 使用权",bookings("id=?",id.toString()).single())
        }
    }
    fun finish(id: Long,active: Boolean,now: Long=System.currentTimeMillis())=update(now) {
        val b=bookings("id=?",id.toString()).single()
        check(if(active)b.active else b.pending) { "设备状态已变化，请刷新" }
        if(active) execSQL("UPDATE booking SET state='已归还',returned=? WHERE id=?",arrayOf(maxOf(b.entered,now),id))
        else execSQL("UPDATE booking SET state='已取消' WHERE id=?",arrayOf(id))
        bookings("id=?",id.toString()).single()
    }
    fun receipt(id: Long)=readableDatabase.bookings("id=? AND returned>0",id.toString()).single()
}
