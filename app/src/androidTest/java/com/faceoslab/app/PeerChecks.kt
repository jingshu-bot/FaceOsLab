package com.faceoslab.app

import ai.onnxruntime.*
import ai.onnxruntime.providers.NNAPIFlags
import android.app.Instrumentation
import android.graphics.BitmapFactory
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import androidx.camera.view.PreviewView
import com.faceoslab.app.ai.*
import com.faceoslab.app.experiment.CameraTrial
import com.faceoslab.app.perf.MetricsRecorder
import com.faceoslab.app.sched.StageExecutor
import java.io.File
import java.nio.FloatBuffer
import java.util.EnumSet
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.exp
import org.json.JSONArray

/** Isolated from the enrollment, verification and device-use workflows. */
object PeerChecks {
    fun run(test:Instrumentation, camera:Boolean) {
        val host=launchStudy(test)
        val ctx=test.targetContext
        val dir=File(ctx.getExternalFilesDir(null),"peer-"+System.currentTimeMillis())
        check(dir.mkdirs())
        val label=TextView(host)
        try {
            test.runOnMainSync {
                host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                label.gravity=Gravity.CENTER
                label.textSize=20f
                label.setTextColor(0xff453578.toInt())
                label.setBackgroundColor(0xfff5f2ff.toInt())
                label.text="小米 14 · 固定输入对照\n无需入镜"
                host.setContentView(label)
            }
            fun hint(s:String) { label.post { label.text=s }; android.util.Log.i("PeerChecks",s) }
            if(camera) {
                capture(test,host,dir)
            } else {
                val images=listOf("astronaut","grace_hopper").map { name ->
                    ctx.assets.open("public_faces/$name.jpg").use { BitmapFactory.decodeStream(it)!! }
                }
                ScrfdDetector(ctx).use { detector ->
                    val crops=images.map { pic ->
                        val crop=ImageOps.liveCrop(pic,detector.detect(pic).maxBy { it.score })
                        val data=ImageOps.tensor(crop,true,0f,1f)
                        if(crop!==pic)crop.recycle()
                        data
                    }
                    hint("E2  活体模型对照\nFP32、FP16 与 NNAPI")
                    models(test,crops,dir)
                    fun detect()=check(detector.detect(images.first()).size==1)
                    repeat(5){detect()}
                    val groups=listOf(1 to 8,2 to 8,4 to 8,1 to 0,1 to 2)
                    repeat(3){ r ->
                        for(j in groups.indices) {
                            val (w,cap)=groups[(j+2*r)%groups.size]
                            hint("第 ${r+1}/3 轮 · 第 ${j+1}/5 组\n$w 线程   "+if(cap==0)"无界 FIFO" else "容量 $cap")
                            load(dir,r+1,w,cap,::detect)
                            SystemClock.sleep(250)
                        }
                    }
                }
                images.forEach {it.recycle()}
            }
            File(dir,"complete.txt").writeText(android.os.Build.MODEL+" "+android.os.Build.VERSION.RELEASE+" "+BuildConfig.VERSION_NAME)
        } finally {test.runOnMainSync {host.finish()}}
    }

