package com.faceoslab.app

import com.faceoslab.app.ai.FaceAlign
import org.junit.Assert.*
import org.junit.Test

class AlignmentTest {
    @Test fun fivePointIdentity() {
        val c=FaceAlign.coefficients(FaceAlign.template.copyOf())
        assertArrayEquals(floatArrayOf(1f,0f,0f,0f,1f,0f,0f,0f,1f),c,1e-4f)
    }
    @Test fun recoversScaleAndTranslation() {
        val s=FloatArray(10) { if(it%2==0) FaceAlign.template[it]*2+10 else FaceAlign.template[it]*2+20 }
        val c=FaceAlign.coefficients(s)
        for(i in 0..4) {
            assertEquals(FaceAlign.template[i*2],c[0]*s[i*2]+c[1]*s[i*2+1]+c[2],1e-3f)
            assertEquals(FaceAlign.template[i*2+1],c[3]*s[i*2]+c[4]*s[i*2+1]+c[5],1e-3f)
        }
    }
}
