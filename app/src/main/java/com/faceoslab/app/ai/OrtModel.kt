package com.faceoslab.app.ai

import android.content.Context
import ai.onnxruntime.*
import java.nio.*

/** FP32 NCHW only. Model-specific color/range decisions live at the call sites. */
class OrtModel(context: Context, name: String) : AutoCloseable {
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(1); setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
    }
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    val input: String
    init {
        try {
            val bytes = context.assets.open("models/$name").use { it.readBytes() }
            session = env.createSession(bytes, options)
            input = session.inputNames.single()
        } catch(e: Exception) { options.close(); throw IllegalStateException("模型加载失败 $name 请先运行 tools/prepare_models.py", e) }
    }
    private val buffers = ThreadLocal<FloatBuffer>()
    fun run(data: FloatArray, width: Int, height: Int, outputNames: List<String>?=null): List<FloatArray> {
        var buf=buffers.get()
        if(buf==null || buf.capacity()!=data.size) {
            buf=ByteBuffer.allocateDirect(data.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();buffers.set(buf)
        }
        buf!!.clear();buf.put(data);buf.rewind()
        OnnxTensor.createTensor(env,buf,longArrayOf(1,3,height.toLong(),width.toLong())).use { tensor ->
            session.run(mapOf(input to tensor)).use { result ->
                val names=outputNames ?: session.outputNames.toList()
                return names.map { name ->
                    val t=result.get(name).orElseThrow { IllegalStateException("输出缺失 $name") } as OnnxTensor
                    val fb=t.floatBuffer;FloatArray(fb.remaining()).also { fb.get(it) }
                }
            }
        }
    }
    override fun close() { session.close();options.close() }
}
