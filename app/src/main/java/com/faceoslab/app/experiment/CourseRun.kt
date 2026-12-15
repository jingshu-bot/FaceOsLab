package com.faceoslab.app.experiment

import com.faceoslab.app.LabConfig
import com.faceoslab.app.perf.*
import org.json.JSONObject

enum class Course(val title:String,val labels:List<String>) {
    BASE("基线运行",listOf("默认配置")),
    MODEL("活体模型",listOf("原版","图优化")),
    IPC("进程通信",listOf("单进程","双进程")),
    THREAD("检测线程",listOf("1 线程","2 线程")),
    LIMIT("信号量限流",listOf("容量 2","容量 8")),
    IO("单帧 I/O",listOf("相机到界面"));

    fun config(index:Int):LabConfig {
        val c=LabConfig()
        return when(this) {
            MODEL -> c.copy(optimized=index==1)
            IPC -> c.copy(dual=index==1)
            THREAD -> c.copy(detectThreads=index+1)
            LIMIT -> c.copy(capacity=if(index==0)2 else 8,intervalMs=0)
            else -> c
        }
    }
    fun order(repeats:Int)=List(repeats) { if(it%2==0)labels.indices.toList() else labels.indices.reversed().toList() }.flatten()

    fun result(index:Int,recorder:MetricsRecorder,file:String):JSONObject {
        val s=requireNotNull(recorder.stats())
        val all=recorder.snapshot()
        val start=all.first {it.getString("event")=="window_start"}.getLong("t_ns")
        val rows=all.filter {it.getLong("t_ns")>=start && (!it.containsKey("frame_ns") || it.getLong("frame_ns")>=start)}
        val samples=rows.filter {it.getString("event")=="resources"}
        val last=samples.lastOrNull()
        val ui=last?.getInt("ui_frames") ?: 0
        val frames=rows.count {it.getString("event")=="frame_arrival"}
        val rejected=rows.filter {it.getString("event") in setOf("busy","detect_drop","client_drop")}.distinctBy {it.getLong("seq")}
        val ipc=rows.filter {it.getString("event")=="ipc_receive" && it.getLong("sent_ns")>0}
        val queue=rows.filter {it.getString("event")=="detect_queued"}.associate {it.getLong("seq") to it.getLong("t_ns")}
        val waits=rows.filter {it.getString("event")=="detect_running"}.mapNotNull { b->
            queue[b.getLong("seq")]?.let {(b.getLong("t_ns")-it)/1e6}
        }
        val task=recorder.monitor.snapshot().tasks.lastOrNull {t->
            t.arrival>=start && t.uiAt!=null && t.marks.map {it.kind}.containsAll(listOf("ipc_receive","ipc_send","recognized","result_callback"))
        }
        val valid=rows.none {it.getString("event")=="error"} && when(this) {
            MODEL -> s.live!=null
            IPC -> ipc.isNotEmpty() && s.live!=null
            IO -> task!=null
            else -> s.detected>0
        }
        return JSONObject().apply {
            put("valid",valid);put("variant",index);put("config",config(index).label());put("file",file)
            put("seconds",s.seconds);put("frames",frames);put("full",s.full);put("detected",s.detected)
            put("fps",s.detectFps);put("full_fps",s.fullFps);put("mean",s.latency);put("median",s.median);put("p95",s.p95)
            put("detect",s.detect);put("live",s.live);put("match",s.match)
            put("cpu",samples.filter {it.containsKey("cpu_pct")}.map {it.getDouble("cpu_pct")}.average().takeIf {it.isFinite()})
            put("memory",samples.maxOfOrNull {it.getInt("pss_kb")/1024.0})
            if(ui>0)put("slow",last!!.getInt("slow_frames")*100.0/ui)
            put("ipc",ipc.map {(it.getLong("recv_ns")-it.getLong("sent_ns"))/1e6}.average().takeIf {it.isFinite()})
            put("wait",waits.average().takeIf {it.isFinite()})
            put("drop",rejected.size);put("errors",rows.count {it.getString("event")=="error"})
            put("timeout",rows.count {it.getString("event")=="timeout"})
            if(frames>0)put("drop_rate",rejected.size*100.0/frames)
            if(this@Course==IO && task!=null)put("task",TaskArchive.encode(task))
        }
    }
    fun valid(runs:List<JSONObject>)=labels.indices.all {i->runs.any {it.optInt("variant")==i}} &&
        runs.all {it.optBoolean("valid")}
    fun comparison(runs:List<JSONObject>):List<List<String>> {
        val fields=linkedMapOf("fps" to "检测 FPS","full_fps" to "完整分析 FPS","mean" to "界面延迟 ms",
            "p95" to "延迟 P95 ms","cpu" to "CPU %","memory" to "峰值内存 MB","slow" to "慢帧 %",
            "detect" to "检测 ms","live" to "活体 ms","match" to "识别 ms","ipc" to "请求投递 ms",
            "wait" to "检测排队 ms","drop_rate" to "容量丢弃 %","errors" to "异常数","timeout" to "超时数")
        return listOf(listOf("每轮均值")+labels)+fields.map {(field,label)->
            listOf(label)+labels.indices.map { i->
                val avg=runs.filter {it.optInt("variant")==i}.map {it.optDouble(field)}.filter {it.isFinite()}.average()
                if(avg.isFinite())"%.2f".format(avg) else "—"
            }
        }
    }
    fun summary(runs:List<JSONObject>):String {
        if(runs.isEmpty())return "待采集"
        if(runs.any {it.optInt("errors")>0})return "出现运行异常，请检查后重测"
        if(!valid(runs))return "样本不足，保持单人正脸后重测"
        val key=when(this){MODEL->"live";IPC->"ipc";LIMIT->"drop_rate";IO->"mean";else->"fps"}
        val unit=when(key){"fps"->" FPS";"drop_rate"->"%";else->" ms"}
        val metric=when(key){"fps"->"检测";"live"->"活体";"ipc"->"投递";"mean"->"界面延迟";else->"容量丢弃"}
        val averages=labels.indices.map {i->runs.filter {it.getInt("variant")==i}.map {it.optDouble(key)}.average()}
        if(averages.any {!it.isFinite()})return "缺少完整数据"
        return metric+"  "+averages.joinToString(" → ") {"%.2f".format(it)}+unit
    }
    companion object {
        fun runs(group:JSONObject?):List<JSONObject> {
            val a=group?.optJSONArray("runs") ?: return emptyList()
            return List(a.length()){a.getJSONObject(it)}
        }
    }
}
