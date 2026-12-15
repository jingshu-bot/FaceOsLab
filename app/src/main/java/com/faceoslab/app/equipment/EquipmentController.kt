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
    private val verify: (DeviceCheck)->Unit,
    private val register: ()->Unit,
    private val applications: ()->Unit,
    private val recordDetail: (String)->Unit,
    private val linkRecord: (String,Long)->Unit
) {
    private val main=Handler(Looper.getMainLooper())
    private val store=EquipmentStore(activity)
    private val page=activity.findViewById<ScrollView>(R.id.equipmentPage)
    private val host=page.getChildAt(0) as LinearLayout
    private val shortScreen=activity.resources.configuration.screenHeightDp<750
    private lateinit var content:LinearLayout
    private val recordBox=activity.findViewById<LinearLayout>(R.id.equipment_records)
    private val ink=0xff242e42.toInt()
    private val muted=0xff626c80.toInt()
    private val pale=0xffeaeaf4.toInt()
    private val blue=0xff565d91.toInt()
    private val green=0xff326c60.toInt()
    private val amber=0xff885622.toInt()
    private val stage=StationView(activity)
    private var busy=false
    private var closed=false
    private var pending=false
    private var version=0L
    private var resetScroll=false
    private val buttons=mutableListOf<Button>()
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
    private var recordPage=0
    private var options: AlertDialog?=null
    private val clocks=mutableListOf<(Long)->Unit>()
    private val monitor=ResourceMonitor(activity,store,disk)
    fun monitor()=monitor.show()
    fun dismissOptions() { options?.dismiss();monitor.dismiss() }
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
    private fun rounded(color:Int,radius:Int)=android.graphics.drawable.GradientDrawable().apply {
        setColor(color);cornerRadius=dp(radius).toFloat()
    }
    private fun illustration(s:Station,size:Int)=ImageView(activity).apply {
        setImageResource(when(s) {
            Station.SCAN -> R.drawable.fol_machine_scan
            Station.PRINT -> R.drawable.fol_machine_print
            Station.SCOPE -> R.drawable.fol_machine_scope
        })
        layoutParams=LinearLayout.LayoutParams(dp(size),dp(size)).apply {marginEnd=dp(12)}
    }
    private fun badge(title:String):TextView {
        val tint=when(title) {
            "空闲","可上机","已归还","到期归还","已通过" -> green
            "等待上机","叫号超时","未确认","未分配" -> amber
            "使用中","排队中","未到时段" -> blue
            else -> muted
        }
        return text(title,12,tint,true).apply {
            setPadding(dp(10),dp(5),dp(10),dp(5))
            background=rounded((tint and 0xffffff) or 0x18000000,16)
        }
    }
    private fun button(title:String,primary:Boolean=false,click:()->Unit)=
        Button(activity,null,0,android.R.attr.borderlessButtonStyle).apply {
            text=title;textSize=if(primary)15f else 14f;isAllCaps=false
            minWidth=0;minimumWidth=0;minimumHeight=dp(50);gravity=Gravity.CENTER
            setPadding(dp(10),dp(9),dp(10),dp(9))
            setTextColor(if(primary)Color.WHITE else blue)
            setTypeface(typeface,1)
            background=android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22565d91),rounded(if(primary)blue else pale,15),null)
            isEnabled=!busy
            setOnClickListener {if(!busy)click()}
            buttons.add(this)
        }
    private fun LinearLayout.action(title: String,primary: Boolean=false,click: ()->Unit) {
        space(10);addView(button(title,primary,click),LinearLayout.LayoutParams(-1,-2))
    }
    private fun block(parent:LinearLayout=content)=column().apply {
        setPadding(dp(15),dp(15),dp(15),dp(15))
        background=rounded(Color.WHITE,20);elevation=dp(2).toFloat()
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(12)})
    }
    private fun LinearLayout.info(key:String,value:String,color:Int=ink) {
        space(10)
        addView(row().apply {
            addView(text(key,13,muted));space(12)
            addView(text(value,13,color,true).apply {gravity=Gravity.END},weight())
        })
    }
    private fun LinearLayout.rule() {
        space(12);addView(View(activity).apply {setBackgroundColor(pale)},LinearLayout.LayoutParams(-1,dp(1)))
    }
    private fun center(value:String,size:Int=13,color:Int=muted,bold:Boolean=false)=
        text(value,size,color,bold).apply {gravity=Gravity.CENTER}

    private fun backdrop(device:Station)=android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xfffafbfc.toInt(),when(device) {
            Station.SCAN -> 0xffcedfe5.toInt()
            Station.PRINT -> 0xffe1deda.toInt()
            Station.SCOPE -> 0xffd6d9eb.toInt()
        })
    ).apply {cornerRadius=dp(22).toFloat()}

    private fun sheet()=column().apply {
        setPadding(dp(12),dp(12),dp(12),dp(14))
        background=rounded(0xfff6f7fa.toInt(),24)
    }
    private fun LinearLayout.push(min:Int=10) {
        addView(Space(activity),LinearLayout.LayoutParams(1,dp(min),1f))
    }
    private fun toolbar(title:String,back:(()->Unit)?,link:String="",go:()->Unit={})=row().apply {
        setPadding(dp(8),0,dp(8),0)
        if(back!=null)addView(ImageButton(activity,null,0,android.R.attr.borderlessButtonStyle).apply {
            setImageResource(R.drawable.fol_ic_back);contentDescription="返回"
            setPadding(dp(9),dp(9),dp(9),dp(9));scaleType=ImageView.ScaleType.FIT_CENTER
            setOnClickListener {back()}
        },LinearLayout.LayoutParams(dp(40),dp(48))) else space(8)
        addView(text(title,if(back==null)22 else 18,ink,true),weight())
        if(link.isNotBlank())addView(button(link,click=go).apply {background=null;textSize=13f})
    }
    private fun LinearLayout.stationTitle(device:Station,sub:String) {
        addView(row().apply {
            setPadding(dp(16),0,dp(5),dp(10))
            addView(column().apply {
                addView(text(device.code,13,blue,true));space()
                addView(text(device.title,22,ink,true));space()
                addView(text(sub,13,muted))
            },weight())
            addView(StationView(activity,true).apply {bind(device,false)},
                LinearLayout.LayoutParams(dp(132),dp(140)))
        })
    }
    private fun header(title:String,sub:String,link:String="",go:()->Unit={}) {
        host.addView(toolbar(title,{back()},link,go))
        host.stationTitle(station,sub)
        addSheet()
    }
    private fun addSheet() {
        host.addView(content,LinearLayout.LayoutParams(-1,-2,1f))
        if(message.isNotBlank())content.addView(text(message,13,if(message.startsWith("已"))green else amber).apply {
            setPadding(dp(10),dp(8),dp(10),dp(8));background=rounded(Color.WHITE,14)
        })
    }
    private fun selectStation(next:Station) {
        if(station==next)return
        station=next;message="";version++;render()
    }
    private fun arrow(delta:Int)=button(if(delta<0)"‹" else "›") {
        val all=Station.entries
        selectStation(all[(station.ordinal+delta+all.size)%all.size])
    }.apply {
        contentDescription=if(delta<0)"上一台设备" else "下一台设备"
        textSize=25f;includeFontPadding=false
        setPadding(0,0,0,dp(4));background=rounded(0xeefafafa.toInt(),28)
    }
    private fun stationTile(s:Station)=column().apply {
        val state=boards[s]?.state ?: "读取中"
        val chosen=s==station
        gravity=Gravity.CENTER
        isSelected=chosen
        background=rounded(if(chosen)0xffeceef6.toInt() else Color.WHITE,17).apply {
            if(chosen)setStroke(dp(1),blue)
        }
        setPadding(dp(2),dp(8),dp(2),dp(8))
        elevation=dp(1).toFloat()
        val size=if(shortScreen)42 else 54
        addView(illustration(s,size),LinearLayout.LayoutParams(dp(size),dp(size)))
        space(4)
        addView(center(s.title,13,ink,true));space(3)
        addView(center(state,12,when(state) {
            "空闲" -> green
            "等待上机" -> amber
            else -> blue
        },true))
        contentDescription=s.title+" · "+state
        setOnClickListener {selectStation(s)}
    }
    private fun markBusy(value: Boolean) {
        busy=value
        buttons.forEach {it.isEnabled=!value}
    }
    private fun work(action: EquipmentStore.()->Any? = {null},done: (Any?)->Unit = {}) {
        if(closed)return
        if(busy){pending=true;return}
        val atVersion=version
        val id=selectedId
        val category=recordCategory
        val query=recordQuery
        val offset=recordPage
        markBusy(true)
        disk.execute {
            val result=runCatching {store.action()}
            val snapshot=runCatching {
                store.screenData(id,category=="usage",query,offset)
            }
            main.post {
                if(closed)return@post
                markBusy(false)
                snapshot.onSuccess {(all,list,b)->
                    val justCalled=all.filter { (station,board) ->
                        val previous=boards[station]
                        val next=board.next
                        previous!=null && board.current==null && next!=null && next.calledAt>0 &&
                            previous.open.any {it.id==next.id && it.calledAt==0L}
                    }
                    if(justCalled.isNotEmpty() && activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                        Toast.makeText(activity,justCalled.entries.joinToString("\n") { (s,b)->
                            s.code+" · "+b.next!!.name+" 已到号，请及时刷脸"
                        },Toast.LENGTH_LONG).show()
                    boards=all
                    if(category==recordCategory && query==recordQuery && offset==recordPage)rows=list
                    if(id==selectedId && atVersion==version) {
                        selected=b
                        if(b!=null && screen in setOf("booking","result"))station=b.station
                    }
                }
                if(result.isFailure)message=result.exceptionOrNull()?.message ?: "操作未完成，请重试"
                else if(version==atVersion)done(result.getOrNull())
                if(snapshot.isFailure)message="读取失败，请重试："+snapshot.exceptionOrNull()?.message
                deadline=boards.values.minOfOrNull { board ->
                    board.open.flatMap { b ->
                        listOfNotNull(b.start,b.end,b.callEnd.takeIf {b.pending && b.calledAt>0},
                            (b.start+((board.now-b.start)/180_000+1)*180_000).takeIf {
                                board.policy==Dispatch.Policy.AGING && b.pending && b.eligible(board.now)
                            })
                    }.filter {it>board.now}.minOrNull() ?: Long.MAX_VALUE
                } ?: Long.MAX_VALUE
                render();renderRecordRows()
                if(pending){pending=false;refresh()}
            }
        }
    }
    fun refresh(hint: String="") {
        if(hint.isNotBlank())message=hint
        work()
    }
    fun tick() {
        val now=System.currentTimeMillis()
        if(page.isShown)clocks.forEach {it(now)}
        if(!busy && now>=deadline)refresh()
    }
    private fun remaining(end:Long,now:Long)=Booking.duration(end-now+999).takeLast(5)
    private fun clock(update:(Long)->Unit) {
        clocks.add(update)
        update(System.currentTimeMillis())
    }
    fun save(out: Bundle) {
        out.putString("station",station.name)
        out.putString("equipment_screen",screen)
        out.putLong("equipment_id",selectedId)
        out.putString("equipment_origin",origin)
        out.putBundle("equipment_outcome",outcome)
    }
    fun close(){closed=true;dismissOptions();disk.execute {store.close()}}
    fun overview() {
        selectedId=-1;selected=null
        version++;resetScroll=true;screen="overview";origin="equipment";message="";outcome=null
        render();refresh()
    }
    private fun device(s: Station) {
        selectedId=-1;selected=null
        version++;resetScroll=true;station=s;screen="device";origin="equipment";message="";outcome=null
        render();refresh();page.scrollTo(0,0)
    }
    fun open(id: Long,from: String="equipment") {
        version++;resetScroll=true;selectedId=id;selected=boards[station]?.open?.firstOrNull {it.id==id} ?: rows.firstOrNull {it.id==id}
        selected?.let {station=it.station}
        screen="booking";origin=from;message="";outcome=null
        navigate("equipment");render();refresh();page.scrollTo(0,0)
    }
    fun interrupted(request: DeviceCheck,hint: String) {
        station=request.station
        if(request.entry==null) {
            navigate("equipment");device(request.station);message=hint;render()
        } else returnToApplication(request.id,hint)
    }
    fun checked(request: DeviceCheck,passed: Boolean,out: ClaimResult,record: String,name: String,owner: String?) {
        station=request.station
        when(request.action) {
            DeviceAction.CLAIM -> result(request.id,passed,out.granted,out.message,record,name)
            DeviceAction.RETURN,DeviceAction.CANCEL -> returnToApplication(request.id,out.message)
            DeviceAction.NOW,DeviceAction.APPLY -> {
                interrupted(request,out.message)
                if(out.granted && owner!=null) chooseSlot(request,name,owner,record)
            }
        }
    }
    private fun returnToApplication(id: Long,hint: String="") {
        version++;resetScroll=true;selectedId=id;screen="booking";message=hint;outcome=null
        navigate("equipment");refresh();page.scrollTo(0,0)
    }
    private fun result(id: Long,identity: Boolean,granted: Boolean,detail: String,record: String?,name: String) {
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
            "result" -> {screen="booking";outcome=null;version++;message="";resetScroll=true;render();refresh()}
            else -> if(origin=="overview")overview()
                else if(origin=="records"){screen="overview";version++;navigate("records")}
                else device(station)
        }
        return true
    }
    private fun render() {
        if(!page.isShown)return
        val oldY=if(resetScroll)0 else page.scrollY
        resetScroll=false
        val atVersion=version
        buttons.clear();clocks.clear()
        (stage.parent as? android.view.ViewGroup)?.removeView(stage)
        host.removeAllViews()
        host.background=backdrop(station)
        content=sheet()
        when(screen) {
            "device" -> renderDevice()
            "booking" -> renderBooking()
            "result" -> renderResult()
            else -> renderOverview()
        }
        page.post {if(version==atVersion)page.scrollTo(0,oldY)}
    }
    private fun renderOverview() {
        val board=boards[station]
        val active=board?.current
        val called=board?.next?.takeIf {active==null}
        host.addView(toolbar("设备展台",null,"申请记录  ›",applications))
        val stageHeight=(activity.resources.configuration.screenHeightDp-555).coerceIn(148,280)
        stage.bind(station,active!=null)
        val deck=FrameLayout(activity)
        deck.addView(stage,FrameLayout.LayoutParams(-1,dp(stageHeight)))
        for(delta in listOf(-1,1)) {
            val side=if(delta<0)Gravity.START else Gravity.END
            deck.addView(arrow(delta),FrameLayout.LayoutParams(dp(43),dp(43),side or Gravity.CENTER_VERTICAL).apply {
                marginStart=dp(8);marginEnd=dp(8)
            })
        }
        deck.addView(row().apply {
            setPadding(dp(16),0,dp(16),0)
            addView(text(station.code,13,muted,true),weight())
            addView(text("0"+(station.ordinal+1)+"  /  0"+Station.entries.size,12,muted,true))
        },FrameLayout.LayoutParams(-1,-2,Gravity.TOP))
        host.addView(deck)
        host.addView(center(station.sample+"    ·    模拟点云    ·    拖动旋转",12))
        host.space(12);addSheet()
        content.addView(View(activity).apply {background=rounded(0xffd3d7df.toInt(),4)},
            LinearLayout.LayoutParams(dp(34),dp(4)).apply {gravity=Gravity.CENTER_HORIZONTAL})
        content.space(10)
        content.addView(row().apply {
            addView(text(station.title,22,ink,true),weight());addView(badge(board?.state ?: "读取中"))
        })
        val detail=text("",13,muted)
        content.addView(row().apply {
            minimumHeight=dp(40)
            addView(detail,weight())
            if(active!=null)addView(button("队列 "+board.queue.size+" 人  ›"){device(station)}.apply {
                minimumHeight=dp(40);minHeight=dp(40);textSize=13f
                setPadding(dp(8),0,dp(4),0);background=null
                contentDescription="查看设备队列"
            })
        })
        when {
            board==null -> detail.text="正在读取设备状态"
            active!=null -> detail.text=active.name+" 正在使用 · "+active.slot.takeLast(5)+" 到期"
            called!=null -> clock {now->detail.text=called.name+" 已到号 · 请在 "+remaining(called.callEnd,now)+" 内刷脸上机"}
            board.people.isEmpty() -> detail.text="首次使用，请先录入本人身份"
            else -> detail.text="当前无人排队，可直接刷脸使用"
        }
        content.push(8)
        content.addView(row().apply {
            for(s in Station.entries) {
                if(childCount>0)space(7)
                addView(stationTile(s),weight())
            }
        })
        content.push(16)
        if(board==null) {
            content.action("重新读取"){refresh()}
            return
        }
        val actions=row()
        val secondary=when {
            active!=null -> button("查看使用"){open(active.id,"overview")}
            called!=null -> button("查看队列"){device(station)}
            else -> button("设备详情"){device(station)}
        }
        actions.addView(secondary,weight());actions.space(9)
        val primary=when {
            called!=null -> button("查看到号申请",true){open(called.id,"overview")}
            board.people.isEmpty() -> button("录入本人身份",true,register)
            active!=null -> button("排队申请",true){verify(DeviceCheck(DeviceAction.APPLY,station))}
            else -> button("立即刷脸使用",true){verify(DeviceCheck(DeviceAction.NOW,station))}
        }
        actions.addView(primary,weight(1.5f));content.addView(actions)
    }

    private fun renderDevice() {
        val board=boards[station]
        val available=board?.state=="空闲"
        if(available)header("设备详情",station.sample+" · 模拟点云","申请记录  ›",applications)
        else header("设备队列",board?.let {it.policy.label+" · "+it.queue.size+" 人等待"}.orEmpty(),"调度规则") {
            AlertDialog.Builder(activity).setTitle(board?.policy?.label ?: "调度规则")
                .setMessage("先来先服务按时段开始排序，短作业优先按使用时长排序。优先级数值越大越靠前，老化策略每等 3 分钟加一级。\n\n可在「系统 → 资源调度」更改策略，已叫号或使用中的人员不受影响。")
                .setPositiveButton("知道了",null).show()
        }
        if(board==null){content.action("重新读取"){refresh()};return}
        if(available) {
            val info=block()
            info.addView(row().apply {
                addView(text("可立即使用",18,ink,true),weight());addView(badge("空闲"))
            })
            info.rule();info.info("等待人数","0 人");info.info("调度方式",board.policy.label)
            content.space(20);content.addView(text("使用说明",16,ink,true))
            for((icon,label) in listOf(R.drawable.fol_color_scan to "本人刷脸核验后，选择使用时长。",
                R.drawable.fol_color_clock to "到期自动归还，也可提前刷脸归还。",
                R.drawable.fol_color_records to "可在「记录」中查看和导出使用单。")) {
                content.space(12)
                content.addView(row().apply {
                    addView(ImageView(activity).apply {setImageResource(icon)},LinearLayout.LayoutParams(dp(22),dp(22)))
                    space(10);addView(text(label,13,muted),weight())
                })
            }
        }
        board.current?.let {b->
            val card=block()
            card.addView(row().apply {
                addView(avatar(b,board));addView(text(b.name,17,ink,true),weight());addView(badge("使用中"))
            })
            card.info("使用时段",b.slot)
            card.action("查看本次使用"){open(b.id)}
        }
        val waiting=board.ordered.filter {it.pending}
        if(waiting.isNotEmpty()) {
            content.space(18);content.addView(text("上机申请  ·  "+waiting.size,16,ink,true))
            val list=block()
            waiting.forEachIndexed {i,b->
                if(i>0)list.rule()
                val status=board.status(b)
                val item=row().apply {
                    val pos=board.position(b)
                    addView(center(if(pos==0)"–" else pos.toString(),15,blue,true).apply {background=rounded(pale,20)},
                        LinearLayout.LayoutParams(dp(34),dp(34)))
                    space(10)
                    addView(column().apply {
                        addView(text(b.name,15,ink,true));space(5);addView(text(b.slot,12,muted))
                    },weight())
                    addView(text(status+"  ›",13,if(status=="可上机")amber else blue,true))
                    minimumHeight=dp(64);setOnClickListener {if(!busy)open(b.id)}
                }
                list.addView(item)
                if(status=="可上机")clock {now->(item.getChildAt(item.childCount-1) as TextView).text="到号 "+remaining(b.callEnd,now)+"  ›"}
            }
        }
        content.push(20)
        if(!available)content.addView(center("到号保留最多 2 分钟，等待时间计入申请时段。",12))
        if(board.people.isEmpty())content.action("录入本人身份",true,register)
        else {
            content.action(if(available)"排队或稍后使用" else "刷脸申请排队",!available) {
                verify(DeviceCheck(DeviceAction.APPLY,station))
            }
            if(available)content.action("立即刷脸使用",true){verify(DeviceCheck(DeviceAction.NOW,station))}
        }
    }
    private fun avatar(b:Booking,board:Board)=ImageView(activity).apply {
        setImageResource(R.drawable.fol_color_profile)
        background=rounded(pale,28);clipToOutline=true
        scaleType=ImageView.ScaleType.CENTER_CROP
        layoutParams=LinearLayout.LayoutParams(dp(42),dp(42)).apply {marginEnd=dp(12)}
        if(board.people[b.name]==b.owner)disk.execute {
            val bitmap=PersonAvatar.load(activity,b.name)
            if(bitmap!=null)main.post {if(!closed)setImageBitmap(bitmap)}
        }
    }
    private fun renderBooking() {
        val b=selected
        val board=boards[station]
        if(b==null || board==null) {
            header("上机申请","申请 A-"+selectedId)
            content.action("刷新申请"){refresh()};return
        }
        val status=board.status(b)
        val called=status=="可上机"
        val title=when {
            b.active -> "本次使用"
            b.returned>0 -> "设备使用单"
            called -> "到号提醒"
            else -> "上机申请"
        }
        val record=b.verification
        header(title,"申请 A-"+b.id+" · "+b.name,when {
            record!=null -> "核验详情"
            called -> "队列详情"
            else -> ""
        }) {if(record!=null)recordDetail(record) else device(station)}
        val card=block()
        if(b.active || called) {
            if(called)card.addView(center("已到号，请本人刷脸上机",18,ink,true))
            else card.addView(row().apply {
                addView(text("剩余使用时间",15,ink,true),weight());addView(badge("使用中"))
            })
            val timer=center("",if(shortScreen)32 else 40,if(called)blue else ink,true)
            val track=FrameLayout(activity).apply {background=rounded(pale,5)}
            val bar=View(activity).apply {background=rounded(blue,5)}
            track.addView(bar,FrameLayout.LayoutParams(0,-1))
            val elapsed=text("",12,muted)
            card.space(18);card.addView(timer);card.space(18)
            card.addView(track,LinearLayout.LayoutParams(-1,dp(8)));card.space(16)
            val until=if(called)b.callEnd else b.end
            val start=if(called)b.calledAt else b.entered
            val length=(until-start).coerceAtLeast(1)
            fun update(now:Long) {
                timer.text=if(called)remaining(until,now) else Booking.duration(until-now+999)
                elapsed.text="已使用 "+Booking.duration(b.elapsed(now))
                val progress=if(called)until-now else now-start
                val width=(track.width*progress.coerceIn(0L,length)/length).toInt()
                if(bar.layoutParams.width!=width)bar.layoutParams=bar.layoutParams.apply {this.width=width}
            }
            track.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->update(System.currentTimeMillis())}
            clock(::update)
            if(called) {
                card.addView(center("保留时间结束后，名额将让给下一位。"))
                content.info("申请时段",b.slot);content.info("调度方式",board.policy.label)
                content.info("到号保留","最多 2 分钟")
            } else {
                card.addView(row().apply {
                    addView(elapsed,weight())
                    addView(text("共 "+Booking.duration(length),12,muted))
                })
                content.info("上机时间",ReportWriter.date(b.entered))
                content.info("自动归还",b.slot.substringAfter(" — "))
                content.info("等待人数",board.queue.size.toString()+" 人")
                content.push()
                if(board.people[b.name]==b.owner) {
                    content.addView(center("归还后可查看并导出设备使用单。"))
                    content.action("本人刷脸归还",true){verify(DeviceCheck(DeviceAction.RETURN,b.station,b))}
                } else content.addView(center("原登记已变更，本次使用将到期自动归还。",13,amber))
                return
            }
        } else if(b.returned>0) {
            card.addView(ImageView(activity).apply {setImageResource(R.drawable.fol_color_check)},
                LinearLayout.LayoutParams(dp(54),dp(54)).apply {gravity=Gravity.CENTER_HORIZONTAL})
            card.space();card.addView(center(if(status=="到期归还")"设备已到期归还" else "设备已归还",21,ink,true))
            card.rule();card.space()
            card.addView(row().apply {
                addView(text("使用人",13,muted),weight());addView(avatar(b,board));addView(text(b.name,14,ink,true))
            })
            card.info("上机时间",ReportWriter.date(b.entered))
            card.info("归还时间",ReportWriter.date(b.returned))
            card.space(20)
            card.addView(row().apply {
                background=rounded(pale,14);setPadding(dp(12),dp(16),dp(12),dp(16))
                addView(text("实际使用",14,blue,true),weight())
                addView(text(Booking.duration(b.elapsed(board.now)),21,blue,true))
            })
            content.push()
            content.action("返回设备展台"){overview()}
            content.action("预览并导出使用单 PDF",true){ReportActivity.equipment(activity,b.id)}
            return
        } else {
            card.addView(row().apply {
                addView(avatar(b,board));addView(text(b.name,17,ink,true),weight());addView(badge(status))
            })
            card.rule();card.info("申请时段",b.slot)
            card.info("调度方式",board.policy.label)
            card.space(16);card.addView(text(board.reason(b),14,muted))
        }
        content.push()
        if(b.pending && board.people[b.name]==b.owner) {
            content.action("本人刷脸取消申请") {verify(DeviceCheck(DeviceAction.CANCEL,b.station,b))}
            if(called)content.action("开始刷脸上机",true) {
                work({
                    val current=snapshot(b.station)
                    val latest=current.open.singleOrNull {it.id==b.id} ?: error("申请已失效，请刷新")
                    check(current.status(latest)=="可上机"){current.reason(latest)}
                    latest
                }) {
                    val fresh=it as? Booking
                    if(fresh!=null && page.isShown && activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                        verify(DeviceCheck(DeviceAction.CLAIM,b.station,fresh))
                }
            } else content.action("刷新申请状态",true){refresh()}
        } else content.action("重新申请本设备",true){device(b.station)}
    }
    private fun renderResult() {
        val result=outcome ?: run {screen="booking";renderBooking();return}
        val identity=result.getBoolean("identity")
        val granted=result.getBoolean("granted")
        header("本次上机结果","申请 A-"+selectedId)
        val card=block()
        card.gravity=Gravity.CENTER_HORIZONTAL
        card.addView(ImageView(activity).apply {
            setImageResource(if(granted)R.drawable.fol_color_check else R.drawable.fol_color_warning)
        },LinearLayout.LayoutParams(dp(62),dp(62)))
        card.space(12)
        card.addView(text(if(granted)"已获得设备使用权" else if(identity)"身份已确认，设备未分配" else "本次核验未通过",
            20,ink,true))
        card.space(8)
        card.addView(text(result.getString("detail").orEmpty(),13,muted))
        card.rule()
        card.info("识别结果",result.getString("name").orEmpty())
        card.info("核验时间",ReportWriter.date(result.getLong("time")))
        card.info("人脸与活体",if(identity)"通过" else "未确认",if(identity)green else amber)
        card.info("设备分配",if(granted)"成功" else "未分配",if(granted)green else amber)
        content.action(if(granted)"查看本次使用" else "返回申请，查看状态",true) {
            screen="booking";version++;outcome=null;message="";render();refresh()
        }
        result.getString("record")?.let {id->content.action("查看本次核验详情"){recordDetail(id)}}
    }
    private fun chooseSlot(request: DeviceCheck,name: String,owner: String,record: String) {
        val instant=request.action==DeviceAction.NOW
        val expires=android.os.SystemClock.elapsedRealtime()+60_000L
        val dialog=AlertDialog.Builder(activity).create()
        val root=column().apply {background=backdrop(request.station)}
        val box=sheet().apply {setPadding(dp(20),dp(18),dp(20),dp(18))}
        root.addView(toolbar(if(instant)"确认使用" else "确认排队申请",{dialog.dismiss()},"取消"){dialog.dismiss()})
        val policy=boards[request.station]?.policy
        root.stationTitle(request.station,policy?.label ?: "本机模拟设备")
        root.addView(box,LinearLayout.LayoutParams(-1,-2,1f))
        val timer=text("",13,green,true).apply {
            setPadding(dp(12),dp(14),dp(12),dp(14));background=rounded(0xffe1efe9.toInt(),15)
        }
        box.addView(timer)
        fun pick(label:String,items:List<String>):RadioGroup {
            box.space(20);box.addView(text(label,14,ink,true));box.space(7)
            val group=RadioGroup(activity).apply {orientation=LinearLayout.HORIZONTAL}
            for((i,title) in items.withIndex()) {
                val chip=RadioButton(activity).apply {
                    id=View.generateViewId();text=title;textSize=13f;gravity=Gravity.CENTER
                    setButtonDrawable(null as android.graphics.drawable.Drawable?);setPadding(0,dp(8),0,dp(8));minimumHeight=dp(44)
                    fun style(selected:Boolean) {
                        setTextColor(if(selected)Color.WHITE else blue)
                        background=rounded(if(selected)blue else Color.WHITE,12)
                    }
                    setOnCheckedChangeListener {_,selected->style(selected)}
                    style(false)
                }
                group.addView(chip,RadioGroup.LayoutParams(0,-2,1f).apply {if(i>0)marginStart=dp(5)})
            }
            group.check(group.getChildAt(0).id)
            box.addView(group)
            return group
        }
        fun RadioGroup.index()=indexOfChild(findViewById<View>(checkedRadioButtonId))
        val delay=if(instant)null else pick("开始时间",listOf("现在","15分后","30分后","1小时后"))
        val duration=pick("使用时长",listOf("15 分钟","30 分钟","60 分钟"))
        val priority=if(instant)null else pick("调度优先级",listOf("普通","较高","高"))
        box.space(14)
        val usePriority=policy==Dispatch.Policy.PRIORITY || policy==Dispatch.Policy.AGING
        if(!instant)box.addView(text(if(usePriority)"优先级越高，同等条件下越先上机。"
            else "当前按"+policy?.label+"排队，优先级不影响排序。",13,muted))
        box.push()
        val slot=text("",15,blue,true)
        box.addView(row().apply {
            addView(text(if(instant)"预计使用时段" else "预计申请时段",14,muted),weight());addView(slot)
        })
        val offsets=listOf(0,15,30,60)
        val lengths=listOf(15,30,60)
        fun updateSlot() {
            val start=System.currentTimeMillis()+offsets[delay?.index() ?: 0]*60_000L
            val end=start+lengths[duration.index()]*60_000L
            slot.text=ReportWriter.date(start).substring(11,16)+" – "+ReportWriter.date(end).substring(11,16)
        }
        delay?.setOnCheckedChangeListener {_,_->updateSlot()}
        duration.setOnCheckedChangeListener {_,_->updateSlot()}
        box.space(14)
        box.addView(text(if(instant)"确认后开始计时，到期自动归还。" else "等待时间计入时段，到号后需本人再次刷脸。",13,muted))
        val error=text("",12,amber).apply {visibility=View.GONE};box.addView(error)
        val submit=button(if(instant)"开始使用" else "提交申请",true){}
        box.space(14);box.addView(submit,LinearLayout.LayoutParams(-1,-2))
        options=dialog
        val expire=object:Runnable {
            override fun run() {
                if(options!==dialog || !dialog.isShowing)return
                val remaining=expires-android.os.SystemClock.elapsedRealtime()
                if(remaining<=0) {
                    dialog.dismiss();message="确认超时，请重新刷脸";render()
                } else {
                    timer.text=name+" 已核验  ·  "+((remaining+999)/1000)+" 秒内确认"
                    updateSlot()
                    main.postDelayed(this,minOf(remaining,1000L))
                }
            }
        }
        dialog.setOnDismissListener {
            main.removeCallbacks(expire)
            if(options===dialog)options=null
        }
        dialog.show()
        dialog.setContentView(ScrollView(activity).apply {isFillViewport=true;addView(root)})
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(-1,-1)
        expire.run()
        submit.setOnClickListener {
            if(busy){error.visibility=View.VISIBLE;error.text="设备状态更新中，请稍后确认";return@setOnClickListener}
            if(android.os.SystemClock.elapsedRealtime()>=expires){expire.run();return@setOnClickListener}
            val offset=offsets[delay?.index() ?: 0]
            val minutes=lengths[duration.index()]
            val level=(priority?.index() ?: 0)+1
            markBusy(true);dialog.setCancelable(false)
            root.getChildAt(0).let {bar->bar as LinearLayout;for(i in 0 until bar.childCount)bar.getChildAt(i).isEnabled=false}
            submit.isEnabled=false
            main.removeCallbacks(expire)
            disk.execute {
                val result=runCatching {
                    store.reserve(request.station,name,owner,offset,minutes,priority=level,
                        immediateRecord=record.takeIf {instant})
                }
                val linked=result.getOrNull()?.let {runCatching {linkRecord(record,it.id)}.isSuccess}
                main.post {
                    if(closed)return@post
                    markBusy(false)
                    dialog.dismiss()
                    result.onSuccess { b->
                        selected=b;selectedId=b.id;screen="booking";origin="equipment";version++;resetScroll=true
                        message=if(instant)"已开始使用，到期自动归还" else "申请已提交，请按下方状态操作"
                        if(linked==false)message+="。核验记录未能关联，请从设备记录查看。"
                    }.onFailure {message=it.message ?: "提交失败，请重新刷脸"}
                    refresh()
                }
            }
        }
    }
    fun records(category: String,query: String) {
        if(category!=recordCategory || query!=recordQuery) {
            activity.findViewById<ScrollView>(R.id.recordsPage).scrollTo(0,0)
            rows=emptyList();recordPage=0
        }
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
        buttons.removeAll { !it.isAttachedToWindow }
        val matches=rows.take(EquipmentStore.PAGE_SIZE)
        recordBox.addView(text(if(recordCategory=="usage")"设备使用记录 · 当前及已结束使用" else "上机申请 · 包含等待、取消和过期",13,muted))
        recordBox.space(7)
        if(matches.isEmpty())block(recordBox).addView(text("暂无符合条件的记录",14,muted))
        for(b in matches) {
            val card=block(recordBox)
            val board=boards[b.station]
            val head=row()
            head.addView(illustration(b.station,42))
            head.addView(column().apply {
                addView(text(b.name,15,ink,true))
                addView(text(b.station.title+" · A-"+b.id,12,muted))
            },weight())
            head.addView(badge(board?.status(b) ?: b.label))
            card.addView(head)
            card.rule()
            card.info("申请时段",b.slot)
            if(b.entered>0) {
                card.info("上机时间",ReportWriter.date(b.entered))
                if(b.returned>0)card.info("实际使用",Booking.duration(b.elapsed(System.currentTimeMillis())),blue)
            }
            card.action(if(b.active)"查看本次使用" else if(b.returned>0)"查看使用单" else "查看申请"){open(b.id,"records")}
        }
        fun move(delta: Int) {
            recordPage+=delta
            scroll.scrollTo(0,0)
            refresh()
        }
        recordBox.space(12);recordBox.addView(text("第 ${recordPage+1} 页 · 每页最多 ${EquipmentStore.PAGE_SIZE} 条",12,muted))
        if(recordPage>0)recordBox.action("上一页"){move(-1)}
        if(rows.size>EquipmentStore.PAGE_SIZE)recordBox.action("下一页"){move(1)}
        scroll.post {if(category==recordCategory && query==recordQuery)scroll.scrollTo(0,oldY)}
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
