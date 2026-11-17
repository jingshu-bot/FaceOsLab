package com.faceoslab.app

import com.faceoslab.app.ui.VerificationSession
import org.junit.Assert.*
import org.junit.Test

class VerificationSessionTest {
    private val a = floatArrayOf(1f, 0f)
    private val b = floatArrayOf(0f, 1f)
    private fun decide(s: VerificationSession, name: String, time: Long = 0L, v: FloatArray = a) =
        s.accept(name, v, "result:$name", time, .6f)

    @Test fun samePersonProducesOnlyOneDecision() {
        val s = VerificationSession()
        assertTrue(decide(s, "甲"))
        repeat(20) { assertFalse(decide(s, "甲", (it + 1) * 1_000_000_000L)) }
        assertEquals("甲", s.snapshot()!!.name)
    }
    @Test fun differentPersonNeedsTwoConsecutiveObservations() {
        val s = VerificationSession()
        assertTrue(decide(s, "甲"))
        assertFalse(decide(s, "乙", 1_000_000_000L))
        assertTrue(decide(s, "乙", 2_000_000_000L))
        assertFalse(decide(s, "乙", 3_000_000_000L))
        assertFalse(decide(s, "甲", 4_000_000_000L))
        assertTrue(decide(s, "甲", 5_000_000_000L))
    }
    @Test fun briefMisclassificationDoesNotCreateRecord() {
        val s = VerificationSession()
        decide(s, "甲")
        assertFalse(decide(s, "乙", 1_000_000_000L))
        assertFalse(decide(s, "甲", 2_000_000_000L))
        assertFalse(decide(s, "乙", 3_000_000_000L))
    }
    @Test fun lostFaceClearsCandidateButDoesNotForgetCompletedPerson() {
        val s = VerificationSession()
        decide(s, "甲")
        decide(s, "乙", 1_000_000_000L)
        s.clearCandidate()
        assertFalse(decide(s, "乙", 2_000_000_000L))
        assertFalse(decide(s, "甲", 3_000_000_000L))
    }
    @Test fun staleCandidateCannotTriggerChange() {
        val s = VerificationSession()
        decide(s, "甲")
        assertFalse(decide(s, "乙", 1_000_000_000L))
        assertFalse(decide(s, "乙", 5_000_000_000L))
        assertTrue(decide(s, "乙", 6_000_000_000L))
    }
    @Test fun manualRearmAllowsSamePersonAgain() {
        val s = VerificationSession()
        decide(s, "甲")
        s.rearm()
        assertNull(s.snapshot())
        assertTrue(decide(s, "甲", 1_000_000_000L))
    }
    @Test fun monitoringIsThrottledAfterCompletionOnly() {
        val s = VerificationSession()
        assertTrue(s.shouldSubmit(0)); assertTrue(s.shouldSubmit(1))
        decide(s, "甲", 100)
        assertFalse(s.shouldSubmit(100_000_000))
        assertTrue(s.shouldSubmit(900_000_100))
        assertFalse(s.shouldSubmit(900_000_101))
        assertTrue(s.shouldSubmit(1_800_000_100))
    }
    @Test fun restoringCompletedStatePreservesDeduplication() {
        val s = VerificationSession(); decide(s, "甲")
        val restored = VerificationSession(); restored.restore(s.snapshot())
        assertFalse(decide(restored, "甲", 1_000_000_000L))
        assertEquals("result:甲", restored.snapshot()!!.message)
        assertFalse(decide(restored, "乙", 2_000_000_000L))
        assertTrue(decide(restored, "乙", 3_000_000_000L))
    }
    @Test fun unknownPeopleAreComparedByFeatures() {
        val s = VerificationSession()
        assertTrue(decide(s, "未知身份", 0, a))
        assertFalse(decide(s, "未知身份", 1_000_000_000L, a))
        assertFalse(decide(s, "未知身份", 2_000_000_000L, b))
        assertTrue(decide(s, "未知身份", 3_000_000_000L, b))
        assertFalse(decide(s, "未知身份", 4_000_000_000L, b))
    }
    @Test fun failuresAreNotRepeatedAndDoNotOverwriteCompletedIdentity() {
        val s = VerificationSession()
        assertTrue(s.recordFailure()); assertFalse(s.recordFailure())
        assertTrue(decide(s, "甲"))
        assertFalse(s.recordFailure())
        s.rearm()
        assertTrue(s.recordFailure())
    }
    @Test fun snapshotsDoNotExposeInternalFeatureArray() {
        val s = VerificationSession()
        val input = a.copyOf()
        assertTrue(decide(s, "未知身份", 0, input))
        input[0] = 0f
        val snapshot = s.snapshot()!!; snapshot.embedding!![0] = 0f
        assertFalse(decide(s, "未知身份", 1_000_000_000L, a))
    }
    @Test fun alternatingCandidatesAndBlankNamesDoNotCommit() {
        val s = VerificationSession()
        assertFalse(decide(s, ""))
        decide(s, "甲")
        assertFalse(decide(s, "乙", 1_000_000_000L))
        assertFalse(decide(s, "丙", 2_000_000_000L))
        assertFalse(decide(s, "乙", 3_000_000_000L))
    }
}
