package com.faceoslab.app.equipment

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import com.faceoslab.app.R
import com.faceoslab.app.report.ReportActivity
import java.util.Locale
import java.util.concurrent.ExecutorService

class EquipmentController(
    private val activity: ComponentActivity,
    private val disk: ExecutorService,
    initial: Station,
    private val navigate: (String)->Unit,
    private val verify: (Booking)->Unit
) {
    private val main=Handler(Looper.getMainLooper())
    private val store=EquipmentStore(activity)
    private val page=activity.findViewById<ScrollView>(R.id.equipmentPage)
    private val content=page.getChildAt(0) as LinearLayout
    private val ink=0xff192e50.toInt()
    private val muted=0xff5c6d85.toInt()
    private val blue=0xff325cec.toInt()
    private val green=0xff087c6d.toInt()
    private val amber=0xffa95818.toInt()
    private val stage=StationView(activity)
    private val tabs=row()
    private val banner=text("正在读取预约…",13)
    private val list=column()
    private var busy=false
    private var closed=false
    private var deadline=Long.MAX_VALUE
    var station=initial
        private set

    init {
        val header=row()
        header.addView(text("光栈  /  共享设备",21,ink,true),weight())
        header.addView(button("调度实验") { comparison() })
        content.addView(header)
        content.addView(text("本机课程演示 · 设备为模拟，刷脸调用相机",12,muted))
        content.space(12)
        content.addView(tabs)
        content.space(10)
        content.addView(stage,LinearLayout.LayoutParams(-1,dp(218)))
        content.space(12)
        content.addView(banner)
        content.space(8)
        content.addView(list)
        showTabs()
    }

    private fun dp(n: Int)=(n*activity.resources.displayMetrics.density).toInt()
    private fun weight(w: Float=1f)=LinearLayout.LayoutParams(0,-2,w)
    private fun column()=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
    private fun row()=LinearLayout(activity).apply { gravity=Gravity.CENTER_VERTICAL }
    private fun LinearLayout.space(n: Int) {
        addView(Space(activity),LinearLayout.LayoutParams(dp(n),dp(n)))
    }
    private fun text(value: String, size: Int=14, color: Int=ink, bold: Boolean=false)=TextView(activity).apply {
        text=value
        textSize=size.toFloat()
        setTextColor(color)
        if(bold) typeface=Typeface.DEFAULT_BOLD
    }
    private fun button(title: String,primary: Boolean=false, click: ()->Unit)=Button(activity,null,0,
        if(primary) R.style.GlassButton else R.style.GlassSecondaryButton).apply {
        text=title
        textSize=13f
        isAllCaps=false
        minWidth=0
        setPadding(dp(7),dp(8),dp(7),dp(8))
        if(primary) {
            background=GradientDrawable().apply { setColor(blue);cornerRadius=dp(13).toFloat() }
            setTextColor(Color.WHITE)
        } else setTextColor(blue)
        setOnClickListener { if(!busy) click() }
    }
    private fun card()=column().apply {
        setPadding(dp(15),dp(14),dp(15),dp(14))
        setBackgroundResource(R.drawable.fol_glass_card)
        list.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
    }
    private fun showTabs() {
        tabs.removeAllViews()
        for(s in Station.entries) {
            if(tabs.childCount>0) tabs.space(5)
            tabs.addView(button(s.title,s==station) {
                station=s
                showTabs()
                list.removeAllViews()
                refresh()
            },weight())
        }
    }

    private var pendingRefresh: String?=null
    fun refresh(message: String="") {
        if(busy) {
            if(message.isNotEmpty())pendingRefresh=message
            return
        }
        change { message }
    }
    fun tick() {
        if(!busy && System.currentTimeMillis()>=deadline) refresh()
    }
    private fun change(action: EquipmentStore.(Station)->String) {
        if(busy || closed)return
        busy=true
        val selected=station
        disk.execute {
            val result=runCatching { store.action(selected) }
            val view=runCatching { store.snapshot(selected) }
            main.post {
                if(closed)return@post
                busy=false
                val message=result.getOrElse { it.message ?: "操作未完成" }
                view.onSuccess { render(it,message) }.onFailure {
                    deadline=Long.MAX_VALUE
                    banner.text="无法读取预约，请重试 · "+it.message
                    list.removeAllViews()
                    list.addView(button("刷新设备") { refresh() })
                }
                pendingRefresh?.let { pendingRefresh=null;refresh(it) }
            }
        }
    }
    fun close() {
        closed=true
        disk.execute { store.close() }
    }

    private fun render(board: Board, message: String) {
        deadline=board.open.flatMap { listOf(it.start,it.end) }.filter { it>board.now }.minOrNull() ?: Long.MAX_VALUE
        stage.bind(station,board)
        banner.text=message.ifBlank { when {
            board.offline -> "检修中 · 已暂停上机分配"
            board.current!=null -> "正在使用 · 到期自动归还，提前结束请点击归还"
            board.people.isEmpty() -> "先录入本人，再预约设备并登记培训资格"
            else -> "按预约开始时间排队，同一时段先申请者优先。排到后刷脸上机"
        } }
        banner.setTextColor(if(message.isNotEmpty() && !message.startsWith("上机成功")) muted else ink)
        list.removeAllViews()
        val actions=row()
        actions.addView(button(if(board.people.isEmpty()) "去录入人员" else "预约设备",true) {
            if(board.people.isEmpty()) navigate("people") else reserve(board)
        },weight())
        actions.space(6)
        actions.addView(button("培训资格") { training(board) },weight())
        actions.space(6)
        actions.addView(button(if(board.offline) "恢复设备" else "设备检修") {
            change { maintenance(it,!board.offline) }
        },weight())
        list.addView(actions)
        list.space(15)
        list.addView(text("使用与预约   "+board.open.size,17,ink,true))
        list.space(9)
        if(board.open.isEmpty()) {
            card().addView(text("暂无预约。可选择立即开始，也可预约稍后的时段。",13,muted))
        }
        val ordered=board.open.sortedBy { if(it.active) 0 else if(it==board.next) 1 else 2 }
        for(b in ordered) {
            val block=card()
            val top=row()
            val status=board.status(b)
            top.addView(text(b.name,16,ink,true),weight())
            top.addView(text(status,14,if(status in listOf("可上机","使用中"))green else amber,true))
            block.addView(top)
            block.space(5)
            block.addView(text(b.slot+"  ·  北京时间",12,muted))
            block.space(10)
            val controls=row()
            if(b.active) {
                controls.addView(button("结束使用并归还",true) {
                    confirm("归还 "+b.station.title,"确认结束 "+b.name+" 的本次使用？") {
                        change { finish(b.id,true) }
                    }
                },weight())
            } else {
                if(status=="可上机" || (status=="待培训" && b.eligible(board.now) && !board.offline && board.current==null)) {
                    controls.addView(button("刷脸上机",true) { verify(b) },weight())
                    controls.space(6)
                }
                controls.addView(button("取消预约") {
                    confirm("取消预约",b.name+" · "+b.slot) { change { finish(b.id,false) } }
                },weight())
            }
            block.addView(controls)
        }
        list.space(6)
        list.addView(text("最近使用",17,ink,true))
        list.space(8)
        if(board.recent.isEmpty())list.addView(text("归还后可查看本机最近 10 次使用并导出 PDF",13,muted))
        for(b in board.recent) {
            val history=row()
            val detail=column()
            detail.addView(text(b.name+" · "+b.state,14,ink,true))
            detail.addView(text(com.faceoslab.app.report.ReportWriter.date(b.entered)+"  /  "+Booking.duration(b.elapsed(board.now)),12,muted))
            history.addView(detail,weight())
            history.addView(button("使用单 PDF") { ReportActivity.equipment(activity,b.id) })
            card().addView(history)
        }
        list.space(14)
        list.addView(button("返回首页") { navigate("home") },LinearLayout.LayoutParams(-1,-2))
        if(message.isNotBlank())page.scrollTo(0,0)
    }

    private fun confirm(title: String,message: String, action: ()->Unit) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(message).setPositiveButton("确认") {_,_->action()}
            .setNegativeButton("取消",null).show()
    }

    private fun reserve(board: Board) {
        val names=board.people.keys.sorted()
        val box=column().apply { setPadding(dp(24),dp(8),dp(24),dp(10)) }
        fun pick(label: String, options: List<String>)=Spinner(activity).apply {
            box.addView(text(label,13,muted))
            adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,options)
            box.addView(this,LinearLayout.LayoutParams(-1,dp(50)))
        }
        val person=pick("预约人",names)
        val delay=pick("开始时间",listOf("现在","15 分钟后","30 分钟后","1 小时后"))
        val duration=pick("使用时长",listOf("15 分钟","30 分钟","60 分钟"))
        box.addView(text("预约不自动开机。需登记培训资格并在时段内刷脸。",12,muted))
        AlertDialog.Builder(activity).setTitle("预约"+station.title).setView(box)
            .setNegativeButton("取消",null).setPositiveButton("确认预约") {_,_->
                val name=names[person.selectedItemPosition]
                val offset=listOf(0,15,30,60)[delay.selectedItemPosition]
                val minutes=listOf(15,30,60)[duration.selectedItemPosition]
                change { reserve(it,name,board.people.getValue(name),offset,minutes) }
            }.show()
    }
    private fun training(board: Board) {
        if(board.people.isEmpty()) {navigate("people");return}
        val people=board.people.toList().sortedBy { it.first }
        val labels=people.map { (name,key)->name+if(key in board.trained)"    已培训" else "    待培训" }
        AlertDialog.Builder(activity).setTitle("本机演示 · "+station.title).setItems(labels.toTypedArray()) {_,i->
            val (name,key)=people[i]
            val grant=key !in board.trained
            confirm(if(grant)"登记培训通过" else "撤销培训资格",name+" · "+station.title+"\n仅模拟本机培训档案，已开始的使用不受影响。") {
                change { training(it,key,grant) }
            }
        }.setNegativeButton("关闭",null).show()
    }

    private fun comparison() {
        val box=column().apply { setPadding(dp(22),dp(8),dp(22),dp(18)) }
        box.addView(text("六个模拟任务争用一台设备，每次仅运行一个，执行中不抢占。数字越大优先级越高。",13,muted))
        box.space(8)
        box.addView(text("任务     到达 / 用时 / 优先级     单位为分钟",12,blue))
        box.addView(text(Dispatch.sample.joinToString("\n") { "   "+it.name+"          "+it.arrival+"   /   "+it.minutes+"   /   "+it.priority },13))
        val colors=intArrayOf(0xff3361d6.toInt(),0xff197c85.toInt(),0xff8157b7.toInt(),0xffa95818.toInt(),0xff425b83.toInt(),0xffa04471.toInt())
        for(policy in Dispatch.Policy.entries) {
            val slots=Dispatch.schedule(policy)
            box.space(14)
            box.addView(text(policy.label,15,ink,true))
            val bar=row()
            for(slot in slots) {
                val chip=text(slot.job.name,12,Color.WHITE,true)
                chip.gravity=Gravity.CENTER
                chip.setBackgroundColor(colors[slot.job.name[0]-'A'])
                bar.addView(chip,LinearLayout.LayoutParams(0,dp(31),slot.job.minutes.toFloat()))
            }
            box.addView(bar)
            box.addView(text(String.format(Locale.CHINA,"平均等待 %.1f 分钟   ·   最长 %d 分钟",
                slots.map { it.waitTime }.average(),slots.maxOf { it.waitTime }),12,muted))
        }
        box.space(14)
        box.addView(text("条宽表示用时。老化策略每等待 3 分钟提高一级，同分先到先得。本实验不占用预约设备。",12,muted))
        AlertDialog.Builder(activity).setTitle("单设备调度对照").setView(ScrollView(activity).apply { addView(box) })
            .setPositiveButton("完成",null).show()
    }
}
