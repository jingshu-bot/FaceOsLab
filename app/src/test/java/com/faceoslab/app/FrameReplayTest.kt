package com.faceoslab.app

import com.faceoslab.app.experiment.FrameReplay
import com.faceoslab.app.experiment.SchedulingStudy
import com.faceoslab.app.sched.FramePolicy
import org.junit.Assert.*
import org.junit.Test

class FrameReplayTest {
    @Test fun futureEvictionDoesNotRemoveAnEarlierWaitingFrame() {
        val rows=FramePolicy.entries.flatMap { p->
            val common=listOf("1,$p,0,10,10,12,70,done,${p.workers},1,100,HIGH,high,11,71,-1")
            common+when(p) {
                FramePolicy.LATEST->listOf("1,LATEST,1,20,20,0,0,evict,1,1,100,HIGH,high,21,31,2",
                    "1,LATEST,2,30,30,72,80,done,1,1,100,HIGH,high,32,81,-1")
                else->listOf("1,$p,1,20,20,${if(p==FramePolicy.DUAL)22 else 72},80,done,${p.workers},1,100,HIGH,high,21,81,-1",
                    "1,$p,2,30,30,0,0,${if(p==FramePolicy.DUAL)"skip" else "reject"},${p.workers},1,100,HIGH,high,32,32,-1")
            }
        }
        val csv=SchedulingStudy.HEADER+"\n"+rows.joinToString("\n")
        val log=requireNotNull(FrameReplay.parse(csv))
        assertEquals(listOf(0,1),log.step(0,1,FramePolicy.LATEST).slots.map {it.seq})
        assertEquals(listOf(0,1),log.step(0,2,FramePolicy.BASE).slots.map {it.seq})
        assertEquals(listOf(0,2),log.step(0,2,FramePolicy.LATEST).slots.map {it.seq})
        assertEquals(1,log.step(0,2,FramePolicy.LATEST).removed?.seq)
        assertNull(FrameReplay.parse(csv.substringBefore(",decision_ns")))
    }
}
