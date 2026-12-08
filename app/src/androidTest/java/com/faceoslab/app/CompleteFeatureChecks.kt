package com.faceoslab.app

import android.app.Instrumentation
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.os.Process
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.experiment.BatchEvaluator
import com.faceoslab.app.experiment.ExperimentStore
import com.faceoslab.app.ipc.AiServiceClient
import com.faceoslab.app.perf.TaskArchive
import com.faceoslab.app.perf.TaskMonitor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Storage migration and real service/model pipeline tests. Not an accuracy benchmark. */
object CompleteFeatureChecks {
    @JvmStatic fun run(test: Instrumentation) {
        val context=test.targetContext
        val legacy=FloatArray(512).apply {this[0]=1f};val side=FloatArray(512).apply {this[1]=1f}
        File(context.filesDir,"faces.json").writeText(JSONObject().put("旧人员",JSONArray(legacy.map {it.toDouble()})).toString())
        val store=FaceStore(context)
        check(store.match(legacy,.6f).first=="旧人员")
        check(store.enrollMany("多角度",listOf(side,side,side)))
        check(store.templates().getValue("多角度").size==3)
        check(store.match(side,.6f).first=="多角度")
        check(FaceStore(context).templates().getValue("旧人员").size==1)
        check(!store.enrollMany("多角度",listOf(side)))

        context.deleteDatabase("verification_history.db")
        val path=context.getDatabasePath("verification_history.db");path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path,null).use {db ->
            db.execSQL("CREATE TABLE decisions (id TEXT PRIMARY KEY, recorded_at_ms INTEGER NOT NULL, note TEXT NOT NULL, decision TEXT NOT NULL, passed INTEGER NOT NULL, similarity REAL, score REAL, round_ms REAL, round_id INTEGER, epoch INTEGER, seq INTEGER)")
            db.execSQL("INSERT INTO decisions(id,recorded_at_ms,note,decision,passed) VALUES('old-history',1,'旧记录','passed',1)")
            db.version=1
        }
        var history=VerificationHistory(context)
        check(history.count()==1L && history.snapshot().single().getString("details")=="{}")
        val monitor=TaskMonitor();monitor.begin(7)
        monitor.record(TaskMonitor.Event(7,1,"frame_arrival",100,100,10,11,"",0))
        monitor.record(TaskMonitor.Event(7,1,"detect_start",110,100,10,11,"",0))
        monitor.record(TaskMonitor.Event(7,1,"task_end",200,100,10,11,"检测结束",0))
        val archive=TaskArchive.encode(monitor.snapshot().tasks.single())
        val details=JSONObject().put("version",1).put("valid_frames",3).put("tasks",JSONArray().put(archive))
        history.append(Bundle().apply {putString("record_id","new-detail");putLong("recorded_at_ms",2)
            putString("note","测试");putString("decision","passed");putBoolean("passed",true);putString("details",details.toString())})
        history.close();history=VerificationHistory(context)
        val restored=JSONObject(history.snapshot().last().getString("details")!!)
        check(TaskArchive.decode(restored.getJSONArray("tasks").getJSONObject(0)).key.seq==1L)
        check(history.export(context).readText().contains("new-detail"));history.close()

        fun spec(identity: String,role: String,asset: String)=JSONObject().put("identity",identity).put("role",role)
            .put("uri","asset:public_faces/$asset").put("file","$identity/$role/$asset")
        val request=JSONObject().put("title","自动化公开样例流程检查 · 非准确率实验").put("main_pid",Process.myPid())
            .put("rows",JSONArray().put(spec("astronaut","enroll","astronaut.jpg")).put(spec("_unknown","test","grace_hopper.jpg")))
        val duplicate=JSONObject().put("rows",JSONArray().put(spec("astronaut","enroll","astronaut.jpg")).put(spec("astronaut","test","astronaut.jpg")))
        var rejected=false
        try {BatchEvaluator(context,LabConfig()).run(duplicate,AtomicBoolean(false)) {_,_ ->}}
        catch(e: IllegalArgumentException) {rejected=e.message?.contains("相同的图片")==true}
        check(rejected) {"Dataset leakage was not rejected"}
        for(dual in listOf(false,true)) {
            val latch=CountDownLatch(1);var answer: Bundle?=null;var client: AiServiceClient?=null
            test.runOnMainSync {
                client=AiServiceClient(context,LabConfig(dual=dual)) {b ->
                    if(b.getString("event") in setOf("evaluation_done","evaluation_error")) {answer=b;latch.countDown()}
                }.also {it.bind();it.evaluate(request.toString())}
            }
            check(latch.await(100,TimeUnit.SECONDS)) {"Batch service timeout"}
            test.runOnMainSync {client?.close()}
            check(answer?.getString("event")=="evaluation_done") {answer?.getString("note") ?: "No result"}
            val result=ExperimentStore(context).all().first {it.getString("id")==answer!!.getString("note")}
            check(result.getInt("input")==1 && result.getInt("completed")==1)
            check((result.getInt("pid")!=Process.myPid())==dual) {"Process comparison did not use configured service"}
            check(result.getString("protocol").contains("PAD=off"))
        }
        val experiments=ExperimentStore(context)
        check(experiments.all().size==2)
        check(experiments.all().map {it.getString("dataset_hash")}.distinct().size==1)
        check(experiments.export().readText().contains("sample_results_json"))
    }
}
