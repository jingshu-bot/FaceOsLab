package com.faceoslab.app.perf

/** Only intervals with observed endpoints are labelled; unmeasured gaps remain explicit. */
object TaskTiming {
    data class Segment(val label: String,val start: Long,val end: Long,val type: String) {
        val ms get()=(end-start)/1e6
    }
    fun segments(task: TaskMonitor.Task): List<Segment> {
        val marks=task.marks.associate { it.kind to it.at }
        val intervals=mutableListOf<Segment>()
        fun add(label: String,start: Long?,end: Long?,type: String) {
            if(start!=null && end!=null && start>0 && end>=start) intervals.add(Segment(label,start,end,type))
        }
        for(s in task.spans) if(s.queued>0 && s.running>0) add(
            when(s.stage) { "detect" -> "检测排队";"live" -> "活体排队";else -> "识别排队" },s.queued,s.running,"wait")
        add("图像准备",task.arrival,marks["detect_post"],"gap")
        add("人脸检测",marks["detect_start"],marks["detect_end"],"detect")
        add("请求传输",marks["ipc_send"],marks["ipc_receive"],"ipc")
        add("活体推理",marks["live_start"],marks["live_pass"] ?: marks["live_fail"],"live")
        add("身份识别",marks["recog_start"],marks["recog_model_end"] ?: marks["recognized"],"recog")
        add("结果回调",marks["recognized"] ?: marks["live_fail"],marks["result_callback"],"ipc")
        add("回调至界面更新",marks["result_callback"],marks["display"],"ui")
        val end=task.finish
        val result=mutableListOf<Segment>();var cursor=task.arrival
        for(s in intervals.sortedBy { it.start }) {
            val a=maxOf(s.start,cursor);val b=minOf(s.end,end)
            if(b<=a) continue
            if(a>cursor) result.add(Segment("转换与衔接",cursor,a,"gap"))
            result.add(s.copy(start=a,end=b));cursor=b
        }
        if(end>cursor) result.add(Segment("转换与衔接",cursor,end,"gap"))
        return result
    }
}
