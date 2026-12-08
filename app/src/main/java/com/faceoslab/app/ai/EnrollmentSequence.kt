package com.faceoslab.app.ai

import com.faceoslab.app.ui.FrameConfirmation

/** An in-memory draft; only a complete, ordered sequence is eligible for one atomic store write. */
class EnrollmentSequence(val name: String,val epoch: Long,val avatar: ByteArray) {
    private val samples=mutableListOf<FloatArray>()
    val count get()=samples.size
    fun add(step: Int,yaw: Float,vector: FloatArray): Boolean {
        require(step==samples.size && step in 0..2) { "录入步骤已变化，请重新录入" }
        require(QualityRules.poseMatches(yaw,step)) { "朝向不符合当前步骤" }
        require(vector.size==512 && vector.all {it.isFinite()})
        if(step>0) require(FrameConfirmation.cosine(samples.first(),vector)>=.4) { "与正脸样本不一致，请保持同一人并减少转头幅度" }
        samples.add(vector.copyOf());return samples.size==3
    }
    fun complete(): List<FloatArray> {check(samples.size==3);return samples.map {it.copyOf()}}
}
