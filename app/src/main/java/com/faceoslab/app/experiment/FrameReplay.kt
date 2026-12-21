package com.faceoslab.app.experiment

import com.faceoslab.app.sched.FramePolicy

/** A snapshot at admission, before future events in the same run. */
class FrameReplay private constructor(private val runs:List<Map<FramePolicy,List<Item>>>) {
    data class Item(val seq:Int,val arrival:Long,val start:Long,val end:Long,val status:String,
                    val decision:Long,val retired:Long,val by:Int)
    data class Step(val incoming:Item,val slots:List<Item>,val removed:Item?,val origin:Long)
    val rounds=runs.size
    val count=runs.first().values.first().size
    fun step(round:Int,seq:Int,policy:FramePolicy):Step {
        val items=runs[round].getValue(policy)
        val f=items[seq]
        val slots=items.take(seq+1).filter { it.status!="skip" && it.status!="reject" &&
            (it.retired>f.decision || it.by>seq) && (it.end==0L || it.end>f.decision) }
        return Step(f,slots,items.firstOrNull {it.by==seq},items.first().arrival)
    }

    companion object {
        // Older CSV files lack an eviction clock. Never guess an exact time.
        fun parse(csv:String):FrameReplay?=runCatching {
            val lines=csv.trim().lines()
            require(lines.first()==SchedulingStudy.HEADER)
            val rows=lines.drop(1).map {it.split(',')}
            val runs=rows.groupBy {it[0].toInt()}.toSortedMap().values.map { trial->
                FramePolicy.entries.associateWith { policy->
                    trial.filter {it[1]==policy.name}.mapIndexed { i,r->
                        Item(r[2].toInt(),r[4].toLong(),r[5].toLong(),r[6].toLong(),r[7],
                            r[13].toLong(),r[14].toLong(),r[15].toInt()).also {
                            require(it.seq==i && it.retired>=it.decision && it.decision>=it.arrival)
                        }
                    }
                }
            }
            require(runs.flatMap {it.values}.map {it.size}.distinct().single()>0)
            FrameReplay(runs)
        }.getOrNull()
    }
}
