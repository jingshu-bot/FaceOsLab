package com.faceoslab.app.ai

import android.graphics.*
import kotlin.math.*

object ImageOps {
    fun tensor(bitmap: Bitmap, bgr: Boolean, mean: Float, scale: Float,
               px:IntArray=IntArray(bitmap.width*bitmap.height),dst:FloatArray=FloatArray(3*px.size)): FloatArray {
        val n=bitmap.width*bitmap.height;require(px.size==n && dst.size==3*n)
        bitmap.getPixels(px,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        return dst.also { a ->
            px.forEachIndexed { i,p ->
                val red=(p shr 16) and 255; val green=(p shr 8) and 255; val blue=p and 255
                a[i]=((if(bgr) blue else red)-mean)*scale
                a[n+i]=(green-mean)*scale; a[2*n+i]=((if(bgr) red else blue)-mean)*scale
            }
        }
    }
    fun bytes(bitmap: Bitmap, bgr: Boolean): ByteArray {
        val px=IntArray(bitmap.width*bitmap.height)
        bitmap.getPixels(px,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        return ByteArray(px.size*3).also { a -> px.forEachIndexed { i,p ->
            a[3*i]=((if(bgr) p else p shr 16) and 255).toByte()
            a[3*i+1]=((p shr 8) and 255).toByte()
            a[3*i+2]=((if(bgr) p shr 16 else p) and 255).toByte()
        } }
    }
    fun nchw(bytes: ByteArray, size: Int, mean: Float, scale: Float): FloatArray {
        val n=size*size; require(bytes.size==n*3)
        return FloatArray(n*3).also { a -> for(i in 0 until n) for(c in 0..2)
            a[c*n+i]=((bytes[i*3+c].toInt() and 255)-mean)*scale }
    }
    /** Match upstream CropImage: shrink scale to image bounds, then shift box; inclusive right/bottom. */
    fun liveRect(src: Bitmap, f: FaceBox, scale:Float=2.7f): Rect {
        val w=(f.right-f.left+1).coerceAtLeast(2f); val h=(f.bottom-f.top+1).coerceAtLeast(2f)
        val s=minOf(scale,(src.width-1)/w,(src.height-1)/h)
        val nw=w*s; val nh=h*s
        val x=(f.left+w/2-nw/2).coerceIn(0f,(src.width-1-nw).coerceAtLeast(0f))
        val y=(f.top+h/2-nh/2).coerceIn(0f,(src.height-1-nh).coerceAtLeast(0f))
        val box=RectF(x.toInt().toFloat(),y.toInt().toFloat(),(x+nw).toInt()+1f,(y+nh).toInt()+1f)
        return Rect(box.left.toInt(),box.top.toInt(),box.right.toInt().coerceAtMost(src.width),box.bottom.toInt().coerceAtMost(src.height))
    }
    fun liveCrop(src:Bitmap,f:FaceBox)=liveCrop(src,liveRect(src,f))
    fun liveCrop(src:Bitmap,box:Rect):Bitmap {
        return Bitmap.createBitmap(80,80,Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(src,box,Rect(0,0,80,80),Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }
}
