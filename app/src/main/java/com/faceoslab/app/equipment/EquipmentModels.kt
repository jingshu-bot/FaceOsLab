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
    val entered: Long, val returned: Long, val verification: String?,
    val priority: Int=1, val calledAt: Long=0, val taskDeadline: Long?=null
) {
    val callEnd get()=minOf(end,calledAt+120_000L)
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
    val recent: List<Booking>,val now: Long,
    val policy: Dispatch.Policy=Dispatch.Policy.PRIORITY,
    val stats: UsageStats=UsageStats()) {
    val current=open.firstOrNull { it.active }
    val queue=Dispatch.rank(policy,open.filter {
        it.pending && it.eligible(now) && people[it.name]==it.owner && (it.calledAt==0L || it.callEnd>now)
    },now)
    val next=queue.firstOrNull()
    val state=when {
        current!=null -> "使用中"
        next!=null -> "等待上机"
        else -> "空闲"
    }
    val ordered=listOfNotNull(current)+queue+open.filter { it!=current && it !in queue }
    fun position(b: Booking)=queue.indexOfFirst { it.id==b.id }+1
    fun status(b: Booking)=when {
        b.active -> "使用中"
        !b.pending -> b.label
        b.end<=now -> "已过期"
        people[b.name]!=b.owner -> "登记已变更"
        b.start>now -> "未到时段"
        b.calledAt>0 && now>=b.callEnd -> "叫号超时"
        current!=null || b.id!=next?.id -> "排队中"
        else -> "可上机"
    }
    fun reason(b: Booking)=when(status(b)) {
        "可上机" -> "已到号，请在倒计时结束前刷脸上机。"
        "排队中" -> "当前排第 ${position(b)} 位。到号保留最多 2 分钟，等待不延长申请时段。"
        "未到时段" -> "请在申请时段内，排到本人后刷脸上机。"
        "登记已变更" -> "人员已删除或重新录入。此申请已跳过，请重新申请。"
        "使用中" -> "已分配给本次申请。结束使用后请归还设备。"
        "已过期" -> "申请时段已结束。需要使用请重新申请。"
        "叫号超时" -> "未及时上机，已让给下一位。如有需要，请重新申请。"
        "已取消" -> "本次申请已取消，未占用设备。"
        else -> "本次使用已结束，可查看使用单并导出 PDF。"
    }
}
data class ClaimResult(val granted: Boolean,val message: String,val booking: Booking?)

data class UsageStats(val busyMs: Long=0,val waitMs: Long=0,val completed: Int=0)
enum class DeviceAction(val purpose: String,val title: String) {
    NOW("immediate","立即使用"), APPLY("apply","排队申请"), CLAIM("equipment","刷脸上机"),
    RETURN("return","归还设备"), CANCEL("cancel","取消申请")
}
data class DeviceCheck(val action: DeviceAction,val station: Station,val entry: Booking?=null) {
    val id get()=entry?.id ?: -1L
    val label get()=station.title+" · "+action.title
    val context get()=station.title+" · "+station.code+"\n"+when(action) {
        DeviceAction.NOW -> "核验本人后选择时长，确认时再次检查空闲状态"
        DeviceAction.APPLY -> "核验本人后选择申请时段，到号后需再次刷脸上机"
        else -> "申请 A-"+id+" · "+entry!!.name+"\n"+entry.slot+" · 请本人完成"+action.title
    }
}
fun purposeLabel(purpose: String?,id: Long): String {
    val action=DeviceAction.entries.firstOrNull { it.purpose==purpose }
    return when {
        action!=null -> (if(action==DeviceAction.CLAIM)"设备上机" else action.title)+if(id>0)" · 申请 A-$id" else ""
        purpose=="standalone" -> "独立身份核验"
        else -> "用途未记录"
    }
}
