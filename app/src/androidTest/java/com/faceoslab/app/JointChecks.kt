package com.faceoslab.app

import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.*
import android.os.BatteryManager
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.faceoslab.app.ai.*
import com.faceoslab.app.data.TemplateVectors
import com.faceoslab.app.experiment.SchedulingStudy
import com.faceoslab.app.sched.FramePolicy
import com.faceoslab.app.ui.FrameConfirmation
import java.io.File
import kotlin.math.hypot

/** Public images and ephemeral templates only. No connection to FaceStore or equipment. */
object JointChecks {
    private data class Input(val name:String,val image:Bitmap,val count:Int)
    private data class Result(val faces:Int,val live:Float?=null,val who:String="none",
                              val similarity:Float?=null,val vector:FloatArray?=null) {
        val decision get()=when {
            live==null -> "count"
            live<LabConfig.DEFAULT_LIVE_THRESHOLD -> "live_fail"
            else -> who
        }
    }
    private fun crops(pic:Bitmap,box:FaceBox):Pair<ByteArray,ByteArray> {
        val live=ImageOps.liveCrop(pic,box)
        val face=FaceAlign.align(pic,box.kps)
        return try { ImageOps.bytes(live,true) to ImageOps.bytes(face,false) }
        finally { live.recycle();face.recycle() }
    }