    private fun models(test:Instrumentation,crops:List<FloatArray>,dir:File) {
        val env=OrtEnvironment.getEnvironment()
        val fp32=test.targetContext.assets.open("models/minifasnetv2.onnx").use {it.readBytes()}
        val fp16=test.context.assets.open("peer_fp16.onnx").use {it.readBytes()}
        val variants=listOf("FP32","FP16","NNAPI","NNAPI_RELAXED")
        fun session(v:String,profile:Boolean,body:(OrtSession)->Unit) {
            OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(1)
                options.setInterOpNumThreads(1)
                options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
                if(v.startsWith("NNAPI")) {
                    val flags=EnumSet.of(NNAPIFlags.CPU_DISABLED)
                    if(v.endsWith("RELAXED"))flags.add(NNAPIFlags.USE_FP16)
                    options.addNnapi(flags)
                }
                if(profile)options.enableProfiling(File(test.targetContext.cacheDir,"peer-$v").absolutePath)
                env.createSession(if(v=="FP16")fp16 else fp32,options).use(body)
            }
        }
        fun infer(s:OrtSession,i:Int):Double {
            OnnxTensor.createTensor(env,FloatBuffer.wrap(crops[i]),longArrayOf(1,3,80,80)).use { tensor ->
                s.run(mapOf(s.inputNames.single() to tensor)).use { output ->
                    val fb=(output[0] as OnnxTensor).floatBuffer
                    val a=DoubleArray(3){fb.get().toDouble()}
                    val p=a.map {exp(it-a.max())}
                    return (p[1]/p.sum()).also {check(it.isFinite())}
                }
            }
        }
        val report=File(dir,"model.csv")
        report.writeText("variant,round,iteration,input,ns,score\n")
        val info=File(dir,"providers.txt")
        for(v in variants) {
            try {
                session(v,true) { s ->
                    infer(s,0)
                    val file=File(s.endProfiling())
                    val events=JSONArray(file.readText())
                    val counts=mutableMapOf<String,Int>()
                    for(i in 0 until events.length()) {
                        val args=events.getJSONObject(i).optJSONObject("args") ?: continue
                        val provider=args.optString("provider")
                        if(provider.isEmpty()) continue
                        val key=provider+"/"+args.optString("op_name")
                        counts[key]=(counts[key]?:0)+1
                    }
                    info.appendText("$v $counts\n")
                    file.delete()
                }
            } catch(e:Exception) {info.appendText("$v profile unavailable $e\n")}
        }
        repeat(4){round ->
            for(j in variants.indices) {
                val v=variants[(j+round)%variants.size]
                try {
                    session(v,false) {s ->
                        repeat(8){infer(s,it%2)}
                        val rows=StringBuilder()
                        repeat(40){i ->
                            val start=System.nanoTime()
                            val score=infer(s,i%2)
                            val ns=System.nanoTime()-start
                            rows.appendLine("$v,$round,$i,${i%2},$ns,$score")
                        }
                        report.appendText(rows.toString())
                    }
                } catch(e:Exception) {
                    if(v=="FP32")throw e
                    info.appendText("$v round=$round unavailable $e\n")
                }
            }
        }
    }

    private fun load(dir:File,round:Int,workers:Int,cap:Int,detect:()->Unit) {
        // Unbounded queue, finite input. All jobs share one immutable decoded image.
        val fifo=if(cap==0)Executors.newSingleThreadExecutor() else null
        val bounded=if(cap>0)StageExecutor("peer-det",workers,cap) else null
        val rows=Array(60){""}
        val failure=AtomicReference<Throwable>()
        val cpu=Process.getElapsedCpuTime()
        val start=System.nanoTime()
        try {
            for(i in rows.indices) {
                val target=start+i*33_000_000L
                while(true) {
                    val remaining=target-System.nanoTime()
                    if(remaining<=0)break
                    java.util.concurrent.locks.LockSupport.parkNanos(remaining)
                }
                val arrival=System.nanoTime()
                val work:()->Unit={
                    val begin=System.nanoTime()
                    try { detect();rows[i]="$target,$arrival,$begin,${System.nanoTime()}" }
                    catch(t:Throwable){failure.compareAndSet(null,t)}
                    Unit
                }
                if(fifo!=null)fifo.execute(work)
                else if(!bounded!!.submit(block=work))rows[i]="$target,$arrival,,"
            }
        } finally {
            fifo?.shutdown()
            if(fifo!=null)check(fifo.awaitTermination(60,TimeUnit.SECONDS))
            bounded?.shutdown();bounded?.awaitDrained()
        }
        val wall=System.nanoTime()-start
        val used=Process.getElapsedCpuTime()-cpu
        failure.get()?.let {throw it}
        check(rows.none {it.isBlank()})
        File(dir,"load-$round-$workers-$cap.csv").bufferedWriter().use {csv->
            csv.appendLine("round,threads,capacity,seq,target,arrival,begin,end,cpu_ms,wall_ns")
            rows.forEachIndexed {i,row->csv.appendLine("$round,$workers,$cap,$i,$row,$used,$wall")}
        }
    }

    private fun capture(test:Instrumentation,host:com.faceoslab.app.ui.SchedulingActivity,dir:File) {
        val disk=Executors.newSingleThreadExecutor()
        var trial:CameraTrial?=null
        try {
            val tap=CompletableFuture<Unit>()
            test.runOnMainSync {
                host.setContentView(Button(host).apply {
                    text="单人正脸 · 伸直手臂，头肩入镜\n\n点此开始 6 组对照（约 2 分钟）"
                    textSize=19f
                    setTextColor(-1)
                    setBackgroundColor(0xff6546a2.toInt())
                    setOnClickListener {tap.complete(Unit)}
                })
            }
            tap.get(150,TimeUnit.SECONDS)
            val order=listOf(true,false,false,true,true,false)
            for((i,dual) in order.withIndex()) {
                val done=CompletableFuture<MetricsRecorder>()
                test.runOnMainSync {
                    val view=PreviewView(host).apply {implementationMode=PreviewView.ImplementationMode.COMPATIBLE}
                    val hint=TextView(host).apply {
                        textSize=17f;setTextColor(-1);setBackgroundColor(0xdd473077.toInt())
                        setPadding(36,106,36,32)
                    }
                    host.setContentView(FrameLayout(host).apply {addView(view,-1,-1);addView(hint,-1,-2)})
                    view.post {
                        if(!host.isDestroyed && !host.isFinishing && !done.isDone) {
                            var guide="保持居中"
                            trial=CameraTrial(host,disk,view,LabConfig(dual=dual),15,{left,_,_,full->
                                val phase=if(left==null)"预热中" else "剩余 $left 秒"
                                hint.text="${i+1}/6  ${if(dual)"双进程" else "单进程"}  $phase\n完整 $full 帧   $guide"
                            },{guide=it},{done.complete(it)},{done.completeExceptionally(IllegalStateException(it))})
                            trial!!.run()
                        }
                    }
                }
                val metrics=done.get(45,TimeUnit.SECONDS)
                val headers=listOf("seq","event","t_ns","frame_ns","pid","tid","sent_ns","recv_ns","callback_ns","e2e_ms","cpu_pct","pss_kb")
                val type=if(dual)"dual" else "single"
                File(dir,"camera-${i+1}-$type.csv").bufferedWriter().use {csv->
                    csv.appendLine(headers.joinToString(","))
                    for(row in metrics.snapshot())csv.appendLine(headers.joinToString(","){row.get(it)?.toString().orEmpty()})
                }
                android.util.Log.i("PeerChecks","camera ${i+1} $type full=${metrics.stats()?.full}")
            }
        } finally {test.runOnMainSync {trial?.close()};disk.shutdown()}
    }
}
