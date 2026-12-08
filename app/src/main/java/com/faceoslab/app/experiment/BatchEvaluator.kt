package com.faceoslab.app.experiment

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import com.faceoslab.app.LabConfig
import com.faceoslab.app.ai.*
import com.faceoslab.app.data.TemplateVectors
import com.faceoslab.app.data.PublicSamples
import com.faceoslab.app.sched.StageExecutor
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Offline identification pipeline. Isolated gallery; never imports into real personnel or invokes PAD. */
class BatchEvaluator(private val context: Context,private val config: LabConfig) {
    private data class Picture(val spec: JSONObject,val bitmap: Bitmap,val hash: String)
    fun run(request: JSONObject,cancel: AtomicBoolean,progress: (Int,Int)->Unit): JSONObject {
        val inputs=request.getJSONArray("rows");require(inputs.length() in 2..200)
        val all=mutableListOf<Picture>()
        var detector: ScrfdDetector?=null;var recognizer: EdgeFaceRecognizer?=null
        try {
            for(i in 0 until inputs.length()) {
                check(!cancel.get()) { "评测已取消" }
                val spec=inputs.getJSONObject(i)
                require(spec.getString("role") in setOf("enroll","test"))
                val picture=load(spec.getString("uri"))
                if(all.sumOf { it.bitmap.width.toLong()*it.bitmap.height }+picture.width.toLong()*picture.height>16_000_000) {
                    picture.recycle();error("本批解码像素超过 1600 万，请减少图片数量或分批评测")
                }
                all.add(Picture(spec,picture,pixelHash(picture)))
            }
            val training=all.filter { it.spec.getString("role")=="enroll" }
            val testing=all.filter { it.spec.getString("role")=="test" }
            require(training.isNotEmpty() && testing.isNotEmpty()) { "录入和测试分组都不能为空" }
            val trainedNames=training.map { it.spec.getString("identity") }.toSet()
            require("_unknown" !in trainedNames)
            require(training.groupBy { it.spec.getString("identity") }.all { it.value.size<=3 }) { "每人最多三个录入样本" }
            require(testing.all { it.spec.getString("identity")=="_unknown" || it.spec.getString("identity") in trainedNames }) { "已知测试人员缺少录入样本；未知人员放入 _unknown/test" }
            val trainHashes=training.map { it.hash }.toSet()
            require(testing.none { it.hash in trainHashes }) { "测试集中包含与录入相同的图片；请使用独立照片，不能复制或重编码同一图片" }
            require(training.groupBy { it.hash }.all { entry -> entry.value.map { it.spec.getString("identity") }.distinct().size==1 }) { "不同人员录入了相同图片" }
            val loadStart=SystemClock.elapsedRealtimeNanos()
            val det=ScrfdDetector(context);detector=det
            val rec=EdgeFaceRecognizer(context);recognizer=rec
            val loadMs=(SystemClock.elapsedRealtimeNanos()-loadStart)/1e6
            fun embed(p: Picture): FloatArray {
                val boxes=det.detect(p.bitmap);require(boxes.size==1) { "${p.spec.optString("file")}：需恰好一张人脸，检测到 ${boxes.size} 张" }
                val aligned=FaceAlign.align(p.bitmap,boxes.single().kps)
                return try {rec.embed(ImageOps.bytes(aligned,false))} finally {aligned.recycle()}
            }
            val gallery=linkedMapOf<String,MutableList<FloatArray>>()
            for(p in training) gallery.getOrPut(p.spec.getString("identity")) { mutableListOf() }.add(embed(p))
            // Warm up outside measured test interval, using training inputs only.
            embed(training.first())
            val rows=java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
            val detPool=StageExecutor("batch-detect",config.detectThreads,config.capacity)
            val recPool=StageExecutor("batch-recognize",1,config.capacity)
            val latch=CountDownLatch(testing.size);val finished=AtomicLong()
            val start=SystemClock.elapsedRealtimeNanos()
            fun terminal(p: Picture,status: String,at: Long,queueNs: Long=0,modelNs: Long=0,predicted: String="",score: Float?=null) {
                val expected=p.spec.getString("identity")
                val row=JSONObject().put("file",p.spec.optString("file")).put("expected",expected).put("predicted",predicted)
                    .put("status",status).put("elapsed_ms",(SystemClock.elapsedRealtimeNanos()-at)/1e6)
                    .put("queue_ms",queueNs/1e6).put("model_ms",modelNs/1e6)
                    .put("correct",status=="completed" && (if(expected=="_unknown") predicted=="未知身份" else predicted==expected))
                score?.let { row.put("score",it.toDouble()) };rows.add(row)
                latch.countDown();progress(finished.incrementAndGet().toInt(),testing.size)
            }
            try {
                for(p in testing) {
                    if(cancel.get()) { terminal(p,"cancelled",SystemClock.elapsedRealtimeNanos());continue }
                    val at=SystemClock.elapsedRealtimeNanos()
                    if(!detPool.submit {
                        if(cancel.get()) terminal(p,"cancelled",at)
                        else try {
                            val ds=SystemClock.elapsedRealtimeNanos();val boxes=det.detect(p.bitmap);val de=SystemClock.elapsedRealtimeNanos()
                            require(boxes.size==1) { "人脸数量不是 1" }
                            val aligned=FaceAlign.align(p.bitmap,boxes.single().kps)
                            val rgb=try {ImageOps.bytes(aligned,false)} finally {aligned.recycle()}
                            val rq=SystemClock.elapsedRealtimeNanos()
                            if(!recPool.submit {
                                if(cancel.get()) terminal(p,"cancelled",at)
                                else try {
                                    val rs=SystemClock.elapsedRealtimeNanos();val v=rec.embed(rgb)
                                    val result=TemplateVectors.match(gallery,v,config.matchThreshold)
                                    terminal(p,"completed",at,(ds-at)+(rs-rq),(de-ds)+(SystemClock.elapsedRealtimeNanos()-rs),result.first,result.second)
                                } catch(e: Exception) {terminal(p,"error: "+e.message,at)}
                            }) terminal(p,"dropped-recognition",at)
                        } catch(e: Exception) { terminal(p,"error: "+e.message,at) }
                    }) terminal(p,"dropped-detection",at)
                    if(config.intervalMs>0) Thread.sleep(config.intervalMs)
                }
                latch.await(180,TimeUnit.SECONDS)
            } finally {
                detPool.shutdown();detPool.awaitDrained();recPool.shutdown();recPool.awaitDrained()
            }
            val wall=(SystemClock.elapsedRealtimeNanos()-start)/1e6
            check(!cancel.get()) { "评测已取消，本轮不保存完整实验结果" }
            check(rows.size==testing.size) { "评测未完整结束" }
            val complete=rows.filter { it.getString("status")=="completed" }
            val times=complete.map { it.getDouble("elapsed_ms") }.sorted()
            val known=testing.count { it.spec.getString("identity")!="_unknown" }
            val datasetHash=MessageDigest.getInstance("SHA-256").digest(all.map {
                it.spec.getString("identity")+":"+it.spec.getString("role")+":"+it.hash }.sorted().joinToString("\n").toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
            return JSONObject().put("id",UUID.randomUUID().toString()).put("time",System.currentTimeMillis())
                .put("title",request.optString("title","图片评测")).put("dataset_hash",datasetHash).put("config",config.label())
                .put("mode",if(config.dual) "双进程服务" else "同进程服务").put("detection_threads",config.detectThreads)
                .put("capacity",config.capacity).put("interval_ms",config.intervalMs).put("threshold",config.matchThreshold.toDouble())
                .put("pid",Process.myPid()).put("input",testing.size).put("completed",complete.size)
                .put("dropped",rows.count { it.getString("status").startsWith("dropped") }).put("errors",rows.count { it.getString("status").startsWith("error") })
                .put("correct",complete.count { it.getBoolean("correct") }).put("known_total",known)
                .put("known_correct",complete.count { it.getString("expected")!="_unknown" && it.getBoolean("correct") })
                .put("unknown_total",testing.size-known).put("unknown_accepted",complete.count { it.getString("expected")=="_unknown" && it.getString("predicted")!="未知身份" })
                .put("wall_ms",wall).put("mean_ms",if(times.isEmpty()) JSONObject.NULL else times.average())
                .put("p95_ms",if(times.isEmpty()) JSONObject.NULL else times[(kotlin.math.ceil(times.size*.95).toInt()-1).coerceAtLeast(0)])
                .put("queue_mean_ms",if(complete.isEmpty()) JSONObject.NULL else complete.map { it.getDouble("queue_ms") }.average())
                .put("model_ms",if(complete.isEmpty()) JSONObject.NULL else complete.map { it.getDouble("model_ms") }.average())
                .put("throughput",if(wall>0) complete.size*1000/wall else 0.0).put("load_ms",loadMs)
                .put("rows",JSONArray(rows.sortedBy { it.getString("file") })).put("main_pid",request.optInt("main_pid"))
                .put("group",request.optString("group")).put("run_index",request.optInt("run_index",1))
                .put("protocol","offline-identity-v1;PAD=off;warmup=1;decode/load/enroll excluded;queue+models measured")
        } finally {detector?.close();recognizer?.close();all.forEach { it.bitmap.recycle() }}
    }
    private fun load(value: String): Bitmap {
        val data=when {
            value.startsWith("asset:") -> {
                val asset=value.removePrefix("asset:");require(PublicSamples.all.any { it.asset==asset })
                context.assets.open(asset).use { it.readBytes() }
            }
            else -> { val uri=Uri.parse(value);require(uri.scheme=="content") { "请选择系统文件选择器中的图片" }
                context.contentResolver.openInputStream(uri)!!.use { stream ->
                    val output=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                    while(true) {val n=stream.read(buffer);if(n<0)break;output.write(buffer,0,n)
                        require(output.size()<=12*1024*1024) { "单图不超过 12 MB" }}
                    output.toByteArray()
                }
            }
        }
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true };BitmapFactory.decodeByteArray(data,0,data.size,bounds)
        require(bounds.outWidth>0 && bounds.outHeight>0 && bounds.outWidth.toLong()*bounds.outHeight<=24_000_000) { "图片无效或超过 2400 万像素" }
        val options=BitmapFactory.Options().apply { inSampleSize=1;while(bounds.outWidth/inSampleSize>640 || bounds.outHeight/inSampleSize>640) inSampleSize*=2 }
        val raw=BitmapFactory.decodeByteArray(data,0,data.size,options) ?: error("图片解码失败")
        val orientation=runCatching { ExifInterface(data.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION,1) }.getOrDefault(1)
        val m=Matrix().apply { when(orientation) {
            2 -> setScale(-1f,1f);3 -> setRotate(180f);4 -> setScale(1f,-1f)
            5 -> {setRotate(90f);postScale(-1f,1f)};6 -> setRotate(90f)
            7 -> {setRotate(270f);postScale(-1f,1f)};8 -> setRotate(270f)
        } }
        return Bitmap.createBitmap(raw,0,0,raw.width,raw.height,m,true).also { if(it!==raw) raw.recycle() }
    }
    private fun pixelHash(bitmap: Bitmap): String {
        val digest=MessageDigest.getInstance("SHA-256")
        digest.update("${bitmap.width}:${bitmap.height}:".toByteArray())
        digest.update(ImageOps.bytes(bitmap,false))
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
