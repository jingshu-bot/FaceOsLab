package com.faceoslab.app.equipment

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.*
import com.faceoslab.app.R
import java.util.Locale
import java.util.concurrent.ExecutorService

/** Poll only while the monitor is visible. Keep all SQLite work on the equipment executor. */
class ResourceMonitor(private val activity: Activity,private val store: EquipmentStore,
                      private val disk: ExecutorService) {
    private val main=Handler(Looper.getMainLooper())
    private var dialog: AlertDialog?=null
    private var chooser: AlertDialog?=null
    private fun dp(v: Int)=(v*activity.resources.displayMetrics.density).toInt()
    fun dismiss(){chooser?.dismiss();dialog?.dismiss()}

    fun show() {
        if(dialog!=null)return
        val scroll=ScrollView(activity)
        val box=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),dp(8),dp(16),dp(12))
        }
        scroll.addView(box)
        val sheet=AlertDialog.Builder(activity).setTitle("资源调度 · 本机申请")
            .setView(scroll).setPositiveButton("完成",null).create()
        dialog=sheet
        fun label(parent: LinearLayout,words: String,size: Int=13,accent: Boolean=false) {
            parent.addView(TextView(activity).apply {
                text=words;textSize=size.toFloat()
                setTextColor(if(accent)0xff335fe5.toInt() else 0xff253d62.toInt())
                setPadding(0,dp(4),0,dp(5))
            })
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
                    label(box,"近 24 小时 · 统计已归还次数及其平均等待，使用率包含当前占用。",12)
                    result.onFailure {label(box,"读取失败 · "+it.message)}
                    result.onSuccess { all ->
                        all.forEach { (s,b) ->
                            val card=LinearLayout(activity).apply {
                                orientation=LinearLayout.VERTICAL
                                setBackgroundResource(R.drawable.fol_glass_card)
                                setPadding(dp(14),dp(10),dp(14),dp(10))
                            }
                            box.addView(card,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(10)})
                            label(card,s.code+"  "+s.title+" · "+b.state,16,true)
                            val active=b.current
                            if(active!=null) {
                                label(card,active.name+" · 剩余 "+Booking.duration(active.end-b.now))
                                card.addView(ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal).apply {
                                    max=1000
                                    progress=(1000L*active.elapsed(b.now)/(active.end-active.entered).coerceAtLeast(1)).toInt()
                                },LinearLayout.LayoutParams(-1,dp(12)))
                            }
                            label(card,"等待队列 · "+b.queue.size+" 人",14,true)
                            for((i,item) in b.queue.withIndex()) {
                                val status=if(item.calledAt>0)"到号 "+Booking.duration(item.callEnd-b.now+999)
                                    else "等待 "+Booking.duration(b.now-item.start)
                                label(card,"${i+1}  ${item.name} · ${(item.end-item.start)/60000} 分钟 · P${item.priority}\n$status")
                            }
                            val stats=b.stats
                            val rate=String.format(Locale.CHINA,"%.2f%%",stats.busyMs/864000.0)
                            val wait=if(stats.completed==0)"—" else Booking.duration(stats.waitMs)
                            label(card,"使用率 $rate  ·  已完成 ${stats.completed} 次\n平均等待 $wait",12)
                            card.addView(Button(activity,null,0,R.style.GlassSecondaryButton).apply {
                                text="策略 · "+b.policy.label+"  ▾"
                                setOnClickListener {
                                    chooser=AlertDialog.Builder(activity).setTitle(s.code+" · 后续叫号策略")
                                        .setSingleChoiceItems(Dispatch.Policy.entries.map {it.label}.toTypedArray(),b.policy.ordinal) { d,i ->
                                            d.dismiss();read(s to Dispatch.Policy.entries[i])
                                        }.setNegativeButton("取消",null).show()
                                }
                            },LinearLayout.LayoutParams(-1,-2))
                        }
                        label(box,"只调整未到号者。优先级数字越大越先，老化每等待 3 分钟加一级。同分按开始时间、申请编号排序。",12)
                    }
                    scroll.post {scroll.scrollTo(0,y)}
                    main.postDelayed({read()},1500L)
                }
            }
        }
        sheet.setOnDismissListener {main.removeCallbacksAndMessages(null);dialog=null}
        sheet.show();read()
    }
}
