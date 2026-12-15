package com.faceoslab.app.ui

import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.faceoslab.app.R
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import android.graphics.BitmapFactory
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.data.PublicSamples

/** Presentation only: routing, input filtering, and views derived from existing engine events. */
class GlassUiController(
    private val activity: ComponentActivity,
    private val eventSnapshot: () -> List<Bundle>,
    private val templateNames: () -> List<String>,
    initialPage: String = "equipment",
    private val onPageChanged: (String) -> Unit = {},
    private val onImportSample: (String) -> Unit = {},
    private val onExportHistory: () -> Unit = {},
    private val onRecordDetail: (String)->Unit = {},
    private val onExportReport: (String,String)->Unit = {_,_->},
    private val requestNavigation: (String)->Unit = {},
    private val requestBack: ()->Unit = {},
    private val onEquipmentRecords: (String,String)->Unit = {_,_->},
    private val onPerson: (String)->Unit = {}
) {
    private val pages = mapOf(
        "equipment" to R.id.equipmentPage,
        "home" to R.id.homePage, "verify" to R.id.verifyPage,
        "records" to R.id.recordsPage, "system" to R.id.systemPage, "people" to R.id.peoplePage,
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
    private var lastPeople = emptyList<String>()
    private var peopleRendered = false
    private var lastRefresh = 0L
    private var popup: PopupWindow? = null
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
        for (id in listOf(R.id.verify_back, R.id.records_back, R.id.people_back, R.id.system_back)) {
            view<Button>(id).setOnClickListener { requestBack() }
        }
        view<Button>(R.id.home_help).setOnClickListener {
            AlertDialog.Builder(activity).setTitle("欢迎使用 Face OS Lab")
                .setMessage("先录入人员，再点击开始核验。默认单次模式：通过、未通过或超时后停止，每轮只保存一条最终记录；主动停止不记失败。记录可重开查看并导出 PDF。\n\n连续模式需在核验页主动选择：通过后等待换人，未通过仍停止。\n\n录入单独采集三个角度并保存特征和头像，不生成核验记录。系统与实验用于观察任务、比较配置，不会替代现场核验。公开样例需主动导入，照片不代表活体通过。")
                .setPositiveButton("知道了",null).show()
        }
        view<Button>(R.id.record_filter).setOnClickListener { showFilter(it) }
        view<Button>(R.id.history_export).setOnClickListener { onExportHistory() }
        view<Button>(R.id.record_pdf).setOnClickListener { onExportReport(filter,view<EditText>(R.id.record_query).text.toString()) }
        view<Button>(R.id.demo_cases).setOnClickListener { showCases() }
        listOf("applications" to R.id.records_applications,"checks" to R.id.records_checks,"usage" to R.id.records_usage).forEach { (category,id) ->
            view<Button>(id).setOnClickListener { selectRecords(category) }
        }
        watch(R.id.equipment_record_query) {
            if(recordsCategory!="checks") onEquipmentRecords(recordsCategory,it.trim())
        }
        watch(R.id.record_query) { renderRecords() }
        watch(R.id.result) {
            if ((currentPage=="home" || currentPage=="records") && SystemClock.elapsedRealtime()-lastRefresh>1500)
                renderRecords()
        }
        watch(R.id.status) {
            val pids = Regex("pid=(\\d+)").findAll(it).map { m -> m.groupValues[1] }.toList()
            view<TextView>(R.id.main_pid).text = pids.getOrNull(0) ?: "—"
            view<TextView>(R.id.ai_pid).text = pids.getOrNull(1) ?: "—"
            if (currentPage == "people") renderPeople()
        }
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
        popup?.dismiss()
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
        val previousPage=currentPage
        currentPage = target
        if(previousPage!=target) onPageChanged(target)
        if (target == "people") renderPeople()
        if (target == "home" || target == "records") renderRecords()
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
        recordsCategory=category.takeIf {it in setOf("checks","applications","usage")} ?: "checks"
        val checks=recordsCategory=="checks"
        view<View>(R.id.record_verifications).visibility=if(checks)View.VISIBLE else View.GONE
        view<View>(R.id.equipment_records).visibility=if(checks)View.GONE else View.VISIBLE
        view<View>(R.id.equipment_record_query).visibility=if(checks)View.GONE else View.VISIBLE
        listOf("applications" to R.id.records_applications,"checks" to R.id.records_checks,"usage" to R.id.records_usage).forEach {(key,id)->
            view<Button>(id).apply {
                isSelected=key==recordsCategory
                alpha=if(isSelected)1f else .55f
                setTypeface(typeface,if(isSelected)1 else 0)
            }
        }
        if(checks)renderRecords()
        else onEquipmentRecords(recordsCategory,view<EditText>(R.id.equipment_record_query).text.toString().trim())
    }
    fun setVerificationState(title: String,step: Int) {
        view<TextView>(R.id.verify_state_title).text=title
        val selected=step.coerceIn(0,2)
        val dots = listOf(R.id.step_dot_0,R.id.step_dot_1,R.id.step_dot_2)
        val labels = listOf(R.id.step_label_0,R.id.step_label_1,R.id.step_label_2)
        for (i in 0..2) {
            view<TextView>(dots[i]).setBackgroundResource(if (i == selected) R.drawable.fol_step_dot else R.drawable.fol_step_inactive)
            view<TextView>(dots[i]).setTextColor(if (i == selected) Color.WHITE else color(R.color.fol_secondary))
            view<TextView>(labels[i]).setTextColor(color(if (i == selected) R.color.fol_primary else R.color.fol_secondary))
        }
        if ((currentPage == "home" || currentPage == "records") && SystemClock.elapsedRealtime()-lastRefresh > 1500) renderRecords()
    }
    fun refreshRecords() { if(currentPage=="home" || currentPage=="records") renderRecords() }
    fun refreshPeople() { peopleRendered=false;if(currentPage=="people") renderPeople() }
    private data class Decision(val name: String,val detail: String,val passed: Boolean,val recordId: String,val person: String)
    private fun decisions(): List<Decision> {
        return eventSnapshot().asReversed().asSequence().filter {
            it.getString("event")=="verification_result"
        }.map {
            val decision=it.getString("decision")
            val passed=it.getBoolean("passed")
            val name=when(decision) {
                "passed" -> it.getString("note").orEmpty()
                "unknown" -> "身份未确认"
                "live_failed" -> "活体未通过"
                else -> "核验超时"
            }
            val description=if(decision=="passed" || decision=="unknown")
                String.format(Locale.CHINA,"相似度 %.3f",it.getDouble("similarity"))
                else if(decision=="live_failed") "本轮未能确认活体，请重新核验"
                else "未在规定时间内完成采集"
            val date=SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(Date(it.getLong("recorded_at_ms")))
            val use=com.faceoslab.app.equipment.purposeLabel(it.getString("purpose"),it.getLong("booking_id"))
            Decision(name,"$date · $use\n$description",passed,it.getString("record_id").orEmpty(),it.getString("note").orEmpty())
        }.distinctBy { it.recordId }.toList()
    }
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
    private fun render(containerId: Int,items: List<Decision>) {
        val box=view<LinearLayout>(containerId);box.removeAllViews()
        items.forEach { item ->
            val row=card();row.addView(avatar(item.person))
            row.isClickable=true;row.isFocusable=true;row.contentDescription="查看核验详情 "+item.recordId
            row.setOnClickListener { onRecordDetail(item.recordId) }
            val words=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL
                layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
            words.addView(label(item.name).apply { setTypeface(typeface,1) })
            words.addView(label(item.detail,11f,true).apply { setPadding(0,dp(5),0,0) })
            row.addView(words)
            row.addView(label(if(item.passed) "已通过" else "未通过",11f).apply {
                setTextColor(color(if(item.passed) R.color.fol_success else R.color.fol_danger))
                setPadding(dp(10),dp(5),dp(10),dp(5))
                setBackgroundResource(if(item.passed) R.drawable.fol_chip_success else R.drawable.fol_chip_failure)
            })
            box.addView(row)
        }
        box.visibility=if(items.isEmpty()) View.GONE else View.VISIBLE
    }
    private fun renderRecords() {
        lastRefresh=SystemClock.elapsedRealtime()
        val all=decisions()
        if(currentPage == "home") {
            render(R.id.recent_list,all.take(2))
            view<View>(R.id.recent_empty).visibility=if(all.isEmpty()) View.VISIBLE else View.GONE
        }
        if(currentPage == "records" && recordsCategory=="checks") {
            val query=view<EditText>(R.id.record_query).text.toString().trim()
            val matches=all.filter { (filter=="all" || it.passed == (filter=="pass")) && it.name.contains(query,ignoreCase=true) }
            render(R.id.records_list,matches)
            view<View>(R.id.records_empty).visibility=if(matches.isEmpty()) View.VISIBLE else View.GONE
        }
    }
    private fun renderPeople() {
        val names=templateNames()
        if(peopleRendered && names == lastPeople) return
        peopleRendered=true;lastPeople=names.toList()
        val box=view<LinearLayout>(R.id.people_list);box.removeAllViews()
        if(names.isEmpty()) {
            val row=card();row.addView(icon(R.drawable.fol_color_users,44))
            row.addView(label("暂无已注册人员\n点击新增人员，录入本人人脸",13f,true));box.addView(row)
        }
        names.forEach { name ->
            val row=card();row.addView(avatar(name,56))
            val words=LinearLayout(activity).apply {
                orientation=LinearLayout.VERTICAL;layoutParams=LinearLayout.LayoutParams(0,-2,1f)
            }
            words.addView(label(name).apply { setTypeface(typeface,1) })
            words.addView(label(if(name.startsWith("公开样例 · ")) "公开样例模板 · 相机核验仍检查活体" else "本地人脸模板与头像",11f,true).apply { setPadding(0,dp(5),0,0) })
            row.addView(words)
            row.isClickable=true;row.isFocusable=true
            row.contentDescription="查看人员资料 "+name
            row.setOnClickListener { onPerson(name) }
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
                        if(!names.contains(sample.name)) onImportSample(sample.id)
                    }.setNegativeButton("关闭",null).show()
            }
            box.addView(row)
        }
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
        AlertDialog.Builder(activity).setTitle("演示与验收案例")
            .setItems(cases.map { it.first }.toTypedArray()) { _,index ->
                AlertDialog.Builder(activity).setTitle(cases[index].first).setMessage(cases[index].second)
                    .setPositiveButton("知道了",null).show()
            }.setNegativeButton("关闭",null).show()
    }
    private fun showFilter(anchor: View) {
        popup?.dismiss()
        val content=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(8),dp(8),dp(8),dp(8)) }
        val window=PopupWindow(content,dp(168),ViewGroup.LayoutParams.WRAP_CONTENT,true)
        window.setBackgroundDrawable(activity.getDrawable(R.drawable.fol_glass_popup))
        window.elevation=dp(12).toFloat();window.isOutsideTouchable=true
        listOf("all" to "全部","pass" to "已通过","fail" to "未通过").forEach { (key,name) ->
            content.addView(label((if(filter==key) "✓  " else "    ")+name,14f).apply {
                gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),0,dp(12),0)
                layoutParams=LinearLayout.LayoutParams(-1,dp(48))
                if(filter==key) setBackgroundResource(R.drawable.fol_glass_selected)
                setOnClickListener { filter=key;window.dismiss();renderRecords() }
            })
        }
        popup=window;window.showAsDropDown(anchor,-dp(80),dp(8))
    }
}
