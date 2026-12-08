package com.faceoslab.app

import com.faceoslab.app.ai.QualityRules
import com.faceoslab.app.ai.EnrollmentSequence
import com.faceoslab.app.ui.FrameConfirmation
import com.faceoslab.app.data.TemplateVectors
import org.junit.Assert.*
import org.junit.Test

class QualityConfirmationTest {
    @Test fun enrollmentDraftIsNotCompleteUntilThreeAnglesAndRejectsDifferentIdentity() {
        val v=FloatArray(512).apply {this[0]=1f};val other=FloatArray(512).apply {this[1]=1f}
        val draft=EnrollmentSequence("甲",1,ByteArray(1))
        assertFalse(draft.add(0,0f,v));assertFalse(draft.add(1,.2f,v))
        try {draft.complete();fail("partial draft exposed")}catch(_: IllegalStateException) {}
        try {draft.add(2,-.2f,other);fail("another person accepted")}catch(_: IllegalArgumentException) {}
        assertEquals(2,draft.count);assertTrue(draft.add(2,-.2f,v));assertEquals(3,draft.complete().size)
    }
    @Test fun wrongAngleAndSkippedEnrollmentStepsCannotAdvance() {
        val d=EnrollmentSequence("甲",1,ByteArray(1));val v=FloatArray(512).apply {this[0]=1f}
        try {d.add(1,.2f,v);fail("skipped front")}catch(_: IllegalArgumentException) {}
        d.add(0,0f,v)
        try {d.add(1,-.2f,v);fail("wrong direction")}catch(_: IllegalArgumentException) {}
        assertEquals(1,d.count)
    }
    private fun sample(seq: Long,name: String="甲",at: Long=seq*200_000_000,v: FloatArray=floatArrayOf(1f,0f))=
        FrameConfirmation.Sample(seq,at,name,.8,.9,v)
    @Test fun threeDistinctSpacedFramesRequired() {
        val c=FrameConfirmation();assertFalse(c.observe(sample(1),.6f));assertFalse(c.observe(sample(2),.6f))
        assertTrue(c.observe(sample(3),.6f));assertEquals(3,c.count)
    }
    @Test fun duplicatesAndTooCloseFramesDoNotCount() {
        val c=FrameConfirmation();c.observe(sample(1),.6f)
        assertFalse(c.observe(sample(1),.6f));assertFalse(c.observe(sample(2,at=201_000_000),.6f));assertEquals(1,c.count)
    }
    @Test fun identityChangeAndGapsResetEvidence() {
        val c=FrameConfirmation();c.observe(sample(1),.6f);c.observe(sample(2),.6f)
        assertFalse(c.observe(sample(3,"乙"),.6f));assertEquals(1,c.count)
        c.observe(sample(4,"乙",4_000_000_000),.6f);assertEquals(1,c.count)
    }
    @Test fun unknownPeopleNeedSimilarFeatures() {
        val c=FrameConfirmation();c.observe(sample(1,"未知身份"),.6f)
        c.observe(sample(2,"未知身份",v=floatArrayOf(0f,1f)),.6f);assertEquals(1,c.count)
        assertFalse(c.observe(sample(3,"未知身份",v=floatArrayOf(0f,1f)),.6f))
        assertTrue(c.observe(sample(4,"未知身份",v=floatArrayOf(0f,1f)),.6f))
    }
    @Test fun resetPreventsCrossRoundConfirmation() {
        val c=FrameConfirmation();c.observe(sample(1),.6f);c.observe(sample(2),.6f);c.clear()
        assertFalse(c.observe(sample(3),.6f));assertEquals(1,c.count)
    }
    @Test fun qualityGatesDistancePoseLightingAndTexture() {
        fun q(ratio: Float=.4f,yaw: Float=0f,brightness: Double=120.0,texture: Double=80.0)=
            QualityRules.evaluate(1,ratio,60f,1f,yaw,brightness,texture)
        assertTrue(q().accepted);assertFalse(q(.1f).accepted);assertFalse(q(yaw=.3f).accepted)
        assertFalse(q(brightness=20.0).accepted);assertFalse(q(texture=1.0).accepted)
        assertFalse(QualityRules.Report(2).accepted)
    }
    @Test fun mirroredPreviewDirectionsAndFrontAreDistinct() {
        assertTrue(QualityRules.poseMatches(0f,0));assertFalse(QualityRules.poseMatches(.3f,0))
        assertTrue(QualityRules.poseMatches(.2f,1));assertFalse(QualityRules.poseMatches(-.2f,1))
        assertTrue(QualityRules.poseMatches(-.2f,2));assertFalse(QualityRules.poseMatches(.2f,2))
    }
    @Test fun uniformImagesFailSharpnessAndComputedValuesAreFinite() {
        val flat=ByteArray(80*80*3) {120};val result=QualityRules.lumaTexture(flat,80)
        assertEquals(120.0,result.first,.001);assertEquals(0.0,result.second,.001)
    }
    @Test fun multipleTemplatesImproveCoverageWithoutChangingNames() {
        val templates=mapOf("甲" to listOf(floatArrayOf(1f,0f),floatArrayOf(0f,1f)))
        assertEquals("甲",TemplateVectors.match(templates,floatArrayOf(0f,1f),.6f).first)
        assertEquals("未知身份",TemplateVectors.match(templates,floatArrayOf(-1f,-1f),.6f).first)
    }
}
