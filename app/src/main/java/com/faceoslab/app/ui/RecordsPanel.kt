package com.faceoslab.app.ui

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.GradientDrawable
import androidx.core.view.WindowCompat
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import com.faceoslab.app.R
import com.faceoslab.app.data.VerificationHistory
import java.time.LocalDate
import java.util.concurrent.Executor

internal class RecordsPanel(
    host:Activity,private val disk:Executor,private val history:VerificationHistory,
    private val open:(String)->Unit
):RecordViews(host) {
    private fun <T:View> v(id:Int)=host.findViewById<T>(id)
    private val summary=v<LinearLayout>(R.id.records_summary)
    private val list=v<LinearLayout>(R.id.records_list)
    private val more=v<Button>(R.id.records_more)
    private val numbers=mutableListOf<TextView>()
    private val date=text("",12,0xffede3ff.toInt())
    private var day:LocalDate?=null
    private var limit=30
    private var matches=emptyList<Bundle>()
    private var lastQuery=""
    private var lastFilter="all"
    private var generation=0
    private val shell=v<View>(R.id.records_shell)
    private val nav=v<View>(R.id.nav_records).parent as LinearLayout
    private val oldNav=nav.background
    private val oldSelected=v<View>(R.id.nav_records).background
    private val oldPeople=v<View>(R.id.nav_people).background
    private val oldEquipment=v<View>(R.id.nav_home).background
    private val oldSystem=v<View>(R.id.nav_system).background
    private var darkHeader=false
    private val paper=0xfff7f6fc.toInt()
    private var showing=false
    private val headerStrip=rounded(paper,0)
    private val pageBackground=LayerDrawable(arrayOf(rounded(paper,0),headerStrip)).apply {
        setLayerGravity(1,Gravity.TOP or Gravity.FILL_HORIZONTAL)
    }
    private val topColor=0xff382451.toInt()
    init {
        shell.background=pageBackground
        v<Button>(R.id.records_export).apply {
            background=surface(0xff65488c.toInt(),20)
            minimumHeight=dp(36);minHeight=dp(36);pad(14,7)
            setTypeface(Typeface.DEFAULT,Typeface.BOLD)
        }
        for(id in listOf(R.id.record_query,R.id.equipment_record_query,R.id.record_filter)) {
            v<View>(id).apply {
                background=rounded(white,15).apply {setStroke(dp(1),0xffe9e5f2.toInt())}
                minimumHeight=dp(44)
                if(this is Button) {setTextColor(purple);setTypeface(Typeface.DEFAULT,Typeface.BOLD)}
            }
        }
        summary.addView(row().apply {
            addView(text("今日核验",14,white,true))
            addView(date.apply {setPadding(dp(12),0,0,0)})
        })
        summary.addView(row().apply {
            for((i,label) in listOf("总次数","已通过","未通过").withIndex()) {
                if(i>0)addView(View(host).apply { setBackgroundColor(0x50ffffff) },dp(1),dp(44))
                addView(col().apply {
                    if(i>0)setPadding(dp(16),0,0,0)
                    val number=text("—",33,white,true).apply {
                        maxLines=1
                        setAutoSizeTextTypeUniformWithConfiguration(13,33,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                    }
                    numbers.add(number)
                    addView(number)
                    addView(row().apply {
                        setPadding(0,dp(6),0,0)
                        if(i>0)addView(View(host).apply {
                            background=rounded(if(i==1)0xff98e3cf.toInt() else 0xffffb6c1.toInt())
                        },LinearLayout.LayoutParams(dp(7),dp(7)).apply {marginEnd=dp(6)})
                        addView(text(label,12,white))
                    })
                },weight())
            }
            setPadding(0,dp(10),0,0)
        },-1,-2)
        more.setOnClickListener {limit+=30;drawRows()}
    }
    fun visible(records:Boolean,people:Boolean,system:Boolean,equipment:Boolean) {
        showing=records
        darkHeader=people || system
        v<View>(R.id.nav_system).background=if(system)surface(pale,19) else oldSystem
        v<View>(R.id.nav_home).background=if(equipment)surface(pale,19) else oldEquipment
        val active=records || darkHeader || equipment
        v<View>(R.id.nav_people).background=if(people)surface(pale,19) else oldPeople
        nav.background=if(active)rounded(white,24) else oldNav
        v<View>(R.id.nav_records).background=if(records)surface(pale,19) else oldSelected
        nav.elevation=dp(if(active)2 else 10).toFloat()
        if(android.os.Build.VERSION.SDK_INT>=28) {
            nav.outlineAmbientShadowColor=if(active)0x446a4898 else android.graphics.Color.BLACK
            nav.outlineSpotShadowColor=if(active)0x326a4898 else android.graphics.Color.BLACK
        }
        updateStatus()
    }
    private fun updateStatus() {
        val dark=darkHeader || (showing && summary.isVisible)
        WindowCompat.getInsetsController(host.window,host.window.decorView).isAppearanceLightStatusBars=!dark
        if(android.os.Build.VERSION.SDK_INT<35) {
            @Suppress("DEPRECATION")
            host.window.statusBarColor=if(dark)topColor else host.getColor(R.color.fol_background)
        }
    }
    fun select(category:String) {
        val checks=category=="checks"
        summary.isVisible=checks
        updateStatus()
        v<View>(R.id.records_export).isVisible=checks
        v<TextView>(R.id.records_title).setTextColor(if(checks)white else ink)
        v<Button>(R.id.records_back).apply {
            compoundDrawableTintList=android.content.res.ColorStateList.valueOf(if(checks)white else ink)
            setPadding(0,dp(15),0,dp(15))
        }
        val top=if(checks)topColor else 0xffebe4fc.toInt()
        headerStrip.setColor(top)
        pageBackground.setLayerHeight(1,shell.paddingTop)
        shell.invalidate()
        v<View>(R.id.records_banner).background=wave(checks,true)
        v<LinearLayout>(R.id.record_verifications).clipChildren=false
        v<LinearLayout>(R.id.records_sheet).clipChildren=false
        v<View>(R.id.records_sheet).background=if(checks)rounded(paper,29) else
            LayerDrawable(arrayOf(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xfff0ecfb.toInt(),paper)))).apply {
                setLayerGravity(0,Gravity.TOP or Gravity.FILL_HORIZONTAL)
                setLayerHeight(0,dp(174))
            }
        for((key,id) in listOf("applications" to R.id.records_applications,
            "checks" to R.id.records_checks,"usage" to R.id.records_usage)) {
            v<Button>(id).apply {
                isSelected=category==key
                background=if(isSelected)LayerDrawable(arrayOf(rounded(purple,2))).apply {
                    setLayerSize(0,dp(27),dp(4))
                    setLayerGravity(0,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                } else null
                setTextColor(if(isSelected)purple else muted)
                setTypeface(Typeface.DEFAULT,if(isSelected)Typeface.BOLD else Typeface.NORMAL)
                textSize=16f;pad(3,9)
            }
        }
    }
    fun refreshSummary() {
        val today=LocalDate.now(recordZone)
        day=today
        date.text=System.currentTimeMillis().stamp("M 月 d 日   E")
        val request=++generation
        disk.execute {
            val counts=runCatching {history.totals(today.atStartOfDay(recordZone).toInstant().toEpochMilli(),
                today.plusDays(1).atStartOfDay(recordZone).toInstant().toEpochMilli())}.getOrNull()
            host.runOnUiThread {
                if(host.isDestroyed || generation!=request)return@runOnUiThread
                val values=counts?.let { (total,passed)->listOf(total,passed,total-passed) }
                numbers.forEachIndexed { i,view -> view.text=values?.get(i)?.toString() ?: "—" }
            }
        }
    }
    fun checkDate() {
        if(day!=LocalDate.now(recordZone)) { refreshSummary();drawRows() }
    }
    fun show(rows:List<Bundle>,filter:String,query:String) {
        if(query!=lastQuery || filter!=lastFilter) {
            lastQuery=query;lastFilter=filter;limit=30
        }
        v<Button>(R.id.record_filter).text=when(filter){"pass"->"已通过";"fail"->"未通过";else->"筛选"}
        matches=rows.asReversed().filter {
            (filter=="all" || it.getBoolean("passed")== (filter=="pass")) &&
                (query.isEmpty() || it.getBoolean("passed") && it.getString("note").orEmpty().contains(query,true))
        }
        val filtered=query.isNotEmpty() || filter!="all"
        v<View>(R.id.records_empty).isVisible=matches.isEmpty()
        v<TextView>(R.id.records_empty_title).text=if(filtered)"没有匹配的记录" else "暂无核验记录"
        v<TextView>(R.id.records_empty_hint).text=if(filtered)"试试其他姓名或切换筛选条件" else "完成一次核验后，在这里查看结果"
        v<View>(R.id.records_limit).isVisible=rows.size>=500
        drawRows()
    }
    private fun drawRows() {
        list.clipChildren=false
        list.removeAllViews()
        list.isVisible=matches.isNotEmpty()
        val groups=matches.groupBy { it.getLong("recorded_at_ms").recordTime().toLocalDate() }
        for(group in groups.values)for((index,item) in group.withIndex()) {
            if(list.childCount>=limit)break
            val at=item.getLong("recorded_at_ms")
            list.addView(col().apply {
                clipChildren=false
                if(index==0)addView(heading(dayLabel(at),"${group.size} 次核验"))
                addView(entry(item,at,index==0,index==group.lastIndex),-1,-2)
            },-1,-2)
        }
        more.isVisible=matches.size>limit
    }
    private fun entry(item:Bundle,at:Long,first:Boolean,last:Boolean)=row().apply {
        clipChildren=false
        val pass=item.getBoolean("passed")
        val name=item.getString("note")?.takeIf { pass && it.isNotBlank() }
        val purpose=item.useLabel()
        val title=name ?: if(pass)"已确认身份" else "身份未确认"
        val note=if(pass || item.reason()==title)purpose else purpose+" · "+item.reason()
        val state=if(pass)"已通过" else "未通过"
        addView(text(at.stamp("HH:mm"),13,ink,true).apply { gravity=Gravity.START or Gravity.CENTER_VERTICAL },dp(45),-2)
        addView(FrameLayout(host).apply {
            addView(col().apply {
                for(hide in listOf(first,last))addView(View(host).apply {
                    if(!hide)setBackgroundColor(0xffdacfed.toInt())
                },LinearLayout.LayoutParams(dp(1),0,1f))
            },FrameLayout.LayoutParams(dp(1),-1,Gravity.CENTER))
            addView(View(host).apply {
                background=rounded(if(pass)purple else red).apply { setStroke(dp(2),white) }
            },FrameLayout.LayoutParams(dp(11),dp(11),Gravity.CENTER))
        },dp(19),-1)
        addView(row().apply {
            background=surface(white,17);minimumHeight=dp(69);pad(12,10);softShadow()
            addView(photo(name,36,disk),dp(36),dp(36))
            addView(col().apply {
                setPadding(dp(10),0,0,0)
                addView(row().apply {
                    addView(text(title,15,ink,true).apply { short() },weight())
                    addView(chip(state))
                },-1,-2)
                addView(text(note,12,muted).apply {setPadding(0,dp(4),0,0)})
            },weight())
            isFocusable=true
            contentDescription=at.stamp("HH:mm:ss")+"，$title，$note，$state，查看核验详情"
            setOnClickListener { item.getString("record_id")?.let(open) }
        },weight().apply {setMargins(dp(5),dp(4),0,dp(5))})
    }
}
