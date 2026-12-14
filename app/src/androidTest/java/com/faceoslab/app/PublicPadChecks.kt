package com.faceoslab.app

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import com.faceoslab.app.ai.*
import com.faceoslab.app.data.VerificationHistory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Offline published PAD samples, no synthetic scores or spoof labels inferred from appearance. */
object PublicPadChecks {
    private fun hash(bytes: ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {"%02x".format(it.toInt() and 255)}
    @JvmStatic fun run(test: Instrumentation) {
        val context=test.targetContext
        val input=File(context.filesDir,"public_pad_input")
        val output=File(context.filesDir,"public_pad_results").apply {mkdirs()}
        val manifest=JSONObject(File(input,"manifest.json").readText())
        val rows=manifest.getJSONArray("samples");check(rows.length()>0)
        val historyBefore=VerificationHistory(context).use {it.count()}
        val faces=File(context.filesDir,"faces.json");val before=faces.takeIf {it.exists()}?.readText()
        val results=JSONArray()
        val detector=ScrfdDetector(context)
        val live=MiniFasLiveness(context,false);val optimized=MiniFasLiveness(context,true)
        try {
            for(i in 0 until rows.length()) {
                val spec=rows.getJSONObject(i);val file=File(input,spec.getString("file"))
                check(file.canonicalFile.parentFile==input.canonicalFile)
                val bytes=file.readBytes();check(hash(bytes)==spec.getString("sha256"))
                val decoded=BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: error("Cannot decode ${file.name}")
                val orientation=ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION,1)
                val matrix=Matrix().apply {when(orientation) {
                    2 -> setScale(-1f,1f);3 -> setRotate(180f);4 -> setScale(1f,-1f)
                    5 -> {setRotate(90f);postScale(-1f,1f)};6 -> setRotate(90f)
                    7 -> {setRotate(270f);postScale(-1f,1f)};8 -> setRotate(270f)
                }}
                val image=Bitmap.createBitmap(decoded,0,0,decoded.width,decoded.height,matrix,true)
                if(image!==decoded)decoded.recycle()
                try {
                    val boxes=detector.detect(image);val quality=FaceQuality.assess(image,boxes)
                    val record=JSONObject().put("id",spec.getString("id")).put("file",file.name)
                        .put("label",spec.getString("label")).put("attack_type",spec.optString("attack_type","unspecified"))
                        .put("source_sha256",hash(bytes)).put("width",image.width).put("height",image.height)
                        .put("exif_orientation",orientation)
                        .put("face_count",boxes.size).put("production_quality_pass",quality.accepted)
                        .put("quality",JSONObject().put("distance",quality.distance).put("pose",quality.pose)
                            .put("sharp",quality.sharp).put("light",quality.light).put("yaw",quality.yaw.toDouble())
                            .put("brightness",quality.brightness).put("texture",quality.texture).put("hint",quality.hint))
                    if(boxes.size==1) {
                        val f=boxes.single()
                        record.put("face_box",JSONArray(listOf(f.left,f.top,f.right,f.bottom).map {it.toDouble()}))
                        val crop=ImageOps.liveCrop(image,f)
                        try {
                            File(output,spec.getString("id")+"-crop.png").outputStream().use {crop.compress(Bitmap.CompressFormat.PNG,100,it)}
                            val bgr=ImageOps.bytes(crop,true);val measurements=JSONArray();val opt=JSONArray()
                            repeat(3) {
                                val start=SystemClock.elapsedRealtimeNanos();val score=live.score(bgr)
                                measurements.put(JSONObject().put("score",score.toDouble()).put("passed",score>=.7f)
                                    .put("elapsed_ms",(SystemClock.elapsedRealtimeNanos()-start)/1e6))
                                opt.put(optimized.score(bgr).toDouble())
                            }
                            record.put("minifas",measurements).put("optimized_scores",opt)
                            val serviceEvents=JSONArray()
                            if(quality.accepted) {
                                // Real service engine path, no formal verification session or database insertion.
                                val aligned=FaceAlign.align(image,f.kps)
                                val rgb=try {ImageOps.bytes(aligned,false)} finally {aligned.recycle()}
                                val engine=AiEngine(context,LabConfig())
                                try {
                                    val loaded=CountDownLatch(1);var ready=false
                                    engine.status {event ->ready=event.getString("note").orEmpty().contains("ready=true");loaded.countDown()}
                                    check(loaded.await(30,TimeUnit.SECONDS) && ready) {"Real engine not ready"}
                                    val done=CountDownLatch(1);val req=Bundle().apply {
                                        val now=SystemClock.elapsedRealtimeNanos()
                                        putLong("seq",i.toLong()+1);putLong("epoch",99);putLong("frame_ns",now)
                                        putLong("deadline_ns",now+10_000_000_000L);putByteArray("crop80",bgr);putByteArray("crop112",rgb)
                                    }
                                    engine.submit(req) {event ->
                                        synchronized(serviceEvents) {serviceEvents.put(JSONObject().put("event",event.getString("event"))
                                            .put("note",event.getString("note")).apply {if(event.containsKey("score"))put("score",event.getDouble("score"))})}
                                        if(event.getString("event") in setOf("recognized","live_fail","error","timeout","busy"))done.countDown()
                                    }
                                    check(done.await(30,TimeUnit.SECONDS)) {"Service PAD sample timeout"}
                                } finally {engine.close()}
                                record.put("service_path","production_quality_then_live_then_identity_engine")
                            } else record.put("service_path","blocked_by_production_quality_gate; raw_live_score_is_diagnostic_only")
                            synchronized(serviceEvents) {record.put("service_events",JSONArray(serviceEvents.toString()))}
                        } finally {crop.recycle()}
                    } else record.put("service_path","blocked_by_face_count; no_live_score")
                    results.put(record)
                    File(output,"results.json").writeText(results.toString(2))
                    test.sendStatus(0,Bundle().apply {putString("stream","Measured ${spec.getString("id")}: faces=${boxes.size}, quality=${quality.accepted}\n")})
                } finally {image.recycle()}
            }
        } finally {detector.close();live.close();optimized.close()}
        check(VerificationHistory(context).use {it.count()}==historyBefore)
        check(faces.takeIf {it.exists()}?.readText()==before)
        File(output,"checks.json").writeText(JSONObject().put("real_models",true).put("live_threshold",.7)
            .put("crop_scale",2.7).put("color","BGR 0..255").put("live_class_index",1)
            .put("samples",rows.length()).put("repeats",3).put("history_unchanged",true).put("people_unchanged",true)
            .put("device_model",Build.MODEL).put("android_api",Build.VERSION.SDK_INT).put("pid",Process.myPid())
            .put("official_camera_capture_test",false).toString(2))
    }
}
