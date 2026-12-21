package com.faceoslab.app.equipment

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Waiting consumes the original slot. Its end stays fixed, so urgency is fixed too. */
object TaskDeadline {
    val zone:ZoneId=ZoneId.of("Asia/Shanghai")
    private val format=DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm",Locale.CHINA).withZone(zone)
    const val MINUTE=60_000L
    const val RULE="余量 = 任务截止时间 − 申请结束时间。15 分钟以内为高，超过 15 分钟且不超过 60 分钟为较高，其余为普通。"
    fun stamp(time:Long):String=format.format(Instant.ofEpochMilli(time))
    fun earliest(end:Long)=((end+MINUTE-1)/MINUTE)*MINUTE

    fun priority(end:Long,deadline:Long?):Int {
        if(deadline==null)return 1
        require(deadline>=end) { "任务截止时间过早，最早可选 ${stamp(earliest(end))}" }
        return when {
            deadline-end<=15*MINUTE -> 3
            deadline-end<=60*MINUTE -> 2
            else -> 1
        }
    }

    fun label(level:Int)=when(level) {
        3 -> "高 P3"
        2 -> "较高 P2"
        else -> "普通 P1"
    }
    fun margin(end:Long,deadline:Long):String {
        val minutes=(deadline-end+MINUTE-1)/MINUTE
        return if(minutes==0L)"无余量" else "余量 ${minutes} 分钟"
    }
    fun explanation(b:Booking,policy:Dispatch.Policy,now:Long):String {
        val base=label(b.priority)
        val source=b.taskDeadline?.let { margin(b.end,it) }
            ?: if(b.priority>1)"旧申请" else "无截止时间"
        if(!b.pending || b.calledAt>0)return "$source · 基础$base"
        if(!policy.usesPriority)return "$source · $base（不参与排序）"
        if(policy==Dispatch.Policy.PRIORITY)return "$source · $base"
        val bonus=Dispatch.bonus(policy,now-b.start)
        return "$source · 基础 P${b.priority} + 等待加分 $bonus = P${b.priority+bonus}"
    }
}
