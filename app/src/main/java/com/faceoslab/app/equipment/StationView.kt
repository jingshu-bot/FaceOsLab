package com.faceoslab.app.equipment

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** A local illustration. Rotating the geometry does not start a device session. */
class StationView(context: Context) : View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val density=resources.displayMetrics.density
    private val back=FloatArray(64*92*2)
    private val front=FloatArray(back.size)
    private val model=Array(64*92) { FloatArray(3) }
    private var color=0xff87beff.toInt()
    private var angle=0f
    private var lastX=0f
    private var station=Station.SCAN
    private var state="空闲"
    private var current: Booking?=null
    private var shader: Shader?=null

    fun bind(s: Station, board: Board) {
        station=s
        current=board.current
        state=when {
            board.offline -> "检修中"
            current!=null -> "使用中"
            board.next!=null -> "等待上机"
            else -> "空闲"
        }
        color=when(state) {
            "检修中" -> 0xffff928a.toInt()
            "使用中" -> 0xff64f6d4.toInt()
            "等待上机" -> 0xffffcc75.toInt()
            else -> 0xff87beff.toInt()
        }
        contentDescription=s.title+" · "+state+" · 模拟点云"
        for((i,p) in model.withIndex()) {
            val h=(i/92)/63f
            val a=(i%92)*2f*PI.toFloat()/92
            val r=when(s) {
                Station.SCAN -> (.27f+.31f*exp(-((h-.29f)/.255f).pow(2))-
                    .09f*exp(-((h-.76f)/.14f).pow(2))+.07f*exp(-((h-.99f)/.032f).pow(2)))*
                    (1+.044f*cos(10*a+3*h))
                Station.PRINT -> (.68f-.38f*h)*(1+.12f*cos(9*a+10*h))
                Station.SCOPE -> .72f*sqrt(max(0f,4*h*(1-h)))*(1+.08f*sin(9*a)*cos(22*h))
            }
            p[0]=cos(a)*r
            p[1]=sin(a)*r
            p[2]=(.5f-h)*if(s==Station.SCOPE)1.35f else 1.65f
        }
        invalidate()
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        shader=RadialGradient(w*.5f,h*.45f,w.coerceAtLeast(1)*.62f,
            0xff23487b.toInt(),0xff101d3d.toInt(),Shader.TileMode.CLAMP)
    }
    override fun onDraw(c: Canvas) {
        val w=width.toFloat()
        val h=height.toFloat()
        val scale=min(w*.32f,h*.375f)
        val cx=w*.5f
        val cy=h*.47f
        val base=cy+scale*.85f
        paint.shader=shader
        paint.style=Paint.Style.FILL
        c.drawRoundRect(0f,0f,w,h,20*density,20*density,paint)
        paint.shader=null
        paint.strokeWidth=density
        paint.style=Paint.Style.STROKE
        paint.color=0x426cb9ff
        for(i in 1..6) {
            val r=i*scale*.195f
            c.drawOval(cx-r,base-r*.185f,cx+r,base+r*.185f,paint)
        }
        val t=SystemClock.elapsedRealtime()
        val rotation=angle+if(current!=null)(t%16000)*.0003927f else 0f
        val cos=cos(rotation)
        val sin=sin(rotation)
        var f=0
        var b=0
        for(p in model) {
            val z=p[0]*sin+p[1]*cos
            val x=cx+scale*(p[0]*cos-p[1]*sin)
            val y=cy+scale*(p[2]+.23f*z)
            if(z>=0) {front[f++]=x;front[f++]=y} else {back[b++]=x;back[b++]=y}
        }
        paint.strokeWidth=density*1.12f
        paint.color=color
        paint.alpha=55
        c.drawPoints(back,0,b,paint)
        paint.alpha=210
        c.drawPoints(front,0,f,paint)
        paint.alpha=255
        paint.style=Paint.Style.FILL
        paint.textSize=13*density
        paint.textAlign=Paint.Align.RIGHT
        val edge=17*density
        c.drawText("●  "+state,w-edge,edge+9*density,paint)
        val running=current
        if(running!=null) {
            val y=base-scale*1.7f*((t%3000)/3000f)
            c.drawLine(cx-scale,y,cx+scale,y,paint)
            c.drawText(Booking.duration(running.elapsed(System.currentTimeMillis())),w-edge,h-edge,paint)
            if(isShown) postInvalidateDelayed(50)
        } else c.drawText("拖动旋转",w-edge,h-edge,paint)
        paint.textAlign=Paint.Align.LEFT
        paint.color=Color.WHITE
        c.drawText(station.code,edge,edge+9*density,paint)
        c.drawText(station.sample+"  /  模拟点云",edge,h-edge,paint)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> lastX=event.x
            MotionEvent.ACTION_MOVE -> {
                angle+=(event.x-lastX)/density*.018f
                lastX=event.x
                invalidate()
            }
            MotionEvent.ACTION_UP -> performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick();return true }
}
