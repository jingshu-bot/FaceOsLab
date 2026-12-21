package com.faceoslab.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import com.faceoslab.app.LabConfig
import com.faceoslab.app.R
import com.faceoslab.app.experiment.Course
import org.json.JSONObject
import java.util.Locale

/** Layout and result presentation only. All values come from the selected files or stored runs. */
class ExperimentWorkbenchView(private val activity: ComponentActivity) {
    private val ink=Color.rgb(48,40,63);private val muted=Color.rgb(113,105,135)
    private val purple=Color.rgb(112,67,189);private val blue=Color.rgb(75,165,218)
    private val green=Color.rgb(50,158,131);private val amber=Color.rgb(184,130,50)
    private val line=Color.rgb(234,228,242);private val light=Color.rgb(241,235,250)
    private val box=activity.findViewById<LinearLayout>(R.id.experiments_content)
    private val scroll=activity.findViewById<ScrollView>(R.id.experimentsPage)
    private var home=LinearLayout(activity)
    private lateinit var datasetTitle: TextView
    private lateinit var datasetCount: TextView
    private lateinit var datasetState: TextView
    private lateinit var datasetAction: Button
    private lateinit var modeIdentity: Button
    private lateinit var modeCompare: Button
    private lateinit var variableValue: TextView
    private lateinit var planValue: TextView
    private lateinit var variableRow: LinearLayout
    private lateinit var estimate: TextView
    private lateinit var runButton: Button
    private lateinit var progressCard: LinearLayout
    private lateinit var progressTitle: TextView
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var status: TextView
    private lateinit var threshold:TextView
    private val kit=LabSurface(activity)
    private var historyMode=0
    private val repeatButtons=mutableListOf<Button>()
    var onBack: ()->Unit = {}
    var onPick: ()->Unit = {}
    var onHelp: ()->Unit = {}
    var onHistory: ()->Unit = {}
    var onMode: (Boolean)->Unit = {}
    var onVariable: ()->Unit = {}
    var onConfig: ()->Unit = {}
    var onRepeat: (Int)->Unit = {}
    var onRun: ()->Unit = {}
    var onCancel: ()->Unit = {}
    var onExport: ()->Unit = {}
    var onPdf: (List<JSONObject>)->Unit = {}
    var onResult: (JSONObject)->Unit = {}
    var onRows: (List<JSONObject>)->Unit = {}
    var onRunDetails: (List<JSONObject>)->Unit = {}
    var onCompareDataset: (JSONObject)->Unit = {}
    private var lockControls=false
    var screen="home";private set
    private fun dp(v: Int)=(v*activity.resources.displayMetrics.density).toInt()
    private fun label(value: String,size: Float=13f,color: Int=ink,bold: Boolean=false)=TextView(activity).apply {
        text=value;textSize=size;setTextColor(color);if(bold)setTypeface(typeface,Typeface.BOLD)
    }
    private fun background(color: Int=Color.WHITE,radius: Int=20,stroke: Int=line)=GradientDrawable().apply {
        setColor(color);cornerRadius=dp(radius).toFloat();if(stroke!=Color.TRANSPARENT)setStroke(dp(1),stroke)
    }
    private fun column()=LinearLayout(activity).apply {orientation=LinearLayout.VERTICAL}
    private fun row()=LinearLayout(activity).apply {gravity=Gravity.CENTER_VERTICAL;orientation=LinearLayout.HORIZONTAL}
    private fun gap(parent: LinearLayout,v: Int=12) {parent.addView(Space(activity),LinearLayout.LayoutParams(1,dp(v)))}
    private fun card(parent: LinearLayout,color: Int=Color.WHITE,stroke: Int=line): LinearLayout=column().apply {
        background=background(color,20,stroke);setPadding(dp(16),dp(16),dp(16),dp(16))
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(12)})
    }
    private fun chip(value: String,color: Int=purple,bg: Int=light)=label(value,10f,color).apply {
        background=background(bg,12,Color.TRANSPARENT);setPadding(dp(9),dp(5),dp(9),dp(5))
    }
    private fun button(value: String,primary: Boolean=false,idValue: Int=0,action: ()->Unit)=Button(activity,null,0,
        if(primary) R.style.GlassButton else R.style.GlassSecondaryButton).apply {
        text=value;isAllCaps=false;minWidth=0;minimumWidth=0;minHeight=dp(44);minimumHeight=dp(44)
        textSize=13f;setPadding(dp(10),dp(8),dp(10),dp(8))
        background=background(if(primary) purple else Color.WHITE,16,if(primary) Color.TRANSPARENT else line)
        setTextColor(if(primary) Color.WHITE else purple)
        if(idValue!=0)id=idValue
        setOnClickListener {action()}
    }
    private fun header(parent: LinearLayout,title: String,right: String?=null,rightAction: ()->Unit = {}) {
        val r=row()
        r.addView(button("‹") {onBack()}.apply {contentDescription="返回";textSize=25f;setPadding(0,0,0,0);background=null},LinearLayout.LayoutParams(dp(40),dp(44)))
        r.addView(label(title,21f,ink,true).apply {setPadding(dp(8),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
        if(right!=null)r.addView(button(right, idValue=R.id.experiment_history) {rightAction()}.apply {textSize=11f})
        parent.addView(r);gap(parent,12)
    }
    private fun section(parent: LinearLayout,title: String,right: String?=null,click: ()->Unit = {}) {
        val r=row();r.addView(label(title,16f,ink,true),LinearLayout.LayoutParams(0,-2,1f))
        if(right!=null)r.addView(button(right) {click()}.apply {textSize=11f})
        parent.addView(r);gap(parent,8)
    }
    private fun divider(parent: LinearLayout) {parent.addView(View(activity).apply {setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)).apply {topMargin=dp(9);bottomMargin=dp(9)})}
    private fun setting(parent: LinearLayout,title: String,idValue: Int=0,click: ()->Unit): Pair<LinearLayout,TextView> {
        val r=row().apply {minimumHeight=dp(42);setOnClickListener {if(!lockControls)click()};isClickable=true;isFocusable=true
            contentDescription=title;if(idValue!=0)id=idValue}
        r.addView(label(title,12f,muted),LinearLayout.LayoutParams(0,-2,1f))
        val value=label("",13f,ink,true).apply {gravity=Gravity.END;setPadding(dp(10),0,dp(10),0)}
        r.addView(value,LinearLayout.LayoutParams(0,-2,1.5f));r.addView(label("›",19f,muted))
        parent.addView(r);return r to value
    }
    init {
        scroll.background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xffefeafd.toInt(),0xfff7f6fc.toInt()))
        box.setPadding(dp(4),dp(4),dp(4),dp(12))
        home=column()
        header(home,"离线图片评测","历史实验") {onHistory()}
        val dataset=card(home,Color.WHITE,Color.TRANSPARENT)
        dataset.addView(chip("当前数据集"));gap(dataset,12)
        datasetTitle=label("选择一组测试图片",21f,ink,true);dataset.addView(datasetTitle)
        datasetCount=label("独立录入与测试 · 支持公开授权图片",12f,muted);gap(dataset,8);dataset.addView(datasetCount)
        val footer=row();datasetState=chip("尚未选择",muted,Color.rgb(246,243,252));footer.addView(datasetState,LinearLayout.LayoutParams(0,-2,1f))
        datasetAction=button("选择文件夹 ›",idValue=R.id.experiment_pick) {onPick()}.apply {textSize=11f;background=background(Color.TRANSPARENT,12,Color.TRANSPARENT)}
        footer.addView(datasetAction);gap(dataset,8);dataset.addView(footer)
        val info=row();info.addView(label("仅评测身份匹配，独立于相机活体核验。",10f,muted),LinearLayout.LayoutParams(0,-2,1f))
        info.addView(button("目录说明",idValue=R.id.experiment_help) {onHelp()}.apply {textSize=10f})
        home.addView(info);gap(home,14)
        section(home,"设置实验")
        val tabs=row().apply {background=background(Color.rgb(236,232,244),14,Color.TRANSPARENT);setPadding(dp(3),dp(3),dp(3),dp(3))}
        modeIdentity=button("身份评测",idValue=R.id.experiment_identity) {if(!lockControls)onMode(false)}
        modeCompare=button("系统对照",idValue=R.id.experiment_compare) {if(!lockControls)onMode(true)}
        tabs.addView(modeIdentity,LinearLayout.LayoutParams(0,-2,1f));tabs.addView(modeCompare,LinearLayout.LayoutParams(0,-2,1f));home.addView(tabs);gap(home)
        val config=card(home)
        setting(config,"对照变量",R.id.experiment_variable) {onVariable()}.let {variableRow=it.first;variableValue=it.second}
        divider(config)
        planValue=setting(config,"比较方案") {onConfig()}.second
        divider(config)
        threshold=label("",14f,purple,true);config.addView(threshold);divider(config)
        val repeat=row();repeat.addView(label("每组重复",12f,muted),LinearLayout.LayoutParams(0,-2,1f))
        for(n in 1..3) {
            val b=button(n.toString(),idValue=when(n) {1 -> R.id.experiment_repeat_1;2 -> R.id.experiment_repeat_2;else -> R.id.experiment_repeat_3}) {
                if(!lockControls)onRepeat(n)
            }
            repeatButtons.add(b);repeat.addView(b,LinearLayout.LayoutParams(dp(42),dp(44)).apply {marginStart=dp(6)})
        }
        config.addView(repeat);gap(config,10);config.addView(label("对照时统一数据与阈值，每轮独立统计。",10f,muted))
        runButton=button("开始对照实验 →",true,R.id.experiment_run) {onRun()};home.addView(runButton,LinearLayout.LayoutParams(-1,-2))
        estimate=label("",11f,muted).apply {gravity=Gravity.CENTER;setPadding(0,dp(9),0,dp(9))};home.addView(estimate)
        status=label("",13f,muted).apply {id=R.id.experiment_status};home.addView(status);gap(home,10)
        showHome()
    }
    fun courseList(groups:Map<Course,JSONObject>,choose:(Course)->Unit,report:()->Unit) {
        screen="course";box.removeAllViews();scroll.scrollTo(0,0)
        header(box,"前摄实验","采集指南") {
            android.app.AlertDialog.Builder(activity).setTitle("采集指南")
                .setMessage("固定设备、光照和距离，保持单人正脸。每轮预热至少 5 秒。可选快速演示或重复测试。单帧 I/O 需要一次完整的身份匹配。\n\n快速演示只供预览。各配置均完成三轮有效采集后计入进度。实验不生成核验记录。")
                .setPositiveButton("知道了",null).show()
        }
        box.addView(label("◎   单人正脸入镜，固定手机、距离和光照",13f,muted).apply {
            background=background(Color.WHITE,15,Color.TRANSPARENT);setPadding(dp(16),dp(13),dp(12),dp(13))
        },-1,-2)
        gap(box,14)
        val complete=Course.entries.filter {it.valid(Course.runs(groups[it]))}
        val first=Course.entries.firstOrNull {it !in complete}
        val summary=card(box)
        summary.background=RecordViews(activity).courseBanner()
        summary.clipToOutline=true
        summary.addView(label("课程实验进度",15f,Color.WHITE,true))
        gap(summary,9);summary.addView(label("${complete.size} / ${Course.entries.size}  组已完成",23f,Color.WHITE,true))
        gap(summary,16)
        val bar=row()
        Course.entries.forEach {c->
            bar.addView(View(activity).apply {
                background=background(if(c in complete) Color.WHITE else 0x59ffffff,4,Color.TRANSPARENT)
            },LinearLayout.LayoutParams(0,dp(6),1f).apply {marginEnd=dp(5)})
        }
        summary.addView(bar);gap(summary,4)
        gap(box,10)
        box.addView(button("帧调度对照实验  ·  三组策略  ›",true) {
            activity.startActivity(android.content.Intent(activity,SchedulingActivity::class.java))
        },-1,-2)
        gap(box,7)
        box.addView(button("多人识别与双尺度活体实验  ›") {
            activity.startActivity(android.content.Intent(activity,GroupStudyActivity::class.java))
        },-1,-2)
        gap(box,6);section(box,"六组前摄实验")
        val list=card(box,Color.WHITE,Color.TRANSPARENT)
        list.setPadding(dp(7),dp(5),dp(7),dp(5))
        Course.entries.forEachIndexed {i,c->
            val runs=Course.runs(groups[c])
            val done=c in complete
            val next=c==first
            val line=row().apply {
                minimumHeight=dp(61);setPadding(dp(9),dp(6),dp(9),dp(6));isFocusable=true
                if(next)background=background(light,14,Color.TRANSPARENT)
                setOnClickListener {choose(c)}
            }
            line.addView(label(if(done)"✓" else (i+1).toString(),13f,if(done)green else if(next)Color.WHITE else muted,true).apply {
                gravity=Gravity.CENTER
                background=background(if(done)0xffdff5ec.toInt() else if(next)purple else 0xfff2f0f8.toInt(),16,Color.TRANSPARENT)
            },dp(26),dp(26))
            val info=column().apply {setPadding(dp(12),0,dp(4),0)}
            info.addView(label(c.title,15f,if(next)purple else ink,true))
            info.addView(label(c.labels.joinToString(" 与 "),12f,muted))
            line.addView(info,LinearLayout.LayoutParams(0,-2,1f))
            val action=when {done->"查看结果  ›";runs.isNotEmpty()->"待补测  ›";next->"准备采集";else->"待采集  ›"}
            line.addView(label(action,12f,if(done)green else if(next)Color.WHITE else muted,true).apply {
                if(next) {background=background(purple,17,Color.TRANSPARENT);setPadding(dp(12),dp(8),dp(12),dp(8))}
            })
            list.addView(line)
            if(i<Course.entries.lastIndex)list.addView(View(activity).apply {setBackgroundColor(this@ExperimentWorkbenchView.line)},
                LinearLayout.LayoutParams(-1,dp(1)).apply {marginStart=dp(45);marginEnd=dp(9)})
        }
        box.addView(button("导出综合实验 PDF",true) {report()},LinearLayout.LayoutParams(-1,-2))
        gap(box,10);box.addView(label("优先保留三轮有效结果 · 实验不计入核验记录",12f,muted).apply {gravity=Gravity.CENTER},-1,-2)
    }
    var quick=true
    fun courseDetail(course:Course,group:JSONObject?,run:(Int,Int)->Unit,trace:(JSONObject)->Unit,prepare:Boolean=false) {
        box.removeAllViews();scroll.scrollTo(0,0)
        val runs=Course.runs(group)
        if(prepare || runs.isEmpty()) {
            screen="trial"
            with(kit) {
                box.block(purple) {
                    background=wave(true)
                    bar(course.title,onBack,chip("第 ${course.ordinal+1} 组"),true)
                    addView(text(course.labels.joinToString("   /   "),21,white,true))
                    note(when(course) {
                        Course.LIMIT -> "关闭采样间隔，观察队列积压与丢弃。"
                        Course.MODEL -> "对比活体耗时，准确率需另外复核。"
                        Course.IO -> "需完成身份匹配，才能查看单帧时间线。"
                        else -> "依次运行各配置，结束后恢复日常设置。"
                    },pale)
                }
                box.addView(heading("采集前准备",""));box.gap()
                box.block {
                    note("◆    固定手机、光照和距离",ink);line()
                    note("◆    只保留一人，正脸对准镜头",ink);line()
                    note("◆    每轮预热至少 5 秒",ink)
                }
                box.addView(heading("选择采集方式",""));box.gap()
                val choices=col()
                box.addView(choices)
                fun render():Unit=with(choices) {
                    removeAllViews()
                    listOf("快速演示" to "每个配置 10 秒，运行 1 轮，不计进度","重复测试" to "每个配置 30 秒，运行 3 轮").forEachIndexed {i,(s,h)->
                        val active=(i==0)==quick
                        block(if(active)pale else white) {
                            if(active)background=rounded(pale,18).apply {setStroke(dp(1),purple)}
                            pair(s,if(active)"●" else "○");note(h)
                            setOnClickListener {quick=i==0;render()}
                        }
                    }
                }
                render()
                if(runs.isNotEmpty())box.block {
                    pair("上次结果",group!!.optLong("time").stamp("MM-dd HH:mm")+"   ›")
                    setOnClickListener {courseDetail(course,group,run,trace)}
                }
                box.note("开始后将停止普通核验，实验不生成核验记录。")
                box.addView(action("开始前摄采集",true){if(quick)run(1,10) else run(3,30)})
            }
            return
        }
        screen="courseResult"
        with(kit) {
            box.bar(course.title+"结果",onBack,tab("重新采集"){courseDetail(course,group,run,trace,true)})
            val metric=when(course) {
                Course.MODEL->"活体 ms";Course.IPC->"请求投递 ms";Course.LIMIT->"容量丢弃 %"
                Course.IO->"界面延迟 ms";else->"检测 FPS"
            }
            val values=course.comparison(runs).first {it.first()==metric}.drop(1)
            val max=values.mapNotNull {it.toDoubleOrNull()}.maxOrNull()?.coerceAtLeast(.01) ?: 1.0
            box.block {
                pair(metric,if(course.valid(runs))"本组实测" else "待补测")
                values.forEachIndexed {i,v->
                    pair(course.labels[i],v);meter((v.toDoubleOrNull() ?: 0.0)/max,if(i==0)blue else purple)
                }
                gap()
            }
        }
        val card=card(box)
        card.addView(label(course.summary(runs),15f,purple,true))
        gap(card,6);card.addView(label(com.faceoslab.app.report.ReportWriter.date(group!!.getLong("time"))+"  ·  ${runs.size} 轮",11f,muted))
        runs.lastOrNull {it.has("task")}?.let {r->
            gap(card,8);card.addView(button("查看单帧时间线 ›"){trace(r.getJSONObject("task"))},LinearLayout.LayoutParams(-1,-2))
        }
        course.comparison(runs).forEachIndexed {i,values->
            divider(card)
            val row=row()
            values.forEachIndexed {j,v->row.addView(label(v,12f,if(j==0)ink else purple,i==0).apply {
                gravity=if(j==0)Gravity.START else Gravity.END
            },LinearLayout.LayoutParams(0,-2,if(j==0)1.6f else 1f))}
            card.addView(row)
        }
        box.addView(label("完整分析统计更新界面的身份帧。CPU 以单核为 100%。横线表示无样本。",11f,muted))
        gap(box,8)
        with(kit) {
            box.block {
                pair("各轮明细","${runs.size} 轮")
                runs.forEachIndexed {i,r->
                    line();pair("第 ${i+1} 轮",course.labels[r.getInt("variant")])
                    note("检测 ${r.getInt("detected")} 帧   ·   完整分析 ${r.getInt("full")} 帧   ·   丢弃 ${r.optInt("drop")} 帧")
                }
            }
            box.addView(action("返回上一页",true){onBack()})
        }
    }

    inner class Capture(private val seconds:Int) {
        val hint=label("",14f,purple,true).apply {gravity=Gravity.CENTER}
        val round=label("",20f,Color.WHITE,true)
        val stage=label("",13f,Color.WHITE)
        val stats=label("",15f,ink,true).apply {gravity=Gravity.CENTER}
        val clock=label("",28f,purple,true).apply {gravity=Gravity.CENTER}
        private var remain=0f
        val ring=object:View(activity) {
            val brush=android.graphics.Paint(1).apply {strokeWidth=dp(4).toFloat()}
            override fun onDraw(canvas:android.graphics.Canvas) {
                repeat(72) {i->
                    brush.color=if(i<72*remain)purple else light
                    canvas.drawLine(width/2f,dp(8).toFloat(),width/2f,dp(19).toFloat(),brush)
                    canvas.rotate(5f,width/2f,height/2f)
                }
            }
        }
        fun begin(i:Int,total:Int,name:String) {
            round.text="第 $i / $total 轮    ·    $name";hint.text="请保持单人正脸"
            update(null,0,0.0,0)
        }
        fun update(left:Int?,detected:Int,fps:Double?,full:Int) {
            remain=(left ?: 0).toFloat()/seconds;ring.invalidate()
            stage.text=if(left==null)"预热中   ·   不计入正式采集" else "正式采集   ·   本轮 $seconds 秒"
            clock.text=if(left==null)"预热中" else "$left 秒"
            stats.text=if(left==null)"等待相机与模型就绪" else if(fps==null)"等待采样" else "%.1f FPS    ·    检测 %d 帧    ·    完整 %d 帧".format(fps,detected,full)
        }
    }
    fun courseProgress(title:String,seconds:Int,cancel:()->Unit):Capture {
        screen="sampling";box.removeAllViews();scroll.scrollTo(0,0)
        val data=Capture(seconds)
        with(kit) {
            box.block(purple) {
                background=wave(true);bar("前摄采集中",cancel,chip(title),true)
                addView(data.round);gap();addView(data.stage);gap()
            }
            box.block {
                addView(FrameLayout(activity).apply {
                    addView(data.ring,FrameLayout.LayoutParams(dp(198),dp(198),Gravity.CENTER))
                    addView(data.clock,-1,-1)
                },-1,dp(208))
                addView(data.hint,-1,dp(56))
            }
            box.addView(heading("本轮观测",""));box.gap()
            box.block {addView(data.stats,-1,dp(65))}
            box.note("停止后不保存未完成组的汇总结果。")
            box.addView(action("停止本组采集",danger=true,click=cancel))
        }
        return data
    }
    fun showHome() {screen="home";box.removeAllViews();(home.parent as? android.view.ViewGroup)?.removeView(home);box.addView(home);scroll.scrollTo(0,0)}
    fun updateDataset(data: JSONObject?) {
        val rows=data?.optJSONArray("rows")
        if(rows==null) {datasetTitle.text="选择一组测试图片";datasetCount.text="独立录入与测试 · 支持公开授权图片";datasetState.text="尚未选择";datasetAction.text="选择文件夹 ›";return}
        val list=(0 until rows.length()).map {rows.getJSONObject(it)}
        val people=list.filter {it.optString("role")=="enroll" && it.optString("identity")!="_unknown"}.map {it.optString("identity")}.distinct().size
        datasetTitle.text=data.optString("title").substringAfterLast('/').substringAfterLast(':').ifBlank {"已选数据集"}
        val enroll=list.count {it.optString("role")=="enroll"};val test=list.count {it.optString("role")=="test"}
        datasetCount.text="$people 位录入人员 · ${rows.length()} 张图片\n录入 $enroll 张   测试 $test 张"
        datasetState.text="分组已读取 · 运行前检查重复";datasetAction.text="更换 ›"
    }
    fun updateSetup(compare: Boolean,variable: String,plan: String,repeats: Int,locked: Boolean,match:Float) {
        threshold.text="身份阈值     %.2f".format(match)
        lockControls=locked
        fun tab(b: Button,selected: Boolean) {b.background=background(if(selected) Color.WHITE else Color.TRANSPARENT,12,Color.TRANSPARENT);b.setTextColor(if(selected) purple else muted);b.isEnabled=!locked}
        tab(modeIdentity,!compare);tab(modeCompare,compare)
        variableRow.visibility=if(compare) View.VISIBLE else View.GONE
        variableValue.text=variable;planValue.text=plan
        repeatButtons.forEachIndexed {i,b -> b.background=background(if(i+1==repeats) purple else light,12,Color.TRANSPARENT)
            b.setTextColor(if(i+1==repeats) Color.WHITE else muted);b.isEnabled=!locked}
        runButton.text=if(compare) "开始对照实验 →" else "开始身份评测 →"
        runButton.isEnabled=!locked;runButton.alpha=if(locked) .45f else 1f
        datasetAction.isEnabled=!locked
        estimate.text="共 ${repeats*(if(compare)2 else 1)} 轮 · 完成后自动保存结果"
    }
    private var rounds=emptyList<String>()
    private lateinit var progressValue:TextView
    private lateinit var progressGroup:LinearLayout
    fun beginBatch(labels:List<String>)=with(kit) {
        screen="batch";box.removeAllViews();scroll.scrollTo(0,0)
        rounds=labels
        progressCard=box.block(purple) {
            id=R.id.experiment_progress_card;background=wave(true)
            bar("离线评测中",onBack,chip(if(labels.distinct().size>1)"系统对照" else "身份评测"),true)
            progressTitle=text("",21,white,true);addView(progressTitle);note(datasetTitle.text.toString(),pale)
        }
        box.block {
            progressValue=text("",20,purple,true);addView(progressValue)
            progressBar=ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal).apply {
                max=1000;progressTintList=android.content.res.ColorStateList.valueOf(purple)
            }
            gap();addView(progressBar,-1,dp(12));progressText=note("")
        }
        box.addView(heading("各轮进度",""));box.gap()
        progressGroup=col();box.addView(progressGroup)
        box.note("取消后保留已完成的轮次。")
        box.addView(action("取消本组评测",danger=true){onCancel()}.apply {id=R.id.experiment_cancel})
    }
    private var displayedRound=0
    fun updateProgress(running:Boolean,title:String,detail:String,progress:Int=-1,index:Int=0) {
        if(!running) {
            if(screen=="batch")showHome()
            status.text=detail;displayedRound=0;return
        }
        val amount=if(progress<0)1000*(index-1)/rounds.size else progress
        progressTitle.text=title.substringBefore(" · ")
        progressValue.text="总进度    ${amount/10}%"
        progressText.text=title.substringAfter(" · ")+"\n"+detail
        progressBar.progress=amount
        if(index!=displayedRound)with(kit) {
            displayedRound=index;progressGroup.removeAllViews()
            rounds.withIndex().groupBy {it.value}.forEach { (name,items) ->
                progressGroup.block {
                    pair(name,"已完成 ${items.count {it.index+1<index}} 轮")
                    addView(row().apply {
                        items.forEach {item ->
                            val n=item.index+1
                            addView(text(when {n<index->"✓ 第 $n 轮";n==index->"第 $n 轮 · 进行中";else->"第 $n 轮"},
                                12,if(n<index)green else if(n==index)purple else muted,true).apply {
                                gravity=Gravity.CENTER;pad(0,10);background=rounded(if(n==index)pale else paper,12)
                            },weight())
                        }
                    })
                }
            }
        }
    }
    private fun groupKey(r: JSONObject)=r.optString("group").ifBlank {r.optString("id")}
    fun groupTitle(saved:List<JSONObject>,reference:JSONObject)=title(saved.filter {groupKey(it)==groupKey(reference)})
    private fun title(runs: List<JSONObject>): String {
        if(runs.map {it.optString("mode")}.distinct().size>1)return "单进程 / 双进程对照"
        if(runs.map {it.optInt("detection_threads")}.distinct().size>1)return "检测线程对照"
        if(runs.map {it.optInt("capacity")}.distinct().size>1)return "队列容量对照"
        return "身份评测 · "+runs.first().optString("mode").replace("服务","").replace("同进程","单进程")
    }
    private fun historyCard(parent: LinearLayout,runs: List<JSONObject>) {
        val ref=runs.first();val c=card(parent)
        c.addView(label(title(runs),14f,ink,true))
        gap(c,5);c.addView(label(ref.optLong("time").stamp("HH:mm")+" · "+ref.optString("title").substringAfterLast('/'),10f,muted))
        gap(c,10)
        val completed=runs.sumOf {it.optInt("completed")};val inputs=runs.sumOf {it.optInt("input")}
        c.addView(chip("已保存 ${runs.size} 轮 · 完成 $completed/$inputs    查看结果 ›",green,Color.rgb(232,245,239)))
        c.isClickable=true;c.isFocusable=true;c.contentDescription="查看实验组 "+groupKey(ref);c.setOnClickListener {onResult(ref)}
    }
    fun showHistory(saved: List<JSONObject>,groups:Map<Course,JSONObject>,choose:(Course)->Unit) {
        screen="history";box.removeAllViews();scroll.scrollTo(0,0)
        with(kit) {
            box.bar("历史实验",onBack,tab("导出 CSV"){onExport()}.apply {id=R.id.experiment_export;isEnabled=saved.isNotEmpty()})
            val list=col()
            fun render() {
                list.removeAllViews()
                val cards=mutableListOf<Pair<Long,()->Unit>>()
                if(historyMode!=1)saved.groupBy {groupKey(it)}.values.forEach {runs->
                    cards.add(runs.first().optLong("time") to {historyCard(list,runs)})
                }
                if(historyMode!=2)groups.forEach { (course,data) ->
                    val time=data.optLong("time")
                    val runs=Course.runs(data)
                    cards.add(time to {
                        list.block {
                            pair(course.title,if(course.valid(runs))"前摄实验   ›" else "待补测   ›")
                            note(time.stamp("HH:mm")+"   ·   "+course.summary(runs))
                            setOnClickListener {choose(course)}
                        }
                        Unit
                    })
                }
                if(cards.isEmpty())list.note("暂无此类实验结果")
                cards.sortedByDescending {it.first}.groupBy {dayLabel(it.first)}.forEach { (date,batch) ->
                    list.addView(heading(date,"${batch.size} 组"));list.gap()
                    batch.forEach {it.second()}
                }
                list.note("前摄每组优先保留三轮有效结果。CSV 包含全部离线评测轮次。")
            }
            box.addView(tabs(listOf("全部","前摄实验","离线评测"),historyMode){historyMode=it;render()})
            box.addView(list);render()
        }
    }
    private fun value(runs: List<JSONObject>,key: String): String {
        val values=runs.filter {it.has(key) && !it.isNull(key) && it.optDouble(key).isFinite()}.map {it.getDouble(key)}
        return if(values.isEmpty()) "—" else String.format(Locale.CHINA,"%.1f",values.average())
    }
    private fun variantLabel(r: JSONObject,all: List<JSONObject>)=when {
        all.map {it.optString("mode")}.distinct().size>1 -> r.optString("mode").replace("服务","").replace("同进程","单进程")
        all.map {it.optInt("detection_threads")}.distinct().size>1 -> "${r.optInt("detection_threads")} 检测线程"
        all.map {it.optInt("capacity")}.distinct().size>1 -> "容量 ${r.optInt("capacity") }"
        else -> r.optString("mode").replace("服务","").replace("同进程","单进程")
    }
    fun showResults(runs: List<JSONObject>,reference: JSONObject) {
        screen="result";box.removeAllViews();with(kit){box.bar("对照结果",onBack,tab("导出 PDF"){onPdf(runs)}.apply {id=R.id.experiment_pdf})}
        box.addView(label("${title(runs)} · 已保存 ${runs.size} 轮",12f,muted));gap(box,14)
        val variants=runs.groupBy {it.optString("config")}.values.toList()
        with(kit) {
            box.block {
                pair("轮均处理耗时","单位 ms")
                val max=variants.mapNotNull {value(it,"mean_ms").toDoubleOrNull()}.maxOrNull()?.coerceAtLeast(.1) ?: 1.0
                variants.forEachIndexed {i,items ->
                    val avg=value(items,"mean_ms")
                    pair(variantLabel(items.first(),runs)+"  ·  ${items.size} 轮",avg)
                    meter((avg.toDoubleOrNull() ?: 0.0)/max,if(i==0)blue else purple)
                }
                gap();note("同数据集   ·   身份阈值 %.2f   ·   同测量协议".format(reference.optDouble("threshold")))
            }
        }
        section(box,"对照指标")
        val table=card(box)
        val metrics=listOf("轮均耗时" to "mean_ms","轮均 P95" to "p95_ms","轮均排队" to "queue_mean_ms","轮均吞吐" to "throughput")
        val top=row();top.addView(label("指标",11f,muted),LinearLayout.LayoutParams(0,-2,1.1f))
        variants.forEachIndexed {i,items ->top.addView(label(if(variants.size==1) "结果" else variantLabel(items.first(),runs),11f,if(i%2==0)blue else purple,true).apply {gravity=Gravity.END},LinearLayout.LayoutParams(0,-2,1f))};table.addView(top)
        for((name,key) in metrics) {
            divider(table);val r=row();r.addView(label(name,12f,muted),LinearLayout.LayoutParams(0,-2,1.1f))
            variants.forEachIndexed {i,items ->r.addView(label(value(items,key)+(if(key=="throughput") " 张/s" else " ms"),12f,if(i%2==0)blue else purple,true).apply {gravity=Gravity.END},LinearLayout.LayoutParams(0,-2,1f))};table.addView(r)
        }
        for(name in listOf("完成 / 输入","丢弃数","异常数","已知识别正确","未知被接受")) {
            divider(table);val r=row();r.addView(label(name,12f,muted),LinearLayout.LayoutParams(0,-2,1.1f))
            variants.forEachIndexed {i,items ->
                val v=when(name) {
                    "完成 / 输入" -> "${items.sumOf {it.optInt("completed")}} / ${items.sumOf {it.optInt("input")}}"
                    "丢弃数" -> items.sumOf {it.optInt("dropped")}.toString()
                    "异常数" -> items.sumOf {it.optInt("errors")}.toString()
                    "已知识别正确" -> "${items.sumOf {it.optInt("known_correct")}} / ${items.sumOf {it.optInt("known_total")}}"
                    else -> "${items.sumOf {it.optInt("unknown_accepted")}} / ${items.sumOf {it.optInt("unknown_total")}}"
                }
                r.addView(label(v,12f,if(i%2==0)blue else purple,true).apply {gravity=Gravity.END},LinearLayout.LayoutParams(0,-2,1f))
            };table.addView(r)
        }
        box.addView(label("耗时、P95、排队和吞吐为各轮统计值的均值；不是合并样本后的 P95。延迟仅统计完成输入，需结合完成、丢弃与异常判断。",10f,muted));gap(box,12)
        box.addView(button("查看逐图结果",idValue=R.id.experiment_samples) {onRows(runs)},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("查看各轮与进程信息",idValue=R.id.experiment_rounds) {onRunDetails(runs)},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("导出离线评测 CSV",idValue=R.id.experiment_export) {onExport()},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("查看同数据集的其他配置") {onCompareDataset(reference)},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("调整配置，开始下一组",idValue=R.id.experiment_new) {showHome()},LinearLayout.LayoutParams(-1,-2));gap(box,10)
        box.addView(label("离线身份评测不代表活体准确率。进程对照在服务内读取图片，不包含相机图像的逐帧跨进程传输；请在同设备、相近负载下重复。",10f,muted))
        scroll.scrollTo(0,0)
    }
}
