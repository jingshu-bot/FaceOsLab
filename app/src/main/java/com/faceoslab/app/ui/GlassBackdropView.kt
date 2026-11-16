package com.faceoslab.app.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View

/** Static ambient color beneath translucent UI surfaces; never blurs camera or text. */
class GlassBackdropView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val checkpoint = canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.drawColor(Color.WHITE)
        paint.shader = LinearGradient(0f, h * .1f, w, h,
            intArrayOf(Color.WHITE, Color.rgb(249,247,255), Color.rgb(237,234,255)),
            floatArrayOf(0f,.6f,1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,w,h,paint)
        paint.shader = RadialGradient(w*.05f,h*.7f,w*.7f,
            Color.argb(120,204,230,255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,w,h,paint)
        paint.shader = RadialGradient(w*.95f,h*.92f,w*.65f,
            Color.argb(110,208,194,249), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,w,h,paint)
        paint.shader = null
        canvas.restoreToCount(checkpoint)
    }
}
