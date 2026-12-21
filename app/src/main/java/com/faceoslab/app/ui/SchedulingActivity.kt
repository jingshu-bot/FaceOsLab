package com.faceoslab.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import com.faceoslab.app.LabConfig
import com.faceoslab.app.experiment.CameraTrial
import com.faceoslab.app.experiment.FrameReplay
import com.faceoslab.app.experiment.SchedulingStudy
import com.faceoslab.app.sched.FramePolicy
import com.faceoslab.app.experiment.SchedulingStudy.Load
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** Offline replay and optional camera comparison never post decisions to MainActivity. */
class SchedulingActivity:ComponentActivity() {
    private val kit by lazy { LabSurface(this) }
    private val prefs by lazy { getSharedPreferences("schedule_study",MODE_PRIVATE) }
    private val worker=Executors.newSingleThreadExecutor { Thread(it,"oslab-replay") }
    private lateinit var body:LinearLayout
    private lateinit var scroll:ScrollView
    private lateinit var state:TextView
    private lateinit var info:TextView
    private lateinit var preview:PreviewView
    private var camera:CameraTrial?=null
    @Volatile private var generation=0
    private var busy=false
    private var live=false
    private var load=Load.HIGH
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if(it && live && !busy && !isFinishing && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
            beginCamera()
        else if(!it) message("未获得相机权限，可切换到固定图实验。")
    }
    private val saveCsv=registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {uri->
        if(uri!=null) {
            val csv=prefs.getString("csv",null) ?: return@registerForActivityResult
            worker.execute {
                val ok=runCatching {
                    requireNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use {it.write(csv)}
                }.isSuccess
                runOnUiThread { if(!isDestroyed) message(if(ok)"逐帧数据已导出" else "导出失败，请重新选择位置") }
            }
        }
    }
    private fun message(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        load=Load.valueOf(savedInstanceState?.getString("load") ?: prefs.getString("load",null) ?: Load.HIGH.name)
        live=savedInstanceState?.getBoolean("live") ?: false
        with(kit) {
            body=col()
            scroll=ScrollView(host).apply {setBackgroundColor(paper);addView(body,-1,-2)}
            scroll.setOnApplyWindowInsetsListener {v,i->
                v.setPadding(dp(16),i.systemWindowInsetTop+dp(8),dp(16),i.systemWindowInsetBottom+dp(12));i
            }
            setContentView(scroll)
        }
        home()
    }
    override fun onSaveInstanceState(outState:Bundle) {
        outState.putString("load",load.name)
        outState.putBoolean("live",live)
        super.onSaveInstanceState(outState)
    }

