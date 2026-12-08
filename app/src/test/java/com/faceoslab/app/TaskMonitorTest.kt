package com.faceoslab.app

import com.faceoslab.app.perf.TaskMonitor
import com.faceoslab.app.perf.TaskTiming
import org.junit.Assert.*
import org.junit.Test

class TaskMonitorTest {
    private fun event(m: TaskMonitor,kind: String,ms: Int,seq: Long=1,epoch: Long=10,note: String="") {
        m.record(TaskMonitor.Event(epoch,seq,kind,(1000L+ms)*1_000_000,1_000_000_000,20,30,note))
    }
    @Test fun timeoutDoesNotPretendNativeTaskHasExited() {
        val m=TaskMonitor();m.begin(10)
        event(m,"live_queued",0);event(m,"live_running",2);event(m,"timeout",1600)
        assertEquals(1,m.snapshot().running);assertEquals(1L,m.snapshot().expired)
        event(m,"recognized",1700)
        assertEquals("请求已过期",m.snapshot().tasks.single().outcome)
        event(m,"live_released",1800)
        assertEquals(0,m.snapshot().running)
    }
    @Test fun capacityRejectionIsNotWaitingAndIsCountedOnce() {
        val m=TaskMonitor();m.begin(10)
        event(m,"live_queued",0);event(m,"live_rejected",1);event(m,"busy",2)
        assertEquals(0,m.snapshot().waiting);assertEquals(1L,m.snapshot().dropped)
        assertEquals(1L,m.snapshot().received)
    }
    @Test fun parallelFramesAndMultipleWorkersRemainDistinct() {
        val m=TaskMonitor();m.begin(10)
        event(m,"detect_running",1,1);event(m,"detect_running",2,2)
        event(m,"live_running",3,3);event(m,"live_queued",4,4)
        assertEquals(3,m.snapshot().running);assertEquals(1,m.snapshot().waiting)
    }
    @Test fun endAndNewSessionDoNotAcceptStaleCallbacks() {
        val m=TaskMonitor();m.begin(10);event(m,"detect_running",0)
        m.end(1_010_000_000);assertEquals(0,m.snapshot().running)
        m.begin(11);event(m,"recognized",20,epoch=10);event(m,"frame_arrival",21,epoch=11)
        assertEquals(2,m.snapshot().tasks.size)
        assertEquals(1L,m.snapshot().received)
        assertEquals("观察已结束",m.snapshot().tasks.first().outcome)
        assertNotEquals(m.snapshot().tasks.first().key,m.snapshot().tasks.last().key)
    }
    @Test fun detectionOnlyDoesNotBecomeAnIdentitySuccess() {
        val m=TaskMonitor();m.begin(10)
        event(m,"frame_arrival",0);event(m,"detect_running",1);event(m,"task_end",10,note="无人脸 · 仅检测")
        event(m,"detect_released",11)
        assertEquals("无人脸 · 仅检测",m.snapshot().tasks.single().label)
        assertEquals(1L,m.snapshot().completed);assertEquals(0,m.snapshot().running)
    }
    @Test fun retentionIsBoundedWhileCountersKeepCounting() {
        val m=TaskMonitor(8);m.begin(10)
        repeat(100) { event(m,"frame_arrival",0,it+1L);event(m,"task_end",1,it+1L) }
        assertEquals(8,m.snapshot().tasks.size);assertEquals(100L,m.snapshot().completed)
    }
    @Test fun measuredTimelineAddsUpAndDoesNotInventMissingStages() {
        val m=TaskMonitor();m.begin(10)
        event(m,"frame_arrival",0);event(m,"detect_queued",2);event(m,"detect_running",5)
        event(m,"detect_start",5);event(m,"detect_end",23);event(m,"task_end",25)
        val segments=TaskTiming.segments(m.snapshot().tasks.single())
        assertEquals(25.0,segments.sumOf { it.ms },.0001)
        assertEquals(3.0,segments.filter { it.type=="wait" }.sumOf { it.ms },.0001)
        assertFalse(segments.any { it.type=="live" || it.type=="recog" })
        assertTrue(segments.any { it.type=="gap" })
    }
}
