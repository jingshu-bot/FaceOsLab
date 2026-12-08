package com.faceoslab.app.report

import java.time.LocalDate
import java.time.ZoneId

object ReportPeriod {
    private val zone=ZoneId.of("Asia/Shanghai")
    fun dates(from: String,to: String): Pair<Long,Long> {
        val a=LocalDate.parse(from);val b=LocalDate.parse(to)
        require(!b.isBefore(a)) {"结束日期不能早于开始日期"}
        return a.atStartOfDay(zone).toInstant().toEpochMilli() to b.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
    fun recent(days: Long,now: Long=System.currentTimeMillis()): Pair<String,String> {
        val today=java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return today.minusDays(days-1).toString() to today.toString()
    }
}
