package com.faceoslab.app.equipment

import android.app.Activity
import com.faceoslab.app.ui.LabSurface
import android.widget.*

/** Virtual time, in-memory jobs only. No camera, database or verification records. */
internal class QueueDemo(activity:Activity):LabSurface(activity) {
    private val page=Panel("模拟多人竞争",true)
    private val box=page.body
    private var policy=Dispatch.Policy.FIFO
    private val initial=3_600_000L
    private var now=initial
    private var rows=emptyList<Booking>()
    private val people=mapOf("小林" to "a","小许" to "b","小陈" to "c","小周" to "d")
    private val log=mutableListOf<String>()
    fun show() {
        reset()
        page.show()
    }
    private fun reset() {
        now=initial
        rows=people.keys.mapIndexed { i,name ->
            val start=now-listOf(13,7,2,1)[i]*60_000L
            val end=start+listOf(15,60,15,30)[i]*TaskDeadline.MINUTE
            val due=if(i==0)null else end+listOf(0,30,90,10)[i]*TaskDeadline.MINUTE
            Booking(i+1L,Station.SCAN,name,people.getValue(name),start,
                end,if(i==0)"使用中" else "已预约",
                if(i==0)start else 0L,0,null,TaskDeadline.priority(end,due),taskDeadline=due)
        }
        log.clear();log.add("三人排队，共享一台扫描仪。先切换策略，再释放设备。")
        render()
    }
    private fun advance(time: Long,event: String) {
        rows=Dispatch.settle(rows,people,policy,now,time)
        now=time
        log.add(event)
        render()
    }
    private fun render() {
        box.removeAllViews()
        val board=Board(people,rows.filter {it.active || it.pending},emptyList(),now,policy)
        val current=board.current
        val next=board.next
        with(page.top) {
            removeAllViews();background=wave(true,true)
            bar(page.title,page::close,tab("重新演示"){reset()},true)
            note("模拟数据   /   不写入记录",pale)
            addView(text(current?.let {it.name+"使用中"} ?: next?.let {it.name+"已到号"} ?: "空闲",25,white,true))
            note("A-03   三维扫描仪   ·   "+(current?.let {"剩余 "+Booking.duration(it.end-now)}
                ?: next?.let {"上机倒计时 "+Booking.duration(it.callEnd-now)} ?: "演示已结束"),white)
        }
        with(box) {
            addView(pairHeading(board.queue.size))
            if(board.queue.isNotEmpty())block {
                board.queue.forEachIndexed { i,b ->
                    if(i>0)line()
                    val state=if(b.calledAt>0)"到号 "+Booking.duration(b.callEnd-now) else "已等 ${(now-b.start)/60000} 分"
                    pair("${i+1}     "+b.name,state)
                    note("时段 ${(b.end-b.start)/60000} 分钟 · 任务截止 +${(requireNotNull(b.taskDeadline)-initial)/60000} 分钟")
                    note(TaskDeadline.explanation(b,policy,now),purple)
                }
            }
            block {
                pair(if(current==null)"当前叫号" else "预计下一位",next?.name ?: "无人等待")
                note(log.last())
            }
            note("虚拟时间  +"+Booking.duration(now-initial)).gravity=android.view.Gravity.CENTER
        }
        page.foot.removeAllViews()
        fun command(title:String,primary:Boolean=false,run:()->Unit) {
            if(page.foot.childCount>0)page.foot.gap(6)
            page.foot.addView(action(title,primary,click=run))
        }
        if(current!=null) {
            command("模拟主动归还",true) {
                rows=rows.map {if(it==current)it.copy(state="已归还",returned=now) else it}
                advance(now,current.name+" 归还，重新选择队首。")
            }
            command("快进至到期归还") {advance(current.end,current.name+" 到期，自动释放设备。")}
        } else if(next!=null) {
            command("模拟本人上机 · "+next.name,true) {
                rows=rows.map {if(it==next)it.copy(state="使用中",entered=now) else it}
                advance(now,next.name+" 获得使用权，其余人员等待。")
            }
            command("模拟身份不符") {
                advance(now,"申请人与使用人不一致，未分配，保留原倒计时。")
            }
            command("快进至叫号超时") {advance(next.callEnd,next.name+" 未按时上机，自动顺延。")}
        }
        if(current==null && next==null)command("结束演示",true,page::close)
        page.scroll.post {page.scroll.scrollTo(0,0)}
    }

    private fun pairHeading(size:Int)=row().apply {
        pad(0,12);addView(text("等待队列  ·  $size 人",16,ink,true),weight())
        addView(tab(policy.label+"  ▾") {
            DispatchViews(host).rules(null,policy) {
                policy=it;advance(now,"采用"+it.label+"，未到号申请已重新排序。")
            }
        })
    }
}