    private fun home(hint:String=""):Unit=with(kit) {
        body.removeAllViews()
        scroll.scrollTo(0,0)
        body.bar("帧调度对照实验",{finish()})
        body.addView(tabs(listOf("固定图 · 三组","前摄 · 三组"),if(live)1 else 0) { index->
            live=index==1
            home()
        })
        body.gap()
        if(hint.isNotEmpty()) body.note(hint,red)
        if(live) liveHome() else replayHome()
    }
    private fun replayHome():Unit=with(kit) {
        val last=prefs.getString("replay",null)?.let {JSONObject(it)}
        body.block {
            addView(text("同一张图，谁能更快返回？",17,ink,true))
            addView(tabs(Load.entries.map {it.title},load.ordinal) {index->
                load=Load.entries[index]
                home()
            })
            note("每组 "+load.description+"。仅测内置照片的人脸检测。")
            addView(row().apply {
                addView(action("快速演示"){replay(1)},weight())
                addView(Space(host),dp(9),1)
                addView(action("五轮对照",true){replay(5)},weight())
            })
        }
        if(last!=null && last.optInt("schema")==2) {
            val list=last.getJSONArray("rows")
            body.block {
                addView(text("200 ms 内完成的帧数",17,ink,true))
                val label=last.getString("label")
                note("$label · ${last.getInt("repeats")} 轮 · 每组 ${list.getJSONObject(0).getInt("total")} 帧 · ${last.getString("time")}")
                FramePolicy.entries.forEachIndexed {i,p->
                    val r=list.getJSONObject(i)
                    val tint=when(p) { FramePolicy.DUAL->green;FramePolicy.LATEST->purple;else->muted }
                    pair(p.title,"${r.getInt("timely")} 帧",tint)
                    meter(r.getDouble("timely")/r.getInt("total"),tint)
                    note("P95  ${r.getString("p95")} ms   ·   CPU  ${r.getString("cpu")}%   ·   ${r.getString("fps")} FPS")
                }
                note("P95 只统计已完成帧。CPU 以单核满载为 100%，帧率计入清空队列的时间。")
                addView(action("导出逐帧 CSV") {saveCsv.launch("schedule-${System.currentTimeMillis()}.csv")},-1,-2)
            }
            val replay=FrameReplay.parse(prefs.getString("csv","").orEmpty())
            if(replay!=null) showReplay(replay,last.getString("label"))
            else body.block { note("旧数据没有逐帧交接时间。运行一次快速演示即可回放。") }
            body.block {
                addView(text("每组帧的去向",16,ink,true))
                for(i in 0 until list.length()) {
                    val r=list.getJSONObject(i)
                    pair(FramePolicy.entries[i].title,"完成 ${r.getInt("done")}   替换 ${r.getInt("evict")}   满载 ${r.getInt("reject")+r.getInt("skip")}")
                }
                note("满载包括提前跳过和提交时被拒绝的帧。")
            }
        } else if(last!=null && prefs.contains("csv")) {
            body.block {
                note("上次使用旧版策略，可在开始新实验前导出原始结果。")
                addView(action("导出旧版 CSV") { saveCsv.launch("schedule-previous.csv") },-1,-2)
            }
        }
        body.block {
            addView(text("三组策略如何比较",16,ink,true))
            note("三组最多同时保留两帧。\n原有限流：单线程，满时拒绝新帧。\n最新帧优先：单线程，新帧替换排队中的旧帧。\n固定双线程：两帧并行处理，满时直接跳过。")
        }
    }
    private fun showReplay(data:FrameReplay,label:String):Unit=with(kit) {
        var trial=0
        var seq=0
        val card=body.block {}
        fun draw():Unit=with(card) {
            removeAllViews()
            addView(text("逐帧回放  ·  $label",17,ink,true))
            if(data.rounds>1) addView(tabs(List(data.rounds) {"第${it+1}轮"},trial) {
                trial=it;draw()
            })
            note("第 ${seq+1} / ${data.count} 次到达   ·   提交 #$seq 时的两个名额")
            FramePolicy.entries.forEach { p->
                val step=data.step(trial,seq,p)
                val f=step.incoming
                val loss=step.removed ?: f.takeIf {it.status in setOf("skip","reject")}
                val reason=when {
                    step.removed!=null->"替换"
                    f.status=="skip"->"跳过"
                    f.status=="reject"->"拒绝"
                    else->"接收"
                }
                val header=pair(p.title,"$reason  #${loss?.seq ?: seq}",if(loss==null)green else red)
                if(loss!=null) (header.getChildAt(1) as TextView).text=android.text.SpannableString("$reason  #${loss.seq}").apply {
                    setSpan(android.text.style.StrikethroughSpan(),indexOf('#'),length,0)
                }
                fun detail(item:FrameReplay.Item) {
                    fun ms(ns:Long)=if(ns==0L)"—" else "%.2f".format((ns-step.origin)/1e6)
                    val wait=if(item.start==0L)"—" else "%.2f".format((item.start-item.arrival)/1e6)
                    val end=when(item.status) {
                        "done"->"已完成"
                        "evict"->"被 #${item.by} 替换"
                        "skip"->"满载跳过"
                        else->"提交被拒"
                    }
                    android.app.AlertDialog.Builder(this@SchedulingActivity)
                        .setTitle("${p.title} · #${item.seq}")
                        .setMessage("相对首帧时间（ms）\n到达  ${ms(item.arrival)}\n开始  ${ms(item.start)}\n结束  ${ms(item.end)}\n等待  $wait\n最终去向  $end · ${ms(item.retired)}")
                        .setPositiveButton("知道了",null).show()
                }
                header.setOnClickListener {detail(loss ?: f)}
                addView(row().apply {
                    repeat(2) {i->
                        val item=step.slots.getOrNull(i)
                        val state=when {
                            item==null->"空闲"
                            item.start in 1L..f.decision->"执行中"
                            else->"等待"
                        }
                        if(i>0)addView(Space(host),dp(6),1)
                        addView(tab(if(item==null)state else "#${item.seq}  $state") {item?.let {detail(it)}}.apply {
                            background=rounded(pale,10);isEnabled=item!=null
                        },weight())
                    }
                })
            }
            note("点帧号查看时间和最终去向。划线表示本次丢弃。")
            addView(row().apply {
                addView(action("上一帧"){seq--;draw()}.apply {isEnabled=seq>0},weight())
                addView(Space(host),dp(8),1)
                addView(action(if(seq==data.count-1)"回到首帧" else "下一帧",true){
                    seq=(seq+1)%data.count;draw()
                },weight())
            })
        }
        draw()
    }

