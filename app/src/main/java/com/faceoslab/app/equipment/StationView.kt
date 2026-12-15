package com.faceoslab.app.equipment

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Sample geometry only. A drag changes the viewing angle, never the equipment state. */
class StationView(context: Context, private val compact: Boolean = false) : View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND }
    private val density=resources.displayMetrics.density
    private val count=if(compact)36 else 56
    private val points=FloatArray(count * 128 * 3)
    private val front=FloatArray(count * 128 * 2)
    private val rear=FloatArray(front.size)
    private var used=0
    private var station:Station?=null
    private var color=0
    private var angle=0f
    private var lastX=0f
    private var moving=false
    private var lastTime=0L
    private var dragging=false

    fun bind(device:Station, active:Boolean) {
        moving=active && !compact
        lastTime=0L
        if(device!=station) {
            station=device
            contentDescription=device.sample+"模拟点云，左右拖动旋转"
            color=when(device) {
                Station.SCAN -> 0xff59358a.toInt()
                Station.PRINT -> 0xff743d81.toInt()
                Station.SCOPE -> 0xff4c3a92.toInt()
            }
            angle=0f
            buildCloud(device)
        }
        invalidate()
    }

    private fun buildCloud(device:Station) {
        used=0
        for(j in 0 until count) {
            val t=j.toDouble()/(count-1)
            val radius=when(device) {
                Station.SCAN -> 37+37*exp(-((t-.32)/.23).pow(2))-16*exp(-((t-.76)/.153).pow(2))+
                    8*exp(-((t-1.01)/.055).pow(2))-11*exp(-((t-.018)/.07).pow(2))
                Station.PRINT -> 93-47*t
                Station.SCOPE -> 91*sin(PI*t)
            }
            val samples=when(device) {
                Station.SCAN -> (radius*(if(compact)1.10 else 1.61)).roundToInt()
                Station.PRINT -> if(compact)72 else 113
                Station.SCOPE -> max(1,(radius*(if(compact).83 else 1.26)).roundToInt())
            }
            for(i in 0 until samples) {
                val u=2*PI*i/samples
                val theta:Double
                val r:Double
                val y:Double
                when(device) {
                    Station.SCAN -> {
                        theta=u+.45*t
                        r=radius*(1+.046*cos(12*theta+1.5*t))
                        y=207*(.5-t)
                    }
                    Station.PRINT -> {
                        theta=u-.95*t
                        r=radius*(1+.113*cos(12*u))
                        y=177*(.5-t)+.11*r*cos(theta)
                    }
                    Station.SCOPE -> {
                        theta=u+.52*t
                        val ridge=cos(theta*11+t*5)*sin(t*28)+.28*sin(4*theta+t*22)
                        r=radius*(1+.118*ridge)
                        y=89*cos(PI*t)*(1+.071*ridge)
                    }
                }
                points[used++]=(r*cos(theta)).toFloat()
                points[used++]=(r*sin(theta)).toFloat()
                points[used++]=y.toFloat()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val now=SystemClock.uptimeMillis()
        if(moving && !dragging && isShown && windowVisibility==VISIBLE) {
            if(lastTime!=0L)angle+=min(now-lastTime,100L)*.00036f
            lastTime=now
            postInvalidateDelayed(50L)
        }
        val scale=min(width/242f,height/252f)
        val cx=width*.5f
        val cy=height*.49f
        val c=cos(angle)
        val s=sin(angle)
        var f=0
        var b=0
        for(i in 0 until used step 3) {
            val depth=points[i]*s+points[i+1]*c
            val x=cx+scale*(points[i]*c-points[i+1]*s)
            val y=cy+scale*(points[i+2]+depth*.205f)
            if(depth>=0) {front[f++]=x;front[f++]=y} else {rear[b++]=x;rear[b++]=y}
        }
        paint.color=color
        paint.alpha=85
        paint.strokeWidth=scale*(if(compact)1.8f else 1.5f)
        canvas.drawPoints(rear,0,b,paint)
        paint.alpha=231
        paint.strokeWidth=scale*(if(compact)2.8f else 2.15f)
        canvas.drawPoints(front,0,f,paint)
        paint.alpha=90
        paint.strokeWidth=max(1f,scale)
        var n=0
        for(r in 86..117 step 31)for(i in 0 until 124) {
            val t=i*PI/62
            rear[n++]=cx+scale*r*cos(t).toFloat()
            rear[n++]=cy+scale*(103+.15f*r*sin(t).toFloat())
        }
        canvas.drawPoints(rear,0,n,paint)
    }

    override fun onTouchEvent(event:MotionEvent):Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {lastX=event.x;dragging=true}
            MotionEvent.ACTION_MOVE -> {
                angle+=(event.x-lastX)/density*.018f
                lastX=event.x
                invalidate()
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                dragging=false
                lastTime=0
                invalidate()
                if(event.actionMasked==MotionEvent.ACTION_UP)performClick()
            }
        }
        return true
    }
    override fun performClick():Boolean {super.performClick();return true}
}
