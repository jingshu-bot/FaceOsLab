package com.faceoslab.app.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import com.faceoslab.app.LabConfig
import com.faceoslab.app.R
import com.faceoslab.app.perf.Events
import com.faceoslab.app.perf.TaskMonitor
import com.faceoslab.app.perf.TaskTiming
import java.util.Locale

/** Presentation of bounded real telemetry; UI refresh never submits inference work. */
class TaskMonitorController(private val activity: ComponentActivity,private val navigate: (String)->Unit,
    private val start: ()->Unit,private val stop: ()->Unit) {
    private val ink=Color.rgb(48,40,63);private val muted=Color.rgb(139,129,155)
    private val purple=Color.rgb(131,84,178);private val blue=Color.rgb(66,159,221)
    private val green=Color.rgb(50,166,133);private val amber=Color.rgb(187,126,39)
    private val overview=activity.findViewById<LinearLayout>(R.id.tasks_content)
    private val detail=activity.findViewById<LinearLayout>(R.id.task_detail_content)
    private lateinit var performance: TextView
    private lateinit var state: TextView
    private lateinit var connection: TextView
    private lateinit var running: TextView
    private lateinit var waiting: TextView
    private lateinit var completed: TextView
    private lateinit var policy: TextView
    private lateinit var totals: TextView
    private lateinit var freezeButton: Button
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private val stageWords=linkedMapOf<String,List<TextView>>()
    private lateinit var recent: LinearLayout
    private var selected: TaskMonitor.Key?=null
    private var archived: TaskMonitor.Task?=null
    private var frozen=false
    private var frozenSnapshot: TaskMonitor.Snapshot?=null
    private var latest: TaskMonitor.Snapshot?=null
    private var rendered: TaskMonitor.Snapshot?=null
    private var renderedDual=true
    private var viewNow=0L
    private var dual=true
    private fun dp(value: Int)=(activity.resources.displayMetrics.density*value).toInt()
    private fun label(value: String,size: Float=14f,color: Int=ink,bold: Boolean=false)=TextView(activity).apply {
        text=value;textSize=size;setTextColor(color)
        if(bold) setTypeface(typeface,1)
    }
    private fun column()=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
    private fun gap(parent: LinearLayout,height: Int=12) { parent.addView(Space(activity),LinearLayout.LayoutParams(1,dp(height))) }
    private fun card(parent: LinearLayout)=column().apply {
        setPadding(dp(14),dp(14),dp(14),dp(14));setBackgroundResource(R.drawable.fol_glass_card)
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
    }
    private fun button(value: String,primary: Boolean=false,click: ()->Unit)=Button(activity,null,0,
        if(primary) R.style.GlassButton else R.style.GlassSecondaryButton).apply {
        text=value;setOnClickListener { click() }
    }
    private fun header(parent: LinearLayout,title: String,back: ()->Unit) {
        val row=LinearLayout(activity).apply { gravity=Gravity.CENTER_VERTICAL }
        row.addView(button("‹") { back() }.apply { contentDescription="返回" },LinearLayout.LayoutParams(dp(42),dp(42)))
        row.addView(label(title,21f,ink,true).apply { setPadding(dp(10),0,0,0) })
        parent.addView(row);gap(parent,12)
    }
    private fun format(ms: Double)=String.format(Locale.CHINA,"%.1f ms",ms)
    private fun set(view: TextView,value: String) { if(view.text.toString()!=value) view.text=value }
    private fun ms(ns: Long)=format(ns.coerceAtLeast(0)/1e6)
    private fun color(type: String)=when(type) {
        "detect" -> blue;"live" -> purple;"recog" -> green;"wait" -> amber;else -> muted
    }
    init {
        header(overview,"任务监控") { navigate("system") }
        overview.addView(label("查看每一帧如何经过检测、活体与身份识别",12f,muted));gap(overview,14)
        val summary=card(overview)
        state=label("采集已停止",16f,ink,true).apply { id=R.id.task_capture_state };summary.addView(state)
        connection=label("等待服务连接",11f,muted);summary.addView(connection);gap(summary,12)
        performance=label("",13f,purple,true).apply {setLineSpacing(dp(5).toFloat(),1f)}
        summary.addView(performance);gap(summary,12)
        val counts=LinearLayout(activity)
        fun count(title: String): TextView {
            val box=column();val value=label("0",27f,purple,true);box.addView(value);box.addView(label(title,11f,muted))
            counts.addView(box,LinearLayout.LayoutParams(0,-2,1f));return value
        }
        running=count("正在执行");waiting=count("等待处理");completed=count("正常结束帧")
        summary.addView(counts)
        totals=label("尚未收到任务",11f,muted);gap(summary,10);summary.addView(totals)
        val controls=LinearLayout(activity)
        startButton=button("开始核验",true) { start() }.apply { id=R.id.tasks_start }
        stopButton=button("停止核验") { stop() }.apply { id=R.id.tasks_stop }
        controls.addView(startButton,LinearLayout.LayoutParams(0,dp(44),1f))
        controls.addView(Space(activity),LinearLayout.LayoutParams(dp(10),1))
        controls.addView(stopButton,LinearLayout.LayoutParams(0,dp(44),1f));overview.addView(controls);gap(overview,14)
        val heading=LinearLayout(activity).apply { gravity=Gravity.CENTER_VERTICAL }
        heading.addView(label("实时任务流水线",17f,ink,true),LinearLayout.LayoutParams(0,-2,1f))
        freezeButton=button("暂停刷新") {
            frozen=!frozen
            frozenSnapshot=if(frozen) latest else null
            freezeButton.text=if(frozen) "继续刷新" else "暂停刷新"
            latest?.let { render(frozenSnapshot ?: it) }
        }.apply { id=R.id.tasks_freeze;textSize=11f }
        heading.addView(freezeButton,LinearLayout.LayoutParams(dp(98),dp(40)));overview.addView(heading)
        policy=label("FIFO · 信号量限流",11f,muted);overview.addView(policy);gap(overview,10)
        TaskMonitor.stages.forEachIndexed { index,stage ->
            val box=card(overview)
            val title=label("0${index+1}  "+stageName(stage),16f,color(stage),true)
            box.addView(title)
            val process=label("",11f,muted);box.addView(process);gap(box,9)
            val active=label("空闲",13f,color(stage),true);box.addView(active)
            val queue=label("无等待任务",12f,muted);gap(box,6);box.addView(queue)
            val last=label("尚无完成样本",11f,muted);gap(box,6);box.addView(last)
            stageWords[stage]=listOf(process,active,queue,last)
        }
        overview.addView(label("不同帧可并行处理；同一帧按顺序进入下一阶段。",11f,muted));gap(overview,18)
        overview.addView(label("最近任务",17f,ink,true))
        overview.addView(label("展示最近 12 帧，点击查看时间线 · 按采集顺序排列",11f,muted));gap(overview,10)
        recent=column().apply { id=R.id.task_recent_list };overview.addView(recent)
        overview.addView(label("正常结束包含仅检测、活体未通过与识别完成，均不等于整轮核验通过。监控保留最近 160 帧；停止后仅保留观察快照，后台任务自然退出。",10f,muted))
        renderDetail(null)
    }
    fun refresh(snapshot: TaskMonitor.Snapshot,config: LabConfig,capturing: Boolean,service: String,readings:String) {
        if(!frozen)set(performance,readings)
        latest=snapshot;dual=config.dual
        set(state,if(frozen) "显示已暂停 · 核验状态见下方" else if(capturing) "● 核验采集中" else "采集已停止")
        set(connection,"${if(config.dual) "双进程" else "单进程"} · $service · "+if(capturing) "相机运行中" else "相机已关闭")
        startButton.isEnabled=!capturing;stopButton.isEnabled=capturing
        set(policy,"FIFO · 每段在途上限 ${config.capacity} · 线程 ${config.detectThreads}/${config.liveThreads}/1")
        if(!frozen) viewNow=Events.now()
        render(frozenSnapshot ?: snapshot)
    }
    private fun stageName(stage: String)=when(stage) { "detect" -> "人脸检测";"live" -> "活体检测";else -> "身份识别" }
    private fun process(stage: String)=if(stage=="detect" || !dual) "主进程" else "AI 进程"
    private fun render(snapshot: TaskMonitor.Snapshot) {
        if(rendered==snapshot && renderedDual==dual) return
        rendered=snapshot;renderedDual=dual
        running.text=snapshot.running.toString();waiting.text=snapshot.waiting.toString();completed.text=snapshot.completed.toString()
        totals.text="本次采集 ${snapshot.received} 帧 · 丢弃 ${snapshot.dropped} · 过期 ${snapshot.expired} · 异常 ${snapshot.errors}"
        for(stage in TaskMonitor.stages) {
            val words=stageWords.getValue(stage)
            val pairs=snapshot.current.map { it to it.spans.single { span -> span.stage==stage } }
            val active=if(snapshot.observing) pairs.filter { it.second.state==TaskMonitor.State.RUNNING } else emptyList()
            val queue=if(snapshot.observing) pairs.filter { it.second.state==TaskMonitor.State.QUEUED } else emptyList()
            val pid=active.firstOrNull()?.second?.pid
            words[0].text=process(stage)+(if(pid!=null) " · PID $pid" else "")
            words[1].text=if(active.isEmpty()) "空闲" else active.joinToString("\n") { (task,span) ->
                "#${task.key.seq} · 执行中 ${ms(viewNow-span.running)}"+
                    if(task.outcome=="请求已过期") "（已超时，仍在执行）" else ""
            }
            words[2].text=if(queue.isEmpty()) "无等待任务" else "等待 "+queue.joinToString("、") { "#${it.first.key.seq}" }
            val last=pairs.filter { it.second.released>0 }.maxByOrNull { it.second.released }
            words[3].text=if(last==null) "尚无完成样本" else "最近 #${last.first.key.seq} · 阶段占用 "+ms(last.second.released-last.second.running)
        }
        recent.removeAllViews()
        if(snapshot.tasks.isEmpty()) recent.addView(label("暂无任务，点击开始核验后显示真实运行数据。",13f,muted))
        snapshot.tasks.asReversed().take(12).forEach { task ->
            val row=card(recent)
            row.addView(label("#${task.key.seq}  ·  会话 ${task.session}",14f,ink,true))
            val status=task.label+(if(task.observed && task.running>0 && task.outcome!=null) " · 仍有执行任务" else "")
            row.addView(label(status,12f,if(task.outcome=="请求已过期") amber else purple))
            row.addView(label((if(task.ended==null) "观察耗时 " else "任务耗时 ")+format(task.elapsedMs)+"    查看详情 ›",11f,muted))
            row.contentDescription="查看任务 ${task.session} ${task.key.seq}"
            row.isClickable=true;row.isFocusable=true
            row.setOnClickListener { archived=null;selected=task.key;renderDetail(task);navigate("task_detail") }
        }
        if(archived!=null) renderDetail(archived)
        else selected?.let { key -> renderDetail(snapshot.tasks.find { it.key==key }) }
    }
    fun showArchived(task: TaskMonitor.Task) { selected=null;archived=task;renderDetail(task);navigate("task_detail") }
    private fun renderDetail(task: TaskMonitor.Task?) {
        val scroll=activity.findViewById<ScrollView>(R.id.taskDetailPage);val oldY=scroll.scrollY
        detail.removeAllViews()
        header(detail,"任务详情") { navigate("tasks") }
        if(task==null) {
            detail.addView(label("请选择一条最近任务；较早样本可能已移出监控缓冲。",13f,muted));return
        }
        detail.addView(label("任务 #${task.key.seq} · 会话 ${task.session} · "+if(frozen) "冻结快照" else "实际采集帧",12f,muted))
        gap(detail,14)
        val summary=card(detail)
        summary.addView(label(task.label,15f,green,true))
        summary.addView(label(format(task.elapsedMs),31f,purple,true))
        summary.addView(label(if(task.ended==null) "采集回调至最近观测事件，尚未结束" else if(task.uiAt!=null)"采集回调至界面更新" else "采集回调至本帧任务结束",11f,muted))
        val segments=TaskTiming.segments(task)
        val wait=segments.filter { it.type=="wait" }.sumOf { it.ms }
        summary.addView(label("已测排队 "+format(wait),14f,amber,true))
        if(!task.observed) summary.addView(label("采集观察已结束；未收到结束事件不代表推理已取消。",11f,muted))
        segments.filter {it.type !in setOf("gap","wait")}.maxByOrNull {it.ms}?.let {
            summary.addView(label("耗时最长的已测环节  ·  ${it.label}  ${format(it.ms)}",12f,purple,true))
        }
        gap(detail,10);detail.addView(label("处理时间线",18f,ink,true))
        detail.addView(label("只展示已观测区间；灰色表示转换、衔接或未细分时间。",11f,muted));gap(detail,12)
        detail.addView(Timeline(segments),LinearLayout.LayoutParams(-1,dp(22)))
        val legend=label("蓝 检测   紫 活体   绿 识别   橙 排队   灰 通信 / 衔接",10f,muted)
        gap(detail,8);detail.addView(legend);gap(detail,14)
        val list=card(detail)
        if(segments.isEmpty()) list.addView(label("等待更多事件",12f,muted))
        segments.forEach { segment ->
            val row=LinearLayout(activity).apply { gravity=Gravity.CENTER_VERTICAL }
            val text=column()
            text.addView(label("●  "+segment.label,14f,color(segment.type),true))
            text.addView(label(String.format(Locale.CHINA,"%.1f–%.1f ms",(segment.start-task.arrival)/1e6,(segment.end-task.arrival)/1e6),11f,muted))
            row.addView(text,LinearLayout.LayoutParams(0,-2,1f));row.addView(label(format(segment.ms),14f,color(segment.type),true))
            list.addView(row);gap(list,12)
        }
        val observation=card(detail)
        observation.addView(label("进程与线程",15f,ink,true))
        task.spans.filter { it.pid>0 }.forEach { span ->
            observation.addView(label("${stageName(span.stage)} · PID ${span.pid} / TID ${span.tid}",11f,muted))
        }
        observation.addView(label("帧任务结束不等于身份核验通过。整体核验结果请查看核验记录。",11f,muted))
        scroll.post { scroll.scrollTo(0,oldY) }
    }
    private inner class Timeline(private val segments: List<TaskTiming.Segment>): View(activity) {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val total=segments.sumOf { it.ms };var x=0f
            if(total<=0) return
            segments.forEach { s ->
                val w=(width*s.ms/total).toFloat();paint.color=color(s.type)
                canvas.drawRoundRect(RectF(x,0f,x+w,height.toFloat()),dp(3).toFloat(),dp(3).toFloat(),paint);x+=w
            }
        }
    }
}
