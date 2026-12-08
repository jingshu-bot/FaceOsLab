package com.faceoslab.app.ui

/** Consecutive distinct, spaced frames of the same identity; unknowns also need consistent features. */
class FrameConfirmation(private val required: Int=3) {
    data class Sample(val seq: Long,val at: Long,val name: String,val similarity: Double,val live: Double,val vector: FloatArray?)
    private val samples=mutableListOf<Sample>()
    fun clear() { samples.clear() }
    val count get()=samples.size
    fun snapshot()=samples.map { it.copy(vector=it.vector?.copyOf()) }
    fun observe(sample: Sample,threshold: Float): Boolean {
        val previous=samples.lastOrNull()
        if(previous!=null) {
            if(sample.seq<=previous.seq || sample.at<=previous.at || sample.at-previous.at<150_000_000L) return false
            val same=sample.name==previous.name && (sample.name!="未知身份" ||
                cosine(sample.vector,previous.vector)>=threshold)
            if(!same || sample.at-previous.at>2_500_000_000L) clear()
        }
        samples.add(sample.copy(vector=sample.vector?.copyOf()))
        return samples.size>=required
    }
    companion object {
        fun cosine(a: FloatArray?,b: FloatArray?): Double {
            if(a==null || b==null || a.size!=b.size || a.isEmpty()) return -1.0
            var ab=0.0;var aa=0.0;var bb=0.0
            for(i in a.indices) {if(!a[i].isFinite() || !b[i].isFinite())return -1.0
                ab+=a[i].toDouble()*b[i];aa+=a[i].toDouble()*a[i];bb+=b[i].toDouble()*b[i]}
            return if(aa>0 && bb>0) ab/kotlin.math.sqrt(aa*bb) else -1.0
        }
    }
}
