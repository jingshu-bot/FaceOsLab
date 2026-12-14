package com.faceoslab.app.equipment

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Station(val code: String, val title: String, val sample: String) {
    SCAN("A-03","三维扫描仪","青瓷花器"),
    PRINT("B-02","3D 打印机","螺旋灯罩"),
    SCOPE("C-01","数字显微镜","微观样本")
}
data class Booking(
    val id: Long, val station: Station, val name: String, val owner: String,
    val start: Long, val end: Long, val state: String,
    val entered: Long, val returned: Long, val verification: String?
) {
    val active get() = state=="使用中"
    val pending get() = state=="已预约" // Keep v1.2.0 records readable.
    val label get() = if(pending) "已申请" else state
    fun eligible(now: Long)=now in start until end
    fun elapsed(now: Long)=if(entered==0L) 0L else
        ((if(active) minOf(now,end) else returned)-entered).coerceAtLeast(0)
    val slot get()=clock.format(Instant.ofEpochMilli(start))+" — "+clock.format(Instant.ofEpochMilli(end))
    companion object {
        private val clock=DateTimeFormatter.ofPattern("MM/dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"))
        fun duration(ms: Long): String {
            val s=ms.coerceAtLeast(0)/1000
            return String.format(Locale.ROOT,"%02d:%02d:%02d",s/3600,s/60%60,s%60)
        }
    }
}
data class Board(val people: Map<String,String>,val open: List<Booking>,
    val recent: List<Booking>,val offline: Boolean,val now: Long) {
    val current get()=open.firstOrNull { it.active }
    val next get()=open.firstOrNull { it.pending && it.eligible(now) && people[it.name]==it.owner }
    fun status(b: Booking)=when {
        b.active -> "使用中"
        !b.pending -> b.label
        b.end<=now -> "已过期"
        people[b.name]!=b.owner -> "登记已变更"
        offline -> "设备检修"
        b.start>now -> "未到时段"
        current!=null || b.id!=next?.id -> "排队中"
        else -> "可上机"
    }
    fun reason(b: Booking)=when(status(b)) {
        "可上机" -> "已到时段且排到本人。请完成本次活体与身份核验。"
        "排队中" -> "前方仍有人使用或等待。等待不延长申请截止时间。"
        "未到时段" -> "请在申请时段内，排到本人后刷脸上机。"
        "设备检修" -> "设备暂停分配。申请保留，等待不会延长截止时间。"
        "登记已变更" -> "人员已删除或重新录入。请取消此申请并重新申请。"
        "使用中" -> "已分配给本次申请。结束使用后请归还设备。"
        "已过期" -> "申请时段已结束。需要使用请重新申请。"
        "已取消" -> "本次申请已取消，未占用设备。"
        else -> "本次使用已结束，可查看使用单并导出 PDF。"
    }
}
data class ClaimResult(val granted: Boolean,val message: String,val booking: Booking?)