    private fun begin():Int=with(kit) {
        busy=true
        generation++
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        body.removeAllViews()
        scroll.scrollTo(0,0)
        body.bar("正在对照",{cancel()})
        if(live) {
            preview=PreviewView(host).apply {implementationMode=PreviewView.ImplementationMode.COMPATIBLE}
            body.addView(preview,-1,dp(255))
            body.gap()
        }
        body.block {
            state=text("正在准备模型…",17,purple,true)
            addView(state)
            info=text(if(live)"请保持单人正脸" else "正在加载内置照片",14,muted)
            gap()
            addView(info)
        }
        body.addView(action("停止实验",danger=true){cancel()},-1,-2)
        generation
    }
    private fun stop() {
        generation++
        busy=false
        camera?.close()
        camera=null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    private fun cancel() {
        stop()
        home("本轮已停止，保留上次完整结果。")
    }
    private fun complete(id:Int,hint:String="") {
        if(generation!=id)return
        stop()
        home(hint)
    }
    private fun replay(repeats:Int) {
        if(busy)return
        val selected=load
        val id=begin()
        worker.execute {
            try {
                val runs=SchedulingStudy.run(applicationContext,repeats,selected,{id!=generation}) {i,n,p->
                    runOnUiThread {
                        if(id==generation) {
                            state.text="第 $i / $n 组   ·   ${p.title}"
                            info.text="正在比较按时完成数、排队延迟和 CPU 占用"
                        }
                    }
                }
                val rows=JSONArray()
                FramePolicy.entries.forEach {p->
                    val s=SchedulingStudy.Stats(runs.filter {it.policy==p})
                    rows.put(JSONObject().put("total",s.total).put("timely",s.timely).put("done",s.done)
                        .put("skip",s.skipped).put("evict",s.evicted).put("reject",s.rejected)
                        .put("cpu","%.1f".format(s.cpu)).put("fps","%.1f".format(s.fps)).put("p95","%.1f".format(s.p95)))
                }
                val result=JSONObject().put("schema",2).put("label",selected.title+"负载").put("repeats",repeats).put("rows",rows).put("time",System.currentTimeMillis().stamp("MM-dd HH:mm"))
                val csv=SchedulingStudy.HEADER+"\n"+runs.joinToString("\n") {it.csv()}+"\n"
                runOnUiThread {
                    if(id==generation) {
                        prefs.edit().putString("load",selected.name).putString("replay",result.toString()).putString("csv",csv).apply()
                        complete(id)
                    }
                }
            } catch(e:Exception) { runOnUiThread {complete(id,"本轮未完成：${e.message}")} }
        }
    }
    private fun liveHome()=with(kit) {
        body.block {
            addView(text("单人前摄 · 全流程对照",17,ink,true))
            note("按原有限流、最新帧优先、固定双线程的顺序测试。每组预热至少 5 秒、计时 10 秒。保持同样的距离和光线，不生成核验记录。")
            note("三组都不设固定采样间隔。这是压力测试，日常核验仍按原配置运行。")
            addView(action("开始前摄对照",true) {
                if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) beginCamera()
                else permission.launch(Manifest.permission.CAMERA)
            },-1,-2)
        }
        prefs.getString("camera_v2",null)?.let {saved->
            body.block {
                addView(text("最近一次完整对照",16,ink,true))
                note(saved)
                note("仅比较到达界面的完整帧。各次拍摄画面可能不同，请重复测量。")
            }
        }
    }
    private fun beginCamera() {
        if(busy)return
        val id=begin()
        val lines=mutableListOf(System.currentTimeMillis().stamp("MM-dd HH:mm"))
        fun run(index:Int) {
            val p=FramePolicy.entries[index]
            if(id!=generation)return
            state.text="${p.title} · 预热中"
            camera=CameraTrial(this,worker,preview,LabConfig(detectThreads=p.workers,capacity=2,intervalMs=0),10,
                {left,detected,_,full->
                    if(id==generation) state.text="${p.title}   "+(left?.let {"剩余 $it 秒 · 检测 $detected · 完整 $full"} ?: "预热中")
                },{if(id==generation) info.text=it},
                finished@{recorder->
                    if(id!=generation)return@finished
                    val s=recorder.stats()
                    if(s==null || s.full==0) {
                        complete(id,"${p.title}组没有完整帧，请单人正脸入镜后重测。")
                        return@finished
                    }
                    lines.add("${p.title}   ·   完整 ${s.full} 帧\nP50  %.1f ms     P95  %.1f ms".format(s.median,s.p95))
                    if(index<FramePolicy.entries.lastIndex) preview.post { run(index+1) }
                    else {
                        prefs.edit().putString("camera_v2",lines.joinToString("\n\n")).apply()
                        complete(id)
                    }
                },{reason->complete(id,reason)},study=p)
            camera?.run()
        }
        preview.post {run(0)}
    }
    override fun onStop() {
        if(busy)cancel()
        super.onStop()
    }
    override fun onDestroy() {
        stop()
        worker.shutdown()
        super.onDestroy()
    }
}
