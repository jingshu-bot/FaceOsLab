package com.faceoslab.app

import com.faceoslab.app.equipment.*
import org.junit.Assert.*
import org.junit.Test

class EquipmentFlowTest {
    private fun request(id: Long=1,start: Long=100,end: Long=1000,
        owner: String="a",name: String="甲",state: String="已预约") =
        Booking(id,Station.SCAN,name,owner,start,end,state,0,0,null)
    private fun board(open: List<Booking>,now: Long=200,offline: Boolean=false,
        people: Map<String,String> = mapOf("甲" to "a","乙" to "b")) =
        Board(people,open,emptyList(),offline,now)
    @Test fun firstRegisteredApplicantCanUseWithoutAnyTrainingState() {
        val a=request()
        assertEquals("可上机",board(listOf(a)).status(a))
        assertEquals(a,board(listOf(a)).next)
    }
    @Test fun activeSessionBlocksNextEvenIfTimeAndIdentityAreEligible() {
        val a=request(state="使用中")
        val b=request(2,owner="b",name="乙")
        val v=board(listOf(a,b))
        assertEquals("使用中",v.status(a))
        assertEquals("排队中",v.status(b))
    }
    @Test fun changedRegistrationDoesNotBlockOtherEligiblePeople() {
        val a=request()
        val b=request(2,owner="b",name="乙")
        val v=board(listOf(a,b),people=mapOf("甲" to "new-owner","乙" to "b"))
        assertEquals("登记已变更",v.status(a))
        assertEquals(b,v.next)
        assertEquals("可上机",v.status(b))
    }
    @Test fun futureAndExpiredRequestsNeverBecomeQueueHead() {
        val future=request(start=300)
        val expired=request(2,end=200,owner="b",name="乙")
        val v=board(listOf(future,expired))
        assertNull(v.next)
        assertEquals("未到时段",v.status(future))
        assertEquals("已过期",v.status(expired))
    }
    @Test fun maintenancePreventsUseAndTerminalStatusRemainsVisible() {
        val a=request()
        val v=board(listOf(a),offline=true)
        assertEquals("设备检修",v.status(a))
        assertEquals("已取消",v.status(a.copy(state="已取消")))
        assertEquals("已归还",v.status(a.copy(state="已归还")))
    }
    @Test fun usageClockEndsAtDeadlineOrExplicitReturn() {
        val active=request(end=1000,state="使用中").copy(entered=200)
        assertEquals(800L,active.elapsed(2000))
        val returned=active.copy(state="已归还",returned=650)
        assertEquals(450L,returned.elapsed(2000))
        assertEquals("已申请",request().label)
    }
}
