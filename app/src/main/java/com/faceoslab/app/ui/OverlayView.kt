package com.faceoslab.app.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import com.faceoslab.app.camera.DetectionFrame
import java.util.Locale
import kotlin.math.*

/** Draw on top of the shared CameraX preview without changing the image used for inference. */
class OverlayView(context:Context, attrs:AttributeSet?=null): View(context,attrs) {
    enum class State { READY, LIVE, PASSED }
    var state = State.READY
        set(value) { if (field != value) { field=value; invalidate() } }
    var portrait: Bitmap? = null
        set(value) { field=value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        strokeCap=Paint.Cap.ROUND
    }
    private val density=resources.displayMetrics.density
    private val path=Path()
    private val box=RectF()
    private val purple=0xff754cbb.toInt()
    private val outline=0xff67ffdc.toInt()
    private val shadow=0xd5191231.toInt()
    private val labelPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=Color.WHITE
        textSize=12f
        typeface=Typeface.DEFAULT_BOLD
    }
    private var detection:DetectionFrame?=null
    private var labels=emptyList<String>()

    fun showFaces(frame:DetectionFrame?) {
        detection=frame?.takeIf { it.faces.isNotEmpty() }
        val format=if(frame?.faces?.size==1)"置信度 %.1f%%" else "%.1f%%"
        labels=frame?.faces?.map { String.format(Locale.ROOT,format,it.score*100) }.orEmpty()
        invalidate()
    }

    private fun drawFaces(c:Canvas,frame:DetectionFrame,w:Float,h:Float) {
        // FrameProducer already cropped and rotated the analysis image. Match FILL_CENTER
        // and mirror only the coordinates for the front camera, keeping text readable.
        val scale=max(w/frame.width,h/frame.height)
        val dx=(w-frame.width*scale)/2
        val dy=(h-frame.height*scale)/2
        fun x(px:Float)=dx+(frame.width-px)*scale
        fun y(py:Float)=dy+py*scale
        frame.faces.forEachIndexed { i,face ->
            box.set(x(face.right),y(face.top),x(face.left),y(face.bottom))
            stroke(shadow,3.5f)
            c.drawRoundRect(box,7f,7f,paint)
            stroke(outline,2f)
            c.drawRoundRect(box,7f,7f,paint)
            for(k in 0 until 10 step 2) {
                val px=x(face.kps[k])
                val py=y(face.kps[k+1])
                dot(c,px,py,3.6f,shadow)
                dot(c,px,py,2.4f,outline)
            }
            val label=labels[i]
            val labelWidth=labelPaint.measureText(label)+16f
            val left=box.left.coerceIn(8f,max(8f,w-labelWidth-8f))
            val top=(box.top-28f).coerceIn(54f,max(54f,h-96f))
            paint.style=Paint.Style.FILL
            paint.color=shadow
            c.drawRoundRect(left,top,left+labelWidth,top+23f,7f,7f,paint)
            c.drawText(label,left+8f,top+16f,labelPaint)
        }
    }
    private fun dot(c:Canvas,x:Float,y:Float,r:Float,color:Int) {
        paint.style=Paint.Style.FILL;paint.color=color;c.drawCircle(x,y,r,paint)
    }
    private fun stroke(color:Int,size:Float) {
        paint.style=Paint.Style.STROKE;paint.color=color;paint.strokeWidth=size
    }
    private fun corners(c:Canvas,w:Float,h:Float,length:Float,size:Float) {
        stroke(Color.WHITE,size)
        for(i in listOf(-1f,1f))for(j in listOf(-1f,1f)) {
            c.save();c.scale(i,j)
            path.reset();path.moveTo(w-length,h);path.lineTo(w-8,h)
            path.quadTo(w,h,w,h-8);path.lineTo(w,h-length)
            c.drawPath(path,paint);c.restore()
        }
    }
    override fun onDraw(c:Canvas) {
        val w=width/density
        val h=height/density
        val cy=(h+30)/2
        c.scale(density,density)
        val success=state==State.PASSED
        val live=state==State.LIVE
        val colors=when(state) {
            State.LIVE -> intArrayOf(0xd92c184b.toInt(),0x002c184b,0x002c184b,0x992c184b.toInt())
            State.READY -> intArrayOf(0xff34214e.toInt(),0xff69459f.toInt())
            State.PASSED -> intArrayOf(0xfffaf7ff.toInt(),0xffdfd2f8.toInt())
        }
        paint.shader=LinearGradient(0f,0f,0f,h,colors,if(live) floatArrayOf(0f,.24f,.66f,1f) else null,Shader.TileMode.CLAMP)
        paint.style=Paint.Style.FILL;paint.alpha=255
        c.drawRect(0f,0f,w,h,paint);paint.shader=null
        if(live) {
            detection?.let { drawFaces(c,it,w,h);return }
            c.translate(w/2,cy)
            val halfH=max(24f,(h-108)/2)
            corners(c,min(w*.33f,halfH*1.12f),halfH,24f,3f)
            return
        }
        val rows=if(success)7 else 27
        for(j in 0 until rows) for(i in 0..115) {
            val x=i*w/115
            val y=if(success) h*.81f+sin(x*.019f+j*.25f)*h*.08f+j*6
                else cy+sin(x/72+j*.126f)*h*.15f+cos(x*.03f+j*.13f)*10+(j-13)*h*.011f
            dot(c,x,y,.84f,if(success)0x509575c5 else 0x80d3b9fa.toInt())
        }
        c.translate(w/2,cy)
        val scale=min(w/340f, max(.2f,(h-90)/280))
        c.scale(scale,scale)
        if(success)drawPortrait(c) else {
            dot(c,0f,0f,95f,0xff553783.toInt())
            stroke(0xff8767ae.toInt(),1f);c.drawCircle(0f,0f,95f,paint)
            dot(c,0f,0f,80f,0xff694994.toInt())
            corners(c,42f,42f,21f,4f)
            for(x in listOf(-15f,15f))c.drawLine(x,-15f,x,-7f,paint)
            c.drawArc(-19f,-17f,19f,21f,33f,114f,false,paint)
        }
    }
    private fun drawPortrait(c:Canvas) {
        for(i in 0 until 158) {
            val a=i*2*PI/158
            dot(c,128*cos(a).toFloat(),128*sin(a).toFloat(),1.25f,0xffa57bdf.toInt())
        }
        stroke(purple,5f)
        for(i in 0..2)c.drawArc(-120f,-120f,120f,120f,-88f+i*120,116f,false,paint)
        dot(c,0f,0f,113f,Color.WHITE)
        val photo=portrait
        if(photo!=null) {
            path.reset();path.addCircle(0f,0f,107f,Path.Direction.CW)
            c.save();c.clipPath(path);box.set(-107f,-107f,107f,107f)
            c.drawBitmap(photo,null,box,paint);c.restore()
        } else {
            dot(c,0f,-29f,36f,purple)
            c.drawRoundRect(-62f,16f,62f,70f,34f,34f,paint)
        }
        dot(c,83f,79f,31f,Color.WHITE);dot(c,83f,79f,26f,purple)
        stroke(Color.WHITE,4f)
        c.drawLine(73f,79f,80f,86f,paint);c.drawLine(80f,86f,94f,72f,paint)
    }
}
