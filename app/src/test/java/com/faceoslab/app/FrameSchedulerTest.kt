package com.faceoslab.app

import com.faceoslab.app.sched.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class FrameSchedulerTest {
    @Test fun onlyWaitingFrameIsReplacedAndItsResourceIsReturnedOnce() {
        val pool=StageExecutor("fresh",1,2)
        val schedule=FrameScheduler(pool,FramePolicy.LATEST)
        val started=CountDownLatch(1)
        val hold=CountDownLatch(1)
        val discarded=AtomicInteger()
        val finished=AtomicInteger()
        try {
            assertTrue(schedule.offer(onEvicted={discarded.addAndGet(100)}) {
                started.countDown()
                hold.await(3,TimeUnit.SECONDS)
                finished.addAndGet(1)
            })
            assertTrue(started.await(2,TimeUnit.SECONDS))
            assertTrue(schedule.offer(onEvicted={discarded.incrementAndGet()}) {finished.addAndGet(10)})
            assertTrue(schedule.offer(onEvicted={discarded.addAndGet(1000)}) {finished.addAndGet(100)})
            assertEquals(1,discarded.get())
            assertEquals(2,pool.inFlight)
        } finally {
            hold.countDown()
            pool.shutdown()
            pool.awaitDrained()
        }
        assertEquals(101,finished.get())
        assertEquals(1,pool.dropped.get())
        assertTrue(pool.snapshot().contains("permits=2/2 inFlight=0"))
    }

    @Test fun twoBusyWorkersSkipUntilAWorkerIsFree() {
        val pool=StageExecutor("dual",2,2)
        val s=FrameScheduler(pool,FramePolicy.DUAL)
        val started=CountDownLatch(2)
        val hold=CountDownLatch(1)
        val released=CountDownLatch(2)
        try {
            repeat(2) {
                assertTrue(s.offer({if(it=="released")released.countDown()},{}) {
                    started.countDown();hold.await(3,TimeUnit.SECONDS)
                })
            }
            assertTrue(started.await(2,TimeUnit.SECONDS))
            assertTrue(s.atCapacity())
            assertFalse(s.offer(onEvicted={fail("running frame was evicted")}) {fail("exceeded capacity")})
            hold.countDown()
            assertTrue(released.await(2,TimeUnit.SECONDS))
            assertFalse(s.atCapacity())
            assertTrue(s.offer(onEvicted={}) {})
        } finally { hold.countDown();pool.shutdown();pool.awaitDrained() }
    }
}
