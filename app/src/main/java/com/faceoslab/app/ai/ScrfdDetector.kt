package com.faceoslab.app.ai

import android.content.Context
import android.graphics.*
import kotlin.math.*

data class FaceBox(val left: Float,val top: Float,val right: Float,val bottom: Float,val score: Float,val kps: FloatArray)

class ScrfdDetector @JvmOverloads constructor(context: Context, private val size:Int=640) : AutoCloseable {
    private val model=OrtModel(context,when(size) {
        640 -> "scrfd_500m_kps.onnx"
        480 -> "scrfd_500m_kps_480.onnx"
        else -> error("无对应的 SCRFD 模型：$size")
    })
    private val names=listOf("scores_8","scores_16","scores_32","boxes_8","boxes_16","boxes_32","kps_8","kps_16","kps_32")
    // Each worker owns its scratch space. OrtModel copies the tensor before inference.
    private class Scratch(size:Int) {
        val input=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(size*size)
        val rgb=FloatArray(3*pixels.size)
    }
    private val scratch=object:ThreadLocal<Scratch>() { override fun initialValue()=Scratch(size) }
    fun detect(src: Bitmap): List<FaceBox> {
        val scale=min(size.toFloat()/src.width,size.toFloat()/src.height)
        val rw=(src.width*scale).toInt().coerceAtLeast(1);val rh=(src.height*scale).toInt().coerceAtLeast(1)
        val sx=rw.toFloat()/src.width;val sy=rh.toFloat()/src.height
        val storage=scratch.get()!!
        val input=storage.input
        val out=run {
            val canvas=Canvas(input);canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(src,null,Rect(0,0,rw,rh),Paint(Paint.FILTER_BITMAP_FLAG))
            model.run(ImageOps.tensor(input,false,127.5f,1/128f,storage.pixels,storage.rgb),size,size,names)
        }
        val candidates=mutableListOf<FaceBox>()
        for((level,stride) in listOf(8,16,32).withIndex()) {
            val grid=size/stride;val scores=out[level];val boxes=out[level+3];val kps=out[level+6]
            require(scores.size==grid*grid*2 && boxes.size==scores.size*4 && kps.size==scores.size*10) { "SCRFD 输出协议错误 需要500M KPS两锚点版本" }
            for(i in scores.indices) {
                if(scores[i]<.5f) continue
                val x=((i/2)%grid)*stride.toFloat();val y=((i/2)/grid)*stride.toFloat()
                val l=((x-boxes[4*i]*stride)/sx).coerceIn(0f,src.width-1f)
                val t=((y-boxes[4*i+1]*stride)/sy).coerceIn(0f,src.height-1f)
                val r=((x+boxes[4*i+2]*stride)/sx).coerceIn(0f,src.width-1f)
                val b=((y+boxes[4*i+3]*stride)/sy).coerceIn(0f,src.height-1f)
                if(r-l<12 || b-t<12) continue
                candidates+=FaceBox(l,t,r,b,scores[i],FloatArray(10) { j ->
                    if(j%2==0) (x+kps[i*10+j]*stride)/sx else (y+kps[i*10+j]*stride)/sy
                })
            }
        }
        val keep=mutableListOf<FaceBox>()
        for(f in candidates.sortedByDescending { it.score }) if(keep.none { iou(f,it)>.4f }) keep+=f
        return keep
    }
    override fun close() = model.close()
    companion object {
        fun iou(a: FaceBox,b: FaceBox): Float {
            val inter=max(0f,min(a.right,b.right)-max(a.left,b.left))*max(0f,min(a.bottom,b.bottom)-max(a.top,b.top))
            val area=(a.right-a.left)*(a.bottom-a.top)+(b.right-b.left)*(b.bottom-b.top)-inter
            return inter/area.coerceAtLeast(1e-6f)
        }
    }
}
