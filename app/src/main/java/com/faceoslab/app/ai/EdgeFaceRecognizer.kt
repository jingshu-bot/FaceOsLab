package com.faceoslab.app.ai

import android.content.Context
import kotlin.math.sqrt

class EdgeFaceRecognizer(context: Context) : AutoCloseable {
    private val model=OrtModel(context,"edgeface_xxs.onnx")
    fun embed(rgb: ByteArray): FloatArray {
        val v=model.run(ImageOps.nchw(rgb,112,127.5f,1/127.5f),112,112).single()
        require(v.size==512 && v.all { it.isFinite() }) { "EdgeFace 输出必须为512维有限特征" }
        val norm=sqrt(v.sumOf { it.toDouble()*it }).toFloat();require(norm>1e-8f)
        return FloatArray(v.size) { v[it]/norm }
    }
    override fun close() = model.close()
}
