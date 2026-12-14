package com.faceoslab.app.ui

import kotlin.math.sqrt

/** One final outcome per round. Change monitoring requests a new round, never accepts it. */
class VerificationSession(
    private val monitorIntervalNs: Long = 900_000_000L,
    private val timeoutNs: Long = 12_000_000_000L
) {
    enum class Mode { SINGLE, CONTINUOUS }
    enum class Outcome { PASSED, UNKNOWN, LIVE_FAILED, TIMEOUT }
    data class Completed(val name: String, val embedding: FloatArray?, val message: String,
                         val outcome: Outcome = Outcome.PASSED) {
        val passed: Boolean get() = outcome == Outcome.PASSED
    }
    private var completed: Completed? = null
    private var candidateName: String? = null
    private var candidateEmbedding: FloatArray? = null
    private var candidateCount = 0
    private var candidateAt = 0L
    private var lastProbe: Long? = null
    private var sawLiveFailure = false
    private var sawLivePass = false
    private var startedAt: Long? = null
    var mode = Mode.SINGLE; private set

    @Synchronized fun selectMode(value: Mode) {
        check(startedAt==null || completed!=null) { "请先结束当前核验再切换模式" }
        mode=value;lastProbe=null;clearCandidate()
    }

    @Synchronized fun snapshot(): Completed? = completed?.let { it.copy(embedding = it.embedding?.copyOf()) }

    @Synchronized fun restore(value: Completed?) {
        completed = value?.copy(embedding = value.embedding?.copyOf())
        startedAt = null
        lastProbe = null
        sawLiveFailure = false
        sawLivePass = false
        clearCandidate()
    }

    @Synchronized fun rearm(nowNs: Long = 0L) {
        restore(null)
        startedAt = nowNs
    }

    @Synchronized fun cancel() = restore(null)

    @Synchronized fun remainingSeconds(nowNs: Long): Int {
        val start = startedAt ?: return 0
        val remaining = (timeoutNs - (nowNs - start)).coerceAtLeast(0L)
        return ((remaining + 999_999_999L) / 1_000_000_000L).toInt()
    }

    @Synchronized fun timeoutOutcome(nowNs: Long): Outcome? {
        val start = startedAt ?: return null
        if (completed != null || nowNs - start < timeoutNs) return null
        return if (sawLiveFailure && !sawLivePass) Outcome.LIVE_FAILED else Outcome.TIMEOUT
    }

    @Synchronized fun noteLiveFailure() {
        if (completed == null && startedAt != null) sawLiveFailure = true
    }

    @Synchronized fun noteLivePass() {
        if(completed==null && startedAt!=null) sawLivePass=true
    }

    @Synchronized fun finish(name: String, embedding: FloatArray?, message: String,
                             outcome: Outcome, nowNs: Long): Boolean {
        if (startedAt == null || completed != null) return false
        completed = Completed(name, embedding?.copyOf(), message, outcome)
        lastProbe = nowNs
        clearCandidate()
        return true
    }

    @Synchronized fun shouldSubmit(nowNs: Long): Boolean {
        val previous = completed ?: return startedAt != null
        if (!previous.passed || mode!=Mode.CONTINUOUS) return false
        val probe = lastProbe
        if (probe != null && nowNs - probe < monitorIntervalNs) return false
        lastProbe = nowNs
        return true
    }

    @Synchronized fun clearCandidate() {
        candidateName = null
        candidateEmbedding = null
        candidateCount = 0
        candidateAt = 0L
    }

    @Synchronized fun observePerson(name: String, embedding: FloatArray?, nowNs: Long,
                                    threshold: Float): Boolean {
        val previous = completed ?: return false
        if (!previous.passed || mode!=Mode.CONTINUOUS || name.isBlank()) return false
        if (same(previous.name, previous.embedding, name, embedding, threshold)) {
            clearCandidate()
            return false
        }
        if (candidateName != null && nowNs - candidateAt <= 3_000_000_000L &&
            same(candidateName!!, candidateEmbedding, name, embedding, threshold)) {
            candidateCount++
        } else {
            candidateName = name
            candidateEmbedding = embedding?.copyOf()
            candidateCount = 1
        }
        candidateAt = nowNs
        if (candidateCount < 2) return false
        clearCandidate()
        return true
    }

    private fun same(aName: String, a: FloatArray?, bName: String, b: FloatArray?, threshold: Float): Boolean {
        if (aName != bName) return false
        if (aName != "未知身份") return true
        if (a == null || b == null || a.isEmpty() || a.size != b.size) return false
        var dot = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) {
            if (!a[i].isFinite() || !b[i].isFinite()) return false
            dot += a[i].toDouble() * b[i]; aa += a[i].toDouble() * a[i]; bb += b[i].toDouble() * b[i]
        }
        return aa > 1e-12 && bb > 1e-12 && dot / sqrt(aa * bb) >= threshold
    }
}
