package com.faceoslab.app.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect

object FrameTransform {
    /** Takes ownership of raw. Crop and rotate directly into the final image. */
    fun upright(raw:Bitmap, rect:Rect, degrees:Int):Bitmap {
        var result:Bitmap?=null
        try {
            val matrix=if(degrees==0)null else Matrix().apply {postRotate(degrees.toFloat())}
            result=Bitmap.createBitmap(raw,rect.left,rect.top,rect.width(),rect.height(),matrix,true)
            return result
        } finally { if(result!==raw)raw.recycle() }
    }
}
