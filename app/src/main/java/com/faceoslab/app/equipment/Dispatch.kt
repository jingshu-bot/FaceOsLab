package com.faceoslab.app.equipment

/** A non-preemptive, discrete time comparison on one virtual device. */
object Dispatch {
    enum class Policy(val label: String) {
        FIFO("先来先服务"), SHORT("短作业优先"), PRIORITY("优先级"), AGING("优先级老化")
    }
    data class Job(val name: String,val arrival: Int,val minutes: Int,val priority: Int)
    data class Slot(val job: Job,val start: Int) {
        val end get()=start+job.minutes
        val waitTime get()=start-job.arrival
    }

    val sample=listOf(Job("A",0,8,1),Job("B",1,6,1),Job("C",2,2,2),
        Job("D",4,4,3),Job("E",9,3,4),Job("F",13,1,4))

    fun schedule(policy: Policy, tasks: List<Job> = sample): List<Slot> {
        val pending=tasks.sortedBy { it.arrival }.toMutableList()
        var time=0
        return buildList {
            while(pending.isNotEmpty()) {
                time=maxOf(time,pending.first().arrival)
                val next=pending.takeWhile { it.arrival<=time }.maxBy {
                    when(policy) {
                        Policy.FIFO -> 0
                        Policy.SHORT -> -it.minutes
                        Policy.PRIORITY -> it.priority
                        Policy.AGING -> it.priority+(time-it.arrival)/3
                    }
                }
                add(Slot(next,time))
                time+=next.minutes
                pending.remove(next)
            }
        }
    }
}
