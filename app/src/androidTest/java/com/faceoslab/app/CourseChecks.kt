package com.faceoslab.app

import android.app.Instrumentation
import android.os.Bundle
import android.os.Process
import com.faceoslab.app.ai.MiniFasLiveness
import com.faceoslab.app.experiment.Course
import com.faceoslab.app.ipc.*
import com.faceoslab.app.perf.Events
import com.faceoslab.app.sched.StageExecutor
import org.json.JSONObject
import java.io.File
import java.util.concurrent.*

object CourseChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val out=File(ctx.getExternalFilesDir(null),"course-checks").apply {mkdirs()}
        val baseline=JSONObject("""{"valid":true,"variant":0,"full":4,"detected":6,"full_fps":2,"mean":12,"median":11,"p95":17,"detect":6,"live":2,"match":2}""")
            .put("config",LabConfig().label())
        val runs=List(3){JSONObject(baseline.toString())}
        check(!Course.BASE.valid(listOf(baseline)) && Course.BASE.valid(runs))
        runs[1].put("full",0)
        check(!Course.BASE.valid(runs))
        check(!Course.IO.valid(List(3){baseline}))
        val replies=LinkedBlockingQueue<Bundle>()
        val client=AiServiceClient(ctx,LabConfig()) {replies.add(it)}
        fun take(vararg kinds:String):Bundle {
            val until=Events.now()+15_000_000_000L
            while(Events.now()<until) {
                val b=replies.poll(300,TimeUnit.MILLISECONDS) ?: continue
                if(b.getString("event") in kinds)return b
            }
            error("Missing "+kinds.toList())
        }
        fun ready():Int {
            take("bound")
            client.poll()
            val status=take("status")
            check(status.getBoolean("ready"))
            return status.getInt("pid")
        }
        val input=ByteArray(80*80*3)
        fun request(epoch:Long)=Bundle().apply {
            putLong("seq",-1);putBoolean("probe",true);putLong("epoch",epoch)
            putLong("deadline_ns",Events.now()+1_500_000_000L)
            putByteArray("crop80",input);putByteArray("crop112",ByteArray(112*112*3))
        }
        try {
            test.runOnMainSync {client.bind()}
            val before=ready()
            check(before!=Process.myPid())
            val start=Events.now()
            client.crash()
            val down=take("disconnected").getLong("t_ns")
            val after=ready()
            check(before!=after && after!=Process.myPid())
            val loaded=Events.now()
            check(client.submit(request(loaded)))
            val result=take("live_pass","live_fail")
            check(result.getInt("pid")==after)
            File(out,"recovery.csv").writeText("main_pid,before_pid,after_pid,start_ns,down_ns,ready_ns,callback_ns\n"+
                listOf(Process.myPid(),before,after,start,down,loaded,result.getLong("callback_ns")).joinToString(",")+"\n")
        } finally {test.runOnMainSync {client.close()}}
        // Withhold the reply at the AIDL boundary. No delay added to production code.
        val delayed=AiServiceClient(ctx,LabConfig(dual=false)) { replies.add(it) }
        val callbacks=LinkedBlockingQueue<IAiCallback>()
        val fake=object:IAiService.Stub() {
            override fun submit(request:Bundle,callback:IAiCallback) {callbacks.add(callback)}
            override fun status(callback:IAiCallback) {}
            override fun deleteTemplate(name:String,callback:IAiCallback) {}
            override fun importSample(id:String,callback:IAiCallback) {}
            override fun evaluate(json:String,callback:IAiCallback) {}
            override fun cancelEvaluation() {}
            override fun crashForTest() {}
        }
        try {
            delayed.javaClass.getDeclaredField("service").apply { isAccessible=true }.set(delayed,fake)
            replies.clear()
            check(delayed.submit(request(41)))
            val cb=checkNotNull(callbacks.poll(3,TimeUnit.SECONDS))
            check(take("timeout").getLong("epoch")==41L)
            check(delayed.submit(request(42)))
            checkNotNull(callbacks.poll(3,TimeUnit.SECONDS))
            cb.onEvent(Events.make(-1,41,"live_pass"))
            cb.onEvent(Events.make(-1,42,"live_fail"))
            check(take("live_pass","live_fail","timeout").getLong("epoch")==42L)
            test.waitForIdleSync()
            check(replies.none {it.getLong("epoch")==41L})
        } finally {test.runOnMainSync {delayed.close()}}
        // Same worker, same tensor, fixed burst. Capacity 17 admits this entire burst.
        File(out,"burst.csv").bufferedWriter().use { csv ->
            csv.appendLine("round,capacity,task,queued_ns,running_ns,end_ns,score")
            MiniFasLiveness(ctx,false).use { model ->
                model.score(input)
                repeat(3) { round ->
                    for(cap in if(round%2==0)listOf(17,2) else listOf(2,17)) {
                        val pool=StageExecutor("oslab-burst",1,cap)
                        val rows=Array(17){""}
                        for(i in rows.indices) {
                            val queued=Events.now()
                            if(!pool.submit {
                                val running=Events.now()
                                val score=model.score(input)
                                rows[i]=listOf(round+1,cap,i,queued,running,Events.now(),score).joinToString(",")
                            })rows[i]=listOf(round+1,cap,i,queued,"","","").joinToString(",")
                        }
                        pool.shutdown();pool.awaitDrained()
                        check(pool.snapshot().contains("permits=$cap/$cap inFlight=0"))
                        check(rows.none {it.isEmpty()})
                        rows.forEach {csv.appendLine(it)}
                    }
                }
            }
        }
    }
}
