package com.faceoslab.app.report

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.faceoslab.app.R
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.equipment.EquipmentStore
import com.faceoslab.app.experiment.ExperimentStore
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import com.faceoslab.app.ui.LabSurface
import androidx.activity.addCallback

/** Same generated file is previewed, saved by SAF and shared with scoped read permission. */
class ReportActivity: ComponentActivity() {
    private val main=Handler(Looper.getMainLooper())
    private val io=Executors.newSingleThreadExecutor()
    private lateinit var setup:ScrollView
    private lateinit var reader:LinearLayout
    private val kit by lazy {LabSurface(this)}
    private lateinit var content: LinearLayout
    private lateinit var preview: ImageView
    private lateinit var note: TextView
    private lateinit var pageLabel: TextView
    private lateinit var generate: Button
    private lateinit var save: Button
    private lateinit var share: Button
    private lateinit var previous: Button
    private lateinit var next: Button
    private lateinit var from: Button
    private lateinit var to: Button
    private var selectedFilter=0
    private lateinit var filter:Button
    private lateinit var query: EditText
    private lateinit var charts: CheckBox
    private lateinit var details: CheckBox
    private lateinit var timelines: CheckBox
    private lateinit var avatars: CheckBox
    private var period=ReportPeriod.recent(1)
    private var file: File?=null
    private var renderFile: ParcelFileDescriptor?=null
    private var renderer: PdfRenderer?=null // io thread only
    private var index=0
    private var pages=0
    private var token=0L
    private var busy=false
    private var displayed: Bitmap?=null
    private var saveSource: File?=null
    private val kind get()=intent.getStringExtra("kind") ?: "history"
    private val singleId get()=intent.getStringExtra("record_id")
    private val controls=mutableListOf<View>()
    private val create=registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {uri ->
        val source=saveSource;saveSource=null
        if(uri==null) {note.text="已取消保存，预览仍可查看";return@registerForActivityResult}
        if(source==null || !source.exists()) {note.text="预览已失效，请重新生成";return@registerForActivityResult}
        val ctx=applicationContext
        io.execute {
            val result=runCatching {ctx.contentResolver.openOutputStream(uri,"wt")!!.use {target ->source.inputStream().use {it.copyTo(target)}}}
            main.post {if(!isDestroyed)note.text=if(result.isSuccess) "PDF 已保存到你选择的位置" else "保存失败："+result.exceptionOrNull()?.message}
        }
    }
    private fun dp(v: Int)=(resources.displayMetrics.density*v).toInt()
    private fun label(value: String,size: Float=13f)=TextView(this).apply {text=value;textSize=size;setTextColor(Color.rgb(62,49,79))}
    private fun button(value:String,idValue:Int=0,primary:Boolean=false,action:()->Unit)=
        kit.action(value,primary,click=action).apply {if(idValue!=0)id=idValue;textSize=14f}
    private fun gap(v: Int=12) {content.addView(Space(this),LinearLayout.LayoutParams(1,dp(v)))}
    private fun row()=LinearLayout(this).apply {orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun pair(parent: LinearLayout,a: View,b: View) {
        parent.addView(a,LinearLayout.LayoutParams(0,-2,1f));parent.addView(Space(this),LinearLayout.LayoutParams(dp(8),1));parent.addView(b,LinearLayout.LayoutParams(0,-2,1f))
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        period=(state?.getString("from") ?: period.first) to (state?.getString("to") ?: period.second)
        val root=kit.col().apply {setBackgroundColor(kit.paper)}
        content=kit.col().apply {setPadding(dp(18),dp(12),dp(18),dp(10))}
        setup=ScrollView(this).apply {addView(content)}
        reader=kit.col().apply {setPadding(dp(16),dp(8),dp(16),dp(8));visibility=View.GONE}
        root.addView(setup,LinearLayout.LayoutParams(-1,0,1f))
        root.addView(reader,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) {view,insets ->
            val sys=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(sys.left,sys.top,sys.right,sys.bottom);insets
        }
        val heading=when(kind) {
            "course"->"综合实验报告"
            "equipment"->"设备使用单"
            "experiment"->"导出实验报告"
            else->if(singleId!=null)"单次核验详情单" else "导出核验报告"
        }
        with(kit) {
            content.bar(heading,::finish,chip("PDF"))
            reader.bar("报告预览",::editOptions,tab("修改选项",::editOptions))
        }
        onBackPressedDispatcher.addCallback(this) {
            if(reader.visibility==View.VISIBLE)editOptions() else finish()
        }
        if(kind=="course") {
            content.addView(label("汇总六组最近的前摄实验，附每轮配置和原始文件名。缺少的样本会标注待采集。",12f))
        } else if(kind=="equipment") {
            content.addView(label("本机模拟设备 · 申请、核验、使用时段与归还结果",12f))
        } else if(kind=="experiment") {
            content.addView(label("只导出选定实验轮次，使用同一批已保存的数据。不会包含其他组或未完成轮次。",12f))
        } else if(singleId==null) {
            content.addView(kit.heading("统计范围","北京时间 · 含起止日"));gap()
            val range=with(kit){content.block {}}
            val presets=row()
            for((title,days) in listOf("今天" to 1L,"最近七天" to 7L,"全部" to 0L)) {
                val b=button(title) {period=if(days==0L) "1970-01-01" to ReportPeriod.recent(1).second else ReportPeriod.recent(days);updateDates();invalidatePreview()}
                presets.addView(b,LinearLayout.LayoutParams(0,-2,1f));controls.add(b)
            };range.addView(presets);with(kit){range.gap()}
            val dates=row();from=button(period.first,R.id.report_from) {pickDate(true)};to=button(period.second,R.id.report_to) {pickDate(false)}
            pair(dates,from,to);range.addView(dates);controls.addAll(listOf(from,to));gap(8)
            val results=listOf("全部结果","核验通过","未通过")
            selectedFilter=state?.getInt("filter") ?: when(intent.getStringExtra("filter")) {"pass" ->1;"fail" ->2;else ->0}
            filter=button("核验结果    "+results[selectedFilter]+"   ›",R.id.report_filter) {
                kit.choose("核验结果",results.map {it to ""},selectedFilter) {
                    selectedFilter=it;filter.text="核验结果    "+results[it]+"   ›";invalidatePreview()
                }
            }.apply {background=kit.surface();gravity=Gravity.START or Gravity.CENTER_VERTICAL}
            range.addView(filter,-1,dp(52));controls.add(filter)
            query=EditText(this).apply {id=R.id.report_keyword;hint="按记录中的姓名筛选（可选）";setSingleLine(true);setText(state?.getString("keyword") ?: intent.getStringExtra("keyword").orEmpty())}
            query.textSize=15f;range.addView(query);controls.add(query)
        }
        gap()
        if(kind!="course"){content.addView(kit.heading("报告内容",""));gap()}
        val options=with(kit){content.block {}}.apply {if(kind=="course")visibility=View.GONE}
        fun option(title: String,idValue: Int,default: Boolean)=CheckBox(this).apply {
            text=title;id=idValue;isChecked=state?.getBoolean(idValue.toString(),default) ?: default
            setOnCheckedChangeListener {_,_ ->invalidatePreview()}
            textSize=15f;setTextColor(kit.ink);minHeight=dp(51)
            layoutDirection=View.LAYOUT_DIRECTION_RTL;textDirection=View.TEXT_DIRECTION_LTR;textAlignment=View.TEXT_ALIGNMENT_TEXT_START
            buttonTintList=android.content.res.ColorStateList.valueOf(kit.purple)
            options.addView(this,-1,-2);controls.add(this)
        }
        charts=option("统计图表",R.id.report_charts,true)
        details=option(if(kind=="experiment")"附逐图结果" else "附核验明细",R.id.report_details,true)
        timelines=option("附任务时间线",R.id.report_timelines,false).apply {visibility=if(kind=="experiment")View.GONE else View.VISIBLE}
        avatars=option("显示录入头像",R.id.report_avatars,kind!="experiment").apply {visibility=if(kind=="experiment")View.GONE else View.VISIBLE}
        if(kind=="equipment") listOf(charts,details).forEach { it.visibility=View.GONE }
        if(kind=="course") listOf(charts,details,timelines,avatars).forEach {it.visibility=View.GONE}
        if(kind!="experiment" && kind!="course")content.addView(label("核验明细包含姓名、完整时间和结果。头像取导出时可用的录入资料，不是本次抓拍；身份未确认时使用默认图标。",11f))
        generate=button("生成 A4 预览",R.id.report_generate,true) {build()}
        note=label("仅使用本机已保存的记录。",12f).apply {
            id=R.id.report_note;gravity=Gravity.CENTER;setPadding(dp(14),dp(5),dp(14),dp(8))
        }
        root.addView(note)
        root.addView(generate,LinearLayout.LayoutParams(-1,-2).apply {setMargins(dp(18),0,dp(18),dp(12))})
        pageLabel=label("报告预览",12f).apply {gravity=Gravity.CENTER;id=R.id.report_page}
        val paging=row()
        previous=button("上一页",R.id.report_previous) {render(index-1)}
        next=button("下一页",R.id.report_next) {render(index+1)}
        paging.addView(previous,dp(82),-2)
        paging.addView(pageLabel,LinearLayout.LayoutParams(0,-2,1f))
        paging.addView(next,dp(82),-2)
        preview=ImageView(this).apply {id=R.id.report_preview;adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="A4 PDF 报告预览"}
        reader.addView(preview,LinearLayout.LayoutParams(-1,0,1f))
        with(kit){reader.gap();reader.addView(paging);reader.gap()}
        val actions=row();save=button("保存 PDF",R.id.report_save,true) {
            file?.let {saveSource=it;create.launch(it.name)}
        };share=button("分享 PDF",R.id.report_share) {share()};pair(actions,share,save);reader.addView(actions)
        enableFile(false)
        if(::filter.isInitialized) {
            query.addTextChangedListener(object: android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int)=Unit
                override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) {invalidatePreview()}
                override fun afterTextChanged(s: android.text.Editable?)=Unit
            })
        }
        val restore=state?.getString("file")
        val savePath=state?.getString("save_source")
        saveSource=validatedFile(savePath)
        if(restore!=null)main.post {validatedFile(restore)?.let {open(it,state.getInt("page",0))}}
    }
    private fun validatedFile(path: String?): File? {
        if(path==null)return null
        val f=File(path);val directory=File(filesDir,"reports").canonicalFile
        return f.takeIf {it.isFile && it.canonicalFile.parentFile==directory && it.extension=="pdf"}
    }
    private fun pickDate(first: Boolean) {
        val day=LocalDate.parse(if(first)period.first else period.second)
        DatePickerDialog(this,{_,y,m,d ->val value=LocalDate.of(y,m+1,d).toString();period=if(first)value to period.second else period.first to value;updateDates();invalidatePreview()},day.year,day.monthValue-1,day.dayOfMonth).show()
    }
    private fun updateDates() {from.text=period.first;to.text=period.second}
    private fun editOptions() {
        invalidatePreview()
    }
    private fun invalidatePreview() {
        if(!::note.isInitialized || busy)return
        setup.visibility=View.VISIBLE;reader.visibility=View.GONE;generate.visibility=View.VISIBLE
        token++;file=null;enableFile(false);preview.setImageDrawable(null);displayed?.recycle();displayed=null
        pageLabel.text="报告预览";note.text="选项已更新，请重新生成预览"
    }
    private fun enableFile(enabled:Boolean) {
        save.isEnabled=enabled;share.isEnabled=enabled
        previous.isEnabled=enabled && index>0;next.isEnabled=enabled && index<pages-1
        listOf(previous,next,save,share).forEach {it.alpha=if(it.isEnabled)1f else .55f}
    }
    private fun busy(value: Boolean) {busy=value;generate.isEnabled=!value;controls.forEach {it.isEnabled=!value};if(value)enableFile(false)}
    private fun build() {
        if(busy)return
        val options=ReportOptions(charts.isChecked,details.isChecked,timelines.isChecked,avatars.isChecked)
        val selected=if(::filter.isInitialized)listOf("all","pass","fail")[selectedFilter] else "all"
        val keyword=if(::query.isInitialized)query.text.toString().trim() else ""
        val dates=period
        val ids=intent.getStringArrayListExtra("experiment_ids")?.toSet().orEmpty()
        val record=singleId;val experiment=kind=="experiment"
        val bounds=runCatching {if(record==null) ReportPeriod.dates(dates.first,dates.second) else 0L to Long.MAX_VALUE}
        if(bounds.isFailure) {note.text="日期范围无效："+bounds.exceptionOrNull()?.message;return}
        val request=++token;busy(true);note.text="正在读取完整数据并生成 PDF……";file=null
        io.execute {
            val result=runCatching {
                if(kind=="course") {
                    ReportWriter(applicationContext,"操作系统综合实验报告","前摄实测",options).use {it.course();it.save()}
                } else if(kind=="equipment") {
                    val (booking,includeAvatar)=EquipmentStore(applicationContext).use {
                        val b=it.receipt(intent.getLongExtra("booking",-1))
                        b to (options.avatars && it.roster()[b.name]==b.owner)
                    }
                    val row=VerificationHistory(applicationContext).use {
                        it.reportRows(0,Long.MAX_VALUE,"pass","",requireNotNull(booking.verification)).single()
                    }
                    ReportWriter(applicationContext,"共享设备使用单","光栈 · 本机模拟设备",options.copy(avatars=includeAvatar)).use {
                        it.equipment(booking,row)
                        it.save()
                    }
                } else if(experiment) {
                    require(ids.isNotEmpty()) {"请从具体实验组进入 PDF 导出"}
                    val runs=ExperimentStore(applicationContext).all().filter {it.optString("id") in ids}
                    require(runs.size==ids.size) {"部分实验记录已不可用，请重新选择"}
                    ReportWriter(applicationContext,"系统对照实验报告","选定实验 · ${runs.size} 轮 · 图表和明细采用同一份数据快照",options).use {it.experiments(runs.sortedBy {r ->r.optInt("run_index")});it.save()}
                } else {
                    VerificationHistory(applicationContext).use {db ->
                        val rows=db.reportRows(bounds.getOrThrow().first,bounds.getOrThrow().second,selected,keyword,record)
                        val scope=if(record!=null)"单次记录 · 完整核验时间与匹配身份" else "${dates.first} 至 ${dates.second} · ${listOf("全部结果","核验通过","未通过")[listOf("all","pass","fail").indexOf(selected)]}"+(if(keyword.isNotBlank()) " · 姓名：$keyword" else "")
                        ReportWriter(applicationContext,if(record!=null)"单次核验详情单" else "核验运行报告",scope,options).use {it.verification(rows,record!=null);it.save()}
                    }
                }
            }
            main.post {
                if(isDestroyed || request!=token)return@post
                busy(false)
                result.onSuccess {note.text="报告已生成。预览、保存和分享使用同一个 PDF 文件。";open(it,0)}
                    .onFailure {note.text="未生成报告："+it.message;enableFile(false)}
            }
        }
    }
    private fun open(target: File,page: Int) {
        file=target;val request=++token;busy(true)
        io.execute {
            val result=runCatching {
                renderer?.close();renderFile?.close()
                renderFile=ParcelFileDescriptor.open(target,ParcelFileDescriptor.MODE_READ_ONLY)
                renderer=PdfRenderer(renderFile!!);renderer!!.pageCount
            }
            main.post {if(!isDestroyed && request==token) {
                busy(false);result.onSuccess {pages=it;render(page.coerceIn(0,pages-1))}
                    .onFailure {note.text="无法预览："+it.message;enableFile(false)}
            }}
        }
    }
    private fun render(number: Int) {
        if(busy || number !in 0 until pages)return
        index=number;val request=++token;previous.isEnabled=false;next.isEnabled=false
        io.execute {
            val result=runCatching {
                renderer!!.openPage(number).use {p ->
                    val b=Bitmap.createBitmap(1000,(1000.0*p.height/p.width).toInt(),Bitmap.Config.ARGB_8888)
                    try {b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);b}
                    catch(e: Exception) {b.recycle();throw e}
                }
            }
            main.post {
                if(isDestroyed || request!=token) {result.getOrNull()?.recycle();return@post}
                result.onSuccess {
                    setup.visibility=View.GONE;reader.visibility=View.VISIBLE;generate.visibility=View.GONE
                    note.text="保存与分享使用同一份预览文件。"
                    val old=displayed;displayed=it;preview.setImageBitmap(it);old?.recycle();pageLabel.text="A4 报告 · 第 ${index+1} / $pages 页";enableFile(file!=null)}
                    .onFailure {note.text="页面显示失败："+it.message;enableFile(false)}
            }
        }
    }
    private fun share() {
        val target=file ?: return
        runCatching {
            val uri=FileProvider.getUriForFile(this,"$packageName.reports",target)
            val intent=Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uri)
                .apply {clipData=ClipData.newRawUri("PDF 报告",uri)}.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent,"分享 PDF 报告"))
        }.onFailure {note.text="无法打开分享："+it.message}
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putString("from",period.first);out.putString("to",period.second);out.putString("file",file?.absolutePath);out.putInt("page",index)
        out.putString("save_source",saveSource?.absolutePath)
        if(::filter.isInitialized)out.putInt("filter",selectedFilter)
        if(::query.isInitialized)out.putString("keyword",query.text.toString())
        if(::charts.isInitialized)listOf(charts,details,timelines,avatars).forEach {out.putBoolean(it.id.toString(),it.isChecked)}
        super.onSaveInstanceState(out)
    }
    override fun onDestroy() {
        token++;if(::preview.isInitialized)preview.setImageDrawable(null);displayed?.recycle();displayed=null
        io.execute {renderer?.close();renderFile?.close();renderer=null;renderFile=null};io.shutdown();super.onDestroy()
    }
    companion object {
        fun equipment(context: Context,id: Long) {
            context.startActivity(Intent(context,ReportActivity::class.java).putExtra("kind","equipment").putExtra("booking",id))
        }
        fun history(context: Context,filter: String="all",keyword: String="") {context.startActivity(Intent(context,ReportActivity::class.java).putExtra("kind","history").putExtra("filter",filter).putExtra("keyword",keyword))}
        fun single(context: Context,id: String) {context.startActivity(Intent(context,ReportActivity::class.java).putExtra("kind","history").putExtra("record_id",id))}
        fun experiments(context: Context,ids: List<String>) {context.startActivity(Intent(context,ReportActivity::class.java).putExtra("kind","experiment").putStringArrayListExtra("experiment_ids",ArrayList(ids)))}
    }
}
