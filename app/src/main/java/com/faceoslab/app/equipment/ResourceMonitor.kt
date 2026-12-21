package com.faceoslab.app.equipment

import android.app.Activity
import android.app.Dialog
import com.faceoslab.app.ui.LabSurface
import android.os.Handler
import android.os.Looper
import android.widget.*
import com.faceoslab.app.R
import java.util.Locale
import java.util.concurrent.ExecutorService

/** Poll only while the monitor is visible. Keep all SQLite work on the equipment executor. */
internal class ResourceMonitor(private val activity: Activity,private val store: EquipmentStore,
                      private val disk: ExecutorService):LabSurface(activity) {
    private val main=Handler(Looper.getMainLooper())
    private var dialog: Dialog?=null
    private var chooser: Dialog?=null
    fun dismiss(){chooser?.dismiss();dialog?.dismiss()}

    fun show() {
        if(dialog!=null)return
        val page=Panel("设备资源调度",true)
        val scroll=page.scroll
        val box=page.body
        val sheet=page.dialog
        dialog=sheet
        val expanded=mutableSetOf<Station>()
        val summary=text("正在读取本机申请",13,pale)
        page.top.apply {
            removeAllViews();background=wave(true,true)
            bar(page.title,page::close,chip("近 24 小时"),true)
            note("本机申请   /   实时队列",pale)
            addView(text("${Station.entries.size} 台设备",26,white,true));gap()
            addView(summary);gap()
        }
        fun read(change: Pair<Station,Dispatch.Policy>?=null) {
            if(dialog!==sheet)return
            main.removeCallbacksAndMessages(null)
            disk.execute {
                val result=runCatching {
                    change?.let {store.setPolicy(it.first,it.second)}
                    store.boards()
                }
                main.post {
                    if(dialog!==sheet)return@post
                    val y=scroll.scrollY
                    box.removeAllViews()
                    box.gap()
                    result.onFailure {box.note("读取失败 · "+it.message,red)}
                    result.onSuccess { all ->
                        summary.text=all.values.groupingBy {it.state}.eachCount().entries.joinToString("    /    ") {"${it.value} 台${it.key}"}
                        all.forEach { (s,b) ->
                            box.block {
                                addView(row().apply {
                                    addView(text(s.title+"    "+s.code,15,ink,true),weight());addView(chip(b.state))
                                })
                                val active=b.current
                                val desc=active?.let {it.name+" · 剩余 "+Booking.duration(it.end-b.now)} ?: b.next?.let {it.name+" 已到号"} ?: "无等待申请"
                                pair(desc,if(s in expanded)"收起  ⌃" else "查看队列 ${b.queue.size}  ›").setOnClickListener {
                                    if(!expanded.add(s))expanded.remove(s)
                                    read()
                                }
                                if(s in expanded) {
                                    if(b.queue.isEmpty())note("暂无排队申请")
                                    b.queue.forEachIndexed { i,item ->
                                        val status=if(item.calledAt>0)"到号 "+Booking.duration(item.callEnd-b.now+999)
                                            else "等待 "+Booking.duration(b.now-item.start)
                                        note("${i+1}  ${item.name} · ${(item.end-item.start)/60000} 分钟 · $status")
                                        item.taskDeadline?.let { note("任务截止 "+TaskDeadline.stamp(it)) }
                                        note(TaskDeadline.explanation(item,b.policy,b.now),purple)
                                    }
                                }
                                val stats=b.stats
                                val rate=String.format(Locale.CHINA,"%.1f%%",stats.busyMs/864000.0)
                                meter(stats.busyMs/86400000.0,if(active==null)green else purple)
                                val wait=if(stats.completed==0)"—" else Booking.duration(stats.waitMs)
                                note("使用率 $rate    已归还 ${stats.completed} 次    平均等 $wait")
                                line()
                                pair("后续叫号策略",b.policy.label+"  ›").setOnClickListener {
                                    chooser=DispatchViews(host).rules(s,b.policy) {read(s to it)}
                                }
                            }
                        }
                        box.note("使用率包含当前占用，平均等待按已归还申请统计。")
                    }
                    scroll.post {scroll.scrollTo(0,y)}
                    main.postDelayed({read()},1500L)
                }
            }
        }
        sheet.setOnDismissListener {main.removeCallbacksAndMessages(null);dialog=null}
        page.show();read()
    }
}
