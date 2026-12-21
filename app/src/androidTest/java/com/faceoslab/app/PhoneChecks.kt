package com.faceoslab.app

import android.app.Instrumentation
import android.graphics.*
import android.os.SystemClock
import com.faceoslab.app.ai.*
import com.faceoslab.app.camera.FrameTransform
import com.faceoslab.app.sched.StageExecutor
import java.io.File
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue
import java.security.MessageDigest

object PhoneChecks {
    fun index(test:Instrumentation) {
        val ctx=test.targetContext
        val folder=java.nio.file.Files.createTempDirectory(ctx.cacheDir.toPath(),"index").toFile()
        val db=com.faceoslab.app.data.FaceStore(ctx,folder)
        val other=com.faceoslab.app.data.FaceStore(ctx,folder)
        fun feature(i:Int)=FloatArray(512) {if(i==it)1f else .00001f}
        try {
            for(i in 0..7)check(db.enrollMany("P$i",List(3){feature(i)}))
            val query=feature(3)
            check(db.identify(query,.6f).first.first=="P3")
            other.delete("P3")
            check(other.enrollMany("Q3",List(3){query}))
            check(db.identify(query,.6f).first.first=="Q3")
            val timings=File(ctx.filesDir,"index160.csv")
            timings.bufferedWriter().use {csv->
                csv.appendLine("round,old_ns,new_ns")
                repeat(36){r->
                    fun runOne(before:Boolean):Long {
                        val t=System.nanoTime()
                        val answer=if(before)com.faceoslab.app.data.TemplateVectors.match(db.templates(),query,.6f) to db.names().joinToString("、")
                            else db.identify(query,.6f)
                        val time=System.nanoTime()-t
                        check(answer.first.first=="Q3" && "Q3" in answer.second && "P3" !in answer.second)
                        return time
                    }
                    val a=runOne(r%2==0)
                    val b=runOne(r%2!=0)
                    if(r>=4)csv.appendLine(listOf(r,if(r%2==0)a else b,if(r%2==0)b else a).joinToString(","))
                }
            }
            other.delete("Q3")
            check(db.match(query,.6f).first=="未知身份")
        } finally {folder.deleteRecursively()}
    }
    fun run(test:Instrumentation) {
        val ctx=test.targetContext
        val root=File(ctx.filesDir,"study160").apply {mkdirs()}
        val items=JSONObject(File(root,"manifest.json").readText()).getJSONArray("items")
        fun picture(i:Int):Bitmap {
            val item=items.getJSONObject(i)
            val bytes=File(root,item.getString("id")).readBytes()
            check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}==item.getString("sha256"))
            return BitmapFactory.decodeByteArray(bytes,0,bytes.size)!!
        }
        val raw=picture(0)
        val frame=Bitmap.createScaledBitmap(raw,640,480,true)
        val rect=Rect(48,0,592,480)
        File(root,"transform.csv").bufferedWriter().use {csv->
            csv.appendLine("trial,rotation,old_ns,new_ns")
            repeat(104) {i->
                val degrees=i%4*90
                val m=Matrix().apply {postRotate(degrees.toFloat())}
                fun time(old:Boolean):Pair<Bitmap,Long> {
                    val local=frame.copy(Bitmap.Config.ARGB_8888,true)
                    val start=System.nanoTime()
                    val value=if(old) {
                        val cropped=Bitmap.createBitmap(local,rect.left,rect.top,rect.width(),rect.height())
                        val rotated=Bitmap.createBitmap(cropped,0,0,cropped.width,cropped.height,m,true)
                        local.recycle()
                        if(cropped!==rotated) cropped.recycle()
                        rotated
                    } else FrameTransform.upright(local,rect,degrees)
                    return value to System.nanoTime()-start
                }
                val first=i/4%2==0
                val a=time(first)
                val b=time(!first)
                check(a.first.sameAs(b.first))
                a.first.recycle()
                b.first.recycle()
                if(i>=8)csv.appendLine(listOf(i,degrees,if(first)a.second else b.second,if(first)b.second else a.second).joinToString(","))
            }
        }
        frame.recycle()
        ScrfdDetector(ctx).use { detector ->
            val known=mutableMapOf<String,List<FloatArray>>()
            EdgeFaceRecognizer(ctx).use {rec->MiniFasLiveness(ctx,false).use {pad->
                val probe=ScaleProbe(pad,rec,known)
                File(root,"scales.csv").bufferedWriter().use {csv->
                    csv.appendLine("id,role,truth,pad,detected,index,width,near,wide,fused,identity,cosine,ns,extra_ns")
                    for(i in (0 until items.length()).sortedBy {items.getJSONObject(it).getString("role")!="enroll"}) {
                        val spec=items.getJSONObject(i)
                        val img=picture(i)
                        val faces=detector.detect(img)
                        val role=spec.getString("role")
                        val who=spec.getString("identity")
                        if(role=="enroll") {
                            val aligned=FaceAlign.align(img,faces.single().kps)
                            known[who]=listOf(rec.embed(ImageOps.bytes(aligned,false)))
                            aligned.recycle()
                        } else {
                            val prefix=listOf(i,role,who,spec.getString("pad"),faces.size).joinToString(",")
                            if(faces.isEmpty())csv.appendLine(prefix+",,,,,,,,,")
                            faces.take(4).forEachIndexed {j,f->
                                val r=probe.evaluate(img,f)
                                csv.appendLine(prefix+","+listOf(j,r.ratio,r.near,r.wide?:"",r.fused,r.identity,r.similarity,r.singleNs,r.extraNs).joinToString(","))
                            }
                        }
                        img.recycle()
                    }
                }
                val group=picture(items.length()-1)
                val boxes=detector.detect(group)
                check(boxes.size>=4)
                File(root,"people.csv").bufferedWriter().use {csv->
                    csv.appendLine("round,n,detect_ns,per_frame_ns")
                    repeat(5) {i->for(n in if(i%2==0)1..4 else 4 downTo 1){
                        val t=System.nanoTime()
                        val selected=detector.detect(group).take(n)
                        val d=System.nanoTime()
                        selected.forEach {probe.evaluate(group,it)}
                        csv.appendLine(listOf(i,n,d-t,System.nanoTime()-t).joinToString(","))
                    }}
                }
                group.recycle()
            }}
            val expected=detector.detect(raw).single()
            File(root,"work.csv").bufferedWriter().use {csv->
                csv.appendLine("round,threads,capacity,seq,start,submitted,running,end,finish,cpu_ms")
                val configs=listOf(1 to 8,2 to 8,4 to 8,1 to 2)
                repeat(3) {round-> for(k in configs.indices) {
                    val (workers,limit)=configs[(k+round)%configs.size]
                    val pool=StageExecutor("oslab-det",workers,limit)
                    val data=ConcurrentLinkedQueue<String>()
                    val cpu=android.os.Process.getElapsedCpuTime()
                    val start=System.nanoTime()
                    try {
                        repeat(90) {index->
                            val delay=start+index*15_000_000L-System.nanoTime()
                            if(delay>0)SystemClock.sleep(delay/1_000_000L)
                            val submit=System.nanoTime()
                            val key=listOf(round+1,workers,limit,index,start,submit).joinToString(",")
                            if(!pool.submit {
                                val running=System.nanoTime()
                                val box=detector.detect(raw).single()
                                val end=System.nanoTime()
                                check(ScrfdDetector.iou(box,expected)>.999f)
                                data.add("$key,$running,$end")
                            })data.add("$key,,")
                        }
                    } finally {pool.shutdown();pool.awaitDrained()}
                    val end=System.nanoTime()
                    val used=android.os.Process.getElapsedCpuTime()-cpu
                    check(data.size==90)
                    data.forEach {csv.appendLine("$it,$end,$used")}
                    csv.flush()
                    SystemClock.sleep(350)
                }}
            }
        }
        raw.recycle()
    }
}
