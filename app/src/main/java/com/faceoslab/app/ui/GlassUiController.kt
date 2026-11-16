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

/** Presentation only: routing, input filtering, and views derived from existing engine events. */
class GlassUiController(
    private val activity: ComponentActivity,
    private val eventSnapshot: () -> List<Bundle>,
    private val templateNames: () -> List<String>,
    initialPage: String = "home"
) {
    private val pages = mapOf(
        "home" to R.id.homePage, "verify" to R.id.verifyPage,
        "records" to R.id.recordsPage, "system" to R.id.systemPage, "people" to R.id.peoplePage
    )
    private val nav = mapOf(
        "home" to R.id.nav_home, "verify" to R.id.nav_verify,
        "records" to R.id.nav_records, "system" to R.id.nav_system
    )
    var currentPage = "home"; private set
    private var filter = "all"
    private var lastResult = ""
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
        nav.forEach { (name, id) -> view<Button>(id).setOnClickListener { showPage(name) } }
        view<Button>(R.id.home_start).setOnClickListener { showPage("verify") }
        view<Button>(R.id.home_people).setOnClickListener { showPage("people") }
        view<Button>(R.id.home_records).setOnClickListener { showPage("records") }
        view<Button>(R.id.home_all_records).setOnClickListener { showPage("records") }
        view<Button>(R.id.home_settings).setOnClickListener { view<Button>(R.id.settings).performClick() }
        for (id in listOf(R.id.verify_back, R.id.records_back, R.id.people_back, R.id.system_back)) {
            view<Button>(id).setOnClickListener { showPage("home") }
        }
        view<Button>(R.id.home_help).setOnClickListener {
            AlertDialog.Builder(activity).setTitle("欢迎使用 Face OS Lab")
                .setMessage("从人员管理录入人脸，在核验页查看实时检测、活体与身份结果。系统页可查看运行状态、修改实验配置和导出数据。\n\n核验记录展示本次运行中的真实判定，不保存照片。")
                .setPositiveButton("知道了",null).show()
        }
        view<Button>(R.id.record_filter).setOnClickListener { showFilter(it) }
        watch(R.id.record_query) { renderRecords() }
        watch(R.id.result) { updateResult(it) }
        watch(R.id.status) {
            val pids = Regex("pid=(\\d+)").findAll(it).map { m -> m.groupValues[1] }.toList()
            view<TextView>(R.id.main_pid).text = pids.getOrNull(0) ?: "—"
            view<TextView>(R.id.ai_pid).text = pids.getOrNull(1) ?: "—"
            if (currentPage == "people") renderPeople()
        }
        activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentPage != "home") showPage("home")
                else { isEnabled = false; activity.onBackPressedDispatcher.onBackPressed() }
            }
        })
        showPage(initialPage)
    }
    fun showPage(name: String) {
        val target = if (pages.containsKey(name)) name else "home"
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
        nav.forEach { (key,id) -> view<Button>(id).isSelected = key == target || (target == "people" && key == "home") }
        currentPage = target
        if (target == "people") renderPeople()
        if (target == "home" || target == "records") renderRecords()
    }
    private fun updateResult(message: String) {
        if (message == lastResult) return
        lastResult = message
        val done = message.contains("相似度") || message.startsWith("已注册")
        val processing = !done && message.contains("活体分数")
        view<TextView>(R.id.verify_state_title).text = when {
            message.startsWith("已停止核验") -> "核验已停止"
            message.startsWith("已注册") -> "注册完成"
            done && message.contains("未知身份") -> "未能确认身份"
            done -> "识别完成"
            processing -> "正在核验"
            message.contains("权限") -> "开启相机"
            else -> "准备采集"
        }
        val selected = if (done) 2 else if (processing) 1 else 0
        val dots = listOf(R.id.step_dot_0,R.id.step_dot_1,R.id.step_dot_2)
        val labels = listOf(R.id.step_label_0,R.id.step_label_1,R.id.step_label_2)
        for (i in 0..2) {
            view<TextView>(dots[i]).setBackgroundResource(if (i == selected) R.drawable.fol_step_dot else R.drawable.fol_step_inactive)
            view<TextView>(dots[i]).setTextColor(if (i == selected) Color.WHITE else color(R.color.fol_secondary))
            view<TextView>(labels[i]).setTextColor(color(if (i == selected) R.color.fol_primary else R.color.fol_secondary))
        }
        if ((currentPage == "home" || currentPage == "records") && SystemClock.elapsedRealtime()-lastRefresh > 1500) renderRecords()
    }
    private data class Decision(val name: String,val detail: String,val passed: Boolean,val epoch: Long,val seq: Long)
    private fun decisions(): List<Decision> {
        return eventSnapshot().asReversed().asSequence().filter {
            val kind=it.getString("event");val name=it.getString("note").orEmpty()
            kind == "live_fail" || (kind == "recognized" && !name.startsWith("已注册") && !name.startsWith("姓名重复"))
        }.map {
            val recognized=it.getString("event") == "recognized"
            val name=if (recognized) it.getString("note").orEmpty() else "活体未通过"
            Decision(name,if (recognized) String.format(Locale.CHINA,"相似度 %.3f",it.getDouble("similarity"))
                else String.format(Locale.CHINA,"活体分数 %.3f",it.getDouble("score")),
                recognized && name.isNotBlank() && name != "未知身份",it.getLong("epoch"),it.getLong("seq"))
        }.distinctBy { it.epoch to it.seq }.take(30).toList()
    }
    private fun label(text: String,size: Float = 14f,muted: Boolean = false) = TextView(activity).apply {
        this.text=text;textSize=size;setTextColor(color(if (muted) R.color.fol_secondary else R.color.fol_text))
    }
    private fun icon(res: Int,size: Int = 32) = ImageView(activity).apply {
        setImageResource(res);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams=LinearLayout.LayoutParams(dp(size),dp(size)).apply { marginEnd=dp(12) }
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
            val row=card();row.addView(icon(R.drawable.fol_color_profile))
            val words=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL
                layoutParams=LinearLayout.LayoutParams(0,-2,1f) }
            words.addView(label(item.name).apply { setTypeface(typeface,1) })
            words.addView(label(item.detail,11f,true).apply { setPadding(0,dp(5),0,0) })
            row.addView(words)
            row.addView(label(if(item.passed) "已识别" else "未确认",11f).apply {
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
        if(currentPage == "records") {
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
            val row=card();row.addView(icon(R.drawable.fol_color_profile))
            val words=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
            words.addView(label(name).apply { setTypeface(typeface,1) })
            words.addView(label("本地人脸模板",11f,true).apply { setPadding(0,dp(5),0,0) })
            row.addView(words);box.addView(row)
        }
    }
    private fun showFilter(anchor: View) {
        popup?.dismiss()
        val content=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(8),dp(8),dp(8),dp(8)) }
        val window=PopupWindow(content,dp(168),ViewGroup.LayoutParams.WRAP_CONTENT,true)
        window.setBackgroundDrawable(activity.getDrawable(R.drawable.fol_glass_popup))
        window.elevation=dp(12).toFloat();window.isOutsideTouchable=true
        listOf("all" to "全部","pass" to "已识别","fail" to "未确认").forEach { (key,name) ->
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
