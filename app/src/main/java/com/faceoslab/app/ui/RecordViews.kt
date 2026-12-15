package com.faceoslab.app.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import com.faceoslab.app.R
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.equipment.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.math.sin

internal val recordZone=ZoneId.of("Asia/Shanghai")
internal fun Long.recordTime()=Instant.ofEpochMilli(this).atZone(recordZone)
internal fun Long.stamp(pattern:String)=recordTime().format(DateTimeFormatter.ofPattern(pattern,Locale.CHINA))
internal fun Bundle.useLabel():String {
    val purpose=getString("purpose")
    val station=Station.entries.find { it.name==getString("device") }
    val action=DeviceAction.entries.find { it.purpose==purpose }
    return if(station!=null && action!=null) station.title+" · "+action.title
        else purposeLabel(purpose,0)
}
internal fun Bundle.reason()=when(getString("decision")) {
    "live_failed" -> "活体未通过"
    "unknown" -> "身份未确认"
    "timeout" -> "采集超时"
    else -> "未通过"
}

internal open class RecordViews(val host:Activity) {
    val ink=0xff261e3d.toInt()
    val muted=0xff706783.toInt()
    val purple=0xff7046af.toInt()
    val pale=0xffeee8fb.toInt()
    val green=0xff217762.toInt()
    val red=0xffae4057.toInt()
    val white=Color.WHITE
    fun dp(n:Int)=(host.resources.displayMetrics.density*n+.5f).toInt()
    fun rounded(color:Int,r:Int=16)=GradientDrawable().apply {
        cornerRadius=dp(r).toFloat();setColor(color)
    }
    fun surface(color:Int=white,r:Int=16)=RippleDrawable(
        ColorStateList.valueOf(0x197046af),rounded(color,r),null)
    fun row()=LinearLayout(host).apply { gravity=Gravity.CENTER_VERTICAL }
    fun col()=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL }
    fun weight()=LinearLayout.LayoutParams(0,-2,1f)
    fun View.pad(x:Int,y:Int)=setPadding(dp(x),dp(y),dp(x),dp(y))
    fun text(value:String,z:Int=13,tint:Int=ink,bold:Boolean=false)=TextView(host).apply {
        text=value;textSize=z.toFloat();setTextColor(tint);includeFontPadding=false
        if(bold)setTypeface(typeface,1)
    }
    fun TextView.short() { maxLines=1;ellipsize=TextUtils.TruncateAt.END }
    fun View.softShadow() {
        if(android.os.Build.VERSION.SDK_INT>=28) {
            elevation=dp(6).toFloat()
            outlineAmbientShadowColor=0x496a4898
            outlineSpotShadowColor=0x386a4898
        }
    }
    fun chip(label:String):TextView {
        val tint=when(label) {
            "已通过","可上机" -> green
            "未通过","叫号超时","已过期" -> red
            "使用中","未到时段" -> purple
            "排队中" -> 0xff926120.toInt()
            else -> muted
        }
        return text(label,12,tint,true).apply {
            background=rounded(when(tint) {
                green -> 0xffe2f6ef.toInt()
                red -> 0xfffeebef.toInt()
                purple -> 0xffede5fc.toInt()
                muted -> 0xfff0eff5.toInt()
                else -> 0xfffff0d8.toInt()
            },10)
            pad(10,5)
        }
    }
    fun dayLabel(at:Long):String {
        val date=at.recordTime().toLocalDate()
        val today=LocalDate.now(recordZone)
        val prefix=when(date){today -> "今天  ·  ";today.minusDays(1) -> "昨天  ·  ";else -> ""}
        return prefix+at.stamp(if(date.year==today.year)"M 月 d 日" else "yyyy 年 M 月 d 日")
    }
    fun heading(title:String,note:String)=row().apply {
        setPadding(dp(3),dp(16),dp(4),dp(5))
        addView(text(title,15,ink,true),weight())
        addView(text(note,12,muted))
    }
    fun portrait(name:String,disk:Executor)=FrameLayout(host).apply {
        background=rounded(white,60).apply {setStroke(dp(2),0xffc7b1ee.toInt())}
        addView(photo(name,106,disk),FrameLayout.LayoutParams(dp(106),dp(106),Gravity.CENTER))
    }
    fun photo(name:String?,size:Int,disk:Executor)=ImageView(host).apply {
        val palette=when(name?.firstOrNull()?.code?.rem(4)) {
            0 -> 0xffe2ecff.toInt() to 0xff426394.toInt()
            1 -> 0xffdef3f0.toInt() to green
            2 -> 0xffffeadd.toInt() to 0xffa65b46.toInt()
            3 -> pale to purple
            else -> 0xfff1eff6.toInt() to muted
        }
        background=rounded(palette.first,size/2);clipToOutline=true;scaleType=ImageView.ScaleType.CENTER_CROP
        if(name==null) {
            setImageResource(R.drawable.fol_color_profile)
            imageTintList=ColorStateList.valueOf(0xffa39ab7.toInt())
            pad(size/8,size/8)
        } else {
            setImageDrawable(object:Drawable() {
                private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color=palette.second;textAlign=Paint.Align.CENTER;typeface=Typeface.DEFAULT_BOLD
                    textSize=dp(size).toFloat()*.41f
                }
                override fun draw(canvas:Canvas) {
                    canvas.drawText(name.take(1),bounds.exactCenterX(),
                        bounds.exactCenterY()-(paint.ascent()+paint.descent())/2,paint)
                }
                override fun setAlpha(alpha:Int) {paint.alpha=alpha}
                override fun setColorFilter(filter:ColorFilter?) {paint.colorFilter=filter}
                @Deprecated("Deprecated in Java")
                override fun getOpacity()=PixelFormat.TRANSLUCENT
            })
        }
        if(!name.isNullOrBlank())disk.execute {
            PersonAvatar.load(host,name)?.let { bitmap ->
                host.runOnUiThread { if(!host.isDestroyed)setImageBitmap(bitmap) }
            }
        }
    }
    fun courseBanner():Drawable=wave(true)

    // A background must never supply a measured height to the scroll content.
    fun wave(dark:Boolean,banner:Boolean=false)=object:Drawable() {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        private val gradient=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if(dark)intArrayOf(0xff382451.toInt(),0xff6d4ba4.toInt())
            else if(banner)intArrayOf(0xffebe4fc.toInt(),0xfff0ecfb.toInt())
            else intArrayOf(0xffeee8ff.toInt(),0xfff9f7ff.toInt())).apply {cornerRadius=if(banner)0f else dp(23).toFloat()}
        override fun setAlpha(alpha:Int) { gradient.alpha=alpha }
        override fun setColorFilter(filter:ColorFilter?) { gradient.colorFilter=filter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity()=PixelFormat.TRANSLUCENT
        override fun getOutline(outline:Outline) {outline.setRoundRect(bounds,dp(23).toFloat())}
        override fun draw(canvas:Canvas) {
            val width=bounds.width()
            val height=bounds.height()
            gradient.bounds=bounds
            gradient.draw(canvas)
            canvas.save()
            if(!banner)canvas.clipPath(Path().apply {addRoundRect(RectF(bounds),dp(23).toFloat(),dp(23).toFloat(),Path.Direction.CW)})
            val density=host.resources.displayMetrics.density
            paint.color=if(dark)0xffe4ceff.toInt() else 0xffa078e1.toInt()
            for(j in 0..17)for(i in 0..133) {
                val t=i/133f
                val v=j/17f
                val start=if(dark).24f else if(banner).43f else 0f
                val x=width*(start+(1-start)*t)
                val offset=.32f*sin(t*6.1f-1.6f+v*3.8f)*(.17f+t)+.09f*sin(t*9.4f+v*2f)+.27f*(v-.5f)
                val y=height*(if(dark).44f+offset*.88f else .47f+offset*.83f)
                paint.alpha=(if(dark)155*t else if(banner)145*t else 91f).toInt()
                canvas.drawCircle(x,y,density*(.32f+.56f*t),paint)
            }
            canvas.restore()
        }
    }
}
