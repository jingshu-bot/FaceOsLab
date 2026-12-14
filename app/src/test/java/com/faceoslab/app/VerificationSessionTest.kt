package com.faceoslab.app

import com.faceoslab.app.ui.VerificationSession
import com.faceoslab.app.ui.VerificationSession.Outcome
import org.junit.Assert.*
import org.junit.Test

class VerificationSessionTest {
    private val a=floatArrayOf(1f,0f)
    private val b=floatArrayOf(0f,1f)
    private fun start(continuous: Boolean=false)=VerificationSession().apply {
        if(continuous) selectMode(VerificationSession.Mode.CONTINUOUS)
        rearm(0)
    }
    private fun pass(s: VerificationSession,name: String="甲",time: Long=1) =
        s.finish(name,a,"已通过",Outcome.PASSED,time)
    private fun observe(s: VerificationSession,name: String,time: Long,v: FloatArray=a)=
        s.observePerson(name,v,time,.6f)

    @Test fun firstRoundHasExactlyOneOutcome() {
        val s=start();assertTrue(pass(s));repeat(20) { assertFalse(pass(s)) }
        assertEquals("甲",s.snapshot()!!.name)
    }
    @Test fun intermediateLiveFailuresDoNotEndRound() {
        val s=start();repeat(20) { s.noteLiveFailure() }
        assertNull(s.snapshot());assertTrue(pass(s))
        assertEquals(Outcome.PASSED,s.snapshot()!!.outcome)
    }
    @Test fun unknownIsFailureAndCannotBeOverwritten() {
        val s=start()
        assertTrue(s.finish("未知身份",a,"身份未确认",Outcome.UNKNOWN,1))
        assertFalse(s.snapshot()!!.passed);assertFalse(pass(s))
        assertFalse(s.shouldSubmit(2_000_000_000L))
    }
    @Test fun newPersonObservationOnlyRearmsAndDoesNotCreateSuccess() {
        val s=start(true);pass(s)
        assertFalse(observe(s,"乙",1_000_000_000L))
        assertTrue(observe(s,"乙",2_000_000_000L))
        assertEquals("甲",s.snapshot()!!.name)
        s.rearm(3_000_000_000L)
        assertNull(s.snapshot());assertTrue(pass(s,"乙",4_000_000_000L))
    }
    @Test fun samePersonNeverTriggersNewRound() {
        val s=start(true);pass(s)
        repeat(20) { assertFalse(observe(s,"甲",(it+1)*1_000_000_000L)) }
    }
    @Test fun briefMisclassificationClearsCandidate() {
        val s=start(true);pass(s)
        assertFalse(observe(s,"乙",1_000_000_000L))
        assertFalse(observe(s,"甲",2_000_000_000L))
        assertFalse(observe(s,"乙",3_000_000_000L))
    }
    @Test fun lostFaceAndExpiredCandidateNeedNewConfirmations() {
        val s=start(true);pass(s)
        observe(s,"乙",1_000_000_000L);s.clearCandidate()
        assertFalse(observe(s,"乙",2_000_000_000L))
        assertFalse(observe(s,"乙",6_000_000_000L))
        assertTrue(observe(s,"乙",7_000_000_000L))
    }
    @Test fun manualRetryAllowsSamePersonExactlyOnce() {
        val s=start();pass(s);s.rearm(2)
        assertTrue(pass(s,time=3));assertFalse(pass(s,time=4))
    }
    @Test fun timeoutIsOneTerminalOutcome() {
        val s=start()
        assertNull(s.timeoutOutcome(11_999_999_999L))
        assertEquals(Outcome.TIMEOUT,s.timeoutOutcome(12_000_000_000L))
        assertTrue(s.finish("未确认",null,"超时",Outcome.TIMEOUT,12_000_000_000L))
        assertNull(s.timeoutOutcome(20_000_000_000L));assertFalse(pass(s))
    }
    @Test fun timeoutAfterLivenessFailureHasSpecificReason() {
        val s=start();s.noteLiveFailure()
        assertEquals(Outcome.LIVE_FAILED,s.timeoutOutcome(12_000_000_000L))
    }
    @Test fun canceledRoundHasNoResultAndNoDeadline() {
        val s=start();s.cancel()
        assertFalse(pass(s));assertNull(s.snapshot())
        assertNull(s.timeoutOutcome(20_000_000_000L));assertFalse(s.shouldSubmit(100))
    }
    @Test fun failedRoundsDoNotMonitorOrAutomaticallyRetry() {
        for(outcome in listOf(Outcome.UNKNOWN,Outcome.LIVE_FAILED,Outcome.TIMEOUT)) {
            val s=start();s.finish("未确认",null,"未通过",outcome,1)
            assertFalse(observe(s,"乙",1_000_000_000L))
            assertFalse(observe(s,"乙",2_000_000_000L))
            assertFalse(s.shouldSubmit(3_000_000_000L))
        }
    }
    @Test fun monitorIsThrottledAndNormalRoundIsNot() {
        val s=start(true);assertTrue(s.shouldSubmit(0));assertTrue(s.shouldSubmit(1))
        pass(s,time=100)
        assertFalse(s.shouldSubmit(100_000_000L))
        assertTrue(s.shouldSubmit(900_000_100L));assertFalse(s.shouldSubmit(900_000_101L))
    }
    @Test fun restoredOutcomeKeepsItsMeaning() {
        val s=start();s.finish("未知身份",a,"身份未确认",Outcome.UNKNOWN,1)
        val restored=VerificationSession();restored.restore(s.snapshot())
        assertEquals(Outcome.UNKNOWN,restored.snapshot()!!.outcome)
        assertFalse(restored.snapshot()!!.passed);assertFalse(restored.shouldSubmit(999))
    }
    @Test fun returnedFeaturesCannotMutateSession() {
        val s=start();val input=a.copyOf()
        s.finish("甲",input,"已通过",Outcome.PASSED,1)
        input[0]=0f;s.snapshot()!!.embedding!![0]=0f
        assertEquals(1f,s.snapshot()!!.embedding!![0],0f)
    }
    @Test fun unknownCandidatesAreNotAllTreatedAsOnePerson() {
        val s=start(true);pass(s)
        assertFalse(observe(s,"未知身份",1_000_000_000L,a))
        assertFalse(observe(s,"未知身份",2_000_000_000L,b))
        assertTrue(observe(s,"未知身份",3_000_000_000L,b))
    }
    @Test fun singleModeIsDefaultAndDoesNotMonitorAfterSuccess() {
        val s=start();assertEquals(VerificationSession.Mode.SINGLE,s.mode);pass(s)
        assertFalse(s.shouldSubmit(2_000_000_000L))
        repeat(4) {assertFalse(observe(s,"乙",(it+1)*1_000_000_000L))}
        assertEquals("甲",s.snapshot()!!.name)
    }
    @Test fun singleModeRequiresExplicitNewRoundForAnotherResult() {
        val s=start();pass(s);assertFalse(pass(s,"乙"))
        s.rearm(2);assertTrue(pass(s,"乙",3));assertFalse(s.shouldSubmit(2_000_000_000L))
    }
    @Test(expected=IllegalStateException::class) fun cannotSwitchModeDuringActiveRound() {
        start().selectMode(VerificationSession.Mode.CONTINUOUS)
    }
    @Test fun switchingModeDoesNotStartNewRoundOrDiscardResult() {
        val s=start();pass(s);s.selectMode(VerificationSession.Mode.CONTINUOUS)
        assertEquals("甲",s.snapshot()!!.name)
        s.selectMode(VerificationSession.Mode.SINGLE)
        assertFalse(s.shouldSubmit(3_000_000_000L))
    }
    @Test fun timeoutAfterLivePassIsNotReportedAsLivenessFailure() {
        val s=start();s.noteLiveFailure();s.noteLivePass();s.noteLiveFailure()
        assertEquals(Outcome.TIMEOUT,s.timeoutOutcome(12_000_000_000L))
    }
    @Test fun previousRoundLivePassDoesNotLeakIntoNextRound() {
        val s=start();s.noteLivePass();s.cancel();s.rearm(1);s.noteLiveFailure()
        assertEquals(Outcome.LIVE_FAILED,s.timeoutOutcome(12_000_000_001L))
    }
}
