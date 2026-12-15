package com.faceoslab.app.ui

import android.os.Bundle
import com.faceoslab.app.perf.TaskArchive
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
    private val ui=LabSurface(activity)
    private var expanded=false
    private var shown:TaskMonitor.Task?=null
    private var origin="任务监控"
    private val received=label("0 帧",28f,Color.WHITE,true)
    private val count=label("",13f,Color.WHITE)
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
    private fun format(ms: Double)=String.format(Locale.CHINA,"%.1f ms",ms)
    private fun set(view: TextView,value: String) { if(view.text.toString()!=value) view.text=value }
    private fun ms(ns: Long)=format(ns.coerceAtLeast(0)/1e6)
    private fun color(type: String)=when(type) {
        "detect" -> blue;"live" -> purple;"recog" -> green;"wait" -> amber;else -> muted
    }
    init {
        with(ui) {
            overview.apply {
                setBackgroundColor(paper);pad(14,12)
                addView(col().apply {
                    background=wave(true);pad(17,14)
                    freezeButton=tab("暂停刷新") {
                        frozen=!frozen
                        frozenSnapshot=if(frozen)latest else null
                        freezeButton.text=if(frozen)"继续刷新" else "暂停刷新"
                        latest?.let { render(frozenSnapshot ?: it) }
                    }.apply {id=R.id.tasks_freeze}
                    bar("任务监控",{navigate("system")},freezeButton,true)
                    state=text("采集已停止",13,pale).apply {id=R.id.task_capture_state}
                    connection=text("",12,pale)
                    addView(state);gap(6);addView(received);gap(6);addView(count);gap(5);addView(connection)
                })
                policy=text("",12,purple,true)
                addView(row().apply {
                    pad(2,15);addView(text("实时流水线",16,ink,true),weight());addView(policy)
                })
                block {
                    TaskMonitor.stages.forEachIndexed { index,stage ->
                        if(index>0)line()
                        val process=text("",11,muted)
                        val active=text("空闲",14,color(stage),true)
                        val queue=text("",12,muted)
                        val last=text("",11,muted)
                        addView(row().apply {
                            pad(0,10)
                            addView(ImageView(activity).apply {
                                setImageResource(listOf(R.drawable.fol_ic_scan,R.drawable.fol_ic_shield,R.drawable.fol_ic_profile)[index])
                                setColorFilter(color(stage));background=rounded(paper,22);pad(9,9)
                            },dp(38),dp(38))
                            addView(col().apply {
                                pad(9,0);addView(text(stageName(stage),15,ink,true));gap(5);addView(process)
                            },weight())
                            addView(col().apply {
                                gravity=Gravity.END;active.gravity=Gravity.END;queue.gravity=Gravity.END;addView(active,-1,-2);gap(5);addView(queue,-1,-2)
                            },weight())
                        })
                        stageWords[stage]=listOf(process,active,queue,last)
                    }
                }
                startButton=action("开始核验",true){start()}.apply {id=R.id.tasks_start}
                stopButton=action("停止核验"){stop()}.apply {id=R.id.tasks_stop;visibility=View.GONE}
                addView(startButton);addView(stopButton)
                val stats=col().apply {
                    visibility=View.GONE
                    performance=note("");totals=note("")
                    stageWords.values.forEach {addView(it[3])}
                    note("单帧结束不等于核验通过。暂停刷新只冻结显示，采集仍可继续。")
                }
                addView(row().apply {
                    pad(0,9);addView(text("最近任务",16,ink,true),weight())
                    addView(tab("本轮统计  ›"){stats.visibility=if(stats.visibility==View.GONE)View.VISIBLE else View.GONE})
                })
                addView(stats)
                recent=col().apply {id=R.id.task_recent_list;background=rounded(white);pad(14,8)}
                addView(recent)
            }
        }
        renderDetail(null)
    }
    fun refresh(snapshot: TaskMonitor.Snapshot,config: LabConfig,capturing: Boolean,service: String,readings:String) {
        if(!frozen)set(performance,readings)
        latest=snapshot;dual=config.dual
        set(state,if(frozen) "显示已暂停 · 核验状态见下方" else if(capturing) "● 核验采集中" else "采集已停止")
        set(connection,"${if(config.dual) "双进程" else "单进程"} · $service · "+if(capturing) "相机运行中" else "相机已关闭")
        startButton.isEnabled=!capturing;stopButton.isEnabled=capturing
        startButton.visibility=if(capturing)View.GONE else View.VISIBLE;stopButton.visibility=if(capturing)View.VISIBLE else View.GONE
        set(policy,"先进先出  ·  容量 ${config.capacity}")
        if(!frozen) viewNow=Events.now()
        render(frozenSnapshot ?: snapshot)
    }
    private fun stageName(stage: String)=when(stage) { "detect" -> "人脸检测";"live" -> "活体检测";else -> "身份识别" }
    private fun process(stage: String)=if(stage=="detect" || !dual) "主进程" else "AI 进程"
    private fun render(snapshot: TaskMonitor.Snapshot) {
        if(rendered==snapshot && renderedDual==dual) return
        rendered=snapshot;renderedDual=dual
        received.text="${snapshot.received} 帧"
        count.text="本轮已接收   ·   ${snapshot.running} 执行中   /   ${snapshot.waiting} 等待   /   ${snapshot.completed} 结束"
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
            val row=ui.row().apply {ui.run {pad(0,13)}}
            recent.addView(row)
            row.addView(label("第 ${task.key.seq} 帧    ",14f,ink,true))
            val status=task.label+(if(task.observed && task.running>0 && task.outcome!=null) " · 仍有执行任务" else "")
            row.addView(label(status,12f,if(task.outcome=="请求已过期")amber else purple),ui.weight())
            row.addView(label(format(task.elapsedMs)+"    ›",12f,muted))
            row.contentDescription="查看任务 ${task.session} ${task.key.seq}"
            row.isClickable=true;row.isFocusable=true
            row.setOnClickListener { expanded=false;origin="任务监控";archived=null;selected=task.key;renderDetail(task);navigate("task_detail") }
        }
        if(archived==null)selected?.let { key ->
            val update=snapshot.tasks.find {it.key==key}
            if(update!=shown)renderDetail(update)
        }
    }
    fun save(out:Bundle) {
        shown?.let {out.putString("task_snapshot",TaskArchive.encode(it).toString())}
        out.putBoolean("task_expanded",expanded)
    }
    fun restore(saved:Bundle?,parent:String) {
        val encoded=saved?.getString("task_snapshot") ?: return
        val task=runCatching {TaskArchive.decode(org.json.JSONObject(encoded))}.getOrNull() ?: return
        expanded=saved.getBoolean("task_expanded")
        origin=when(parent) {"experiments"->"前摄实验";"records"->"核验记录";else->"任务监控"}
        archived=task;renderDetail(task)
    }
    fun showArchived(task: TaskMonitor.Task,from:String="核验记录") { origin=from;expanded=false;selected=null;archived=task;renderDetail(task);navigate("task_detail") }
    private fun renderDetail(task: TaskMonitor.Task?) {
        val scroll=activity.findViewById<ScrollView>(R.id.taskDetailPage);val oldY=if(shown?.key==task?.key)scroll.scrollY else 0
        shown=task
        detail.removeAllViews()
        with(ui) {
            detail.setBackgroundColor(paper);detail.pad(15,14)
            detail.bar("单帧时间线",{navigate("tasks")},chip(task?.let {"第 ${it.key.seq} 帧"} ?: ""))
            if(task==null) {
                detail.note("请选择最近任务，较早样本可能已移出监控缓冲。");return
            }
            detail.block {
                note(if(task.ended==null)"采集回调至最近观测，尚未结束" else if(task.uiAt!=null)"采集回调至界面更新" else "采集回调至任务结束")
                addView(row().apply {
                    addView(text(format(task.elapsedMs),26,ink,true),weight())
                    addView(chip(task.label).apply {maxWidth=host.resources.displayMetrics.widthPixels/3})
                })
                note("单帧结果，整轮是否通过请查看核验记录。")
                if(!task.observed && task.ended==null)note("观察已停止，无法确认任务是否结束。")
            }
            val segments=TaskTiming.segments(task)
            val costs=segments.groupBy {if(it.type in listOf("ipc","ui"))"gap" else it.type}.mapValues {it.value.sumOf {s->s.ms}}
            val names=linkedMapOf("wait" to "排队","detect" to "人脸检测","live" to "活体检测","recog" to "身份识别","gap" to "通信与衔接")
            detail.pair("耗时分布","已测排队 "+format(costs["wait"] ?: 0.0))
            detail.block {
                if(segments.isEmpty())note("等待更多事件") else {
                    addView(Timeline(segments),-1,dp(22));gap()
                    names.forEach { (type,title) ->
                        val value=costs[type] ?: 0.0
                        pair("●   "+title,if(type in costs)format(value) else "—",color(type))
                        meter(value/costs.values.sum(),color(type))
                    }
                    costs.filterKeys {it!="gap" && it!="wait"}.maxByOrNull {it.value}?.let {
                        gap();note("最长处理环节   ·   ${names[it.key]}   ${format(it.value)}",purple)
                    }
                }
            }
            detail.block {
                val trigger=pair("进程与线程",if(expanded)"收起  ⌃" else "展开  ›")
                val events=col().apply {
                    visibility=if(expanded)View.VISIBLE else View.GONE
                    task.spans.filter {it.pid>0}.forEach {note("${stageName(it.stage)} · PID ${it.pid} / TID ${it.tid}")}
                    segments.forEach { s ->
                        note(String.format(Locale.CHINA,"%.1f–%.1f ms    %s",(s.start-task.arrival)/1e6,(s.end-task.arrival)/1e6,s.label),color(s.type))
                    }
                }
                addView(events)
                trigger.setOnClickListener {
                    expanded=!expanded;events.visibility=if(expanded)View.VISIBLE else View.GONE
                    (trigger.getChildAt(1) as TextView).text=if(expanded)"收起  ⌃" else "展开  ›"
                }
            }
            detail.note("采集会话 ${task.session}  /  "+if(frozen && archived==null)"冻结快照" else "实际采集帧")
            detail.addView(action("返回$origin"){navigate("tasks")})
        }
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
