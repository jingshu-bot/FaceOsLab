package com.faceoslab.app.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.faceoslab.app.R
import android.graphics.BitmapFactory
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.data.PublicSamples

/** Presentation only: routing, input filtering, and views derived from existing engine events. */
class GlassUiController(
    private val activity: ComponentActivity,
    disk: java.util.concurrent.Executor,
    history: com.faceoslab.app.data.VerificationHistory,
    private val eventSnapshot: () -> List<Bundle>,
    initialPage: String = "equipment",
    private val onPageChanged: (String) -> Unit = {},
    private val onImportSample: (String) -> Unit = {},
    private val onExportHistory: () -> Unit = {},
    private val onRecordDetail: (String)->Unit = {},
    private val onExportReport: (String,String)->Unit = {_,_->},
    private val requestNavigation: (String)->Unit = {},
    private val requestBack: ()->Unit = {},
    private val onEquipmentRecords: (String,String)->Unit = {_,_->},
    private val deletePerson: (String)->Unit = {}
) {
    private val pages = mapOf(
        "equipment" to R.id.equipmentPage,
        "home" to R.id.homePage, "verify" to R.id.verifyPage,
        "records" to R.id.records_shell, "system" to R.id.systemPage, "people" to R.id.people_shell,
        "tasks" to R.id.tasksPage,"task_detail" to R.id.taskDetailPage,"experiments" to R.id.experimentsPage
    )
    private val nav = mapOf(
        "equipment" to R.id.nav_home, "verify" to R.id.nav_verify, "people" to R.id.nav_people,
        "records" to R.id.nav_records, "system" to R.id.nav_system
    )
    var currentPage = ""; private set
    var recordsCategory = "checks"; private set
    private var detailReturn = "tasks"
    private var filter = "all"
    private val people=PeoplePanel(activity,disk,history,::showSamples,onRecordDetail,deletePerson)
    private val records=RecordsPanel(activity,disk,history,onRecordDetail)
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
    private inline fun <reified T : View> view(id: Int): T = activity.findViewById(id)
    private fun color(id: Int) = activity.getColor(id)
    private fun watch(id: Int, fn: (String) -> Unit) {
        view<TextView>(id).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { fn(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    init {
        nav.forEach { (name, id) -> view<Button>(id).setOnClickListener { requestNavigation(name) } }
        view<Button>(R.id.home_start).setOnClickListener { requestNavigation("verify") }
        view<Button>(R.id.home_people).setOnClickListener { showPage("people") }
        view<Button>(R.id.home_records).setOnClickListener { showPage("records") }
        view<Button>(R.id.home_all_records).setOnClickListener { showPage("records") }
        view<Button>(R.id.home_settings).setOnClickListener { view<Button>(R.id.settings).performClick() }
        for (id in listOf(R.id.verify_back, R.id.records_back, R.id.people_back)) {
            view<Button>(id).setOnClickListener { requestBack() }
        }
        view<Button>(R.id.home_help).setOnClickListener {
            AlertDialog.Builder(activity).setTitle("欢迎使用 Face OS Lab")
                .setMessage("先录入人员，再点击开始核验。默认单次模式：通过、未通过或超时后停止，每轮只保存一条最终记录；主动停止不记失败。记录可重开查看并导出 PDF。\n\n连续模式需在核验页主动选择：通过后等待换人，未通过仍停止。\n\n录入单独采集三个角度并保存特征和头像，不生成核验记录。系统与实验用于观察任务、比较配置，不会替代现场核验。公开样例需主动导入，照片不代表活体通过。")
                .setPositiveButton("知道了",null).show()
        }
        view<Button>(R.id.record_filter).setOnClickListener { showFilter() }
        view<Button>(R.id.records_export).setOnClickListener {
            RecordDialogs(activity,disk).export(onExportHistory) {
                onExportReport(filter,view<EditText>(R.id.record_query).text.toString().trim())
            }
        }
        view<TextView>(R.id.demo_cases).setOnClickListener { showCases() }
        listOf("applications" to R.id.records_applications,"checks" to R.id.records_checks,"usage" to R.id.records_usage).forEach { (category,id) ->
            view<Button>(id).setOnClickListener { selectRecords(category) }
        }
        watch(R.id.equipment_record_query) {
            if(recordsCategory!="checks") onEquipmentRecords(recordsCategory,it.trim())
        }
        watch(R.id.record_query) { renderRecords() }
        activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                requestBack()
            }
        })
        showPage(initialPage)
    }
    fun showPage(name: String) {
        val requested=if(name=="home")"equipment" else name
        val target = if (pages.containsKey(requested)) requested else "equipment"
        if(target=="task_detail" && currentPage!="task_detail") detailReturn=currentPage.ifBlank {"tasks"}
        pages.forEach { (key,id) ->
            val page = view<View>(id)
            page.visibility = if (key == target || key == "verify") View.VISIBLE else View.GONE
            page.alpha = if (key == "verify" && target != "verify") 0f else 1f
            page.importantForAccessibility = if (key == target) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (page is ViewGroup) page.descendantFocusability = if (key == target)
                ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        // Keep TextureView attached so CameraX can create its surface before the verify page opens.
        nav.forEach { (key,id) -> view<Button>(id).isSelected = key == target ||
            (key=="system" && target in setOf("tasks","experiments")) ||
            (target=="task_detail" && key==if(detailReturn=="records")"records" else "system") }
        val immersive=target=="experiments"
        (view<View>(R.id.nav_system).parent as View).visibility=if(immersive)View.GONE else View.VISIBLE
        val shell=view<View>(R.id.experimentsPage).parent as View
        val params=shell.layoutParams as FrameLayout.LayoutParams
        val margin=if(immersive)0 else dp(86)
        if(params.bottomMargin!=margin) {params.bottomMargin=margin;shell.layoutParams=params}
        val previousPage=currentPage
        currentPage = target
        records.visible(target=="records",target=="people",target=="system",target=="equipment")
        if(previousPage!=target) onPageChanged(target)
        if(target=="people")people.refresh()

    }
    fun parentOfDetail()=detailReturn
    fun save(out: Bundle) {
        out.putString("detail_return",detailReturn)
        out.putString("record_filter",filter)
    }
    fun restore(saved: Bundle?) {
        detailReturn=saved?.getString("detail_return") ?: detailReturn
        filter=saved?.getString("record_filter") ?: filter
        renderRecords()
    }
    fun selectRecords(category: String) {
        if(recordsCategory!=category)view<ScrollView>(R.id.recordsPage).scrollTo(0,0)
        recordsCategory=category.takeIf {it in setOf("checks","applications","usage")} ?: "checks"
        val checks=recordsCategory=="checks"
        view<View>(R.id.record_verifications).visibility=if(checks)View.VISIBLE else View.GONE
        view<View>(R.id.equipment_records).visibility=if(checks)View.GONE else View.VISIBLE
        view<View>(R.id.equipment_record_query).visibility=if(checks)View.GONE else View.VISIBLE
        records.select(recordsCategory)
        if(currentPage!="records")return
        if(checks)refreshRecords()
        else onEquipmentRecords(recordsCategory,view<EditText>(R.id.equipment_record_query).text.toString().trim())
    }
    fun refreshRecords() {
        if(currentPage=="records" && recordsCategory=="checks") {
            records.refreshSummary()
            renderRecords()
        }
    }
    fun checkRecordDate() {
        if(currentPage=="records" && recordsCategory=="checks")records.checkDate()
    }
    fun refreshPeople() { if(currentPage=="people")people.refresh() }
    private fun label(text: String,size: Float = 14f,muted: Boolean = false) = TextView(activity).apply {
        this.text=text;textSize=size;setTextColor(color(if (muted) R.color.fol_secondary else R.color.fol_text))
    }
    private fun icon(res: Int,size: Int = 32) = ImageView(activity).apply {
        setImageResource(res);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams=LinearLayout.LayoutParams(dp(size),dp(size)).apply { marginEnd=dp(12) }
    }
    private fun avatar(name: String,size: Int=44): ImageView = icon(R.drawable.fol_color_profile,size).apply {
        val image=PersonAvatar.load(activity,name)
        if(image!=null) setImageBitmap(image)
        scaleType=ImageView.ScaleType.CENTER_CROP
        setBackgroundResource(R.drawable.fol_glass_card);clipToOutline=true
        contentDescription="$name 的头像"
    }
    private fun card(): LinearLayout = LinearLayout(activity).apply {
        orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
        setPadding(dp(14),dp(14),dp(14),dp(14));setBackgroundResource(R.drawable.fol_glass_card)
        elevation=dp(2).toFloat()
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) }
    }
    private fun renderRecords() {
        if(currentPage=="records" && recordsCategory=="checks")
            records.show(eventSnapshot(),filter,view<EditText>(R.id.record_query).text.toString().trim())
    }
    private fun showSamples(names:List<String>) {
        val box=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),0,dp(18),dp(10))
        }
        val dialog=AlertDialog.Builder(activity).setView(ScrollView(activity).apply { addView(box) })
            .setPositiveButton("关闭",null).create()
        for(name in names) {
            val row=card()
            row.addView(avatar(name,44))
            row.addView(label(name+"\n查看已导入档案"))
            row.setOnClickListener {dialog.dismiss();people.open(name)}
            box.addView(row)
        }
        box.addView(label("公开人像案例",16f).apply { setPadding(0,dp(16),0,dp(8));setTypeface(typeface,1) })
        box.addView(label("公开授权图片，可查看来源并导入演示模板；不生成核验记录。",12f,true).apply { setPadding(0,0,0,dp(12)) })
        PublicSamples.all.forEach { sample ->
            val row=card()
            val image=icon(R.drawable.fol_color_profile,56).apply {
                activity.assets.open(sample.asset).use { setImageBitmap(BitmapFactory.decodeStream(it)) }
                scaleType=ImageView.ScaleType.CENTER_CROP
                contentDescription=sample.name+" 公开人像"
            }
            row.addView(image)
            val text=LinearLayout(activity).apply {
                orientation=LinearLayout.VERTICAL;layoutParams=LinearLayout.LayoutParams(0,-2,1f)
            }
            text.addView(label(sample.name,14f));text.addView(label(sample.credit,10f,true))
            text.addView(label(if(names.contains(sample.name)) "已导入 · 点此查看来源" else "未导入 · 点此查看或导入",11f,true))
            row.addView(text);row.isClickable=true;row.isFocusable=true
            row.contentDescription="查看公开样例 "+sample.id
            row.setOnClickListener {
                val photo=ImageView(activity).apply {
                    activity.assets.open(sample.asset).use { setImageBitmap(BitmapFactory.decodeStream(it)) }
                    adjustViewBounds=true;maxHeight=dp(280);scaleType=ImageView.ScaleType.FIT_CENTER
                }
                AlertDialog.Builder(activity).setTitle(sample.name).setView(photo)
                    .setMessage(sample.credit+"\n"+sample.source+"\n\n导入后可用于照片匹配演示。照片核验仍须经过活体检测，不能把样例导入当成活体通过。")
                    .setPositiveButton(if(names.contains(sample.name)) "已导入" else "导入样例模板") { _,_ ->
                        if(!names.contains(sample.name)) {dialog.dismiss();onImportSample(sample.id)}
                    }.setNegativeButton("关闭",null).show()
            }
            box.addView(row)
        }
        dialog.show()
    }
    private fun showCases() {
        val cases=listOf(
            "本人核验" to "先在人员管理录入经本人同意的人脸，再开始核验。默认单次模式：三帧一致通过后只产生一条记录并停止采集；下一次需要再次点击开始。",
            "陌生人未通过" to "由尚未录入的参与者面对摄像头。观察真实结果，身份无法确认应显示未通过；记录实际分数，不预设模型一定判断正确。",
            "公开照片与回放" to "先导入公开样例，再用另一设备展示其照片或视频。记录实际活体与身份结果；照片不因已经入库而跳过活体，不将误接受改写成通过演示结论。",
            "多人入镜" to "两人同时进入画面，系统应提示只允许单人；不要生成身份通过记录。调整为单人后重试。",
            "超时与取消" to "开始后保持无脸，12 秒后应新增一条超时记录。再开始并立即停止，取消不新增失败记录。",
            "连续模式换人" to "在核验页主动选择连续核验后点击开始。甲通过后继续低频监测，乙连续两次被识别为另一身份才启动新一轮；乙仍需三帧一致确认。未通过或超时仍停止。默认单次模式不会自动换人。",
            "重启与升级保留" to "先完成一轮，等记录页出现带时间的结果。彻底关闭应用再打开，应仍能看到相同记录；覆盖安装新版同样保留。卸载或清除应用数据会删除本地数据。",
            "头像与删除" to "新录入人员后查看头像，关闭重开仍应存在。旧版人员可能没有头像，不影响模板匹配；删除人员应同时删除其模板与头像，已有历史结果保留。"
        )
        with(LabSurface(activity)) {
            val p=Panel("演示与验收指南",true)
            var expanded:View?=null
            var previous:TextView?=null
            val tips=listOf("三帧一致后只新增一条记录，单次模式自动停止。","身份无法确认时显示未通过。",
                "检查是否被拦截，记录实际活体和身份结果。","提示仅限单人，不生成通过记录。",
                "超时新增一条记录，主动停止不新增失败记录。","换人后重新进行多帧确认。",
                "重启或覆盖安装后仍能找到原记录。","头像与模板移除，核验历史保留。")
            with(p.body) {
                note("共 8 项  ·  点击查看步骤和预期结果")
                for((group,ids) in listOf("一个人即可演示" to listOf(0,4,6,7),"需要其他参与者" to listOf(1,3,5),"需要照片或视频" to listOf(2))) {
                    addView(heading(group,"${ids.size} 项"));gap(4)
                    ids.forEach { i ->
                        block {
                            val title=pair(cases[i].first,"＋")
                            val sign=title.getChildAt(1) as TextView
                            val content=col().apply {
                                visibility=View.GONE
                                line();note("操作步骤",ink);note(cases[i].second)
                                block(pale){note("预期结果  ·  "+tips[i],purple)}
                            }
                            addView(content)
                            title.setOnClickListener {
                                val open=content.visibility!=View.VISIBLE
                                expanded?.visibility=View.GONE;previous?.text="＋"
                                if(open) {content.visibility=View.VISIBLE;sign.text="−";expanded=content;previous=sign}
                            }
                        }
                    }
                }
            }
            p.show()
        }
    }
    private fun showFilter() {
        val keys=listOf("all","pass","fail")
        LabSurface(activity).choose("核验记录筛选",listOf("全部" to "重置核验结果筛选","已通过" to "只看成功核验","未通过" to "查看失败与超时"),
            keys.indexOf(filter),"筛选后保留当前姓名搜索。") {filter=keys[it];renderRecords()}
    }
}
