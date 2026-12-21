package com.faceoslab.app.equipment

/** The live queue, the teaching demo and the offline comparison share the same priority rule. */
object Dispatch {
    enum class Policy(val label: String) {
        FIFO("先来先服务"), SHORT("短作业优先"), PRIORITY("优先级"), AGING("优先级老化");
        val usesPriority get()=this==PRIORITY || this==AGING
        fun guidance()=when(this) {
            PRIORITY -> "优先级高的先叫号，同分时任务截止更早的优先。"
            AGING -> "从申请时段开始每等满 3 分钟加 1 分，同分时任务截止更早的优先。"
            else -> "当前按${label}排队，截止时间不影响顺序。可在系统的设备资源调度中切换策略。"
        }
    }
    data class Job(val name: String,val arrival: Int,val minutes: Int,val priority: Int,val deadline:Int?=null)
    data class Slot(val job: Job,val start: Int) {
        val end get()=start+job.minutes
        val waitTime get()=start-job.arrival
    }

    private fun example(name:String,arrival:Int,minutes:Int,deadline:Int)=
        Job(name,arrival,minutes,TaskDeadline.priority((arrival+minutes)*TaskDeadline.MINUTE,deadline*TaskDeadline.MINUTE),deadline)
    val sample=listOf(example("A",0,8,90),example("B",1,6,75),example("C",2,2,40),
        example("D",4,4,22),example("E",9,3,26),example("F",13,1,24))

    const val AGING_INTERVAL=180_000L
    fun bonus(policy:Policy,waitedMs:Long)=
        if(policy==Policy.AGING) waitedMs.coerceAtLeast(0)/AGING_INTERVAL else 0L

    private fun score(policy: Policy, durationMs: Long, priority: Int, waitedMs: Long): Long =
        when(policy) {
            Policy.FIFO -> 0L
            Policy.SHORT -> -durationMs
            Policy.PRIORITY,Policy.AGING -> priority+bonus(policy,waitedMs)
        }

    fun rank(policy: Policy, eligible: List<Booking>, now: Long): List<Booking> =
        eligible.sortedWith(compareByDescending<Booking> { it.calledAt>0 }
            .thenByDescending { score(policy,it.end-it.start,it.priority,now-it.start) }
            .thenBy { if(policy.usesPriority) it.taskDeadline ?: Long.MAX_VALUE else 0L }
            .thenBy { it.start }.thenBy { it.id })

    // Replay missed releases and call deadlines at their event times, even after the app was closed.
    fun settle(open: List<Booking>, people: Map<String,String>, policy: Policy,
               since: Long, now: Long): List<Booking> {
        val rows=open.associateBy { it.id }.toMutableMap()
        var cursor=since.coerceAtMost(now)
        for(b in open) {
            if(b.active) {
                cursor=maxOf(cursor,b.end)
                if(b.end<=now) rows[b.id]=b.copy(state="到期归还",returned=b.end)
            } else if(b.pending && people[b.name]!=b.owner && b.calledAt>0) {
                rows[b.id]=b.copy(calledAt=0)
                cursor=maxOf(cursor,now)
            }
        }
        while(cursor<=now) {
            val waiting=rows.values.filter { it.pending && it.end>cursor && people[it.name]==it.owner }
            val first=waiting.minOfOrNull { it.start } ?: break
            cursor=maxOf(cursor,first)
            if(cursor>now)break
            val chosen=rank(policy,waiting.filter {it.start<=cursor},cursor).first()
            val called=if(chosen.calledAt>0) chosen else chosen.copy(calledAt=cursor)
            rows[called.id]=called
            if(called.callEnd>now)break
            rows[called.id]=called.copy(state=if(called.callEnd==called.end)"已过期" else "叫号超时")
            cursor=called.callEnd
        }
        return rows.values.map { if(it.pending && it.end<=now) it.copy(state="已过期") else it }
    }

    fun schedule(policy: Policy, tasks: List<Job> = sample): List<Slot> {
        val pending=tasks.sortedBy { it.arrival }.toMutableList()
        var time=0
        return buildList {
            while(pending.isNotEmpty()) {
                time=maxOf(time,pending.first().arrival)
                val next=pending.takeWhile { it.arrival<=time }.minWith(compareByDescending<Job> {
                    score(policy,it.minutes*TaskDeadline.MINUTE,it.priority,(time-it.arrival)*TaskDeadline.MINUTE)
                }.thenBy { if(policy.usesPriority) it.deadline ?: Int.MAX_VALUE else 0 })
                add(Slot(next,time))
                time+=next.minutes
                pending.remove(next)
            }
        }
    }
}
