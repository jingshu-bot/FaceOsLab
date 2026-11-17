package com.faceoslab.app.ui

import kotlin.math.sqrt

/**
 * A completed identity is latched until manual rearm or two consecutive different identities.
 * Monitoring still runs at a lower rate; it never creates a decision on its own.
 */
class VerificationSession(private val monitorIntervalNs: Long = 900_000_000L) {
    data class Completed(val name: String, val embedding: FloatArray?, val message: String)
    private var completed: Completed? = null
    private var candidateName: String? = null
    private var candidateEmbedding: FloatArray? = null
    private var candidateCount = 0
    private var candidateAt = 0L
    private var lastProbe: Long? = null
    private var failureRecorded = false

    @Synchronized fun snapshot(): Completed? = completed?.let { it.copy(embedding = it.embedding?.copyOf()) }

    @Synchronized fun restore(value: Completed?) {
        completed = value?.copy(embedding = value.embedding?.copyOf())
        lastProbe = null
        clearCandidate()
        failureRecorded = false
    }

    @Synchronized fun rearm() = restore(null)

    @Synchronized fun shouldSubmit(nowNs: Long): Boolean {
        if (completed == null) return true
        val previous = lastProbe
        if (previous != null && nowNs - previous < monitorIntervalNs) return false
        lastProbe = nowNs
        return true
    }

    @Synchronized fun clearCandidate() {
        candidateName = null
        candidateEmbedding = null
        candidateCount = 0
        candidateAt = 0L
    }

    @Synchronized fun recordFailure(): Boolean {
        if (completed != null || failureRecorded) return false
        failureRecorded = true
        return true
    }

    @Synchronized fun accept(name: String, embedding: FloatArray?, message: String,
                             nowNs: Long, threshold: Float): Boolean {
        if (name.isBlank()) return false
        val previous = completed
        if (previous != null) {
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
        }
        completed = Completed(name, embedding?.copyOf(), message)
        lastProbe = nowNs
        failureRecorded = false
        clearCandidate()
        return true
    }

    private fun same(aName: String, a: FloatArray?, bName: String, b: FloatArray?, threshold: Float): Boolean {
        if (aName != bName) return false
        if (aName != "未知身份") return true
        // Unknown people have no name key: compare transient embeddings rather than merging everyone.
        if (a == null || b == null || a.isEmpty() || a.size != b.size) return false
        var dot = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) {
            if (!a[i].isFinite() || !b[i].isFinite()) return false
            dot += a[i].toDouble() * b[i]; aa += a[i].toDouble() * a[i]; bb += b[i].toDouble() * b[i]
        }
        return aa > 1e-12 && bb > 1e-12 && dot / sqrt(aa * bb) >= threshold
    }
}
