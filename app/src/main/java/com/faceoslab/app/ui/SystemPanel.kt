package com.faceoslab.app.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.faceoslab.app.LabConfig
import com.faceoslab.app.R
import com.faceoslab.app.experiment.Course
import com.faceoslab.app.perf.MetricsRecorder
import com.faceoslab.app.perf.TaskMonitor
import java.util.Locale

/** The two tabs are read-only views of the running pipeline and saved experiments. */
internal class SystemPanel(host:Activity):RecordViews(host) {
    private val paper=0xfff7f6fc.toInt()
    private val blue=0xff407cca.toInt()
    private val scroll=host.findViewById<ScrollView>(R.id.system_scroll)
    private val root=host.findViewById<LinearLayout>(R.id.system_content)
    private val monitor=col()
    private val lab=col()
    private val state=text("",13,white)
    private val mode=text("",25,white,true)
    private val pids=text("",12,white)
    private val stages=mutableListOf<TextView>()
    private val policy=text("",12,muted)
    private val readings=mutableListOf<TextView>()
    private val metricTitle=text("运行性能",16,ink,true)
    private val stageIcons=listOf(R.drawable.fol_ic_scan,R.drawable.fol_ic_shield,R.drawable.fol_ic_profile)
    private val count=text("",24,white,true)
    private var done=0
    private val badge=text("",12,purple,true)
    private val recent=col()
    private val top=col().apply {background=wave(true,true);setPadding(dp(19),dp(5),dp(18),dp(35))}
    private val monitoring=button("运行监控",R.id.system_monitor)
    private val experiments=button("实验中心",R.id.experiment_open)
    private val settings=button("运行配置",R.id.settings)
    private val history=button("历史实验",R.id.system_history)
    private val next=button("",R.id.system_continue)
    private val graphic=FrameLayout(host)
    private val labInfo=col()
    private val runInfo=col()
    var inLab=false;private set
    var onChange:()->Unit={}

