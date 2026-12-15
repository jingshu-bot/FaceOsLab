package com.faceoslab.app.equipment

import android.app.Activity
import android.app.AlertDialog
import android.widget.*
import com.faceoslab.app.R

/** Virtual time, in-memory jobs only. No camera, database or verification records. */
class QueueDemo(private val activity: Activity) {
    private val box=LinearLayout(activity).apply {orientation=LinearLayout.VERTICAL}
    private val scroll=ScrollView(activity).apply { addView(box) }
    private var policy=Dispatch.Policy.FIFO
    private val initial=3_600_000L
    private var now=initial
    private var rows=emptyList<Booking>()
    private val people=mapOf("小林" to "a","小许" to "b","小陈" to "c","小周" to "d")
    private val log=mutableListOf<String>()
    private fun dp(n: Int)=(n*activity.resources.displayMetrics.density).toInt()
    private fun line(value: String,accent: Boolean=false) {
        box.addView(TextView(activity).apply {
            text=value;textSize=if(accent)16f else 13f
            setTextColor(if(accent)0xff335fe5.toInt() else 0xff344961.toInt())
            setPadding(0,dp(6),0,dp(6))
        })
    }
    private fun action(title: String,primary: Boolean=false,run: ()->Unit) {
        box.addView(Button(activity,null,0,if(primary)R.style.GlassButton else R.style.GlassSecondaryButton).apply {
            text=title;setOnClickListener {run()}
        },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(6)})
    }
    fun show() {
        box.setPadding(dp(20),dp(6),dp(20),dp(18))
        reset()
        AlertDialog.Builder(activity).setTitle("单人演示 · 模拟数据").setView(scroll)
            .setPositiveButton("结束演示",null).show()
    }
    private fun reset() {
        now=initial
        rows=people.keys.mapIndexed { i,name ->
            val start=now-listOf(13,7,2,1)[i]*60_000L
            Booking(i+1L,Station.SCAN,name,people.getValue(name),start,
                start+listOf(15,60,15,30)[i]*60_000L,if(i==0)"使用中" else "已预约",
                if(i==0)start else 0L,0,null,listOf(1,2,1,3)[i])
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
        line("虚拟时间 +"+Booking.duration(now-initial)+" · 仅在本窗口运行，演示不写入记录。")
        line("A-03  "+board.state+"  ·  "+(current?.name ?: next?.name ?: "无人排队"),true)
        if(current!=null)line("剩余 "+Booking.duration(current.end-now))
        for((i,b) in board.queue.withIndex()) {
            val state=if(b.calledAt>0)"到号 "+Booking.duration(b.callEnd-now) else "等待 "+Booking.duration(now-b.start)
            line("${i+1}  ${b.name} · ${(b.end-b.start)/60000} 分钟 · P${b.priority} · $state")
        }
        line(log.last(),true)
        if(current!=null) {
            action("模拟主动归还",true) {
                rows=rows.map {if(it==current)it.copy(state="已归还",returned=now) else it}
                advance(now,current.name+" 归还，重新选择队首。")
            }
            action("快进至到期归还") {advance(current.end,current.name+" 到期，自动释放设备。")}
        } else if(next!=null) {
            action("模拟本人上机 · "+next.name,true) {
                rows=rows.map {if(it==next)it.copy(state="使用中",entered=now) else it}
                advance(now,next.name+" 获得使用权，其余人员等待。")
            }
            action("模拟身份不符") {
                advance(now,"申请人与使用人不一致，未分配，保留原倒计时。")
            }
            action("快进至叫号超时") {advance(next.callEnd,next.name+" 未按时上机，自动顺延。")}
        }
        action("切换策略 · "+policy.label) {
            AlertDialog.Builder(activity).setTitle("已到号或使用中不被抢占")
                .setSingleChoiceItems(Dispatch.Policy.entries.map {it.label}.toTypedArray(),policy.ordinal) { d,i ->
                    d.dismiss();policy=Dispatch.Policy.entries[i]
                    advance(now,"采用"+policy.label+"，未到号申请已重新排序。")
                }.show()
        }
        action("重新演示"){reset()}
        scroll.post {scroll.scrollTo(0,0)}
    }
}
