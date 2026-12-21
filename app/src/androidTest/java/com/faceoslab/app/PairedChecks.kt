package com.faceoslab.app

import android.app.Instrumentation
import android.graphics.BitmapFactory
import android.os.Build
import com.faceoslab.app.ai.*
import com.faceoslab.app.data.TemplateVectors
import com.faceoslab.app.perf.Events
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

/** One locked manifest, disjoint gallery/probes. Unlabelled PAD or identity trials stay unscored. */
object PairedChecks {
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val dir=File(ctx.filesDir,"paired")
        val manifest=JSONObject(File(dir,"manifest.json").readText()).getJSONArray("items")
        val items=List(manifest.length()){manifest.getJSONObject(it)}
        val hashes=hashSetOf<String>()
        val gallery=mutableMapOf<String,List<FloatArray>>()
        val result=File(ctx.getExternalFilesDir(null),"paired.csv")
        result.bufferedWriter().use { csv ->
            csv.appendLine("version,device,api,id,role,expected,pad_label,faces,quality,variant,round,live_score,live_ms,match,similarity")
            ScrfdDetector(ctx).use { detector ->
                EdgeFaceRecognizer(ctx).use { rec ->
                    MiniFasLiveness(ctx,false).use { original ->
                        MiniFasLiveness(ctx,true).use { optimized ->
                            val models=listOf(original,optimized)
                            models.forEach {it.score(ByteArray(80*80*3))}
                            for(spec in items.sortedBy {it.getString("role")!="enroll"}) {
                                val id=spec.getString("id")
                                require(id.matches(Regex("[0-9]+")))
                                val bytes=File(dir,id).readBytes()
                                val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
                                check(hash==spec.getString("sha256") && hashes.add(hash))
                                val pic=BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: error(id)
                                try {
                                    val faces=detector.detect(pic)
                                    val role=spec.getString("role")
                                    val who=spec.getString("identity")
                                    val fields=listOf(BuildConfig.VERSION_NAME,Build.MODEL.replace(',',' '),Build.VERSION.SDK_INT,
                                        id,role,who,spec.getString("pad"),faces.size,FaceQuality.assess(pic,faces).accepted).joinToString(",")
                                    if(faces.size!=1) {
                                        check(role!="enroll")
                                        csv.appendLine(fields+",,,,,,")
                                        continue
                                    }
                                    val f=faces.single()
                                    val aligned=FaceAlign.align(pic,f.kps)
                                    val v=try {rec.embed(ImageOps.bytes(aligned,false))} finally {aligned.recycle()}
                                    if(role=="enroll") {
                                        gallery[who]=listOf(v)
                                        continue
                                    }
                                    val crop=ImageOps.liveCrop(pic,f)
                                    val bgr=try {ImageOps.bytes(crop,true)} finally {crop.recycle()}
                                    val match=TemplateVectors.match(gallery,v,0.60f)
                                    repeat(3) {i->
                                        for(j in if(i%2==0)listOf(0,1) else listOf(1,0)) {
                                            val start=Events.now()
                                            val score=models[j].score(bgr)
                                            val ms=(Events.now()-start)/1e6
                                            csv.appendLine(fields+","+listOf(j,i+1,score,ms,match.first,match.second).joinToString(","))
                                        }
                                    }
                                } finally { pic.recycle() }
                            }
                        }
                    }
                }
            }
        }
    }
}
