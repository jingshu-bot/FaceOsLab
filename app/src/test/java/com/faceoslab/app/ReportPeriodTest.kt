package com.faceoslab.app

import com.faceoslab.app.report.ReportPeriod
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ReportPeriodTest {
    @Test fun inclusiveShanghaiDay() {
        val range=ReportPeriod.dates("2026-12-07","2026-12-07")
        assertEquals(Instant.parse("2026-12-06T16:00:00Z").toEpochMilli(),range.first)
        assertEquals(Instant.parse("2026-12-07T16:00:00Z").toEpochMilli(),range.second)
    }
    @Test fun sevenDaysUsesLocalDateAtUtcBoundary() {
        assertEquals("2026-12-01" to "2026-12-07",ReportPeriod.recent(7,Instant.parse("2026-12-06T17:00:00Z").toEpochMilli()))
    }
    @Test(expected=IllegalArgumentException::class) fun reversedDatesRejected() {ReportPeriod.dates("2026-12-08","2026-12-07")}
    @Test(expected=java.time.format.DateTimeParseException::class) fun invalidDayRejected() {ReportPeriod.dates("2026-02-30","2026-12-07")}
}
