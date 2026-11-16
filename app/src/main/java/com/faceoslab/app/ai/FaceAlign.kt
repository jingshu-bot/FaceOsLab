package com.faceoslab.app.ai

import android.graphics.*

/** Least-squares similarity transform over all five points, no reflection or arbitrary shear. */
object FaceAlign {
    val template=floatArrayOf(38.2946f,51.6963f,73.5318f,51.5014f,56.0252f,71.7366f,41.5493f,92.3655f,70.7299f,92.2041f)
    fun coefficients(src: FloatArray): FloatArray {
        require(src.size==10)
        val sx=(0..4).sumOf { src[2*it].toDouble() }/5
        val sy=(0..4).sumOf { src[2*it+1].toDouble() }/5
        val dx=(0..4).sumOf { template[2*it].toDouble() }/5
        val dy=(0..4).sumOf { template[2*it+1].toDouble() }/5
        var aa=0.0;var bb=0.0;var den=0.0
        for(i in 0..4) { val x=src[2*i]-sx;val y=src[2*i+1]-sy
            val X=template[2*i]-dx; val Y=template[2*i+1]-dy
            aa+=x*X+y*Y;bb+=x*Y-y*X;den+=x*x+y*y }
        require(den>1e-6) { "退化关键点" };val a=aa/den;val b=bb/den
        return floatArrayOf(a.toFloat(),(-b).toFloat(),(dx-a*sx+b*sy).toFloat(), b.toFloat(),a.toFloat(),(dy-b*sx-a*sy).toFloat(),0f,0f,1f)
    }
    fun align(src: Bitmap, points: FloatArray) = Bitmap.createBitmap(112,112,Bitmap.Config.ARGB_8888).also {
        val m=Matrix().apply { setValues(coefficients(points)) }
        Canvas(it).drawBitmap(src,m,Paint(Paint.FILTER_BITMAP_FLAG))
    }
}
