package com.faceoslab.app.report

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.faceoslab.app.BuildConfig
import com.faceoslab.app.experiment.Course
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.equipment.Booking
import com.faceoslab.app.equipment.TaskDeadline
import com.faceoslab.app.perf.TaskArchive
import com.faceoslab.app.perf.TaskTiming
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

data class ReportOptions(val charts: Boolean=true,val details: Boolean=true,val timelines: Boolean=false,val avatars: Boolean=true)

/** Native A4, searchable Chinese text and page-aware layout. Runs off the UI thread. */
class ReportWriter(private val context: Context,private val title: String,private val scope: String,private val options: ReportOptions): AutoCloseable {
    private val pdf=PdfDocument()
    private var page: PdfDocument.Page?=null
    private lateinit var canvas: Canvas
    private var y=0f
    private val purple=Color.rgb(131,86,187);private val ink=Color.rgb(48,40,63)
    private val muted=Color.rgb(139,129,155);private val blue=Color.rgb(75,165,218)
    private val green=Color.rgb(50,158,131);private val amber=Color.rgb(184,130,50)
    private val light=Color.rgb(244,240,250)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val id="FOL-"+UUID.randomUUID().toString().take(12)
    private val generated=System.currentTimeMillis()
    private fun rect(x: Float,top: Float,w: Float,h: Float,color: Int,radius: Float=8f) {
        paint.color=color;canvas.drawRoundRect(x,top,x+w,top+h,radius,radius,paint)
    }
    private fun layout(text: String,size: Float,color: Int,bold: Boolean,width: Float): StaticLayout {
        val p=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {textSize=size;this.color=color;typeface=if(bold)Typeface.create("sans-serif",Typeface.BOLD) else Typeface.create("sans-serif",Typeface.NORMAL)}
        return StaticLayout.Builder.obtain(text,0,text.length,p,width.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false).setLineSpacing(2f,1f).build()
    }
    private fun at(text: String,x: Float,top: Float,width: Float,size: Float=10f,color: Int=ink,bold: Boolean=false) {
        val l=layout(text,size,color,bold,width);canvas.save();canvas.translate(x,top);l.draw(canvas);canvas.restore()
    }
    private fun finishPage() {page?.let {pdf.finishPage(it)};page=null}
    private fun newPage() {
        finishPage();val index=pdf.pages.size+1
        require(index<=150) {"报告超过 150 页，请缩小范围或关闭核验明细、时间线"}
        page=pdf.startPage(PdfDocument.PageInfo.Builder(595,842,index).create());canvas=page!!.canvas
        canvas.drawColor(Color.WHITE);rect(34f,28f,527f,4f,purple,0f)
        at("FACE OS LAB",34f,43f,320f,12f,purple,true)
        at(title,34f,67f,527f,if(index==1)24f else 17f,ink,true)
        at("报告 $id · 应用 ${BuildConfig.VERSION_NAME} · 第 $index 页",34f,101f,527f,8f,muted)
        at("本机数据 · 北京时间 · 生成 ${date(generated)}",34f,116f,527f,8f,muted)
        rect(34f,793f,527f,1f,Color.rgb(233,228,241),0f)
        at("$title · $id",34f,806f,420f,7f,muted)
        at("第 $index 页",510f,806f,51f,7f,muted)
        y=143f
    }
    private fun ensure(height: Float) {if(page==null || y+height>777f)newPage()}
    private fun paragraph(text: String,size: Float=10f,color: Int=ink,bold: Boolean=false) {
        // Split oversized content by actual layout lines, not by arbitrary character count.
        var remaining=text
        while(remaining.isNotEmpty()) {
            ensure(24f);val l=layout(remaining,size,color,bold,527f)
            val room=(777-y).toInt();var lines=0
            while(lines<l.lineCount && l.getLineBottom(lines)<=room)lines++
            if(lines==0) {newPage();continue}
            val end=l.getLineEnd(lines-1);val piece=remaining.substring(0,end)
            at(piece,34f,y,527f,size,color,bold);y+=l.getLineBottom(lines-1)+7
            remaining=remaining.substring(end)
        }
    }
    private fun section(text: String) {ensure(55f);y+=8;paragraph(text,14f,ink,true)}
    private fun tableRow(values: List<String>,widths: List<Float>,header: Boolean=false,colors: List<Int> = emptyList()) {
        val height=(values.mapIndexed {i,s ->layout(s,9f,ink,header,widths[i]-14).height}.maxOrNull() ?: 12)+18f
        ensure(height+2)
        if(header)rect(34f,y,527f,height,light,4f)
        var x=34f
        values.forEachIndexed {i,s ->at(s,x+7,y+8,widths[i]-14,9f,colors.getOrNull(i) ?: if(header)purple else ink,header);x+=widths[i]}
        y+=height;rect(34f,y,527f,.6f,Color.rgb(234,229,241),0f);y+=3
    }
    private fun chart(label: String,value: Double,max: Double,color: Int,suffix: String="") {
        ensure(32f);at(label,34f,y,130f,10f,muted)
        rect(170f,y+2,295f,12f,light,5f)
        if(value>0)rect(170f,y+2,(295*value/max.coerceAtLeast(.0001)).toFloat().coerceIn(1f,295f),12f,color,5f)
        at(num(value)+suffix,475f,y,86f,10f,color,true);y+=30
    }
    private fun avatar(name: String,top: Float,size: Float=56f,success: Boolean) {
        val image=if(options.avatars && success)PersonAvatar.load(context,name) else null
        if(image!=null) {
            try {
                val path=Path().apply {addRoundRect(RectF(46f,top,46+size,top+size),10f,10f,Path.Direction.CW)}
                canvas.save();canvas.clipPath(path);canvas.drawBitmap(image,null,RectF(46f,top,46+size,top+size),paint);canvas.restore()
            } finally {image.recycle()}
        } else {
            rect(46f,top,size,size,Color.rgb(235,229,244),10f)
            paint.color=Color.rgb(173,155,197);canvas.drawCircle(46+size/2,top+size*.34f,size*.15f,paint)
            canvas.drawOval(46+size*.22f,top+size*.54f,46+size*.78f,top+size*.85f,paint)
        }
    }
    private fun resultCard(r: Bundle,large: Boolean=false) {
        val success=r.getBoolean("passed") && r.getString("decision")=="passed"
        val name=if(success)r.getString("note").orEmpty().ifBlank {"姓名未记录"} else "身份未确认"
        val d=details(r);val width=if(options.avatars) 420f else 499f;val x=if(options.avatars) 128f else 47f
        val use=com.faceoslab.app.equipment.purposeLabel(r.getString("purpose"),r.getLong("booking_id"))
        val lines= mutableListOf(name,result(r),"核验时间  "+date(r.getLong("recorded_at_ms")),"用途  "+use,"整轮耗时 "+metric(r,"round_ms"," ms")+" · 一致帧 "+(if(d.has("valid_frames")) "${d.optInt("valid_frames")}/3" else "未记录"))
        val heights=lines.mapIndexed {i,s ->layout(s,if(i==0)if(large)18f else 12f else 9f,ink,i==0,width).height}
        val h=maxOf(if(options.avatars) 104f else 86f,heights.sum()+40f)
        ensure(h+12);rect(34f,y,527f,h,if(success)Color.rgb(243,250,246) else light,12f)
        if(options.avatars) {avatar(name,y+14,success=success);at(if(success) "录入头像" else "未确认身份",46f,y+76,78f,7f,muted)}
        var yy=y+12
        lines.forEachIndexed {i,s ->at(s,x,yy,width,if(i==0)if(large)18f else 12f else 9f,if(i==1)if(success)green else amber else ink,i==0);yy+=heights[i]+5}
        y+=h+10
    }
    fun verification(rows: List<Bundle>,single: Boolean=false) {
        require(rows.isNotEmpty()) {"当前条件下没有核验记录"}
        newPage();paragraph(scope,10f,purple,true)
        paragraph("数据截至 ${date(generated)}。核验时间来自完成时的本机时钟；主动停止不生成失败记录。",8f,muted)
        if(single) {resultCard(rows.single(),true);recordDetails(rows.single(),1);paragraph("头像为导出时可用的录入资料，不是本次核验抓拍。",8f,muted);return}
        val passed=rows.count {it.getBoolean("passed") && it.getString("decision")=="passed"}
        val measured=rows.filter {it.containsKey("round_ms") && it.getDouble("round_ms").isFinite()}
        section("01  核验概览")
        tableRow(listOf("总次数","通过","未通过","平均整轮耗时"),listOf(110f,100f,100f,217f),true)
        tableRow(listOf(rows.size.toString(),passed.toString(),(rows.size-passed).toString(),if(measured.isEmpty()) "未记录" else num(measured.map {it.getDouble("round_ms")}.average())+" ms"),listOf(110f,100f,100f,217f))
        paragraph("核验通过比例 %.1f%%，不是识别准确率。".format(Locale.CHINA,passed*100.0/rows.size),8f,muted)
        rows.firstOrNull {it.getBoolean("passed") && it.getString("decision")=="passed"}?.let {
            section("最近一次成功核验");resultCard(it,true)
        }
        if(options.charts) {
            section("02  结果分布")
            for((kind,label) in listOf("passed" to "核验通过","unknown" to "身份未确认","live_failed" to "活体未通过","timeout" to "采集超时")) {
                chart(label,rows.count {it.getString("decision")==kind}.toDouble(),rows.size.toDouble(),if(kind=="passed")green else if(kind=="timeout")blue else amber," 次")
            }
        }
        if(options.details) {section("人员与核验明细 · 共 ${rows.size} 条");rows.forEach {resultCard(it)}}
        if(options.timelines)rows.forEachIndexed {index,r ->recordDetails(r,index+1)}
        paragraph(if(options.avatars) "头像为导出时仍可用的同名录入资料，不是本次核验抓拍；已删除或未保存头像时显示默认图标。" else "本报告未包含头像。",8f,muted)
    }
    private fun recordDetails(r: Bundle,index: Int) {
        section("核验详情 $index · "+date(r.getLong("recorded_at_ms")))
        if(index>1)resultCard(r)
        val d=details(r)
        paragraph("核验编号："+r.getString("record_id").orEmpty(),8f,muted)
        tableRow(listOf("平均活体分数","平均身份分数","一致确认帧"),listOf(176f,176f,175f),true)
        tableRow(listOf(metric(r,"score",digits=3),metric(r,"similarity",digits=3),if(d.has("valid_frames")) "${d.optInt("valid_frames")}/3" else "未记录"),listOf(176f,176f,175f))
        paragraph("当时阈值：活体 ${jsonMetric(d,"live_threshold",2)} / 身份 ${jsonMetric(d,"identity_threshold",2)}。分数是模型输出，不是身份为真的概率。",9f,muted)
        paragraph("最后采集条件："+d.optString("quality_hint","未记录"),10f)
        paragraph(d.optString("quality_checklist","旧版记录未保存采集详情。"),9f,muted)
        if(options.timelines) {
            val tasks=d.optJSONArray("tasks")
            if(tasks==null || tasks.length()==0)paragraph("没有保存关联任务时间线。",9f,muted)
            else for(i in 0 until tasks.length()) {
                val t=runCatching {TaskArchive.decode(tasks.getJSONObject(i))}.getOrNull()
                if(t==null) {paragraph("任务归档不可读取。",9f,muted);continue}
                section("采样帧 #${t.key.seq} · 已观测时间线")
                tableRow(listOf("阶段","相对时间（ms）","耗时"),listOf(210f,190f,127f),true)
                TaskTiming.segments(t).forEach {s ->tableRow(listOf(s.label,"${num((s.start-t.arrival)/1e6)} - ${num((s.end-t.arrival)/1e6)}",num(s.ms)+" ms"),listOf(210f,190f,127f))}
                t.spans.filter {it.pid>0}.forEach {s ->paragraph("${s.stage} · PID ${s.pid} / TID ${s.tid}",8f,muted)}
                paragraph("保存时的观察快照；没有结束事件不表示模型已取消。灰色/衔接区间不推断为模型计算。",8f,muted)
            }
        }
    }
    fun equipment(b: Booking, record: Bundle) {
        require(record.getBoolean("passed") && record.getString("decision")=="passed" &&
            record.getString("note")==b.name && record.getString("record_id")==b.verification)
        newPage()
        paragraph(scope,11f,muted)
        section(b.station.code+"  ·  "+b.station.title+"    /    "+b.state)
        val widths=listOf(145f,382f)
        tableRow(listOf("申请编号","A-"+b.id),widths)
        tableRow(listOf("申请时段",date(b.start)+" 至 "+date(b.end)),widths)
        b.taskDeadline?.let {
            tableRow(listOf("任务截止",TaskDeadline.stamp(it)+"  ·  "+TaskDeadline.margin(b.end,it)+"  ·  基础"+TaskDeadline.label(b.priority)),widths)
        }
        tableRow(listOf("上机与归还",date(b.entered)+" 至 "+date(b.returned)),widths)
        tableRow(listOf("时段开始至上机",Booking.duration(b.entered-b.start)),widths)
        tableRow(listOf("实际占用时长",Booking.duration(b.returned-b.entered)),widths)
        section("上机核验")
        resultCard(record,true)
        if(options.avatars) paragraph("头像取自导出时的同名录入资料。",9f,muted)
        recordDetails(record,1)
    }
    fun course() {
        val data=context.getSharedPreferences("camera_course",0).all
        val groups=Course.values().associateWith {c->(data[c.name] as? String)?.let {JSONObject(it)}}
        section("前摄实验总览")
        paragraph("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}  ·  Android ${android.os.Build.VERSION.RELEASE}")
        paragraph("每轮预热至少 5 秒。每组优先保留三轮有效结果，自动交替配置。单核 CPU 为 100%，内存采用进程 PSS 合计值。")
        groups.forEach { (c,g)->
            tableRow(listOf(c.title,c.labels.joinToString(" / "),c.summary(Course.runs(g))),listOf(125f,165f,237f))
        }
        paragraph("完整分析按身份结果更新界面的帧数统计。每轮独立计算 P50 和 P95，再按配置取均值。无样本显示横线。相机输入会变化，未控制样本的测试仅作观察。")
        paragraph("需另附系统调度轨迹和固定样本的精度验证。下列 CSV 保存在本应用的外部文件目录。",10f,muted)
        groups.forEach { (c,g)->
            if(g==null)return@forEach
            val runs=Course.runs(g)
            newPage();section(c.title+"   ·   "+date(g.getLong("time")))
            paragraph("版本 ${g.optString("version")}   ·   "+c.summary(runs))
            val widths=listOf(175f)+List(c.labels.size){352f/c.labels.size}
            c.comparison(runs).forEachIndexed {i,row->tableRow(row,widths,i==0)}
            runs.forEachIndexed {i,r->
                paragraph("第 ${i+1} 轮  ·  ${r.getString("config")}  ·  ${num(r.getDouble("seconds"))} s  ·  检测 ${r.getInt("detected")} 帧  ·  完整 ${r.getInt("full")} 帧  ·  ${r.getString("file")}",8f,muted)
                r.optJSONObject("task")?.let { t->
                    val task=TaskArchive.decode(t)
                    paragraph("第 ${task.key.seq} 帧   "+TaskTiming.segments(task).joinToString(" → ") {s->s.label+" "+num(s.ms)+" ms"},9f)
                }
            }
        }
    }
    fun experiments(runs: List<JSONObject>) {
        require(runs.isNotEmpty()) {"没有可导出的实验"}
        val ref=runs.first()
        require(runs.all {it.optString("dataset_hash")==ref.optString("dataset_hash") && it.optDouble("threshold")==ref.optDouble("threshold") && it.optString("protocol")==ref.optString("protocol")}) {"对照报告只能包含相同数据、阈值和测量协议的实验"}
        newPage();paragraph(scope,10f,purple,true)
        paragraph("数据集：${ref.optString("title")}\n内容指纹：${ref.optString("dataset_hash")}\n本报告包含 ${runs.size} 轮，仅使用已保存结果。",9f,muted)
        val groups=runs.groupBy {it.optString("config")}.values.toList()
        require(groups.size<=3) {"一次报告最多对照三种配置"}
        section("01  实验方案与共同条件")
        groups.forEachIndexed {i,items ->
            val r=items.first();paragraph("方案 ${'A'+i} · ${r.optString("mode")} · ${items.size} 轮",13f,if(i==0)blue else purple,true)
            paragraph("检测线程 ${r.optInt("detection_threads")} · 在途容量 ${r.optInt("capacity")} · 采样 ${r.optLong("interval_ms")} ms\n身份阈值 ${jsonMetric(r,"threshold",2)} · 独立模板库，不运行活体",10f)
        }
        section("02  结果对照")
        if(options.charts) {
            val means=groups.map {average(it,"mean_ms")};val max=means.filterNotNull().maxOrNull() ?: 1.0
            means.forEachIndexed {i,m ->if(m!=null)chart("方案 ${'A'+i} 轮均耗时",m,max,if(i==0)blue else purple," ms") else paragraph("方案 ${'A'+i} 没有完成样本的耗时。",9f,muted)}
        }
        val widths=listOf(175f)+List(groups.size){352f/groups.size}
        tableRow(listOf("指标")+groups.indices.map {"方案 ${'A'+it}"},widths,true)
        for((label,key,unit) in listOf(Triple("轮均耗时","mean_ms"," ms"),Triple("轮均 P95","p95_ms"," ms"),Triple("轮均排队","queue_mean_ms"," ms"),Triple("轮均吞吐","throughput"," 张/s")))
            tableRow(listOf(label)+groups.map {average(it,key)?.let {v ->num(v)+unit} ?: "未记录"},widths)
        for(key in listOf("completed","dropped","errors","known_correct","unknown_accepted")) {
            val label=mapOf("completed" to "完成 / 输入","dropped" to "丢弃数","errors" to "异常数","known_correct" to "已知识别正确 / 输入","unknown_accepted" to "未知被接受 / 输入").getValue(key)
            tableRow(listOf(label)+groups.map {items ->
                val sum=items.sumOf {it.optInt(key)}
                val denom=when(key) {"completed" -> "input";"known_correct" -> "known_total";"unknown_accepted" -> "unknown_total";else -> null}
                if(denom!=null) "$sum / ${items.sumOf {it.optInt(denom)}}" else sum.toString()
            },widths)
        }
        paragraph("轮均指标是各轮统计量的均值；轮均 P95 不是合并输入后的 P95。延迟只统计完成输入，丢弃与异常单列。少量图片不能证明准确率或性能提升。",9f,muted)
        section("03  各轮执行依据")
        runs.forEach {r ->
            paragraph("轮次 ${r.optInt("run_index",1)} · ${r.optString("mode")}\n时间 ${date(r.optLong("time"))} · 主 PID ${r.optInt("main_pid")} / 执行 PID ${r.optInt("pid")}\n耗时 ${jsonMetric(r,"mean_ms")} ms · P95 ${jsonMetric(r,"p95_ms")} ms · 加载 ${jsonMetric(r,"load_ms")} ms（测试时段外）",9f)
            paragraph("记录编号：${r.optString("id")}\n配置：${r.optString("config")}",8f,muted)
            if(options.details) {
                val rows=r.optJSONArray("rows")
                if(rows!=null)for(i in 0 until rows.length()) {
                    val row=rows.getJSONObject(i)
                    paragraph("${row.optString("file")}\n预期：${row.optString("expected")} · 预测：${row.optString("predicted").ifBlank {"无结果"}}\n状态 ${row.optString("status")} · 分数 ${jsonMetric(row,"score",3)} · 耗时 ${jsonMetric(row,"elapsed_ms")} ms",8f)
                }
            }
        }
        section("测量口径")
        paragraph(ref.optString("protocol"),8f,muted)
        paragraph("图片在服务内解码，不包含相机逐帧跨进程图像传输。仅比较相同设备和相近负载；该报告不评估活体，不自动给出优劣结论。",9f,muted)
    }
    fun save(): File {
        finishPage()
        val folder=File(context.filesDir,"reports").apply {mkdirs()}
        val file=File(folder,"${title}_${id}.pdf")
        try {file.outputStream().use {pdf.writeTo(it)}}catch(e: Exception) {file.delete();throw e}
        return file
    }
    override fun close() {finishPage();pdf.close()}
    companion object {
        fun date(value: Long)=SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.CHINA).apply {timeZone=TimeZone.getTimeZone("Asia/Shanghai")}.format(Date(value))
        fun result(r: Bundle)=when(r.getString("decision")) {"passed" -> if(r.getBoolean("passed")) "核验通过 · 已匹配登记身份" else "身份未确认";"unknown" -> "身份未确认";"live_failed" -> "活体未通过";"timeout" -> "采集超时";else -> "结果未记录"}
        fun details(r: Bundle)=runCatching {JSONObject(r.getString("details") ?: "{}")}.getOrDefault(JSONObject())
        fun num(value: Double,digits: Int=1)=if(value.isFinite())String.format(Locale.CHINA,"%.$digits"+"f",value) else "未记录"
        private fun metric(r: Bundle,key: String,unit: String="",digits: Int=1)=if(r.containsKey(key)) num(r.getDouble(key),digits)+unit else "未记录"
        private fun jsonMetric(r: JSONObject,key: String,digits: Int=1)=if(r.has(key) && !r.isNull(key))num(r.optDouble(key),digits) else "未记录"
        private fun average(items: List<JSONObject>,key: String)=items.filter {it.has(key) && !it.isNull(key) && it.optDouble(key).isFinite()}.map {it.getDouble(key)}.takeIf {it.isNotEmpty()}?.average()
    }
}
