package com.faceoslab.app.data

import com.faceoslab.app.ui.FrameConfirmation

object TemplateVectors {
    // Enrollment is independent of the adjustable verification threshold used in experiments.
    private const val DUPLICATE_COSINE = 0.60
    fun duplicate(templates: Map<String,List<FloatArray>>, candidates: List<FloatArray>): String? {
        var best = DUPLICATE_COSINE
        var owner: String? = null
        for ((name, vectors) in templates) for (stored in vectors) for (sample in candidates) {
            val similarity = FrameConfirmation.cosine(stored, sample)
            if (similarity >= best) {
                best = similarity
                owner = name
            }
        }
        return owner
    }

    fun match(templates: Map<String,List<FloatArray>>,query: FloatArray,threshold: Float): Pair<String,Float> {
        var best=-1.0;var name="未知身份"
        for((who,vectors) in templates) for(v in vectors) {
            val score=FrameConfirmation.cosine(v,query)
            if(score>best) {best=score;name=who}
        }
        return (if(best>=threshold) name else "未知身份") to best.toFloat()
    }
}
