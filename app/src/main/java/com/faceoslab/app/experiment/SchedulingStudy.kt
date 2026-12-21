package com.faceoslab.app.experiment

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Process
import com.faceoslab.app.ai.ScrfdDetector
import com.faceoslab.app.sched.FramePolicy
import com.faceoslab.app.sched.FrameScheduler
import com.faceoslab.app.sched.StageExecutor
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport
import kotlin.math.ceil

/** Same decoded, read-only image and nominal arrival times for every variant. */
object SchedulingStudy {
    data class Segment(val name:String,val count:Int,val periodMs:Int)
    enum class Load(val title:String,val description:String,vararg val segments:Segment) {
        HIGH("高","45 帧，每 33 ms 一帧",Segment("high",45,33)),
        MEDIUM("中","24 帧，每 67 ms 一帧",Segment("medium",24,67)),
        LOW("低","9 帧，每 200 ms 一帧",Segment("low",9,200)),
        BURST("突发","低速 6 帧 → 高速 45 帧 → 低速 10 帧",
            Segment("before",6,200),Segment("burst",45,33),Segment("after",10,200));

        val timeline=buildList {
            var offset=0L
            for(segment in segments) repeat(segment.count) {
                add(offset to segment.name)
                offset+=segment.periodMs*1_000_000L
            }
        }
    }
    const val DEADLINE_MS=200
    const val HEADER="round,policy,seq,target_ns,arrival_ns,start_ns,end_ns,status,workers,cpu_ms,wall_ns,load,phase,decision_ns,retired_ns,evicted_by"
    data class Frame(val seq:Int,val target:Long,val arrival:Long,val workers:Int,val phase:String) {
        var start=0L
        var end=0L
        var status="pending"
        var decision=0L
        var retired=0L
        var evictedBy=-1
        val ms get()=(end-arrival)/1e6
    }
    data class Round(val trial:Int,val policy:FramePolicy,val frames:List<Frame>,val cpu:Long,val wall:Long,val load:Load) {
        fun csv(profile:String=load.name)=frames.joinToString("\n") { f->
            listOf(trial,policy.name,f.seq,f.target,f.arrival,f.start,f.end,f.status,f.workers,cpu,wall,profile,f.phase,f.decision,f.retired,f.evictedBy).joinToString(",")
        }
    }
    class Stats(runs:List<Round>) {
        private val frames=runs.flatMap {it.frames}
        private val times=frames.filter {it.status=="done"}.map {it.ms}.sorted()
        private val seconds=runs.sumOf {it.wall}/1e9
        val total=frames.size
        val done=times.size
        val skipped=frames.count {it.status=="skip"}
        val evicted=frames.count {it.status=="evict"}
        val rejected=frames.count {it.status=="reject"}
        val timely=times.count {it<=DEADLINE_MS}
        val p95=times[ceil(.95*done).toInt()-1]
        val fps=done/seconds
        val cpu=runs.sumOf {it.cpu}/(seconds*10)
    }

    fun run(context:Context,repeats:Int,load:Load,cancelled:()->Boolean,progress:(Int,Int,FramePolicy)->Unit):List<Round> {
        require(repeats in 1..5)
        val image=context.assets.open("public_faces/astronaut.jpg").use {requireNotNull(BitmapFactory.decodeStream(it))}
        try {
            ScrfdDetector(context).use { detector->
                val sample={ check(detector.detect(image).isNotEmpty()) { "内置样本未检出人脸" } }
                repeat(6) { if(cancelled())throw CancellationException();sample() }
                val runs=mutableListOf<Round>()
                val policies=FramePolicy.entries
                repeat(repeats) { trial->
                    for(i in policies.indices) {
                        if(cancelled()) throw CancellationException()
                        val policy=policies[(i+trial*2)%policies.size]
                        progress(runs.size+1,repeats*policies.size,policy)
                    runs+=measure(trial+1,policy,load,cancelled) { sample() }
                    }
                }
                return runs
            }
        } finally { image.recycle() }
    }

    fun measure(trial:Int,policy:FramePolicy,load:Load,cancelled:()->Boolean,
                timeline:List<Pair<Long,String>> = load.timeline,detect:(Int)->Unit):Round {
        val pool=StageExecutor("study-det",policy.workers,2)
        val scheduler=FrameScheduler(pool,policy)
        val frames=ArrayList<Frame>(timeline.size)
        val cpu:Long
        val start:Long
        try {
            // Allocate thread-local detector scratch before the timed section.
            val warm=CountDownLatch(pool.workers)
            val failed=AtomicBoolean()
            repeat(pool.workers) {
                check(pool.submit({ if(it=="released") warm.countDown() }) {
                    try { detect(-1) } catch(e:Exception) { failed.set(true) }
                })
            }
            warm.await()
            check(!failed.get()) { "检测线程预热失败" }
            cpu=Process.getElapsedCpuTime()
            start=System.nanoTime()
            timeline.forEachIndexed { seq,(offset,phase)->
                val target=start+offset
                while(true) {
                    if(cancelled()) throw CancellationException()
                    val left=target-System.nanoTime()
                    if(left<=0) break
                    LockSupport.parkNanos(left)
                }
                val now=System.nanoTime()
                val f=Frame(seq,target,now,pool.workers,phase)
                frames.add(f)
                if(scheduler.atCapacity()) {
                    f.status="skip";f.decision=System.nanoTime();f.retired=f.decision
                    return@forEachIndexed
                }
                val accepted=scheduler.offer(observe={event->
                    when(event) {
                        "queued","rejected" -> f.decision=System.nanoTime()
                        "released" -> f.retired=System.nanoTime()
                    }
                },onEvicted={
                    // Only the single submitting thread removes queued work, inside offer().
                    f.retired=System.nanoTime();f.evictedBy=frames.last().seq;f.status="evict"
                }) {
                    if(cancelled()) return@offer
                    f.start=System.nanoTime()
                    try {
                        detect(seq)
                        f.end=System.nanoTime()
                        f.status="done"
                    } catch(e:Exception) { f.status="error" }
                }
                if(!accepted) { f.status="reject";f.retired=f.decision }
            }
        } finally {
            pool.shutdown()
            pool.awaitDrained()
        }
        val wall=System.nanoTime()-start
        val used=Process.getElapsedCpuTime()-cpu
        if(cancelled()) throw CancellationException()
        check(frames.all {it.status in setOf("done","skip","reject","evict")} && frames.any {it.status=="done"}) {
            "检测未完成，请重新测试"
        }
        check(pool.inFlight==0 && pool.done.get()+pool.dropped.get()==frames.count {it.status!="skip"}.toLong()+policy.workers)
        return Round(trial,policy,frames,used,wall,load)
    }
}
