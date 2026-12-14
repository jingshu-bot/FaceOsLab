package com.faceoslab.app

import com.faceoslab.app.equipment.Dispatch
import com.faceoslab.app.equipment.Dispatch.Job
import com.faceoslab.app.equipment.Dispatch.Policy
import org.junit.Assert.*
import org.junit.Test

class DispatchTest {
    @Test fun decisionsOnlyIncludeArrivedRequests() {
        val tasks=listOf(Job("B",7,2,2),Job("A",2,3,1),Job("C",8,1,4))
        for(p in Policy.entries) {
            val slots=Dispatch.schedule(p,tasks)
            assertEquals(listOf(2,7,9),slots.map { it.start })
            assertEquals(listOf("A","B","C"),slots.map { it.job.name })
        }
    }
    @Test fun agingGivesEarlierJobATurnAndDoesNotPreempt() {
        val jobs=listOf(Job("A",0,12,1),Job("B",1,5,1),Job("C",10,3,3))
        fun order(p: Policy)=Dispatch.schedule(p,jobs).joinToString("") { it.job.name }
        assertEquals("ACB",order(Policy.PRIORITY))
        assertEquals("ACB",order(Policy.SHORT))
        assertEquals("ABC",order(Policy.AGING))
        assertEquals("ABC",order(Policy.FIFO))
    }
}
