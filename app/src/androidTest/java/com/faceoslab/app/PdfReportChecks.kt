package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.widget.Button
import android.widget.TextView
import androidx.core.content.FileProvider
import com.faceoslab.app.ai.FaceAlign
import com.faceoslab.app.ai.ImageOps
import com.faceoslab.app.ai.ScrfdDetector
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.data.PublicSamples
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.experiment.ExperimentStore
import com.faceoslab.app.perf.TaskArchive
import com.faceoslab.app.perf.TaskMonitor
import com.faceoslab.app.report.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Run only on the isolated test AVD. Fixtures explicitly labelled, not an accuracy test. */
object PdfReportChecks {
    @JvmStatic fun run(test: Instrumentation) {
        val context=test.targetContext
        val range=ReportPeriod.dates("2026-12-07","2026-12-07")
        val public=PublicSamples.all.first()
        val picture=context.assets.open(public.asset).use {BitmapFactory.decodeStream(it)}
        val detector=ScrfdDetector(context)
        val box=try {detector.detect(picture).single()} finally {detector.close()}
        val aligned=FaceAlign.align(picture,box.kps);picture.recycle()
        PersonAvatar.save(context,public.name,ImageOps.bytes(aligned,false));aligned.recycle()
        val monitor=TaskMonitor();monitor.begin(99)
        for(seq in 1L..3L) {
            val arrival=1_000_000_000L+seq*200_000_000L
            var clock=arrival
            for(kind in listOf("frame_arrival","detect_queued","detect_running","detect_start","detect_end","detect_released","live_start","live_pass","recog_start","recog_model_end","recognized")) {
                monitor.record(TaskMonitor.Event(99,seq,kind,clock,arrival,123,456));clock+=10_000_000
            }
        }
        val details=JSONObject().put("version",1).put("valid_frames",3).put("live_threshold",.7).put("identity_threshold",.6)
            .put("quality_hint","正脸、距离合适").put("quality_checklist","单人入镜 / 距离合适 / 面部朝向合适")
            .put("tasks",JSONArray(monitor.snapshot().tasks.map(TaskArchive::encode)))
        val history=VerificationHistory(context)
        history.writableDatabase.delete("decisions","id LIKE ?",arrayOf("pdf-fixture-%"))
        fun row(i: Int,time: Long=range.first+36_000_000+i*1000): Bundle=Bundle().apply {
            putString("record_id","pdf-fixture-$i");putLong("recorded_at_ms",time)
            val decision=listOf("passed","unknown","live_failed","timeout")[i%4]
            putString("decision",decision);putBoolean("passed",decision=="passed")
            putString("note",if(decision=="passed")public.name else "测试样本 · 身份未确认")
            if(i!=3) {putDouble("round_ms",1250.0+i);putDouble("score",.82);putDouble("similarity",.84);putString("details",details.toString())}
        }
        val db=history.writableDatabase
        db.beginTransaction()
        try {for(i in 0 until 510)history.append(row(i));history.append(row(1000,range.first-1));history.append(row(1001,range.second));db.setTransactionSuccessful()}
        finally {db.endTransaction()}
        check(history.reportRows(range.first,range.second,"all","测试样本").size==382)
        check(history.reportRows(range.first,range.second,"pass",public.name).size==128)
        check(history.reportRows(range.first,range.second,"all","", "pdf-fixture-1001").isEmpty())
        check(history.reportRows(range.first,range.second,"all","", "pdf-fixture-1000").isEmpty())
        check(history.reportRows(range.first,range.second,"all","", "pdf-fixture-3").single().getString("details")=="{}")
        val archived=history.reportRows(range.first,range.second,"all","", "pdf-fixture-0").single().getString("details")
        val frames=JSONObject(archived!!).getJSONArray("tasks")
        check((0 until frames.length()).map {TaskArchive.decode(frames.getJSONObject(it)).key.seq}==listOf(1L,2L,3L))
        check(history.reportRows(range.first,range.second,"all","", "missing").isEmpty())
        val samples=File(context.filesDir,"pdf-checks").apply {mkdirs()}
        val rows=(0 until 12).map {row(it)}.reversed()
        fun report(name: String,opts: ReportOptions,records: List<Bundle>,single: Boolean=false): File {
            val file=ReportWriter(context,if(single)"单次核验详情单" else "核验运行报告","自动化测试样例 · 人工构造核验结果，不代表真人核验或准确率",opts).use {it.verification(records,single);it.save()}
            file.copyTo(File(samples,"$name.pdf"),true);return file
        }
        val historyPdf=report("verification",ReportOptions(),rows)
        report("single",ReportOptions(timelines=true),listOf(row(0)),true)
        report("legacy",ReportOptions(timelines=true),listOf(row(3)),true)
        report("summary",ReportOptions(details=false,avatars=false),rows)
        val runs=ExperimentStore(context).all().filter {r ->r.optString("dataset_hash")==ExperimentStore(context).all().firstOrNull()?.optString("dataset_hash")}
            .groupBy {it.optString("config")}.values.take(2).flatMap {it.take(1)}
        check(runs.isNotEmpty()) {"Need saved real model runs from previous isolated AVD checks"}
        ReportWriter(context,"系统对照实验报告","隔离模拟器上已保存的公开样例流程检查，不代表准确率",ReportOptions()).use {
            it.experiments(runs);it.save().copyTo(File(samples,"experiments.pdf"),true)
        }
        var emptyRejected=false
        try {ReportWriter(context,"空报告","测试",ReportOptions()).use {it.verification(emptyList())}} catch(e: IllegalArgumentException) {emptyRejected=true}
        check(emptyRejected)
        val uri=FileProvider.getUriForFile(context,"${context.packageName}.reports",historyPdf)
        check(uri.scheme=="content")
        context.contentResolver.openInputStream(uri)!!.use {check(String(it.readNBytes(5))=="%PDF-")}
        val provider=context.packageManager.resolveContentProvider("${context.packageName}.reports",0)!!
        check(!provider.exported && provider.grantUriPermissions)
        val counts=JSONObject()
        samples.listFiles()!!.filter {it.extension=="pdf"}.forEach {f ->
            ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY).use {fd ->PdfRenderer(fd).use {pdf ->
                counts.put(f.name,pdf.pageCount);check(pdf.pageCount>0)
                for(i in 0 until pdf.pageCount)pdf.openPage(i).use {page ->
                    val bitmap=Bitmap.createBitmap(595,842,Bitmap.Config.ARGB_8888)
                    page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);bitmap.recycle()
                }
            }}
        }
        // Real activity preview, invalidation and recreation. Uses the same generated file.
        val activity=test.startActivitySync(Intent(context,ReportActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("record_id","pdf-fixture-0")) as ReportActivity
        test.runOnMainSync {activity.findViewById<Button>(R.id.report_generate).performClick()}
        val until=SystemClock.elapsedRealtime()+30_000
        var ready=false
        while(SystemClock.elapsedRealtime()<until && !ready) {
            test.runOnMainSync {ready=activity.findViewById<Button>(R.id.report_save).isEnabled}
            if(!ready)SystemClock.sleep(100)
        }
        check(ready) {"Preview not ready"}
        test.runOnMainSync {
            check(activity.findViewById<TextView>(R.id.report_page).text.contains("第 1 /"))
            activity.findViewById<android.widget.CheckBox>(R.id.report_avatars).isChecked=false
            check(!activity.findViewById<Button>(R.id.report_save).isEnabled)
            activity.finish()
        }
        history.close()
        File(samples,"checks.json").writeText(JSONObject().put("query_rows",510).put("native_rendered_pages",counts).put("activity_preview_and_invalidation",true).put("scoped_provider_read",true).toString(2))
    }
}
