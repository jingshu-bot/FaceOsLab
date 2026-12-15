package com.faceoslab.app

import com.faceoslab.app.perf.*
import com.faceoslab.app.experiment.Course
import org.junit.Assert.*
import org.junit.Test

class PerformanceWindowTest {
    @Test fun warmupAndDuplicatesNeverInflateFps() {
        val start=1_000_000_000L
        val w=PerformanceWindow(start)
        w.add("display",1,start+10,start-10,Double.NaN)
        for(i in 2L..4L)w.add("detect_end",i,start+i,start,3.0)
        repeat(2) {w.add("display",4,start+100_000_000,start,Double.NaN)}
        w.end(start*3)
        w.add("display",5,start*4,start,Double.NaN)
        val s=w.snapshot(start*5)
        assertEquals(1.5,s.detectFps!!,0.001)
        assertEquals(0.5,s.fullFps!!,0.001)
        assertEquals(100.0,s.p95!!,0.001)
    }
    @Test fun cpuIsPerPidAndCanExceedOneCore() {
        val d=CpuDelta()
        assertNull(d.sample(10,0,1))
        assertEquals(120.0,d.sample(10,1200,1_000_000_001)!!,0.001)
        assertNull(d.sample(11,1500,1_500_000_001))
    }
    @Test fun callbackAndUiAreSeparateFromModel() {
        val m=TaskMonitor();m.begin(1)
        m.record(TaskMonitor.Event(1,1,"recognized",50,10,callback=60))
        m.record(TaskMonitor.Event(1,1,"display",80,10))
        val timeline=TaskTiming.segments(m.snapshot().tasks.single())
        assertEquals(70L,timeline.sumOf {it.end-it.start})
        assertEquals("ui",timeline.last().type)
        assertEquals(20L,timeline.last().end-timeline.last().start)
    }
    @Test fun controlsOnlyChangeTheSelectedParameter() {
        assertEquals(listOf(0,1,1,0,0,1),Course.IPC.order(3))
        assertEquals(Course.THREAD.config(0),Course.THREAD.config(1).copy(detectThreads=1))
        assertEquals(Course.LIMIT.config(0),Course.LIMIT.config(1).copy(capacity=2))
        assertEquals(Course.MODEL.config(0),Course.MODEL.config(1).copy(optimized=false))
    }
}
