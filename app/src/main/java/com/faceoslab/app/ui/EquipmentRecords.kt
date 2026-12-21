package com.faceoslab.app.ui

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.DashPathEffect
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.faceoslab.app.equipment.Booking
import com.faceoslab.app.equipment.TaskDeadline

internal class EquipmentRecords(host:Activity):RecordViews(host) {
    private val timers=mutableMapOf<Booking,android.widget.TextView>()
    fun updateDuration(now:Long) {
        timers.forEach { (b,label)->label.text=Booking.duration(b.elapsed(now)) }
    }
    fun addRows(box:LinearLayout,items:List<Booking>,usage:Boolean,checks:Map<Long,Long>,
                status:(Booking)->String,icon:(Booking)->ImageView,open:(Booking)->Unit) {
        timers.clear()
        box.clipChildren=false
        val groups=items.groupBy { (if(usage)it.entered else it.start).recordTime().toLocalDate() }
        for(group in groups.values) {
            val at=group.first().let {if(usage)it.entered else it.start}
            box.addView(heading(dayLabel(at),if(usage)"按上机时间" else "按申请时段"),-1,-2)
            for(b in group) {
                val state=status(b)
                val card=col().apply {
                    background=surface(white,20);softShadow()
                    addView(row().apply {
                        pad(14,11)
                        minimumHeight=dp(62)
                        addView(icon(b))
                        addView(col().apply {
                            addView(text(b.station.title,15,ink,true))
                            addView(text(b.name+"  ·  申请 A-"+b.id,12,muted).apply {
                                short();setPadding(0,dp(5),0,0)
                            })
                        },weight())
                        addView(col().apply {
                            gravity=Gravity.END
                            addView(chip(state),-2,-2)
                            val interval=b.start.stamp("HH:mm")+" – "+time(b.end,b.start)
                            val duration=Booking.duration(b.elapsed(System.currentTimeMillis()))
                            addView(text(if(usage)duration else interval,11,muted).apply {
                                setPadding(0,dp(4),0,0)
                                gravity=Gravity.END
                                if(usage && b.active)timers[b]=this
                            },-2,-2)
                        })
                        addView(text("  ›",19,muted))
                    },-1,-2)
                    if(!usage)b.taskDeadline?.let {
                        addView(text("任务截止 ${TaskDeadline.stamp(it)}  ·  基础${TaskDeadline.label(b.priority)}",12,purple).apply {
                            pad(14,5)
                        })
                    }
                    addView(perforation(),-1,dp(12))
                    addView(row().apply {
                        gravity=Gravity.TOP
                        setPadding(dp(10),dp(4),dp(10),dp(14))
                        val ref=if(usage)b.entered else b.start
                        val ended=b.returned>0
                        val entered=b.entered>0
                        val waiting=b.pending && state !in setOf("已过期","叫号超时","登记已变更")
                        val first=checks[b.id]
                        addView(step(0,"申请",first?.let {time(it,ref)} ?: "未记录",true,entered),weight())
                        addView(step(1,"核验上机",when {
                            entered -> time(b.entered,ref)
                            waiting -> "待上机"
                            else -> "未上机"
                        },entered,ended),weight())
                        addView(step(2,if(state=="到期归还")state else "归还",when {
                            ended -> time(b.returned,ref)
                            b.active -> "待归还"
                            else -> "—"
                        },ended,false),weight())
                    },-1,-2)
                    isFocusable=true
                    setOnClickListener {open(b)}
                }
                box.addView(card,LinearLayout.LayoutParams(-1,-2).apply {setMargins(0,dp(3),0,dp(10))})
            }
        }
    }
    private fun perforation()=object:View(host) {
        private val dash=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=0xffded4ef.toInt()
            strokeWidth=resources.displayMetrics.density
            pathEffect=DashPathEffect(floatArrayOf(dp(3).toFloat(),dp(4).toFloat()),0f)
        }
        private val cutout=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xfff7f6fc.toInt()}
        override fun onDraw(canvas:Canvas) {
            val center=height/2f
            val inset=dp(15).toFloat()
            canvas.drawLine(inset,center,width-inset,center,dash)
            canvas.drawCircle(0f,center,center,cutout)
            canvas.drawCircle(width.toFloat(),center,center,cutout)
        }
    }
    private fun time(at:Long,ref:Long)=at.stamp(
        if(at.recordTime().toLocalDate()==ref.recordTime().toLocalDate())"HH:mm" else "MM/dd HH:mm")
    private fun step(index:Int,title:String,value:String,done:Boolean,nextDone:Boolean)=col().apply {
        gravity=Gravity.CENTER_HORIZONTAL
        addView(row().apply {
            fun track(hidden:Boolean,complete:Boolean) {
                addView(View(host).apply {if(!hidden)setBackgroundColor(if(complete)0xffc7acf1.toInt() else 0xffe6e1ef.toInt())},
                    LinearLayout.LayoutParams(0,dp(2),1f))
            }
            track(index==0,done)
            addView(text(if(done)"✓" else "",11,white,true).apply {
                gravity=Gravity.CENTER
                background=rounded(if(done)purple else white).apply {if(!done)setStroke(dp(2),0xffd4cbe4.toInt())}
            },dp(17),dp(17))
            track(index==2,nextDone)
        },-1,-2)
        addView(text(title,12,if(done)ink else muted,true).apply {pad(0,5)},-2,-2)
        addView(text(value,12,muted).apply {gravity=Gravity.CENTER})
    }
}
