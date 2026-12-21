package com.faceoslab.app

import com.faceoslab.app.equipment.*
import com.faceoslab.app.equipment.Dispatch.Policy
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class TaskDeadlineTest {
    private val m=TaskDeadline.MINUTE
    private val now=1000*m
    private fun job(id:Long,age:Int,duration:Int,margin:Int?):Booking {
        val start=now-age*m
        val end=start+duration*m
        val due=margin?.let {end+it*m}
        return Booking(id,Station.SCAN,"人$id","人$id",start,end,"已预约",0,0,null,
            TaskDeadline.priority(end,due),taskDeadline=due)
    }
    @Test fun exactBoundariesAndNoDeadline() {
        assertEquals(1,TaskDeadline.priority(now,null))
        assertEquals(3,TaskDeadline.priority(now,now))
        assertEquals(3,TaskDeadline.priority(now,now+15*m))
        assertEquals(2,TaskDeadline.priority(now,now+15*m+1))
        assertEquals(2,TaskDeadline.priority(now,now+60*m))
        assertEquals(1,TaskDeadline.priority(now,now+60*m+1))
        assertTrue(runCatching {TaskDeadline.priority(now,now-1)}.exceptionOrNull() is IllegalArgumentException)
    }
    @Test fun datePickerRoundsUpAcrossMidnight() {
        val end=LocalDateTime.of(2026,12,31,23,59,59).atZone(TaskDeadline.zone).toInstant().toEpochMilli()
        val due=TaskDeadline.earliest(end)
        assertEquals("2027/01/01 00:00",TaskDeadline.stamp(due))
        assertEquals(due,TaskDeadline.earliest(due))
        assertEquals("余量 1 分钟",TaskDeadline.margin(end,due))
    }
    @Test fun soonerDeadlineBreaksPriorityTiesButDoesNotAffectOtherPolicies() {
        val first=job(1,2,15,15)
        val second=job(2,1,15,5)
        val both=listOf(first,second)
        for(p in Policy.entries)assertEquals(if(p.usesPriority)second else first,Dispatch.rank(p,both,now).first())
        val fixed=first.copy(calledAt=now)
        for(p in Policy.entries)assertEquals(fixed,Dispatch.rank(p,listOf(second,fixed),now).first())
    }
    @Test fun earlierDeadlineCanHaveMoreSlackAndLessUrgency() {
        val short=job(1,0,15,30)
        val long=job(2,0,60,10)
        assertEquals(long,Dispatch.rank(Policy.PRIORITY,listOf(short,long),now).first())
        assertEquals(short,Dispatch.rank(Policy.SHORT,listOf(short,long),now).first())
    }
    @Test fun teachingExampleUsesTheSameLevelsAndTieBreaker() {
        for(job in Dispatch.sample)assertEquals(job.priority,
            TaskDeadline.priority((job.arrival+job.minutes)*m,requireNotNull(job.deadline)*m))
        val jobs=listOf(Dispatch.Job("A",0,10,1),Dispatch.Job("B",2,5,3,21),Dispatch.Job("C",3,5,3,20))
        assertEquals("ACB",Dispatch.schedule(Policy.PRIORITY,jobs).joinToString("") {it.job.name})
        assertEquals("ABC",Dispatch.schedule(Policy.FIFO,jobs).joinToString("") {it.job.name})
    }
    @Test fun noDeadlineRanksAfterEqualScoreWithDeadlineThenByStartAndId() {
        val plain=job(1,3,30,null)
        val timed=job(2,0,30,70)
        val third=job(3,0,30,70)
        assertEquals(listOf(timed,third,plain),Dispatch.rank(Policy.PRIORITY,listOf(third,plain,timed),now))
        assertEquals(plain,Dispatch.rank(Policy.FIFO,listOf(third,plain,timed),now).first())
    }
    @Test fun replayUsesWaitAtReleaseAndDisplayedBonusMatchesOrder() {
        val old=job(1,6,60,30)
        val urgent=job(2,1,30,10)
        val active=job(3,15,15,null).copy(state="使用中",entered=now-15*m)
        val open=listOf(old,urgent,active)
        assertEquals(urgent,Dispatch.rank(Policy.AGING,open.take(2),now-1).first())
        assertEquals(old,Dispatch.rank(Policy.AGING,open.take(2),now).first())
        assertTrue(TaskDeadline.explanation(old,Policy.AGING,now).contains("基础 P2 + 等待加分 2 = P4"))
        val rows=Dispatch.settle(open,open.associate {it.name to it.owner},Policy.AGING,now-m,now+2*m)
        assertEquals("叫号超时",rows[0].state)
        assertEquals(now+2*m,rows[1].calledAt)
        assertEquals(urgent.taskDeadline,rows[1].taskDeadline)
    }
}