    fun run(test:Instrumentation,smoke:Boolean) {
        val host=launchStudy(test)
        val ctx=test.targetContext
        val dir=File(ctx.getExternalFilesDir(null),"peer-"+System.currentTimeMillis())
        check(dir.mkdirs())
        val rounds=if(smoke)1 else 5
        val label=TextView(host)
        val inputs=mutableListOf<Input>()
        try {
            test.runOnMainSync {
                host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                label.gravity=Gravity.CENTER;label.textSize=19f
                label.setTextColor(0xff453578.toInt());label.setBackgroundColor(0xfff5f2ff.toInt())
                host.setContentView(label)
            }
            fun hint(s:String) {
                check(!host.isFinishing && !host.isDestroyed)
                label.post {label.text="算法与系统对照\n\n$s\n\n固定图片 · 无需入镜"}
                val battery=ctx.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                File(dir,"progress.txt").appendText("${System.currentTimeMillis()} $s temp_dC=${battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1)} plugged=${battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1)}\n")
            }
            File(dir,"device.txt").writeText("${Build.MANUFACTURER} ${Build.MODEL} SDK ${Build.VERSION.SDK_INT} v${BuildConfig.VERSION_NAME} rounds=$rounds\n")
            hint("加载模型和公开样本")
            for(name in listOf("astronaut","grace_hopper")) {
                val pic=ctx.assets.open("public_faces/$name.jpg").use {requireNotNull(BitmapFactory.decodeStream(it))}
                inputs.add(Input(name,pic,1))
            }
            fun composite(name:String,rects:List<Rect>) {
                val pic=Bitmap.createBitmap(800,640,Bitmap.Config.ARGB_8888)
                val canvas=Canvas(pic);canvas.drawColor(Color.DKGRAY)
                rects.forEachIndexed { i,r->canvas.drawBitmap(inputs[i].image,null,r,Paint(Paint.FILTER_BITMAP_FLAG)) }
                inputs.add(Input(name,pic,rects.size))
            }
            composite("far",listOf(Rect(304,224,496,416)))
            composite("pair",listOf(Rect(0,120,400,520),Rect(400,80,800,560)))
            composite("empty",emptyList())
            ScrfdDetector(ctx).use { original->
            ScrfdDetector(test.context,480).use { small->
            MiniFasLiveness(ctx,false).use { standard->
            MiniFasLiveness(ctx,true).use { fused->
            EdgeFaceRecognizer(ctx).use { edge->
                val detectors=listOf(original,small)
                val models=listOf(standard,fused)
                val fixed=inputs.take(2).map { crops(it.image,original.detect(it.image).single()) }
                val templates=fixed.mapIndexed { i,p->inputs[i].name to listOf(edge.embed(p.second)) }.toMap()
                fun infer(pic:Bitmap,boxes:List<FaceBox>,live:MiniFasLiveness):Result {
                    val box=boxes.singleOrNull() ?: return Result(boxes.size)
                    val (a,b)=crops(pic,box)
                    val score=live.score(a)
                    check(score.isFinite())
                    // Always measure identity agreement, even when PAD rejects. Never unlock.
                    val vector=edge.embed(b)
                    val (who,similarity)=TemplateVectors.match(templates,vector,.60f)
                    return Result(1,score,who,similarity,vector)
                }
                repeat(3) { for(d in detectors)d.detect(inputs[0].image);for(m in models)m.score(fixed[0].first) }
                var scaleOk=true
                var liveOk=true
                File(dir,"algorithm.csv").printWriter().use { out->
                    out.println("round,sample,size,expected,faces,detect_ns,min_iou,max_kps_px,live,who,similarity,decision")
                    repeat(rounds) { r->
                        hint("A1 · 检测尺度   ${r+1}/$rounds")
                        inputs.forEachIndexed { i,input->
                            val boxes=Array(2){emptyList<FaceBox>()}
                            val elapsed=LongArray(2)
                            for(k in 0..1) {
                                val j=(k+i+r)%2
                                val start=System.nanoTime()
                                boxes[j]=detectors[j].detect(input.image)
                                elapsed[j]=System.nanoTime()-start
                            }
                            val results=boxes.map {infer(input.image,it,standard)}
                            val remaining=boxes[1].toMutableList()
                            val pairs=boxes[0].mapNotNull { a->
                                remaining.maxByOrNull {ScrfdDetector.iou(a,it)}?.let {b->remaining.remove(b);a to b}
                            }
                            val iou=pairs.minOfOrNull { (a,b)->ScrfdDetector.iou(a,b) }
                            val shift=pairs.maxOfOrNull { (a,b)->(0..8 step 2).map { j->
                                hypot(a.kps[j]-b.kps[j],a.kps[j+1]-b.kps[j+1])
                            }.average() }
                            if(results.any {it.faces!=input.count} || (iou ?: 1f)<.70f || (shift ?: 0.0)>5.0 ||
                                results[0].who!=results[1].who || results[0].decision!=results[1].decision) scaleOk=false
                            results.forEachIndexed { j,v->
                                out.println(listOf(r+1,input.name,640-160*j,input.count,v.faces,elapsed[j],
                                    if(j==1)iou ?: "" else "",if(j==1)shift ?: "" else "",v.live ?: "",
                                    v.who,v.similarity ?: "",v.decision).joinToString(","))
                            }
                        }
                        out.flush()
                    }
                }
                hint("A2 · 活体计算图配对")
                File(dir,"live.csv").printWriter().use { out->
                    out.println("round,sample,pair,base_ns,fused_ns,base,fused,flip")
                    repeat(rounds) { r->fixed.forEachIndexed { i,p->
                        repeat(if(smoke)2 else 20) { n->
                            val ns=LongArray(2);val scores=FloatArray(2)
                            for(k in 0..1) {
                                val j=(k+n+r+i)%2
                                val start=System.nanoTime()
                                scores[j]=models[j].score(p.first)
                                ns[j]=System.nanoTime()-start
                            }
                            val flip=scores.map {it>=LabConfig.DEFAULT_LIVE_THRESHOLD}.distinct().size>1
                            if(flip || scores.any {!it.isFinite()} || kotlin.math.abs(scores[0]-scores[1])>1e-4f)liveOk=false
                            out.println(listOf(r+1,inputs[i].name,n,ns[0],ns[1],scores[0],scores[1],flip).joinToString(","))
                        }
                    } }
                }
                hint("B2 · 进程通信与共享内存")
                TransferChecks.run(ctx,dir,fixed,rounds)
                val candidate=when {scaleOk->"480";liveOk->"fused";else->"none"}
                File(dir,"quality.txt").writeText("scaleOk=$scaleOk liveOk=$liveOk candidate=$candidate\n")
                check(candidate!="none") {"两个算法候选均未通过一致性检查"}
                File(dir,"joint.csv").printWriter().use { out->
                    out.println(SchedulingStudy.HEADER+",period_ms,variant,candidate,sample,faces,live,who,similarity,decision,confirmed")
                    repeat(rounds) { r->
                        val periods=if(r%2==0) listOf(120,33) else listOf(33,120)
                        for(period in periods) {
                            val count=if(smoke)6 else if(period==120)18 else 60
                            val timeline=List(count) {it*period*1_000_000L to if(period==120)"daily" else "stress"}
                            for(k in 0..3) {
                                val group=(r+k)%4
                                val change=group%2==1
                                val policy=if(group>=2)FramePolicy.LATEST else FramePolicy.BASE
                                val detector=if(change && scaleOk)small else original
                                val live=if(change && !scaleOk)fused else standard
                                val variant=listOf("base","algorithm","system","both")[group]
                                hint("联合实验 ${r+1}/$rounds  ·  $period ms\n${k+1}/4  $variant")
                                val values=arrayOfNulls<Result>(count)
                                fun index(seq:Int)=if(seq<count/2)0 else 1
                                val run=SchedulingStudy.measure(r+1,policy,SchedulingStudy.Load.HIGH,
                                    {host.isFinishing || host.isDestroyed},timeline) { seq->
                                    val pic=inputs[index(seq)].image
                                    val v=infer(pic,detector.detect(pic),live)
                                    if(seq>=0)values[seq]=v
                                }
                                val confirm=FrameConfirmation()
                                val lines=run.csv(if(period==120)"DAILY" else "STRESS").lines()
                                run.frames.forEachIndexed { seq,f->
                                    if(seq==count/2)confirm.clear()
                                    val v=values[seq]
                                    check((v!=null)==(f.status=="done"))
                                    val confirmed=if(v==null)false else if(v.live==null || v.live<.70f) {
                                        confirm.clear();false
                                    } else confirm.observe(FrameConfirmation.Sample(seq.toLong(),f.arrival,
                                        v.who,v.similarity!!.toDouble(),v.live.toDouble(),v.vector),.60f)
                                    if(confirmed)confirm.clear()
                                    out.println(lines[seq]+","+listOf(period,variant,candidate,inputs[index(seq)].name,
                                        v?.faces ?: "",v?.live ?: "",v?.who ?: "",v?.similarity ?: "",
                                        v?.decision ?: "",confirmed).joinToString(","))
                                }
                                out.flush()
                            }
                        }
                    }
                }
                hint("固定图对照已完成")
            } } } } }
        } finally {
            inputs.forEach { it.image.recycle() }
            test.runOnMainSync {host.finish()}
        }
    }
}
