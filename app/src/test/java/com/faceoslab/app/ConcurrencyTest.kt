package com.faceoslab.app

import com.faceoslab.app.sched.StageExecutor
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ConcurrencyTest {
    @Test fun observerFailureCannotLeakPermitOrPreventTask() {
        val pool=StageExecutor("observe",1,1);val ran=CountDownLatch(1)
        assertTrue(pool.submit({ throw IllegalStateException("observer") }) { ran.countDown() })
        assertTrue(ran.await(2,TimeUnit.SECONDS));pool.shutdown();pool.awaitDrained()
        assertTrue(pool.snapshot().contains("permits=1/1 inFlight=0"))
    }
    @Test fun capacityCountsRunningAndQueuedTogether() {
        val pool=StageExecutor("test",1,2);val hold=CountDownLatch(1)
        assertTrue(pool.submit { hold.await(2,TimeUnit.SECONDS) })
        assertTrue(pool.submit { })
        assertFalse(pool.submit { fail("must not run") })
        hold.countDown();pool.shutdown();pool.awaitDrained()
        assertTrue(pool.snapshot().contains("permits=2/2 inFlight=0"))
    }
    @Test fun exceptionReturnsPermit() {
        val pool=StageExecutor("test",1,1);val ran=CountDownLatch(1)
        assertTrue(pool.submit { try { throw IllegalStateException("expected test exception") } finally { ran.countDown() } })
        assertTrue(ran.await(2,TimeUnit.SECONDS));pool.shutdown();pool.awaitDrained()
        assertTrue(pool.snapshot().contains("permits=1/1 inFlight=0"))
    }
    @Test fun submissionAfterShutdownReturnsPermit() {
        val pool=StageExecutor("test",1,2);pool.shutdown()
        assertFalse(pool.submit { fail("must not run") });pool.awaitDrained()
        assertTrue(pool.snapshot().contains("permits=2/2 inFlight=0"))
    }
    @Test fun uiTimeoutDoesNotReleaseRunningTask() {
        val pool=StageExecutor("test",1,1);val hold=CountDownLatch(1)
        assertTrue(pool.submit { hold.await(2,TimeUnit.SECONDS) })
        // A caller may stop waiting; admission remains blocked until the consumer exits.
        assertFalse(pool.submit { });hold.countDown();pool.shutdown();pool.awaitDrained()
        assertTrue(pool.snapshot().contains("permits=1/1 inFlight=0"))
    }
}
