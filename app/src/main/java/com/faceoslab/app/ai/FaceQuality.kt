package com.faceoslab.app.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs

object FaceQuality {
    fun assess(image: Bitmap,faces: List<FaceBox>,step: Int=-1): QualityRules.Report {
        if(faces.size!=1) return QualityRules.Report(faces.size,hint=if(faces.isEmpty()) "未发现人脸，请正对摄像头" else "只允许一人入镜")
        val f=faces.single();val p=f.kps
        val dx=abs(p[2]-p[0]).coerceAtLeast(1f)
        val yaw=(p[4]-(p[0]+p[2])/2)/dx
        val crop=Bitmap.createBitmap(80,80,Bitmap.Config.ARGB_8888)
        val stats=try {
            Canvas(crop).drawBitmap(image,Rect(f.left.toInt().coerceIn(0,image.width-1),f.top.toInt().coerceIn(0,image.height-1),
                f.right.toInt().coerceIn(1,image.width),f.bottom.toInt().coerceIn(1,image.height)),Rect(0,0,80,80),Paint(Paint.FILTER_BITMAP_FLAG))
            QualityRules.lumaTexture(ImageOps.bytes(crop,false),80)
        } finally {crop.recycle()}
        return QualityRules.evaluate(1,(f.right-f.left)/image.width,dx,abs(p[3]-p[1]),yaw,stats.first,stats.second,step)
    }
}
