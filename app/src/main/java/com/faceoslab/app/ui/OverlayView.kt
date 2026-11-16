package com.faceoslab.app.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import com.faceoslab.app.camera.DetectionFrame
import kotlin.math.min

/** FIT_CENTER viewport mapping; inference coordinates remain unmirrored, preview is front-mirrored. */
class OverlayView(context: Context,attrs: AttributeSet?=null) : View(context,attrs) {
    var frame: DetectionFrame?=null
        set(value) { field=value;invalidate() }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(35,220,162);strokeWidth=4f;textSize=32f }
    override fun onDraw(c: Canvas) {
        super.onDraw(c);val f=frame ?: return
        val s=min(width.toFloat()/f.width,height.toFloat()/f.height)
        val dx=(width-f.width*s)/2;val dy=(height-f.height*s)/2
        fun xx(x: Float) = dx+(f.width-x)*s
        fun yy(y: Float) = dy+y*s
        for(b in f.faces) {
            paint.style=Paint.Style.STROKE;c.drawRect(xx(b.right),yy(b.top),xx(b.left),yy(b.bottom),paint)
            paint.style=Paint.Style.FILL
            for(i in 0..4) c.drawCircle(xx(b.kps[2*i]),yy(b.kps[2*i+1]),5f,paint)
            c.drawText("%.2f | %.0f ms".format(b.score,f.ms),xx(b.right),yy(b.top).coerceAtLeast(32f),paint)
        }
    }
}
