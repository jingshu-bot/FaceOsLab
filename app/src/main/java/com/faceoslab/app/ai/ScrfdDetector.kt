package com.faceoslab.app.ai

import android.content.Context
import android.graphics.*
import kotlin.math.*

data class FaceBox(val left: Float,val top: Float,val right: Float,val bottom: Float,val score: Float,val kps: FloatArray)

class ScrfdDetector(context: Context) : AutoCloseable {
    private val model=OrtModel(context,"scrfd_500m_kps.onnx")
    private val names=listOf("scores_8","scores_16","scores_32","boxes_8","boxes_16","boxes_32","kps_8","kps_16","kps_32")
    fun detect(src: Bitmap): List<FaceBox> {
        val scale=min(640f/src.width,640f/src.height)
        val rw=(src.width*scale).toInt().coerceAtLeast(1);val rh=(src.height*scale).toInt().coerceAtLeast(1)
        val sx=rw.toFloat()/src.width;val sy=rh.toFloat()/src.height
        val input=Bitmap.createBitmap(640,640,Bitmap.Config.ARGB_8888)
        val out: List<FloatArray>
        try {
            val canvas=Canvas(input);canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(src,null,Rect(0,0,rw,rh),Paint(Paint.FILTER_BITMAP_FLAG))
            out=model.run(ImageOps.tensor(input,false,127.5f,1/128f),640,640,names)
        } finally { input.recycle() }
        val candidates=mutableListOf<FaceBox>()
        for((level,stride) in listOf(8,16,32).withIndex()) {
            val grid=640/stride;val scores=out[level];val boxes=out[level+3];val kps=out[level+6]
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
