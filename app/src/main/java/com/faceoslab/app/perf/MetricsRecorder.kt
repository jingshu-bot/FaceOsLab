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
    private var window:PerformanceWindow?=null
    private var current=0L
    private var resources:Bundle?=null
    @Synchronized fun begin(epoch:Long,start:Long=Events.now()) {
        current=epoch;window=PerformanceWindow(start);resources=null
        record(Events.make(0,epoch,"window_start").apply { putLong("t_ns",start) })
    }
    @Synchronized fun end() {
        if(current==0L)return
        val b=Events.make(0,current,"window_end")
        window?.end(b.getLong("t_ns"));record(b);current=0L
    }
    @Synchronized fun stats()=window?.snapshot(Events.now())
    @Synchronized fun resourceSnapshot()=resources?.let {Bundle(it)}
    @Synchronized fun overview():String {
        val s=stats() ?: return "开始采集后显示帧率、延迟和资源占用"
        val r=resources
        fun num(v:Double?)=v?.let {"%.1f".format(it)} ?: "—"
        val count=r?.getInt("ui_frames") ?: 0
        val cpu=r?.takeIf {it.containsKey("cpu_pct")}?.getDouble("cpu_pct")
        val slow=if(count>0) 100.0*r!!.getInt("slow_frames")/count else null
        return "检测 ${num(s.detectFps)} FPS    完整分析 ${num(s.fullFps)} FPS\n"+
            "平均延迟 ${num(s.latency)} ms    界面慢帧 ${num(slow)}%\n"+
            "CPU ${num(cpu)}%    内存 ${num(r?.getInt("pss_kb")?.div(1024.0))} MB"
    }
    @Synchronized fun record(b: Bundle) {
        if(current!=0L && b.getLong("epoch")==current) {
            if(b.getString("event")=="resources") resources=b
            window?.add(b.getString("event").orEmpty(),b.getLong("seq"),b.getLong("t_ns"),
                b.getLong("frame_ns"),b.getDouble("stage_ms",Double.NaN))
        }
        if(rows.size >= 20000) rows.removeFirst(); rows.addLast(Bundle(b))
        monitor.record(TaskMonitor.Event(b.getLong("epoch"),b.getLong("seq"),b.getString("event").orEmpty(),
            b.getLong("t_ns"),b.getLong("frame_ns"),b.getInt("pid"),b.getInt("tid"),
            if(b.getString("event")=="task_end") b.getString("note").orEmpty() else "",b.getLong("callback_ns")))
        if(b.getString("event") !in setOf("sample_skip","model_wait")) Events.log(b)
    }
    @Synchronized fun summary(): String {
        val rowsNow = rows.toList()
        val details = listOf("检测" to setOf("detect_end"), "活体" to setOf("live_pass","live_fail"), "识别" to setOf("recognized")).joinToString("\n") { (name, kinds) ->
            val v=rowsNow.filter { it.getString("event") in kinds && it.containsKey("stage_ms") }.map { it.getDouble("stage_ms") }
            "$name n=${v.size} mean=%.2fms".format(if(v.isEmpty()) 0.0 else v.average())
        }
        val ipc=rowsNow.filter { it.getString("event")=="ipc_receive" && it.getLong("sent_ns")>0 }.map { (it.getLong("recv_ns")-it.getLong("sent_ns"))/1e6 }
        val ipcText="IPC单向投递 n=${ipc.size} mean=%.2fms".format(if(ipc.isEmpty()) 0.0 else ipc.average())
        val s=stats()
        val latency=if(s?.latency!=null)"本轮 P50 %.1f ms  P95 %.1f ms".format(s.median,s.p95) else "本轮暂无完整分析帧"
        return overview()+"\n$latency\n各轮累计\n$details\n$ipcText"
    }
    @Synchronized fun snapshot() = rows.map { Bundle(it) }
    fun export(context: Context): File {
        val file = File(context.getExternalFilesDir(null), "events_${System.currentTimeMillis()}.csv")
        val keys = listOf("seq","epoch","event","decision","round_id","recorded_at_ms","round_ms","passed","t_ns","pid","tid","frame_ns","sensor_ns","cpu_pct","pss_kb","main_pss","ai_pid","main_cpu","ai_cpu","slow_frames","ui_frames","sent_ns","recv_ns","callback_ns","start_ns","done_ns","stage_ms","e2e_ms","score","similarity","note")
        fun esc(v: Any?) = "\"" + (v?.toString() ?: "").replace("\"","\"\"") + "\""
        file.bufferedWriter().use { out ->
            out.appendLine("config," + keys.joinToString(","))
            snapshot().forEach { b -> out.appendLine(esc(config.label())+","+keys.joinToString(","){esc(b.get(it))}) }
        }; return file
    }
}
