package com.faceoslab.app.equipment

import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import com.faceoslab.app.R
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.report.ReportActivity
import com.faceoslab.app.report.ReportWriter
import java.util.Locale
import java.util.concurrent.ExecutorService

/** Business pages share one host, and retain the originating list when opening an application. */
class EquipmentController(
    private val activity: ComponentActivity,
    private val disk: ExecutorService,
    saved: Bundle?,
    private val navigate: (String)->Unit,
    private val verify: (Booking)->Unit,
    private val recordDetail: (String)->Unit
) {
    private val main=Handler(Looper.getMainLooper())
    private val store=EquipmentStore(activity)
    private val page=activity.findViewById<ScrollView>(R.id.equipmentPage)
    private val content=page.getChildAt(0) as LinearLayout
    private val recordBox=activity.findViewById<LinearLayout>(R.id.equipment_records)
    private val ink=0xff192e50.toInt()
    private val muted=0xff677a94.toInt()
    private val blue=0xff335fe5.toInt()
    private val green=0xff087c6d.toInt()
    private val amber=0xffa95818.toInt()
    private val stage=StationView(activity)
    private var busy=false
    private var closed=false
    private var pending=false
    private var version=0L
    private var resetScroll=false
    private val buttons=mutableListOf<Button>()
    private var notice: TextView?=null
    private var message=""
    private var boards=emptyMap<Station,Board>()
    private var rows=emptyList<Booking>()
    private var selected: Booking?=null
    private var deadline=Long.MAX_VALUE
    private var screen=saved?.getString("equipment_screen") ?: "overview"
    private var selectedId=saved?.getLong("equipment_id",-1) ?: -1
    private var origin=saved?.getString("equipment_origin") ?: "equipment"
    private var outcome=saved?.getBundle("equipment_outcome")
    private var recordCategory="applications"
    private var recordQuery=""
    var station=Station.entries.firstOrNull {it.name==saved?.getString("station")} ?: Station.SCAN
        private set

    private fun dp(n: Int)=(n*activity.resources.displayMetrics.density).toInt()
    private fun weight(w: Float=1f)=LinearLayout.LayoutParams(0,-2,w)
    private fun column()=LinearLayout(activity).apply {orientation=LinearLayout.VERTICAL}
    private fun row()=LinearLayout(activity).apply {gravity=Gravity.CENTER_VERTICAL}
    private fun LinearLayout.space(n: Int=12) {addView(Space(activity),LinearLayout.LayoutParams(dp(n),dp(n)))}
    private fun text(value: String,size: Int=14,color: Int=ink,bold: Boolean=false)=TextView(activity).apply {
        text=value;textSize=size.toFloat();setTextColor(color)
        if(bold)setTypeface(typeface,1)
    }
    private fun button(title: String,primary: Boolean=false,click: ()->Unit)=Button(activity,null,0,
        if(primary)R.style.GlassButton else R.style.GlassSecondaryButton).apply {
        text=title;textSize=14f;isAllCaps=false;minWidth=0
        setPadding(dp(12),dp(10),dp(12),dp(10))
        setTextColor(if(primary)Color.WHITE else blue)
        isEnabled=!busy
        setOnClickListener {if(!busy)click()}
        buttons.add(this)
    }
    private fun LinearLayout.action(title: String,primary: Boolean=false,click: ()->Unit) {
        space(10);addView(button(title,primary,click),LinearLayout.LayoutParams(-1,-2))
    }
    private fun block(parent: LinearLayout=content)=column().apply {
        setPadding(dp(16),dp(16),dp(16),dp(16));setBackgroundResource(R.drawable.fol_glass_card)
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
    }
    private fun header(title: String,subtitle: String,back: (() -> Unit)?=null) {
        if(back!=null) {
            content.addView(button("‹ 返回",false,back),LinearLayout.LayoutParams(-2,-2))
            content.space(8)
        }
        content.addView(text(title,24,ink,true))
        content.space(5);content.addView(text(subtitle,12,muted))
        notice=text(message,12,if(message.startsWith("已"))green else muted).also {
            it.setPadding(dp(12),dp(10),dp(12),dp(10))
            it.setBackgroundResource(R.drawable.fol_glass_surface)
            it.visibility=if(message.isBlank())View.GONE else View.VISIBLE
            content.addView(it,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
        }
    }
    private fun markBusy(value: Boolean) {
        busy=value
        buttons.forEach {it.isEnabled=!value}
        if(value)notice?.apply {text="正在处理，请稍候…";visibility=View.VISIBLE}
    }
    private fun work(action: EquipmentStore.()->Any? = {null},done: (Any?)->Unit = {}) {
        if(closed)return
        if(busy){pending=true;return}
        val atVersion=version
        markBusy(true)
        disk.execute {
            val result=runCatching {store.action()}
            val snapshot=runCatching {
                Triple(store.boards(),store.entries(),if(selectedId>0)store.get(selectedId) else null)
            }
            main.post {
                if(closed)return@post
                markBusy(false)
                snapshot.onSuccess {(all,list,b)->
                    boards=all;rows=list;selected=b
                    if(b!=null && b.id==selectedId && screen!="overview")station=b.station
                }
                if(result.isFailure)message=result.exceptionOrNull()?.message ?: "操作未完成，请重试"
                else if(version==atVersion)done(result.getOrNull())
                if(snapshot.isFailure)message="读取失败，请重试："+snapshot.exceptionOrNull()?.message
                deadline=boards.values.flatMap {it.open}.flatMap {listOf(it.start,it.end)}
                    .filter {it>System.currentTimeMillis()}.minOrNull() ?: Long.MAX_VALUE
                render();renderRecordRows()
                if(pending){pending=false;refresh()}
            }
        }
    }
    fun refresh(hint: String="") {
        if(hint.isNotBlank())message=hint
        work()
    }
    fun tick() {if(!busy && System.currentTimeMillis()>=deadline)refresh()}
    fun save(out: Bundle) {
        out.putString("station",station.name)
        out.putString("equipment_screen",screen)
        out.putLong("equipment_id",selectedId)
        out.putString("equipment_origin",origin)
        out.putBundle("equipment_outcome",outcome)
    }
    fun close(){closed=true;disk.execute {store.close()}}
    fun overview() {
        version++;resetScroll=true;screen="overview";origin="equipment";message="";outcome=null
        render();refresh()
    }
    private fun device(s: Station) {
        version++;resetScroll=true;station=s;screen="device";origin="equipment";message="";outcome=null
        render();refresh();page.scrollTo(0,0)
    }
    fun open(id: Long,from: String="equipment") {
        version++;resetScroll=true;selectedId=id;selected=rows.firstOrNull {it.id==id}
        selected?.let {station=it.station}
        screen="booking";origin=from;message="";outcome=null
        navigate("equipment");render();refresh();page.scrollTo(0,0)
    }
    fun returnToApplication(id: Long,hint: String="") {
        version++;resetScroll=true;selectedId=id;screen="booking";message=hint;outcome=null
        navigate("equipment");refresh();page.scrollTo(0,0)
    }
    fun result(id: Long,identity: Boolean,granted: Boolean,detail: String,record: String?,name: String) {
        version++;resetScroll=true;selectedId=id;screen="result";message=""
        outcome=Bundle().apply {
            putBoolean("identity",identity);putBoolean("granted",granted);putString("detail",detail)
            putString("record",record);putString("name",name);putLong("time",System.currentTimeMillis())
        }
        navigate("equipment");refresh();page.scrollTo(0,0)
    }
    fun back(): Boolean {
        when(screen) {
            "overview" -> return false
            "device" -> overview()
            "result" -> {screen="booking";outcome=null;version++;message="";render();refresh()}
            else -> if(origin=="records"){screen="overview";version++;navigate("records")}
                else device(station)
        }
        return true
    }
    private fun render() {
        if(!page.isShown)return
        val oldY=if(resetScroll)0 else page.scrollY
        resetScroll=false
        val atVersion=version
        buttons.clear()
        (stage.parent as? android.view.ViewGroup)?.removeView(stage)
        content.removeAllViews()
        when(screen) {
            "device" -> renderDevice()
            "booking" -> renderBooking()
            "result" -> renderResult()
            else -> renderOverview()
        }
        page.post {if(version==atVersion)page.scrollTo(0,oldY)}
    }
    private fun renderOverview() {
        header("设备工作台","光栈 · 本机模拟设备，刷脸核验使用真实相机")
        content.space(12)
        content.addView(text("选择设备 → 提交申请 → 排到后刷脸 → 使用与归还",12,blue))
        for(s in Station.entries) {
            val board=boards[s]
            val card=block()
            val top=row()
            top.addView(text(s.title,18,ink,true),weight())
            top.addView(text(if(board==null)"读取中" else if(board.offline)"检修中" else if(board.current!=null)"使用中" else "空闲",
                13,if(board?.offline==true)amber else green,true))
            card.addView(top);card.space(5)
            card.addView(text(s.code+" · "+s.sample,12,muted))
            if(s==Station.SCAN && board!=null) {
                card.space(12);stage.bind(s,board)
                card.addView(stage,LinearLayout.LayoutParams(-1,dp(165)))
            }
            card.space(8)
            card.addView(text(board?.current?.let {"当前使用："+it.name+" · 截止 "+it.slot.substringAfter(" — ")}
                ?: if(board?.offline==true)"暂停申请和分配" else "可选择时段申请，同一设备按序分配",12,muted))
            card.action("查看设备与申请 →",s==Station.SCAN){device(s)}
        }
        content.space(12)
        content.addView(text("未录入本人？请先到「人员」新增人员。",12,muted))
    }
    private fun renderDevice() {
        val board=boards[station]
        header(station.title,station.code+" · 设备详情与排队申请"){back()}
        if(board==null){content.action("重新读取"){refresh()};return}
        content.space();stage.bind(station,board)
        content.addView(stage,LinearLayout.LayoutParams(-1,dp(208)))
        val rule=block()
        rule.addView(text("使用规则",16,ink,true));rule.space(6)
        rule.addView(text("同一设备每次只分配给一人。按申请开始时间排序，同时间先提交者优先。等待不延长截止时间，申请成功不保证获得使用权。",12,muted))
        rule.action(if(board.people.isEmpty())"先录入人员" else if(board.offline)"设备检修中" else "提交上机申请",true) {
            if(board.people.isEmpty())navigate("people") else reserve(board)
        }
        if(board.offline && board.people.isNotEmpty())(rule.getChildAt(rule.childCount-1) as Button).isEnabled=false
        content.space(18)
        content.addView(text("当前使用与排队 · "+board.open.size,17,ink,true))
        if(board.open.isEmpty())block().addView(text("暂无申请。提交后可在「记录 → 申请」查看。",13,muted))
        for(b in board.open.sortedBy {if(it.active)0 else 1}) {
            val card=block()
            val line=row();line.addView(text(b.name,16,ink,true),weight())
            line.addView(text(board.status(b),13,if(board.status(b) in listOf("使用中","可上机"))green else amber,true))
            card.addView(line);card.space(5);card.addView(text(b.slot+" · 北京时间",11,muted))
            card.action(if(b.active)"查看本次使用" else "查看申请 A-"+b.id){open(b.id)}
        }
    }
    private fun renderBooking() {
        val b=selected
        header(if(b?.active==true)"本次使用" else if((b?.returned ?: 0L)>0)"设备使用单" else "上机申请",
            "申请 A-"+selectedId+" · "+station.title){back()}
        if(b==null){content.action("刷新申请"){refresh()};return}
        val board=boards[b.station] ?: return
        val status=board.status(b)
        val card=block()
        val name=row()
        val avatar=ImageView(activity).apply {
            PersonAvatar.load(activity,b.name)?.let {setImageBitmap(it)}
                ?: setImageResource(R.drawable.fol_color_profile)
            scaleType=ImageView.ScaleType.CENTER_CROP
        }
        name.addView(avatar,LinearLayout.LayoutParams(dp(44),dp(44)).apply {marginEnd=dp(12)})
        val words=column();words.addView(text(b.name,18,ink,true))
        words.addView(text(b.station.title+" · "+b.station.code,12,muted))
        name.addView(words,weight());name.addView(text(status,13,if(status in listOf("使用中","可上机","已归还","到期归还"))green else amber,true))
        card.addView(name);card.space(13)
        card.addView(text(b.slot+" · 北京时间",12,muted));card.space(9)
        card.addView(text(board.reason(b),13,ink))
        if(b.active) {
            content.space();stage.bind(b.station,board)
            content.addView(stage,LinearLayout.LayoutParams(-1,dp(196)))
            val timing=block()
            timing.addView(text("上机时间  "+ReportWriter.date(b.entered),12,muted))
            timing.space(6);timing.addView(text("实际占用计时见上方设备视图",13,blue))
            b.verification?.let {id->timing.action("查看关联核验"){recordDetail(id)}}
            content.action("结束使用并归还",true) {
                confirm("归还设备","确认结束 "+b.name+" 的本次使用？") {
                    work({finish(b.id,true)}) {
                        selected=it as Booking
                        message="已归还，设备已释放。可查看使用单并导出 PDF。"
                    }
                }
            }
        } else if(b.returned>0) {
            val times=block()
            times.addView(text("开始："+ReportWriter.date(b.entered),13))
            times.space(7);times.addView(text("归还："+ReportWriter.date(b.returned),13))
            times.space(7);times.addView(text("实际使用："+Booking.duration(b.elapsed(board.now)),16,blue,true))
            content.action("预览并导出使用单 PDF",true){ReportActivity.equipment(activity,b.id)}
            b.verification?.let {id->content.action("查看关联核验"){recordDetail(id)}}
            content.action("返回设备工作台"){overview()}
        } else if(b.pending) {
            if(status=="可上机")content.action("开始刷脸上机",true) {
                work({val current=snapshot(b.station);check(current.status(b)=="可上机"){current.reason(b)};get(b.id)}) {
                    val fresh=it as? Booking
                    if(fresh!=null)verify(fresh)
                }
            }
            else content.action("刷新申请状态",true){refresh()}
            content.action("取消本次申请") {
                confirm("取消申请",b.name+" · "+b.slot+"\n取消后如需使用，请重新提交申请。") {
                    work({finish(b.id,false)}) {selected=it as Booking;message="申请已取消"}
                }
            }
        } else content.action("重新申请本设备",true){device(b.station)}
    }
    private fun renderResult() {
        val result=outcome ?: run {screen="booking";renderBooking();return}
        val identity=result.getBoolean("identity")
        val granted=result.getBoolean("granted")
        header("本次上机结果",station.title+" · 申请 A-"+selectedId){back()}
        val card=block()
        card.addView(text(if(granted)"✓ 已获得设备使用权" else if(identity)"身份已确认，设备未分配" else "本次核验未通过",
            21,if(granted)green else amber,true))
        card.space(12)
        card.addView(text("识别结果："+result.getString("name").orEmpty(),14))
        card.space(7);card.addView(text(ReportWriter.date(result.getLong("time")),12,muted))
        card.space(12);card.addView(text(result.getString("detail").orEmpty(),14))
        val checks=block()
        checks.addView(text("人脸与活体："+if(identity)"通过" else "未确认",14,if(identity)green else amber))
        checks.space(9);checks.addView(text("设备分配："+if(granted)"成功" else "未分配",14,if(granted)green else amber))
        content.action(if(granted)"查看本次使用" else "返回申请，查看状态",true) {
            screen="booking";version++;outcome=null;message="";render();refresh()
        }
        result.getString("record")?.let {id->content.action("查看本次核验详情"){recordDetail(id)}}
    }
    private fun confirm(title: String,body: String,action: ()->Unit) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(body)
            .setPositiveButton("确认"){_,_->action()}.setNegativeButton("取消",null).show()
    }
    private fun reserve(board: Board) {
        if(board.offline){message="设备检修中";render();return}
        val names=board.people.keys.sorted()
        val box=column().apply {setPadding(dp(22),dp(8),dp(22),dp(12))}
        fun pick(label: String,options: List<String>)=Spinner(activity).apply {
            box.addView(text(label,13,muted))
            adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,options)
            box.addView(this,LinearLayout.LayoutParams(-1,dp(50)))
        }
        val person=pick("申请人（本机登记人员）",names)
        val delay=pick("开始时间",listOf("现在","15 分钟后","30 分钟后","1 小时后"))
        val duration=pick("申请时段长度",listOf("15 分钟","30 分钟","60 分钟"))
        box.addView(text("申请不保证获得设备。排到后须刷脸，等待不延长截止时间。",12,muted))
        val error=text("",12,amber);box.addView(error)
        val dialog=AlertDialog.Builder(activity).setTitle("申请"+station.title).setView(box)
            .setNegativeButton("取消",null).setPositiveButton("提交申请",null).create()
        val target=station
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if(busy)return@setOnClickListener
                val name=names[person.selectedItemPosition]
                val offset=listOf(0,15,30,60)[delay.selectedItemPosition]
                val minutes=listOf(15,30,60)[duration.selectedItemPosition]
                markBusy(true);dialog.setCancelable(false)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled=false
                disk.execute {
                    val result=runCatching {store.reserve(target,name,board.people.getValue(name),offset,minutes)}
                    main.post {
                        if(closed)return@post
                        markBusy(false)
                        dialog.setCancelable(true)
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true
                        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled=true
                        result.onSuccess { b->
                            dialog.dismiss();selected=b;selectedId=b.id;screen="booking";origin="equipment";version++
                            message="申请已提交。到时排到后，点击刷脸上机。";refresh()
                        }.onFailure {error.text=it.message ?: "提交失败，请重试"}
                    }
                }
            }
        }
        dialog.show()
    }
    fun records(category: String,query: String) {
        if(category!=recordCategory || query!=recordQuery)activity.findViewById<ScrollView>(R.id.recordsPage).scrollTo(0,0)
        recordCategory=category;recordQuery=query
        renderRecordRows();refresh()
    }
    private fun renderRecordRows() {
        if(!recordBox.isShown)return
        val scroll=activity.findViewById<ScrollView>(R.id.recordsPage)
        val oldY=scroll.scrollY
        val category=recordCategory
        val query=recordQuery
        recordBox.removeAllViews()
        val matches=rows.filter {b->
            (recordCategory!="usage" || b.entered>0) &&
                (b.name.contains(recordQuery,true) || b.station.title.contains(recordQuery,true))
        }
        recordBox.addView(text(if(recordCategory=="usage")"设备使用记录 · 当前及已结束使用" else "上机申请 · 包含等待、取消和过期",13,muted))
        recordBox.space(7)
        if(matches.isEmpty())block(recordBox).addView(text("暂无符合条件的记录",14,muted))
        for(b in matches) {
            val card=block(recordBox)
            val board=boards[b.station]
            card.addView(text(b.name+" · "+b.station.title,16,ink,true));card.space(6)
            card.addView(text("A-"+b.id+" · "+(board?.status(b) ?: b.label),12,blue))
            card.space(5);card.addView(text(b.slot+" · 北京时间",11,muted))
            if(b.entered>0) {
                card.space(5);card.addView(text("上机 "+ReportWriter.date(b.entered),11,muted))
                if(b.returned>0){card.space(4);card.addView(text("用时 "+Booking.duration(b.elapsed(System.currentTimeMillis())),11,muted))}
            }
            card.action(if(b.active)"查看本次使用" else if(b.returned>0)"查看使用单" else "查看申请"){open(b.id,"records")}
        }
        recordBox.space(12);recordBox.addView(text("展示最近 500 条申请。使用单从具体已归还记录导出。",11,muted))
        scroll.post {if(category==recordCategory && query==recordQuery)scroll.scrollTo(0,oldY)}
    }
    fun management() {
        val box=column().apply {setPadding(dp(22),dp(8),dp(22),dp(16))}
        box.addView(text("本机模拟设备管理",16,ink,true))
        box.addView(text("使用中的设备须先归还。检修期间暂停新申请及分配。",12,muted))
        for(s in Station.entries) {
            box.space(10)
            box.addView(button(s.title+" · 检修 / 恢复") {
                work({snapshot(s)}) {value->
                    val b=value as Board
                    confirm(if(b.offline)"恢复设备" else "设为检修",s.title) {
                        work({maintenance(s,!b.offline)}) {message=it as String}
                    }
                }
            })
        }
        AlertDialog.Builder(activity).setTitle("故障与设备管理").setView(box).setPositiveButton("关闭",null).show()
    }
    fun comparison() {
        val box=column().apply {setPadding(dp(22),dp(8),dp(22),dp(18))}
        box.addView(text("六个模拟任务争用一台设备，每次仅运行一个，执行中不抢占。数字越大优先级越高。",13,muted))
        box.space(8);box.addView(text("任务     到达 / 用时 / 优先级     单位为分钟",12,blue))
        box.addView(text(Dispatch.sample.joinToString("\n") {"   "+it.name+"          "+it.arrival+" / "+it.minutes+" / "+it.priority},13))
        val colors=intArrayOf(0xff3361d6.toInt(),0xff197c85.toInt(),0xff8157b7.toInt(),0xffa95818.toInt(),0xff425b83.toInt(),0xffa04471.toInt())
        for(policy in Dispatch.Policy.entries) {
            val slots=Dispatch.schedule(policy);box.space(14);box.addView(text(policy.label,15,ink,true))
            val bar=row()
            for(slot in slots) {
                val chip=text(slot.job.name,12,Color.WHITE,true).apply {gravity=Gravity.CENTER;setBackgroundColor(colors[slot.job.name[0]-'A'])}
                bar.addView(chip,LinearLayout.LayoutParams(0,dp(31),slot.job.minutes.toFloat()))
            }
            box.addView(bar)
            box.addView(text(String.format(Locale.CHINA,"平均等待 %.1f 分钟 · 最长 %d 分钟",slots.map {it.waitTime}.average(),slots.maxOf {it.waitTime}),12,muted))
        }
        box.space(14);box.addView(text("老化每等待 3 分钟加一级，同分先到先得。模拟对照不改变实际设备队列，也不改变相机 FIFO 与信号量限流。",12,muted))
        AlertDialog.Builder(activity).setTitle("设备调度对照 · 模拟任务")
            .setView(ScrollView(activity).apply {addView(box)}).setPositiveButton("完成",null).show()
    }
}
