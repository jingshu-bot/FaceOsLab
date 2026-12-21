package com.faceoslab.app.ai

import android.graphics.Bitmap
import com.faceoslab.app.data.TemplateVectors

/** Experimental only. One model, two views, no writes to the verification flow. */
class ScaleProbe(private val pad:MiniFasLiveness,private val recognizer:EdgeFaceRecognizer,
                 private val gallery:Map<String,List<FloatArray>>) {
    data class Result(val face:FaceBox,val ratio:Float,val near:Float,val wide:Float?,
        val fused:Float,val identity:String,val similarity:Float,val singleNs:Long,val extraNs:Long)

    fun evaluate(src:Bitmap, face:FaceBox):Result {
        val start=System.nanoTime()
        val a=ImageOps.liveRect(src,face)
        fun score(rect:android.graphics.Rect):Float {
            val crop=ImageOps.liveCrop(src,rect)
            return try { pad.score(ImageOps.bytes(crop,true)) } finally {crop.recycle()}
        }
        val single=score(a)
        val middle=System.nanoTime()
        val b=ImageOps.liveRect(src,face,4f)
        // Avoid counting the same context twice when the wider box clips to the image.
        val wide=if(b.width().toLong()*b.height()>=1.15*a.width()*a.height()) score(b) else null
        val fused=if(wide==null)single else minOf(single,wide)
        val end=System.nanoTime()
        val aligned=FaceAlign.align(src,face.kps)
        val feature=try {recognizer.embed(ImageOps.bytes(aligned,false))} finally {aligned.recycle()}
        val match=TemplateVectors.match(gallery,feature,0.60f)
        return Result(face,(face.right-face.left)/src.width,single,wide,fused,match.first,match.second,middle-start,end-middle)
    }
}
