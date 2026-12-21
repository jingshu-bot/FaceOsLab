package com.faceoslab.app.equipment

import android.app.*
import android.view.Gravity
import android.widget.LinearLayout
import com.faceoslab.app.ui.LabSurface
import java.util.Locale

internal class DispatchViews(host:Activity):LabSurface(host) {
    private val descriptions=listOf("按申请时段开始时间排序","使用时间短的申请优先",
        Dispatch.Policy.PRIORITY.guidance(),Dispatch.Policy.AGING.guidance())
    fun rules(station:Station?,policy:Dispatch.Policy,change:((Dispatch.Policy)->Unit)?=null):Dialog {
        val options=Dispatch.Policy.entries.map {it.label to descriptions[it.ordinal]}
        val name=station?.title ?: "调度模拟"
        val help=TaskDeadline.RULE+" 同分同截止时按开始时间、申请号排序。已叫号或使用中不受影响。"
        if(change!=null)return choose("$name · 切换策略",options,policy.ordinal,
            if(station==null)"只影响本次演示。$help" else "调整本机后续叫号顺序。$help",
            if(station==null)null else "确认更改"){change(Dispatch.Policy.entries[it])}
        val p=Panel("$name · 调度规则")
        options.forEachIndexed { i,(title,desc) ->
            p.body.block(if(i==policy.ordinal)pale else paper) {
                pair(title,if(i==policy.ordinal)"当前策略" else "");note(desc)
            }
        }
        p.body.note(help+"可在运行监控的设备资源调度中调整。")
        return p.show()
    }

    fun comparison() {
        val p=Panel("四种算法对照",true)
        val colors=intArrayOf(0xff7050bc.toInt(),0xff4889c1.toInt(),0xff298e83.toInt(),0xffc3793a.toInt(),0xffad598c.toInt(),0xff615786.toInt())
        p.top.removeAllViews()
        p.top.bar(p.title,p::close,tab("任务参数") {
            val info=Panel("任务参数")
            info.body.note("单位为分钟。余量按截止时间减去到达时间和用时计算。")
            for(job in Dispatch.sample)info.body.pair("任务 "+job.name,"到达 ${job.arrival}   用时 ${job.minutes}   截止 ${job.deadline}   P${job.priority}")
            info.show()
        })
        val runs=Dispatch.Policy.entries.associateWith {Dispatch.schedule(it)}
        val means=runs.mapValues { (_,slots)->slots.map {it.waitTime}.average() }
        with(p.body) {
            note("6 个模拟任务   /   1 台设备   /   非抢占式")
            addView(row().apply {
                Dispatch.sample.forEachIndexed {i,j->addView(text("● "+j.name,14,colors[i],true),weight())}
            });gap(17)
            runs.forEach { (policy,slots) ->
                block {
                    pair(policy.label,String.format(Locale.CHINA,"平均等待 %.1f 分",means[policy]))
                    addView(row().apply {
                        slots.forEach { slot ->
                            val name=slot.job.name
                            addView(text(name,11,white,true).apply {
                                gravity=Gravity.CENTER;background=rounded(colors[name[0]-'A'],4)
                            },LinearLayout.LayoutParams(0,dp(34),slot.job.minutes.toFloat()))
                        }
                    })
                    gap()
                    addView(row().apply {
                        addView(text("0 分",12,muted),weight())
                        addView(text("最长等待 ${slots.maxOf {it.waitTime}} 分",12,muted))
                        addView(text("${slots.last().end} 分",12,muted).apply {gravity=Gravity.END},weight())
                    });gap(3)
                }
            }
            block(pale) {
                pair("本组平均等待最短",means.minBy {it.value}.key.label)
                note("老化策略每等 3 分钟加一级。设备实际队列不变。")
            }
        }
        p.show()
    }
}
