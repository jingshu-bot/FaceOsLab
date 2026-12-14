package com.faceoslab.app

import android.app.ActivityManager
import android.app.Instrumentation
import android.content.Context
import android.os.Bundle
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.experiment.ExperimentStore
import com.faceoslab.app.ipc.AiServiceClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Actual saved evaluation runs using the user's SAF selection on a dedicated test emulator.
 * No model outputs are injected; the production evaluator, models and storage are unchanged.
 */
object PublicBenchmarkChecks {
    @JvmStatic fun run(test: Instrumentation) {
        val context=test.targetContext
        val selected=JSONObject(File(context.filesDir,"selected_dataset.json").readText())
        val plan=JSONObject(File(context.filesDir,"public_benchmark_plan.json").readText())
        check(selected.optString("title").contains("NASA_Public_Portraits")) {"Wrong dataset selection"}
        val historyBefore=VerificationHistory(context).use {it.count()}
        val faces=File(context.filesDir,"faces.json");val facesBefore=if(faces.exists())faces.readText() else null
        val folder=File(context.filesDir,"public_benchmarks").apply {mkdirs()}
        val runs=JSONArray();val cases=plan.getJSONArray("runs")
        val process=Process.myPid()
        val meta=JSONObject().put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL)
            .put("android",Build.VERSION.RELEASE).put("api",Build.VERSION.SDK_INT)
            .put("abi",Build.SUPPORTED_ABIS.joinToString()).put("available_processors",Runtime.getRuntime().availableProcessors())
            .put("main_pid",process).put("selected_dataset",selected).put("plan",plan)
        File(folder,"environment.json").writeText(meta.toString(2))
        for(i in 0 until cases.length()) {
            val item=cases.getJSONObject(i)
            val config=LabConfig(dual=item.getBoolean("dual"),detectThreads=item.getInt("threads"),
                capacity=item.getInt("capacity"),intervalMs=item.getLong("interval_ms"),matchThreshold=.6f,liveThreshold=.7f)
            val request=JSONObject(selected.toString()).put("main_pid",process).put("group",item.getString("group"))
                .put("run_index",item.getInt("run_index"))
            var client: AiServiceClient?=null;var reply: Bundle?=null
            val done=CountDownLatch(1);val started=SystemClock.elapsedRealtime()
            test.sendStatus(0,Bundle().apply {putString("stream","Starting ${i+1}/${cases.length()} ${item.getString("label")}\n")})
            try {
                test.runOnMainSync {
                    client=AiServiceClient(context,config) {event ->
                        if(event.getString("event") in setOf("evaluation_done","evaluation_error")) {reply=event;done.countDown()}
                    }.also {it.bind();it.evaluate(request.toString())}
                }
                check(done.await(180,TimeUnit.SECONDS)) {"Benchmark timed out at $i"}
                check(reply?.getString("event")=="evaluation_done") {reply?.getString("note") ?: "No evaluation reply"}
                val result=ExperimentStore(context).all().first {it.getString("id")==reply!!.getString("note")}
                check((result.getInt("pid")!=process)==config.dual) {"Configured process isolation not used"}
                result.put("benchmark_label",item.getString("label")).put("benchmark_order",i+1)
                    .put("harness_total_ms",SystemClock.elapsedRealtime()-started)
                val am=context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val pids=if(config.dual) intArrayOf(process,result.getInt("pid")) else intArrayOf(process)
                val memory=runCatching {am.getProcessMemoryInfo(pids)}.getOrNull()
                val snapshots=JSONArray()
                pids.forEachIndexed {n,pid -> snapshots.put(JSONObject().put("pid",pid)
                    .put("pss_kb",memory?.getOrNull(n)?.totalPss ?: JSONObject.NULL))}
                result.put("post_run_pss_snapshot",snapshots)
                File(folder,result.getString("id")+".json").writeText(result.toString(2))
                runs.put(result);File(folder,"runs.json").writeText(runs.toString(2))
                test.sendStatus(0,Bundle().apply {putString("stream","Done ${i+1}: ${result.optInt("completed")}/${result.optInt("input")} completed, ${result.optInt("dropped")} dropped, ${result.optInt("errors")} errors\n")})
            } finally {test.runOnMainSync {client?.close()}}
            SystemClock.sleep(plan.optLong("cooldown_ms",1500))
        }
        val historyAfter=VerificationHistory(context).use {it.count()}
        val facesAfter=if(faces.exists())faces.readText() else null
        check(historyBefore==historyAfter && facesBefore==facesAfter) {"Offline experiment changed verification records or personnel"}
        check((0 until runs.length()).map {runs.getJSONObject(it).getString("dataset_hash")}.distinct().size==1)
        File(folder,"checks.json").writeText(JSONObject().put("real_models",true).put("same_dataset_hash",true)
            .put("runs",runs.length()).put("formal_history_unchanged",true).put("formal_people_unchanged",true)
            .put("history_count",historyAfter).put("liveness_evaluated",false).toString(2))
    }
}
