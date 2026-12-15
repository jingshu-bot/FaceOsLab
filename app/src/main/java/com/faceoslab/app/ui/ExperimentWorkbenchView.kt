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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Layout and result presentation only. All values come from the selected files or stored runs. */
class ExperimentWorkbenchView(private val activity: ComponentActivity) {
    private val ink=Color.rgb(48,40,63);private val muted=Color.rgb(139,129,155)
    private val purple=Color.rgb(131,86,187);private val blue=Color.rgb(75,165,218)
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
    private lateinit var recent: LinearLayout
    private val repeatButtons=mutableListOf<Button>()
    var onCourse:()->Unit={}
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
        r.addView(button("‹") {onBack()}.apply {contentDescription="返回"},LinearLayout.LayoutParams(dp(40),dp(44)))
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
        box.setPadding(dp(10),dp(10),dp(10),dp(20))
        home=column()
        header(home,"实验工作台","历史实验") {onHistory()}
        home.addView(button("前摄实验  ·  六组结果总览  ›",true) {if(!lockControls)onCourse()},LinearLayout.LayoutParams(-1,-2))
        gap(home,16);section(home,"离线图片评测")
        val dataset=card(home,Color.rgb(237,232,251),Color.TRANSPARENT)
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
        progressCard=card(home).apply {id=R.id.experiment_progress_card;visibility=View.GONE}
        progressTitle=label("准备实验",15f,purple,true);progressCard.addView(progressTitle)
        progressText=label("",11f,muted);gap(progressCard,8);progressCard.addView(progressText)
        progressBar=ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal).apply {max=1000;progressTintList=android.content.res.ColorStateList.valueOf(purple)}
        gap(progressCard,9);progressCard.addView(progressBar,LinearLayout.LayoutParams(-1,dp(7)))
        gap(progressCard,8);progressCard.addView(button("取消本组实验",idValue=R.id.experiment_cancel) {onCancel()},LinearLayout.LayoutParams(-1,-2))
        status=label("",11f,muted).apply {id=R.id.experiment_status};home.addView(status);gap(home,16)
        section(home,"最近实验","查看全部 ›") {onHistory()}
        recent=column();home.addView(recent)
        home.addView(button("导出全部实验 CSV",idValue=R.id.experiment_export) {onExport()},LinearLayout.LayoutParams(-1,-2));gap(home,8)
        home.addView(label("延迟只统计完成样本；完成、丢弃与异常分别展示。",10f,muted))
        showHome()
    }
    fun courseList(groups:Map<Course,JSONObject>,choose:(Course)->Unit,report:()->Unit) {
        screen="course";box.removeAllViews();scroll.scrollTo(0,0)
        header(box,"前摄实验")
        val n=Course.values().count {it.valid(Course.runs(groups[it]))}
        val summary=card(box,light)
        summary.addView(label("$n / 6  组有有效样本",19f,purple,true))
        gap(summary,6);summary.addView(label("点击一组开始采集或查看最近结果。实验不生成核验记录。",12f,ink))
        val list=card(box)
        Course.values().forEachIndexed { i,c->
            if(i>0)divider(list)
            val runs=Course.runs(groups[c])
            val line=row()
            val info=column()
            info.addView(label(c.title,15f,ink,true))
            info.addView(label(if(runs.isEmpty())c.labels.joinToString("  /  ") else c.summary(runs),12f,muted))
            line.addView(info,LinearLayout.LayoutParams(0,-2,1f))
            line.addView(chip(if(runs.isEmpty())"待采集  ›" else if(c.valid(runs))"查看  ›" else "待补测  ›",
                if(c.valid(runs))green else purple))
            line.setPadding(0,dp(5),0,dp(5));line.setOnClickListener {choose(c)}
            list.addView(line)
        }
        box.addView(button("导出综合实验 PDF",true) {report()},LinearLayout.LayoutParams(-1,-2))
        gap(box,10);box.addView(label("只统计最近一组前摄数据。调度轨迹需另用系统工具采集。",11f,muted))
    }
    fun courseDetail(course:Course,group:JSONObject?,run:(Int,Int)->Unit,trace:(JSONObject)->Unit) {
        screen="trial";box.removeAllViews();scroll.scrollTo(0,0)
        header(box,course.title)
        val head=card(box,light)
        head.addView(label(course.labels.joinToString("    /    "),18f,purple,true))
        gap(head,8);head.addView(label("固定手机、光照和距离，保持单人正脸。每轮预热至少 5 秒。"+
            when(course) {
                Course.LIMIT -> "关闭采样间隔，观察队列积压与丢弃。"
                Course.MODEL -> "对比活体耗时，准确率需用同一批有标签的样本复核。"
                Course.IO -> "需完成一次身份匹配，可同步采集系统轨迹。"
                else -> "依次运行各配置，结束后恢复日常设置。"
            },12f))
        box.addView(button("快速演示  ·  每项 10 秒",true){run(1,10)},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("重复测试  ·  每项 30 秒 × 3 轮"){run(3,30)},LinearLayout.LayoutParams(-1,-2));gap(box,14)
        val runs=Course.runs(group)
        if(runs.isEmpty()) {box.addView(label("此组还没有前摄数据",13f,muted));return}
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
        runs.forEachIndexed {i,r->box.addView(label("第 ${i+1} 轮  ·  ${course.labels[r.getInt("variant")]}  ·  检测 ${r.getInt("detected")} 帧  ·  完整 ${r.getInt("full")} 帧",12f,ink))}
    }
    fun courseProgress(title:String,cancel:()->Unit):Pair<TextView,TextView> {
        screen="sampling";box.removeAllViews();scroll.scrollTo(0,0)
        header(box,title)
        val card=card(box,light)
        card.addView(label("前摄采集中  ·  请保持正脸",16f,purple,true));gap(card,12)
        val data=label("正在准备…",14f).apply {setLineSpacing(dp(8).toFloat(),1f)}
        card.addView(data)
        box.addView(button("停止本组采集"){cancel()},LinearLayout.LayoutParams(-1,-2))
        val frameStatus=label("等待身份帧",12f,muted)
        gap(card,6);card.addView(frameStatus)
        gap(card,12);card.addView(label("CPU 以单核为 100%，多核合计可超过 100%。",11f,muted))
        return data to frameStatus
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
    fun updateSetup(compare: Boolean,variable: String,plan: String,repeats: Int,locked: Boolean) {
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
    fun updateProgress(running: Boolean,title: String,detail: String,progress: Int=-1) {
        progressCard.visibility=if(running) View.VISIBLE else View.GONE
        if(running) {
            progressTitle.text=title;progressText.text=detail
            progressBar.isIndeterminate=progress<0;if(progress>=0)progressBar.progress=progress.coerceIn(0,1000)
            status.text=""
        } else status.text=detail
    }
    private fun groupKey(r: JSONObject)=r.optString("group").ifBlank {r.optString("id")}
    fun updateRecent(saved: List<JSONObject>) {
        recent.removeAllViews()
        val groups=saved.groupBy {groupKey(it)}.values
        if(groups.isEmpty())card(recent).apply {addView(label("还没有实验记录",14f,ink,true));gap(this,5);addView(label("选择数据集，完成第一组实验。",12f,muted))}
        groups.take(3).forEach {historyCard(recent,it)}
    }
    private fun title(runs: List<JSONObject>): String {
        if(runs.map {it.optString("mode")}.distinct().size>1)return "单进程 / 双进程对照"
        if(runs.map {it.optInt("detection_threads")}.distinct().size>1)return "检测线程对照"
        if(runs.map {it.optInt("capacity")}.distinct().size>1)return "队列容量对照"
        return "身份评测 · "+runs.first().optString("mode").replace("服务","")
    }
    private fun historyCard(parent: LinearLayout,runs: List<JSONObject>) {
        val ref=runs.first();val c=card(parent)
        c.addView(label(title(runs),14f,ink,true))
        gap(c,5);c.addView(label(SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(Date(ref.optLong("time")))+" · "+ref.optString("title").substringAfterLast('/'),10f,muted))
        gap(c,10)
        val completed=runs.sumOf {it.optInt("completed")};val inputs=runs.sumOf {it.optInt("input")}
        c.addView(chip("已保存 ${runs.size} 轮 · 完成 $completed/$inputs    查看结果 ›",green,Color.rgb(232,245,239)))
        c.isClickable=true;c.isFocusable=true;c.contentDescription="查看实验组 "+groupKey(ref);c.setOnClickListener {onResult(ref)}
    }
    fun showHistory(saved: List<JSONObject>) {
        screen="history";box.removeAllViews();header(box,"历史实验")
        box.addView(label("按实验组保存 · 共 ${saved.size} 轮",12f,muted));gap(box,14)
        if(saved.isEmpty())card(box).addView(label("暂无实验结果",13f,muted))
        saved.groupBy {groupKey(it)}.values.forEach {historyCard(box,it)}
        box.addView(button("导出全部实验 CSV",idValue=R.id.experiment_export) {onExport()},LinearLayout.LayoutParams(-1,-2));scroll.scrollTo(0,0)
    }
    private fun value(runs: List<JSONObject>,key: String): String {
        val values=runs.filter {it.has(key) && !it.isNull(key) && it.optDouble(key).isFinite()}.map {it.getDouble(key)}
        return if(values.isEmpty()) "—" else String.format(Locale.CHINA,"%.1f",values.average())
    }
    private fun variantLabel(r: JSONObject,all: List<JSONObject>)=when {
        all.map {it.optString("mode")}.distinct().size>1 -> r.optString("mode").replace("服务","")
        all.map {it.optInt("detection_threads")}.distinct().size>1 -> "${r.optInt("detection_threads")} 检测线程"
        all.map {it.optInt("capacity")}.distinct().size>1 -> "容量 ${r.optInt("capacity") }"
        else -> r.optString("mode").replace("服务","")
    }
    fun showResults(runs: List<JSONObject>,reference: JSONObject) {
        screen="result";box.removeAllViews();header(box,"对照实验台")
        box.addView(label("${title(runs)} · 已保存 ${runs.size} 轮",12f,muted));gap(box,14)
        val variants=runs.groupBy {it.optString("config")}.values.toList()
        val columns=row()
        // Comparing two configurations is the default; larger history comparisons use stacked cards.
        variants.forEachIndexed {i,items ->
            val v=items.first();val col=if(i%2==0) blue else purple
            val parent=if(variants.size<=2) columns else box
            val c=column().apply {background=background(Color.WHITE,20,col);setPadding(dp(13),dp(13),dp(13),dp(13))}
            c.addView(chip(if(variants.size==1) "本组方案" else "方案 ${'A'+i}",col,if(i%2==0) Color.rgb(234,245,252) else light))
            gap(c,10);c.addView(label(variantLabel(v,runs),16f,ink,true));gap(c,12)
            c.addView(label("检测线程 ${v.optInt("detection_threads")}\n在途容量 ${v.optInt("capacity")}\n采样 ${v.optLong("interval_ms")} ms\n已保存 ${items.size} 轮",11f,muted))
            if(variants.size<=2)parent.addView(c,LinearLayout.LayoutParams(0,-2,1f).apply {if(i>0)marginStart=dp(10)})
            else parent.addView(c,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(10)})
        }
        if(variants.size<=2) {box.addView(columns);gap(box)}
        val note=card(box,light,Color.TRANSPARENT)
        note.addView(label("同数据集 · 同阈值 · 同测量协议",12f,purple,true))
        note.addView(label("数据指纹 "+reference.optString("dataset_hash").take(12)+" · 身份阈值 "+"%.2f".format(reference.optDouble("threshold")),10f,muted))
        section(box,"对照结果")
        if(variants.size==2) {
            val chart=card(box)
            chart.addView(label("轮均处理耗时",13f,ink,true));gap(chart,12)
            val means=variants.map {items -> items.filter {it.has("mean_ms") && !it.isNull("mean_ms")}.map {it.optDouble("mean_ms")}.takeIf {it.isNotEmpty()}?.average()}
            val maximum=means.filterNotNull().maxOrNull()?.coerceAtLeast(.1) ?: 1.0
            variants.forEachIndexed {i,_ ->
                val r=row();val col=if(i==0)blue else purple
                r.addView(label("方案 ${'A'+i}",11f,col,true),LinearLayout.LayoutParams(dp(49),-2))
                val bar=ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal).apply {
                    max=1000;progress=((means[i] ?: 0.0)/maximum*1000).toInt();progressTintList=android.content.res.ColorStateList.valueOf(col)
                    progressBackgroundTintList=android.content.res.ColorStateList.valueOf(light)
                }
                r.addView(bar,LinearLayout.LayoutParams(0,dp(12),1f))
                r.addView(label(value(variants[i],"mean_ms")+" ms",11f,col,true).apply {gravity=Gravity.END},LinearLayout.LayoutParams(dp(74),-2))
                chart.addView(r);gap(chart,9)
            }
        }
        val table=card(box)
        val metrics=listOf("轮均耗时" to "mean_ms","轮均 P95" to "p95_ms","轮均排队" to "queue_mean_ms","轮均吞吐" to "throughput")
        val top=row();top.addView(label("指标",11f,muted),LinearLayout.LayoutParams(0,-2,1.1f))
        variants.forEachIndexed {i,_ ->top.addView(label(if(variants.size==1) "结果" else "方案 ${'A'+i}",11f,if(i%2==0)blue else purple,true).apply {gravity=Gravity.END},LinearLayout.LayoutParams(0,-2,1f))};table.addView(top)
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
        box.addView(button("导出本组 PDF 报告",true,R.id.experiment_pdf) {onPdf(runs)},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("导出全部实验报告 CSV",idValue=R.id.experiment_export) {onExport()},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("查看同数据集的其他配置") {onCompareDataset(reference)},LinearLayout.LayoutParams(-1,-2));gap(box,8)
        box.addView(button("调整配置，开始下一组",idValue=R.id.experiment_new) {showHome()},LinearLayout.LayoutParams(-1,-2));gap(box,10)
        box.addView(label("离线身份评测不代表活体准确率。进程对照在服务内读取图片，不包含相机图像的逐帧跨进程传输；请在同设备、相近负载下重复。",10f,muted))
        scroll.scrollTo(0,0)
    }
}
