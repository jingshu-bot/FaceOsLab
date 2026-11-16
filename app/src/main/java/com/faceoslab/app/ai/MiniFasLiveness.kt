package com.faceoslab.app.ai

import android.content.Context
import kotlin.math.exp

/** Official numpy path is BGR float32 0..255, NOT torchvision ToTensor /255. Live class is index 1. */
class MiniFasLiveness(context: Context, optimized: Boolean) : AutoCloseable {
    private val model=OrtModel(context,if(optimized) "minifasnetv2_optimized.onnx" else "minifasnetv2.onnx")
    fun score(bgr: ByteArray): Float {
        val logits=model.run(ImageOps.nchw(bgr,80,0f,1f),80,80).single()
        require(logits.size==3)
        val mx=logits.maxOrNull()!!;val p=logits.map { exp((it-mx).toDouble()) }
        return (p[1]/p.sum()).toFloat()
    }
    override fun close() = model.close()
}