    private fun button(z:String,key:Int)=Button(host,null,0).apply {
        id=key;text=z;isAllCaps=false;textSize=13f;setTextColor(purple);setTypeface(Typeface.DEFAULT,1)
        background=surface(white,24);pad(13,7);gravity=Gravity.CENTER;minimumHeight=dp(36)
    }
    private fun LinearLayout.space(h:Int) {addView(Space(host),1,dp(h))}
    private fun card(parent:LinearLayout)=col().apply {
        background=rounded(white,20);softShadow();pad(16,9)
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(14)})
    }
    private fun LinearLayout.divider() {
        addView(View(host).apply { setBackgroundColor(0xffefecf5.toInt()) },
            LinearLayout.LayoutParams(-1,dp(1)).apply {marginStart=dp(54)})
    }
    private fun icon(res:Int,c:Int)=ImageView(host).apply {
        setImageResource(res);imageTintList=ColorStateList.valueOf(c)
        background=rounded((c and 0xffffff) or 0x18000000,14);pad(9,9)
    }
    private fun entry(res:Int,name:String,desc:String,key:Int,c:Int=purple,tag:TextView?=null)=row().apply {
        id=key;background=surface();isFocusable=true;minimumHeight=dp(73);pad(0,7)
        addView(icon(res,c),dp(41),dp(41))
        addView(col().apply {
            pad(12,0);addView(text(name,15,ink,true));space(4);addView(text(desc,12,muted))
        },weight())
        if(tag!=null)addView(tag)
        addView(text("  ›",19,muted))
    }
    private fun buildTop() {
        root.addView(top)
        top.addView(row().apply {
            addView(monitoring);addView(experiments);addView(Space(host),weight())
            addView(settings);addView(history)
        })
        runInfo.apply {addView(state);space(10);addView(mode);space(13);addView(pids)}
        labInfo.apply {
            addView(text("前摄实验进度",14,white,true));space(6);addView(count);space(10);addView(next,-2,-2)
        }
        top.addView(row().apply {
            addView(runInfo,weight());addView(labInfo,weight())
            addView(graphic,dp(120),dp(131))
        })
        val sheet=col().apply {
            background=rounded(paper,28);setPadding(dp(16),dp(16),dp(16),0)
            addView(monitor);addView(lab)
        }
        root.addView(sheet,LinearLayout.LayoutParams(-1,-2).apply {topMargin=-dp(26)})
    }
    private var eventSummary:TextView?=null
    private var eventDetails:TextView?=null
    private var eventProcess:TextView?=null
    val showingEvents get()=eventSummary!=null
    fun events(mainInfo:String,raw:String) {
        eventSummary?.text=mode.text
        val threads=mainInfo.substringAfter("threads=","").substringBefore(" ").ifBlank {"—"}
        eventProcess?.text=pids.text.toString()+"\n主进程线程数  $threads    ·    "+state.text
        eventDetails?.text=raw
    }
    private fun buildMonitor() {
        card(monitor).apply {
            addView(row().apply {
                addView(text("任务流水线",16,ink,true),weight())
                addView(button("查看实时任务  ›",R.id.task_monitor_open).apply {pad(0,6)})
            })
            val flow=row()
            listOf("人脸检测","活体检测","身份识别").forEachIndexed { i,label->
                val c=listOf(blue,purple,green)[i]
                if(i>0)flow.addView(text("──›",14,0xffbfb5d5.toInt()))
                flow.addView(col().apply {
                    gravity=Gravity.CENTER_HORIZONTAL
                    addView(icon(stageIcons[i],c),dp(38),dp(38));space(5)
                    addView(text(label,13,ink,true).apply {gravity=Gravity.CENTER});space(4)
                    val status=text("空闲",12,c).apply {gravity=Gravity.CENTER};stages.add(status);addView(status)
                },weight())
            }
            space(7);addView(flow);space(11)
            policy.gravity=Gravity.CENTER;addView(policy,-1,-2);space(4)
            setOnClickListener {host.findViewById<Button>(R.id.task_monitor_open).performClick()}
        }
        card(monitor).apply {
            addView(row().apply {
                addView(metricTitle,weight())
                addView(button("导出 CSV  ↓",R.id.export).apply {pad(0,6)})
            })
            space(6)
            addView(row().apply {
                for(label in listOf("CPU 占用","内存","平均耗时")) {
                    if(childCount>0)addView(View(host).apply {setBackgroundColor(0xffeeeaf5.toInt())},dp(1),dp(42))
                    addView(col().apply {
                        gravity=Gravity.CENTER_HORIZONTAL
                        val value=text("—",20,ink,true).apply {
                            gravity=Gravity.CENTER;maxLines=1;setAutoSizeTextTypeUniformWithConfiguration(11,20,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                        }
                        readings.add(value);addView(value);space(6);addView(text(label,12,muted).apply {gravity=Gravity.CENTER})
                    },weight())
                }
            });space(14)
        }
        card(monitor).apply {
            val details=col().apply {
                id=R.id.statusPanel;isVisible=false
                addView(text("",13,purple).apply {id=R.id.performance;pad(0,8)})
                addView(text("",12,muted).apply {id=R.id.status;setTextIsSelectable(true);pad(0,8)})
            }
            addView(entry(R.drawable.fol_ic_chip,"进程与线程","查看进程号、线程数和运行事件",R.id.show_events).apply {
                setOnClickListener {
                    with(LabSurface(host)) {
                        val p=Panel("进程与线程",closeLabel="收起")
                        with(p.body) {
                            block(pale) {
                                note("当前模式",purple)
                                eventSummary=text(mode.text.toString(),18,ink,true)
                                addView(eventSummary)
                            }
                            eventProcess=note(pids.text.toString()+"\n"+state.text,ink)
                            gap()
                            val raw=note(host.findViewById<TextView>(R.id.status).text.toString())
                            raw.visibility=View.GONE;raw.setTextIsSelectable(true);eventDetails=raw
                            val toggle=action("展开完整运行事件") {}
                            toggle.setOnClickListener {
                                raw.isVisible=!raw.isVisible
                                toggle.text=if(raw.isVisible)"收起运行事件" else "展开完整运行事件"
                            }
                            addView(toggle,indexOfChild(raw))
                        }
                        p.dialog.setOnDismissListener {eventSummary=null;eventDetails=null;eventProcess=null}
                        p.show()
                    }
                }
            })
            addView(details);divider()
            addView(entry(R.drawable.fol_ic_records,"设备资源调度","实际申请队列与设备使用率",R.id.resource_open,blue))
        }
    }

    private fun buildLab() {
        lab.addView(row().apply {
            addView(text("选择实验",17,ink,true),weight())
            addView(button("演示与验收指南  ›",R.id.demo_cases).apply {background=null;pad(5,5)})
        })
        lab.space(7)
        card(lab).apply {
            addView(entry(R.drawable.fol_ic_scan,"前摄实验","用手机前摄完成六组实验",R.id.system_course,tag=badge))
            divider()
            addView(entry(R.drawable.fol_ic_camera,"离线图片评测","批量测身份匹配、比较配置",R.id.system_offline,blue))
            divider()
            val options=row().apply {
                isVisible=false
                addView(button("模拟多人竞争",R.id.queue_demo).apply {background=surface(pale)},weight())
                addView(Space(host),dp(8),1)
                addView(button("四种算法对照",R.id.dispatch_open).apply {background=surface(pale)},weight())
            }
            addView(entry(R.drawable.fol_ic_users,"调度模拟","模拟多人竞争、对照四种算法",R.id.system_simulation,green).apply {
                setOnClickListener {
                    options.isVisible=!options.isVisible
                    (getChildAt(childCount-1) as TextView).text=if(options.isVisible)"  −" else "  ›"
                }
            })
            addView(options);divider()
            val orange=0xffaf612b.toInt()
            addView(entry(R.drawable.fol_ic_shield,"服务恢复实验","中断 AI 服务，观察重连和自检",R.id.crash,orange,text("仅调试",12,orange,true)))
            addView(text("",13,muted).apply {
                id=R.id.recovery;isVisible=false;pad(0,8)
                doAfterTextChanged {isVisible=!it.isNullOrBlank()}
            })
        }
        lab.addView(row().apply {
            addView(text("最近实验",17,ink,true),weight())
            addView(button("全部记录  ›",View.NO_ID).apply {
                background=null;pad(5,5);setOnClickListener {history.performClick()}
            })
        })
        lab.space(7);lab.addView(recent)
    }
    private val arcPaint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style=android.graphics.Paint.Style.STROKE;strokeWidth=dp(5).toFloat();strokeCap=android.graphics.Paint.Cap.ROUND
    }
    init {
        host.findViewById<View>(R.id.systemPage).background=LayerDrawable(arrayOf(rounded(paper,0),rounded(0xff382451.toInt(),0))).apply {
            setLayerGravity(1,Gravity.TOP or Gravity.FILL_HORIZONTAL)
        }
        buildTop();buildMonitor();buildLab()
        monitoring.setOnClickListener {select(false)}
        experiments.setOnClickListener {select(true)}
        select(false)
    }
    fun select(showLab:Boolean) {
        inLab=showLab
        listOf(lab,labInfo,history).forEach {it.isVisible=showLab}
        listOf(monitor,runInfo,settings).forEach {it.isVisible=!showLab}
        listOf(monitoring,experiments).forEachIndexed {i,b->
            val active=(i==1)==showLab
            b.isSelected=active;b.textSize=if(active)20f else 16f
            b.background=null;b.setTextColor(if(active)white else 0xffd7c6e9.toInt())
            b.setPadding(0,dp(10),dp(15),dp(10))
            b.setCompoundDrawables(null,null,null,if(active)rounded(white,2).apply {setBounds(0,0,dp(30),dp(3))} else null)
            b.compoundDrawablePadding=dp(4)
        }
        graphic.removeAllViews()
        graphic.addView(ImageView(host).apply {
            setImageResource(if(showLab)R.drawable.fol_system_lab else R.drawable.fol_system_layers)
        })
        if(showLab)graphic.addView(object:View(host) {
            override fun onDraw(canvas:android.graphics.Canvas) {
                val r=width*.33f
                canvas.translate(width/2f,height/2f)
                arcPaint.color=0x42ffffff;canvas.drawCircle(0f,0f,r,arcPaint)
                arcPaint.color=white;canvas.drawArc(-r,-r,r,r,-90f,360f*done/Course.entries.size,false,arcPaint)
            }
        })
        scroll.scrollTo(0,0);onChange()
    }
    fun summary(completed:Int,pending:Course?,title:String?,time:Long,open:()->Unit) {
        done=completed;graphic.getChildAt(1)?.invalidate()
        badge.text="$done / ${Course.entries.size}"
        count.text="${badge.text} 组已完成"
        next.text=when {pending==null->"查看六组结果  ›";done==0->"开始 · ${pending.title}  ›";else->"继续 · ${pending.title}  ›"}
        recent.removeAllViews()
        card(recent).apply {
            if(title==null)addView(text("完成前摄或离线实验后，在这里查看结果",13,muted).apply {pad(0,18)})
            else addView(entry(R.drawable.fol_ic_records,title,time.stamp("MM-dd  HH:mm"),View.NO_ID,
                tag=text("查看结果",12,purple,true)).apply {setOnClickListener {open()}})
        }
    }
    fun refresh(cfg:LabConfig,service:String,aiPid:Int?,metrics:MetricsRecorder) {
        if(inLab)return
        val connected=service=="已连接"
        state.text="●  AI 服务$service"
        val kind=if(cfg.dual)"双进程" else "单进程"
        mode.text=if(connected)"${kind}运行中" else "${kind}模式"
        val self=android.os.Process.myPid()
        pids.text=if(cfg.dual)"主进程 $self   /   AI 进程 ${aiPid ?: "—"}" else "主进程与 AI 共用 PID $self"
        val snap=metrics.monitor.snapshot()
        val current=if(snap.observing)snap.current else emptyList()
        TaskMonitor.stages.forEachIndexed {i,stage->
            val active=current.filter {it.spans.any {s->s.stage==stage && s.state==TaskMonitor.State.RUNNING}}
            stages[i].text=when(active.size) {0->"空闲";1->"第 ${active.first().key.seq} 帧";else->"${active.size} 帧执行中"}
        }
        policy.text="先进先出  ·  每段最多 ${cfg.capacity} 帧在途  ·  当前等待 ${snap.waiting} 帧"
        val r=metrics.resourceSnapshot()
        val stats=metrics.stats()
        metricTitle.text=if(!snap.observing && stats!=null)"上次采集性能" else "运行性能"
        fun fmt(v:Double?,unit:String)=v?.takeIf {it.isFinite()}?.let {String.format(Locale.CHINA,"%.1f",it)+unit} ?: "—"
        readings[0].text=fmt(r?.takeIf {it.containsKey("cpu_pct")}?.getDouble("cpu_pct"),"%")
        readings[1].text=fmt(r?.getInt("pss_kb")?.div(1024.0)," MB")
        readings[2].text=fmt(stats?.latency," ms")
    }
}
