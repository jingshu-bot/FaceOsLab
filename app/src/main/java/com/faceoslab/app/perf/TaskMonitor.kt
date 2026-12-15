package com.faceoslab.app.perf

/** Bounded, incremental observation of application tasks; never controls scheduling. */
class TaskMonitor(private val limit: Int = 160) {
    data class Key(val epoch: Long,val seq: Long)
    data class Event(val epoch: Long,val seq: Long,val kind: String,val at: Long,
        val frame: Long=0,val pid: Int=0,val tid: Int=0,val note: String="",val callback: Long=0)
    enum class State { NONE, QUEUED, RUNNING, RELEASED, REJECTED }
    data class Span(val stage: String,val queued: Long=0,val running: Long=0,val released: Long=0,
        val state: State=State.NONE,val pid: Int=0,val tid: Int=0)
    data class Mark(val kind: String,val at: Long,val pid: Int,val tid: Int)
    data class Task(val key: Key,val session: Int,val arrival: Long,val last: Long,
        val outcome: String?,val ended: Long?,val spans: List<Span>,val marks: List<Mark>,val observed: Boolean) {
        val running get()=spans.count { it.state==State.RUNNING }
        val waiting get()=spans.count { it.state==State.QUEUED }
        val label get()=outcome ?: when {
            spans.any { it.stage=="recog" && it.state==State.RUNNING } -> "身份识别"
            spans.any { it.stage=="recog" && it.state==State.QUEUED } -> "等待识别"
            spans.any { it.stage=="live" && it.state==State.RUNNING } -> "活体检测"
            spans.any { it.stage=="live" && it.state==State.QUEUED } -> "等待活体"
            spans.any { it.stage=="detect" && it.state==State.RUNNING } -> "人脸检测"
            spans.any { it.stage=="detect" && it.state==State.QUEUED } -> "等待检测"
            else -> "传输与衔接"
        }
        val uiAt get()=marks.firstOrNull { it.kind=="display" }?.at
        val finish get()=maxOf(ended ?: last,uiAt ?: 0)
        val elapsedMs get()=(finish-arrival).coerceAtLeast(0)/1e6
    }
    data class Snapshot(val epoch: Long,val observing: Boolean,val tasks: List<Task>,val received: Long,
        val completed: Long,val dropped: Long,val expired: Long,val errors: Long) {
        val current get()=tasks.filter { it.key.epoch==epoch }
        val running get()=if(observing) current.sumOf { it.running } else 0
        val waiting get()=if(observing) current.sumOf { it.waiting } else 0
    }
    private data class MutableTask(val key: Key,val session: Int,var arrival: Long,var last: Long,
        var outcome: String?=null,var ended: Long?=null,
        val spans: MutableMap<String,Span> = linkedMapOf(),val marks: MutableMap<String,Mark> = linkedMapOf())
    private val tasks=linkedMapOf<Key,MutableTask>()
    private var epoch=0L;private var session=0;private var observing=false
    private var received=0L;private var completed=0L;private var dropped=0L;private var expired=0L;private var errors=0L
    @Synchronized fun begin(value: Long) {
        if(observing) end(0)
        epoch=value;session++;observing=true;received=0;completed=0;dropped=0;expired=0;errors=0
    }
    @Synchronized fun end(at: Long) {
        tasks.values.filter { it.key.epoch==epoch && it.outcome==null }.forEach {
            it.outcome="观察已结束";it.ended=if(at>0) at else it.last
        }
        observing=false
    }
    @Synchronized fun record(e: Event) {
        if(!observing || e.epoch!=epoch || e.seq<=0 || e.kind !in kinds) return
        val key=Key(e.epoch,e.seq)
        val t=tasks.getOrPut(key) {
            received++
            MutableTask(key,session,if(e.frame>0) e.frame else e.at,e.at)
        }
        if(e.frame>0) t.arrival=minOf(t.arrival,e.frame)
        t.last=maxOf(t.last,e.at)
        t.marks.putIfAbsent(e.kind,Mark(e.kind,e.at,e.pid,e.tid))
        if(e.callback>0 && e.kind in setOf("recognized","live_fail"))
            t.marks.putIfAbsent("result_callback",Mark("result_callback",e.callback,0,0))
        val stage=e.kind.substringBefore('_')
        val state=e.kind.substringAfter('_')
        if(stage in stages && state in lifecycle) {
            val old=t.spans[stage] ?: Span(stage)
            // Timestamped lifecycle events can arrive after another stage has advanced.
            t.spans[stage]=when(state) {
                "queued" -> old.copy(queued=e.at,state=if(old.state==State.NONE) State.QUEUED else old.state)
                "running" -> old.copy(running=e.at,state=if(old.state==State.RELEASED) State.RELEASED else State.RUNNING,pid=e.pid,tid=e.tid)
                "released" -> old.copy(released=e.at,state=State.RELEASED)
                else -> old.copy(state=State.REJECTED)
            }
        }
        val outcome=when(e.kind) {
            "recognized" -> "识别完成"
            "enrollment_progress" -> "录入角度采样完成"
            "live_fail" -> "活体未通过 · 单帧"
            "task_end" -> e.note.ifBlank { "仅完成检测" }
            "detect_rejected","live_rejected","recog_rejected","detect_drop","client_drop","busy" -> "容量已满 · 已丢弃"
            "timeout" -> "请求已过期"
            "error" -> "处理异常"
            else -> null
        }
        // A late successful callback cannot turn an expired observation into a success.
        if(outcome!=null && t.outcome==null) {
            t.outcome=outcome;t.ended=maxOf(e.at,e.callback)
            when {
                e.kind in setOf("timeout") -> expired++
                outcome=="容量已满 · 已丢弃" -> dropped++
                e.kind=="error" -> errors++
                else -> completed++
            }
        }
        while(tasks.size>limit) {
            val remove=tasks.entries.firstOrNull { it.value.outcome!=null && it.value.spans.values.none { s -> s.state==State.RUNNING || s.state==State.QUEUED } }
                ?: tasks.entries.firstOrNull { it.key.epoch!=epoch } ?: tasks.entries.first()
            tasks.remove(remove.key)
        }
    }
    @Synchronized fun snapshot()=Snapshot(epoch,observing,tasks.values.map { t ->
        Task(t.key,t.session,t.arrival,t.last,t.outcome,t.ended,stages.map { t.spans[it] ?: Span(it) },
            t.marks.values.sortedBy { it.at },observing && t.key.epoch==epoch)
    },received,completed,dropped,expired,errors)
    companion object {
        val stages=listOf("detect","live","recog")
        private val lifecycle=setOf("queued","running","released","rejected")
        private val kinds=(stages.flatMap { stage -> lifecycle.map { "${stage}_$it" } }+listOf(
            "frame_arrival","display","detect_post","detect_start","detect_end","task_end","client_drop","detect_drop",
            "ipc_send","ipc_receive","live_post","live_start","live_pass","live_fail","recog_post",
            "recog_start","recog_model_end","recognized","enrollment_progress","timeout","busy","error")).toSet()
    }
}
