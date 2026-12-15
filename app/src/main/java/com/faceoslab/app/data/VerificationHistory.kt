package com.faceoslab.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Bundle
import java.io.File
import java.util.UUID

/** App-private durable final decisions. Called only by the activity's disk executor. */
class VerificationHistory @JvmOverloads constructor(context: Context,file: String="verification_history.db") : SQLiteOpenHelper(context.applicationContext,file,null,3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE decisions (id TEXT PRIMARY KEY, recorded_at_ms INTEGER NOT NULL, note TEXT NOT NULL, decision TEXT NOT NULL, passed INTEGER NOT NULL, similarity REAL, score REAL, round_ms REAL, round_id INTEGER, epoch INTEGER, seq INTEGER, details TEXT NOT NULL DEFAULT '{}', purpose TEXT NOT NULL DEFAULT '', booking_id INTEGER, device TEXT)")
        db.execSQL("CREATE INDEX decisions_time ON decisions(recorded_at_ms)")
    }
    override fun onUpgrade(db: SQLiteDatabase,oldVersion: Int,newVersion: Int) {
        if(oldVersion<2) db.execSQL("ALTER TABLE decisions ADD COLUMN details TEXT NOT NULL DEFAULT '{}'")
        if(oldVersion<3) {
            db.execSQL("ALTER TABLE decisions ADD COLUMN purpose TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE decisions ADD COLUMN booking_id INTEGER")
            db.execSQL("ALTER TABLE decisions ADD COLUMN device TEXT")
        }
    }
    fun append(value: Bundle) {
        val id=value.getString("record_id") ?: UUID.randomUUID().toString()
        val row=ContentValues().apply {
            put("id",id);put("recorded_at_ms",value.getLong("recorded_at_ms"))
            put("note",value.getString("note").orEmpty());put("decision",value.getString("decision").orEmpty())
            put("passed",if(value.getBoolean("passed")) 1 else 0)
            put("details",value.getString("details") ?: "{}")
            put("purpose",value.getString("purpose") ?: "")
            if(value.containsKey("booking_id"))put("booking_id",value.getLong("booking_id"))
            put("device",value.getString("device"))
            listOf("similarity","score","round_ms").forEach { if(value.containsKey(it)) put(it,value.getDouble(it)) }
            listOf("round_id","epoch","seq").forEach { put(it,value.getLong(it)) }
        }
        // Duplicate callbacks/retries have the same UUID and cannot create a second row.
        writableDatabase.insertWithOnConflict("decisions",null,row,SQLiteDatabase.CONFLICT_IGNORE).also {
            if(it == -1L && !contains(id)) error("核验记录保存失败")
        }
    }
    fun linkApplication(record: String,id: Long) {
        val values=ContentValues().apply { put("booking_id",id) }
        check(writableDatabase.update("decisions",values,
            "id=? AND passed=1 AND booking_id IS NULL AND purpose IN ('immediate','apply')",arrayOf(record))==1)
    }
    private fun contains(id: String) = readableDatabase.rawQuery("SELECT id FROM decisions WHERE id=?",arrayOf(id)).use { it.moveToFirst() }
    fun latestByPerson(): Map<String,Long> = readableDatabase.rawQuery(
        "SELECT note,MAX(recorded_at_ms) FROM decisions WHERE passed=1 AND decision='passed' GROUP BY note",null
    ).use { cursor ->
        buildMap { while(cursor.moveToNext())put(cursor.getString(0),cursor.getLong(1)) }
    }
    fun personChecks(name:String,offset:Int):List<Bundle> = readRows(readableDatabase.rawQuery(
        "SELECT * FROM decisions WHERE passed=1 AND decision='passed' AND note=? "+
            "ORDER BY recorded_at_ms DESC,rowid DESC LIMIT 21 OFFSET ?",arrayOf(name,offset.toString())))
    fun totals(from: Long, until: Long): Pair<Long,Long> = readableDatabase.rawQuery(
        "SELECT COUNT(*),SUM(passed) FROM decisions WHERE recorded_at_ms>=? AND recorded_at_ms<?",
        arrayOf(from.toString(),until.toString())
    ).use { it.moveToFirst(); it.getLong(0) to it.getLong(1) }

    // Booking.start is the requested slot, not the time at which the user verified.
    fun applicationChecks(ids: List<Long>): Map<Long,Long> {
        if(ids.isEmpty())return emptyMap()
        val params=ids.joinToString(",") { "?" }
        return readableDatabase.rawQuery(
            "SELECT booking_id,MIN(recorded_at_ms) FROM decisions WHERE passed=1 "+
                "AND purpose IN ('apply','immediate') AND booking_id IN ($params) GROUP BY booking_id",
            ids.map { it.toString() }.toTypedArray()
        ).use { cursor ->
            buildMap { while(cursor.moveToNext())put(cursor.getLong(0),cursor.getLong(1)) }
        }
    }
    fun snapshot(limit: Int=500): List<Bundle> = readRows(readableDatabase.rawQuery(
        "SELECT * FROM (SELECT rowid AS position,* FROM decisions ORDER BY recorded_at_ms DESC,rowid DESC LIMIT ?) ORDER BY recorded_at_ms,position",
        arrayOf(limit.coerceIn(1,10000).toString())))
    /** Full database query; report totals are never based on the UI's last-500 cache. */
    fun reportRows(fromMs: Long,untilMs: Long,status: String,keyword: String,id: String?=null): List<Bundle> {
        require(untilMs>fromMs)
        val clauses=mutableListOf("recorded_at_ms>=?","recorded_at_ms<?")
        val args=mutableListOf(fromMs.toString(),untilMs.toString())
        when(status) {"pass" -> clauses.add("passed=1");"fail" -> clauses.add("passed=0");else -> require(status=="all")}
        if(keyword.isNotBlank()) {clauses.add("instr(note,?)>0");args.add(keyword)}
        if(id!=null) {clauses.add("id=?");args.add(id)}
        // Reject excessive results explicitly instead of silently truncating them.
        return readRows(readableDatabase.rawQuery("SELECT * FROM decisions WHERE "+clauses.joinToString(" AND ")+" ORDER BY recorded_at_ms DESC,rowid DESC LIMIT 5001",args.toTypedArray())).also {
            require(it.size<=5000) {"报告超过 5000 条，请缩小日期范围或按姓名筛选"}
        }
    }
    private fun readRows(result: android.database.Cursor): List<Bundle> = result.use { cursor ->
        buildList {
            while(cursor.moveToNext()) add(Bundle().apply {
                putString("event","verification_result")
                putString("record_id",cursor.getString(cursor.getColumnIndexOrThrow("id")))
                putString("note",cursor.getString(cursor.getColumnIndexOrThrow("note")))
                putString("decision",cursor.getString(cursor.getColumnIndexOrThrow("decision")))
                putString("details",cursor.getString(cursor.getColumnIndexOrThrow("details")))
                putString("purpose",cursor.getString(cursor.getColumnIndexOrThrow("purpose")))
                putString("device",cursor.getString(cursor.getColumnIndexOrThrow("device")))
                val bookingColumn=cursor.getColumnIndexOrThrow("booking_id")
                if(!cursor.isNull(bookingColumn))putLong("booking_id",cursor.getLong(bookingColumn))
                putBoolean("passed",cursor.getInt(cursor.getColumnIndexOrThrow("passed"))!=0)
                listOf("recorded_at_ms","round_id","epoch","seq").forEach { putLong(it,cursor.getLong(cursor.getColumnIndexOrThrow(it))) }
                listOf("similarity","score","round_ms").forEach { key ->
                    val index=cursor.getColumnIndexOrThrow(key)
                    if(!cursor.isNull(index)) putDouble(key,cursor.getDouble(index))
                }
            })
        }
    }
    fun count(): Long = readableDatabase.rawQuery("SELECT COUNT(*) FROM decisions",null).use { it.moveToFirst();it.getLong(0) }
    fun export(context: Context): File {
        val folder=File(context.getExternalFilesDir(null),"history").apply { mkdirs() }
        val target=File(folder,"verification_${System.currentTimeMillis()}.csv")
        fun quoted(value: String)="\""+value.replace("\"","\"\"")+"\""
        readableDatabase.rawQuery("SELECT id,recorded_at_ms,note,decision,passed,similarity,score,round_ms,details,purpose,booking_id,device FROM decisions ORDER BY recorded_at_ms,rowid",null).use { cursor ->
            target.bufferedWriter().use { writer ->
                writer.append('\uFEFF');writer.appendLine(cursor.columnNames.joinToString(","))
                while(cursor.moveToNext()) writer.appendLine((0 until cursor.columnCount).joinToString(",") { quoted(if(cursor.isNull(it)) "" else cursor.getString(it)) })
            }
        }
        return target
    }
}
