package com.faceoslab.app.perf

import android.content.Context
import android.os.Bundle
import com.faceoslab.app.LabConfig
import java.io.File
import java.util.ArrayDeque

/** One bounded ring in main process. Export is called on a background executor. */
class MetricsRecorder(private val config: LabConfig) {
    private val rows = ArrayDeque<Bundle>()
    val monitor=TaskMonitor()
    @Synchronized fun record(b: Bundle) {
        if(rows.size >= 20000) rows.removeFirst(); rows.addLast(Bundle(b))
        monitor.record(TaskMonitor.Event(b.getLong("epoch"),b.getLong("seq"),b.getString("event").orEmpty(),
            b.getLong("t_ns"),b.getLong("frame_ns"),b.getInt("pid"),b.getInt("tid"),
            if(b.getString("event")=="task_end") b.getString("note").orEmpty() else "",b.getLong("callback_ns")))
        Events.log(b)
    }
    @Synchronized fun summary(): String {
        val rowsNow = rows.toList()
        val completed = rowsNow.filter { it.getString("event") == "display" && it.containsKey("e2e_ms") }
        val times = completed.map { it.getDouble("e2e_ms") }.sorted()
        val details = listOf("检测" to setOf("detect_end"), "活体" to setOf("live_pass","live_fail"), "识别" to setOf("recognized")).joinToString("\n") { (name, kinds) ->
            val v=rowsNow.filter { it.getString("event") in kinds && it.containsKey("stage_ms") }.map { it.getDouble("stage_ms") }
            "$name n=${v.size} mean=%.2fms".format(if(v.isEmpty()) 0.0 else v.average())
        }
        val ipc=rowsNow.filter { it.getString("event")=="ipc_receive" && it.getLong("sent_ns")>0 }.map { (it.getLong("recv_ns")-it.getLong("sent_ns"))/1e6 }
        val ipcText="IPC单向投递 n=${ipc.size} mean=%.2fms".format(if(ipc.isEmpty()) 0.0 else ipc.average())
        if(times.isEmpty()) return "等待端到端样本 n=0\n$details\n$ipcText"
        fun pct(p: Double) = times[(kotlin.math.ceil(times.size*p).toInt()-1).coerceAtLeast(0)]
        // Do not include background/rotation gaps between camera epochs in effective FPS.
        var intervals=0;var activeNs=0L
        completed.groupBy { it.getLong("epoch") }.values.forEach { session ->
            if(session.size>1) {
                val delta=session.last().getLong("t_ns")-session.first().getLong("t_ns")
                if(delta>0) { intervals+=session.size-1;activeNs+=delta }
            }
        }
        val fps = if(activeNs>0) intervals*1e9/activeNs else 0.0
        return "n=${times.size} mean=%.1f P50=%.1f P95=%.1f ms 有效FPS=%.2f".format(times.average(),pct(.5),pct(.95),fps)+"\n$details\n$ipcText"
    }
    @Synchronized fun snapshot() = rows.map { Bundle(it) }
    fun export(context: Context): File {
        val file = File(context.getExternalFilesDir(null), "events_${System.currentTimeMillis()}.csv")
        val keys = listOf("seq","epoch","event","decision","round_id","recorded_at_ms","round_ms","passed","t_ns","pid","tid","frame_ns","sent_ns","recv_ns","callback_ns","start_ns","done_ns","stage_ms","e2e_ms","score","similarity","note")
        fun esc(v: Any?) = "\"" + (v?.toString() ?: "").replace("\"","\"\"") + "\""
        file.bufferedWriter().use { out ->
            out.appendLine("config," + keys.joinToString(","))
            snapshot().forEach { b -> out.appendLine(esc(config.label())+","+keys.joinToString(","){esc(b.get(it))}) }
        }; return file
    }
}
