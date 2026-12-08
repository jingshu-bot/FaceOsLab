package com.faceoslab.app.data

import com.faceoslab.app.ui.FrameConfirmation

object TemplateVectors {
    fun match(templates: Map<String,List<FloatArray>>,query: FloatArray,threshold: Float): Pair<String,Float> {
        var best=-1.0;var name="未知身份"
        for((who,vectors) in templates) for(v in vectors) {
            val score=FrameConfirmation.cosine(v,query)
            if(score>best) {best=score;name=who}
        }
        return (if(best>=threshold) name else "未知身份") to best.toFloat()
    }
}
