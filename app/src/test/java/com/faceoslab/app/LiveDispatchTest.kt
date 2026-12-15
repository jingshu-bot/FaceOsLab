package com.faceoslab.app

import com.faceoslab.app.equipment.*
import org.junit.Assert.*
import org.junit.Test

class LiveDispatchTest {
    private val now=3_600_000L
    private val roster=mapOf("甲" to "a","乙" to "b","丙" to "c")
    private fun request(id: Int,age: Int,length: Int,p: Int): Booking {
        val name=roster.keys.elementAt(id-1)
        val start=now-age*60_000L
        return Booking(id.toLong(),Station.PRINT,name,roster.getValue(name),start,
            start+length*60_000L,"已预约",0,0,null,p)
    }
    private val a=request(1,7,60,2)
    private val b=request(2,2,15,1)
    private val c=request(3,1,30,3)
    private val jobs=listOf(c,b,a)
    private fun replay(rows: List<Booking>,until: Long)=
        Dispatch.settle(rows,roster,Dispatch.Policy.FIFO,now,until)

    @Test fun activeQueueUsesPolicyAndAge() {
        fun next(policy: Dispatch.Policy)=Board(roster,jobs,emptyList(),now,policy).next
        assertEquals(a,next(Dispatch.Policy.FIFO))
        assertEquals(b,next(Dispatch.Policy.SHORT))
        assertEquals(c,next(Dispatch.Policy.PRIORITY))
        assertEquals(a,next(Dispatch.Policy.AGING))
    }
    @Test fun calledJobCannotBeOvertakenByAPolicyChange() {
        val rows=replay(jobs,now)
        for(policy in Dispatch.Policy.entries) {
            val board=Board(roster,rows,emptyList(),now,policy)
            assertEquals("等待上机",board.state)
            assertEquals(a.id,board.next!!.id)
            assertEquals(1,board.position(a))
        }
    }
    @Test fun reopeningReplaysMultipleMissedTurnsWithoutReset() {
        val rows=replay(jobs,now)
        val later=Dispatch.settle(rows,roster,Dispatch.Policy.FIFO,now+90_000,now+250_000)
        assertEquals(2,later.count { it.state=="叫号超时" })
        assertEquals(now+240_000,later.single {it.pending}.calledAt)
        assertEquals("丙",later.single {it.pending}.name)
    }
    @Test fun activeDeadlineAndShortRemainingSlotAreBothRespected() {
        val active=a.copy(state="使用中",entered=now-100,end=now+30_000)
        val results=replay(listOf(active,b.copy(end=now+40_000),c),now+45_000)
        assertEquals("到期归还",results[0].state)
        assertEquals(now+30_000,results[0].returned)
        assertEquals("已过期",results[1].state)
        assertEquals(now+40_000,results[2].calledAt)
    }
    @Test fun futureRequestsDoNotGetAnEarlyCall() {
        val future=a.copy(start=now+30_000)
        assertEquals(0L,replay(listOf(future),now+5_000).single().calledAt)
        assertEquals(now+30_000,replay(listOf(future),now+50_000).single().calledAt)
    }
    @Test fun changedEnrollmentYieldsImmediately() {
        val rows=replay(listOf(a.copy(owner="old",calledAt=now-1000),b),now+500)
        assertEquals(0L,rows.first().calledAt)
        assertEquals(now+500,rows.last().calledAt)
    }
}
