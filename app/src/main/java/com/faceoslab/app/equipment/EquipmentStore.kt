package com.faceoslab.app.equipment

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.faceoslab.app.data.FaceStore
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Only this store writes device state. All application operations settle the clock before acting. */
class EquipmentStore(context: Context,file: String="equipment.db") :
    SQLiteOpenHelper(context.applicationContext,file,null,5) {
    private val faces=FaceStore(context.applicationContext)
    private val transactionLock=locks.computeIfAbsent(context.getDatabasePath(file).absolutePath){Any()}
    companion object {
        private val locks=ConcurrentHashMap<String,Any>()
        const val PAGE_SIZE=30
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE booking(id INTEGER PRIMARY KEY, device TEXT NOT NULL, name TEXT NOT NULL,
            owner TEXT NOT NULL, starts INTEGER NOT NULL, ends INTEGER NOT NULL, state TEXT NOT NULL,
            entered INTEGER DEFAULT 0, returned INTEGER DEFAULT 0, verification TEXT UNIQUE,
            priority INTEGER NOT NULL DEFAULT 1, called INTEGER NOT NULL DEFAULT 0, task_deadline INTEGER)""")
        db.execSQL("CREATE UNIQUE INDEX one_session ON booking(device) WHERE state='使用中'")
        db.execSQL("CREATE INDEX device_queue ON booking(device,state,starts,id)")
        createScheduler(db)
    }
    private fun createScheduler(db: SQLiteDatabase,initial:Dispatch.Policy=Dispatch.Policy.PRIORITY) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS scheduler(device TEXT PRIMARY KEY,
            policy TEXT NOT NULL DEFAULT 'PRIORITY', settled INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS usage_time ON booking(entered DESC,id DESC) WHERE entered>0")
        db.execSQL("CREATE INDEX IF NOT EXISTS request_time ON booking(starts DESC,id DESC)")
        for(s in Station.entries) db.execSQL("INSERT OR IGNORE INTO scheduler(device,policy) VALUES(?,?)",arrayOf(s.name,initial.name))
    }
    override fun onUpgrade(db: SQLiteDatabase,old: Int,new: Int) {
        if(old<2) db.execSQL("DROP TABLE IF EXISTS training")
        if(old<3) db.execSQL("DROP TABLE IF EXISTS offline")
        val fields=db.rawQuery("SELECT * FROM booking LIMIT 0",null).use { it.columnNames.toSet() }
        if(old<4) {
            if("priority" !in fields) db.execSQL("ALTER TABLE booking ADD COLUMN priority INTEGER NOT NULL DEFAULT 1")
            if("called" !in fields) db.execSQL("ALTER TABLE booking ADD COLUMN called INTEGER NOT NULL DEFAULT 0")
            createScheduler(db,Dispatch.Policy.FIFO)
        }
        if(old<5 && "task_deadline" !in fields) db.execSQL("ALTER TABLE booking ADD COLUMN task_deadline INTEGER")
    }
    fun roster()=faces.templates().filterKeys {
        it.isNotBlank() && it!="未知身份" && !it.startsWith("公开样例 · ")
    }.mapValues { (name,vectors) ->
        val digest=MessageDigest.getInstance("SHA-256")
        digest.update(name.toByteArray())
        for(v in vectors) for(x in v) for(shift in 0..24 step 8)
            digest.update((x.toRawBits() ushr shift).toByte())
        digest.digest().joinToString("") { "%02x".format(it) }
    }
    private fun SQLiteDatabase.bookings(where: String,vararg args: String)=
        rawQuery("SELECT id,device,name,owner,starts,ends,state,entered,returned,verification,priority,called,task_deadline FROM booking WHERE "+where,args).use { c ->
            buildList { while(c.moveToNext()) add(Booking(c.getLong(0),Station.valueOf(c.getString(1)),c.getString(2),
                c.getString(3),c.getLong(4),c.getLong(5),c.getString(6),c.getLong(7),c.getLong(8),c.getString(9),
                c.getInt(10),c.getLong(11),if(c.isNull(12))null else c.getLong(12))) }
        }
    private fun SQLiteDatabase.open(s: Station)=
        bookings("device=? AND state IN ('已预约','使用中') ORDER BY starts,id",s.name)
    private fun SQLiteDatabase.policy(s: Station)=rawQuery("SELECT policy FROM scheduler WHERE device=?",arrayOf(s.name))
        .use { it.moveToFirst();Dispatch.Policy.valueOf(it.getString(0)) }
    private fun SQLiteDatabase.advance(s: Station,people: Map<String,String>,now: Long) {
        val open=open(s)
        if(open.isEmpty())return
        val last=rawQuery("SELECT settled FROM scheduler WHERE device=?",arrayOf(s.name)).use {it.moveToFirst();it.getLong(0)}
        // Legacy applications get a full first call on upgrade, never a retroactive missed call.
        val settled=Dispatch.settle(open,people,policy(s),if(last==0L)now else last,now)
        for((before,after) in open.zip(settled)) if(before!=after)
            execSQL("UPDATE booking SET state=?,returned=?,called=? WHERE id=?",
                arrayOf(after.state,after.returned,after.calledAt,after.id))
        execSQL("UPDATE scheduler SET settled=? WHERE device=?",arrayOf(now,s.name))
    }
    private fun <T> update(now: Long,action: SQLiteDatabase.(Map<String,String>)->T): T = synchronized(transactionLock) {
        val db=writableDatabase
        val people=roster()
        db.beginTransaction()
        try {
            for(s in Station.entries) db.advance(s,people,now)
            val result=db.action(people)
            db.setTransactionSuccessful()
            result
        } finally { db.endTransaction() }
    }
    private fun SQLiteDatabase.stats(s: Station,now: Long): UsageStats {
        val from=now-86_400_000L
        return rawQuery("""SELECT
            SUM(MIN(CAST(? AS INTEGER),CASE WHEN returned>0 THEN returned ELSE ends END)-MAX(entered,CAST(? AS INTEGER))),
            AVG(CASE WHEN returned>? AND returned<=? THEN entered-starts END),
            COUNT(CASE WHEN returned>? AND returned<=? THEN 1 END)
            FROM booking WHERE device=? AND entered>0 AND entered<=?
            AND (returned=0 OR returned>?)""",
            arrayOf(now,from,from,now,from,now,s.name,now,from).map { it.toString() }.toTypedArray())
            .use {it.moveToFirst();UsageStats(it.getLong(0),it.getLong(1),it.getInt(2))}
    }
    private fun SQLiteDatabase.board(s: Station,now: Long,people: Map<String,String>): Board =
        Board(people,open(s),bookings("device=? AND returned>0 ORDER BY returned DESC,id DESC LIMIT 100",s.name),
            now,policy(s),stats(s,now))
    fun snapshot(s: Station,now: Long=System.currentTimeMillis())=update(now){board(s,now,it)}
    fun boards(now: Long=System.currentTimeMillis())=update(now) { people ->
        Station.entries.associateWith { board(it,now,people) }
    }
    fun setPolicy(s: Station,policy: Dispatch.Policy,now: Long=System.currentTimeMillis())=update(now) {
        execSQL("UPDATE scheduler SET policy=? WHERE device=?",arrayOf(policy.name,s.name))
    }
    fun screenData(id: Long,usage: Boolean,query: String,page: Int,now: Long=System.currentTimeMillis())=update(now) { people ->
        Triple(Station.entries.associateWith { board(it,now,people) },pageRows(usage,query,page),
            if(id>0)bookings("id=?",id.toString()).singleOrNull() else null)
    }
    fun entries(now: Long=System.currentTimeMillis(),usage: Boolean=false,query: String="",page: Int=0)=update(now) {
        pageRows(usage,query,page)
    }
    private fun SQLiteDatabase.pageRows(usage: Boolean,query: String,page: Int): List<Booking> {
        require(page>=0)
        val match=Station.entries.filter {it.title.contains(query,true) || it.code.contains(query,true)}
        val where=if(usage)"entered>0" else "1=1"
        val sort=if(usage)"entered" else "starts"
        val filters=mutableListOf("instr(lower(name),lower(?))>0")
        val args=mutableListOf(query)
        query.removePrefix("申请").trim().uppercase().removePrefix("A-").toLongOrNull()?.let {
            filters.add("id=?");args.add(it.toString())
        }
        for(s in match) {filters.add("device=?");args.add(s.name)}
        return bookings("$where AND ("+filters.joinToString(" OR ")+") ORDER BY $sort DESC,id DESC LIMIT ${PAGE_SIZE+1} OFFSET ${page*PAGE_SIZE}",*args.toTypedArray())
    }
    fun get(id: Long,now: Long=System.currentTimeMillis())=update(now) {
        bookings("id=?",id.toString()).singleOrNull()
    }

    fun reserve(s: Station,name: String,owner: String,delay: Int,minutes: Int,now: Long=System.currentTimeMillis(),
                taskDeadline: Long?=null,immediateRecord: String?=null)=update(now) { people ->
        require(delay in listOf(0,15,30,60) && minutes in listOf(15,30,60))
        check(people[name]==owner) { "人员资料已变更，请重新核验" }
        val start=now+delay*60000L
        val end=start+minutes*60000L
        val priority=TaskDeadline.priority(end,taskDeadline)
        val overlap=rawQuery("SELECT 1 FROM booking WHERE owner=? AND state IN ('已预约','使用中') AND starts<? AND ends>?",
            arrayOf(owner,end.toString(),start.toString())).use {it.moveToFirst()}
        check(!overlap) { "该人员已有重叠申请，请选择其他时段" }
        val instant=immediateRecord!=null
        if(instant) {
            require(delay==0 && !immediateRecord.isNullOrBlank() && taskDeadline==null)
            val view=board(s,now,people)
            check(view.current==null && view.next==null) { "设备已有人使用或等待，请重新排队申请" }
        }
        execSQL("INSERT INTO booking(device,name,owner,starts,ends,state,priority,entered,verification,task_deadline) VALUES(?,?,?,?,?,?,?,?,?,?)",
            arrayOf(s.name,name,owner,start,end,if(instant)"使用中" else "已预约",priority,if(instant)now else 0L,immediateRecord,taskDeadline))
        val id=rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst();it.getLong(0) }
        advance(s,people,now)
        bookings("id=?",id.toString()).single()
    }
    fun claim(s: Station,id: Long,verified: String,record: String,now: Long=System.currentTimeMillis())=update(now) { people ->
        require(record.isNotBlank())
        val view=board(s,now,people)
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
    fun finish(id: Long,active: Boolean,verified: String,now: Long=System.currentTimeMillis())=update(now) { people ->
        val b=bookings("id=?",id.toString()).single()
        check(if(active)b.active else b.pending) { "设备状态已变化，请刷新" }
        check(verified==b.name && people[verified]==b.owner) { "身份与原申请人不一致，未执行操作" }
        if(active) execSQL("UPDATE booking SET state='已归还',returned=? WHERE id=?",arrayOf(maxOf(b.entered,now),id))
        else execSQL("UPDATE booking SET state='已取消' WHERE id=?",arrayOf(id))
        advance(b.station,people,now)
        bookings("id=?",id.toString()).single()
    }
    fun receipt(id: Long)=readableDatabase.bookings("id=? AND returned>0",id.toString()).single()
}
