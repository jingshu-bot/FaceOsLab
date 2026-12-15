package com.faceoslab.app.ui

import android.app.Activity
import android.graphics.drawable.LayerDrawable
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.faceoslab.app.R
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.data.VerificationHistory
import java.text.Collator
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.Executor

internal data class Person(val name:String,val count:Int,val last:Long?) {
    val sample get()=name.startsWith("公开样例 · ")
    fun recent():String {
        val ms=last ?: return "暂无核验记录"
        val today=LocalDate.now(recordZone)
        return when(ms.recordTime().toLocalDate()) {
            today -> "今天  "+ms.stamp("HH:mm")
            today.minusDays(1) -> "昨天  "+ms.stamp("HH:mm")
            else -> ms.stamp("yyyy/MM/dd  HH:mm")
        }
    }
}

internal class PeoplePanel(
    host:Activity,private val disk:Executor,private val history:VerificationHistory,
    samples:(List<String>)->Unit,private val record:(String)->Unit,private val delete:(String)->Unit
):RecordViews(host) {
    private fun <T:View> v(id:Int)=host.findViewById<T>(id)
    private val box=v<LinearLayout>(R.id.people_list)
    private val query=v<EditText>(R.id.people_query)
    private val count=v<TextView>(R.id.people_count)
    private val total=v<TextView>(R.id.people_templates)
    private val store=FaceStore(host)
    private var profiles=emptyList<Person>()
    private var byName=false
    private var generation=0
    private val names=Collator.getInstance(Locale.CHINA)
    init {
        val shell=v<View>(R.id.people_shell)
        shell.background=LayerDrawable(arrayOf(rounded(0xfff7f6fc.toInt(),0),rounded(0xff382451.toInt(),0))).apply {
            setLayerGravity(1,Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerHeight(1,shell.paddingTop)
        }
        v<View>(R.id.people_banner).background=wave(true,true)
        v<View>(R.id.people_sheet).background=rounded(0xfff7f6fc.toInt(),29)
        v<Button>(R.id.enroll).apply {
            background=surface(white,20);minHeight=dp(38);minimumHeight=dp(38)
            pad(13,6);textSize=13f;setTextColor(purple);setTypeface(typeface,1)
        }
        v<Button>(R.id.people_samples).apply {
            pad(4,4);setTextColor(purple)
            setOnClickListener {samples(profiles.filter {it.sample}.map {it.name})}
        }
        query.background=rounded(white,15).apply {setStroke(dp(1),0xffe9e5f2.toInt())}
        query.doAfterTextChanged {render()}
        v<Button>(R.id.people_sort).apply {
            background=surface(white,14)
            setOnClickListener {
                LabSurface(host).choose("人员排序",listOf(
                    "最近核验优先" to "最近有核验记录的人员排在前面",
                    "按姓名排序" to "根据人员姓名排列档案"),if(byName)1 else 0) {
                    byName=it==1;render()
                }
            }
        }
    }
    fun refresh() {
        val version=++generation
        disk.execute {
            val result=runCatching {
                val last=history.latestByPerson()
                store.templates().map { (name,list)->Person(name,list.size,last[name]) }
            }
            host.runOnUiThread {
                if(host.isDestroyed || version!=generation)return@runOnUiThread
                result.onSuccess {
                    profiles=it
                    val people=it.filterNot {p->p.sample}
                    val label="${people.size} 人"
                    count.text=SpannableString(label).apply {
                        setSpan(RelativeSizeSpan(.43f),label.length-1,label.length,0)
                    }
                    total.text="共 ${people.sumOf {p->p.count}} 份人脸模板"
                    v<View>(R.id.people_search).isVisible=people.size>1
                    if(people.size<=1 && query.text.isNotEmpty())query.setText("") else render()
                }.onFailure {
                    count.text="—";total.text="档案读取失败"
                    box.removeAllViews()
                    box.addView(text("点击重新读取",15,purple,true).apply {
                        pad(20,25);gravity=Gravity.CENTER;background=surface()
                        setOnClickListener {refresh()}
                    },-1,-2)
                }
            }
        }
    }
    fun open(name:String) {
        val p=profiles.find {it.name==name} ?: return
        RecordDialogs(host,disk).person(p,history,record,delete)
    }
    private fun render() {
        box.removeAllViews()
        val local=profiles.filterNot {it.sample}
        if(local.isEmpty()) {
            box.addView(col().apply {
                background=surface(white,23);gravity=Gravity.CENTER_HORIZONTAL;pad(18,34);softShadow()
                addView(ImageView(host).apply {setImageResource(R.drawable.fol_color_users)},dp(70),dp(70))
                addView(text("还没有人员档案",19,ink,true).apply {pad(0,12)},-2,-2)
                addView(text("录入正脸、左转和右转，建立第一份档案",13,muted).apply {gravity=Gravity.CENTER})
                addView(text("录入第一位人员",15,white,true).apply {
                    background=rounded(purple);gravity=Gravity.CENTER;pad(12,14)
                },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(26)})
                setOnClickListener {v<Button>(R.id.enroll).performClick()}
            },-1,-2)
            return
        }
        if(local.size==1) {
            val p=local.single()
            box.addView(col().apply {
                gravity=Gravity.CENTER_HORIZONTAL;background=surface(white,23);softShadow();pad(18,25)
                addView(portrait(p.name,disk),dp(118),dp(118))
                addView(text(p.name,22,ink,true).apply {pad(0,13);gravity=Gravity.CENTER})
                val time=if(p.last==null)p.recent() else "最近核验  "+p.recent()
                addView(text("${p.count} 份模板   ·   "+time,13,muted).apply {gravity=Gravity.CENTER})
                addView(text("查看人员档案",15,purple,true).apply {
                    background=rounded(pale,14);pad(6,12);gravity=Gravity.CENTER
                },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(22)})
                isFocusable=true;setOnClickListener {open(p.name)}
            },-1,-2)
            return
        }
        val alphabetical=compareBy<Person,String>(names){it.name}
        val sorted=if(byName)alphabetical else compareByDescending<Person>{it.last}.then(alphabetical)
        val rows=local.filter {it.name.contains(query.text.toString().trim(),true)}.sortedWith(sorted)
        if(rows.isEmpty()) {
            box.addView(text("未找到匹配的人员",15,muted).apply {pad(12,34);gravity=Gravity.CENTER})
        }
        for(p in rows) {
            val card=row().apply {
                minimumHeight=dp(86);background=surface(white,19);softShadow();pad(14,13)
                addView(photo(p.name,48,disk),dp(48),dp(48))
                addView(col().apply {
                    pad(12,0)
                    addView(text(p.name,16,ink,true).apply {short()})
                    addView(text(if(p.last==null)p.recent() else "最近核验  "+p.recent(),12,muted)
                        .apply {setPadding(0,dp(8),0,0)})
                },weight())
                addView(text("${p.count} 份模板",12,purple,true).apply {
                    background=rounded(pale,13);pad(10,6)
                })
                addView(text("  ›",19,muted))
                isFocusable=true;setOnClickListener {open(p.name)}
            }
            box.addView(card,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(12)})
        }
    }
}
