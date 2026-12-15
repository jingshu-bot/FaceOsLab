package com.faceoslab.app.ui

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.isVisible
import com.faceoslab.app.R
import com.faceoslab.app.camera.DetectionFrame
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.equipment.DeviceCheck
import com.faceoslab.app.report.ReportWriter
import java.util.Locale
import java.util.concurrent.Executor

/** The three sections share one preview. Progress is driven by camera and model events. */
class VerificationPanel(private val host:Activity, private val disk:Executor, showRecord:(String)->Unit) {
    private fun <T:View> v(id:Int)=host.findViewById<T>(id)
    private fun dp(value:Int)=(value*host.resources.displayMetrics.density).toInt()
    private val landscape=host.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE
    private val compact=landscape || host.resources.configuration.screenHeightDp<750
    private val ink=0xff261e3d.toInt()
    private val muted=0xff706783.toInt()
    private val purple=0xff7046af.toInt()
    private val pale=0xffeee6fb.toInt()
    private val white=Color.WHITE
    private val stage=v<OverlayView>(R.id.overlay)
    private val local=v<TextView>(R.id.verify_local)
    private val expireDetection=Runnable { clearDetection() }
    private val caption=v<TextView>(R.id.recognition_paused)
    private val title=v<TextView>(R.id.verify_state_title)
    private val hint=v<TextView>(R.id.verification_mode_hint)
    private val description=v<TextView>(R.id.result)
    private val context=v<TextView>(R.id.verify_context)
    private val checklist=v<LinearLayout>(R.id.quality_checklist)
    private val progress=v<LinearLayout>(R.id.verify_steps)
    private val summary=v<LinearLayout>(R.id.verify_summary)
    private val scroll=v<ScrollView>(R.id.verify_scroll)
    private val mode=v<Button>(R.id.verification_mode)
    private val start=v<Button>(R.id.permission)
    private val stop=v<Button>(R.id.stop_recognition)
    private val record=v<Button>(R.id.verify_record)
    private val dots=mutableListOf<TextView>()
    private val labels=mutableListOf<TextView>()
    private val values=mutableListOf<TextView>()
    private val tracks=mutableListOf<View>()
    private var lastStep=-1
    private var shownId:String?=null
    private fun rounded(fill:Int,r:Int=16)=GradientDrawable().apply {
        setColor(fill);cornerRadius=dp(r).toFloat()
    }
    private fun text(s:String,z:Int,c:Int,bold:Boolean=false)=TextView(host).apply {
        text=s;textSize=z.toFloat();setTextColor(c);gravity=Gravity.CENTER
        if(bold)setTypeface(typeface,1)
    }
    private fun weight()=LinearLayout.LayoutParams(0,-2,1f)
    init {
        v<View>(R.id.cameraPanel).background=rounded(0xff32204d.toInt(),24)
        v<View>(R.id.verify_sheet).background=rounded(0xfffaf9ff.toInt(),24)
        scroll.layoutParams=scroll.layoutParams.let { p ->
            if(landscape)LinearLayout.LayoutParams(-1,0,1f)
            else p.apply { height=dp(if(compact)163 else 197) }
        }
        (caption.layoutParams as FrameLayout.LayoutParams).bottomMargin=dp(if(landscape)8 else 39)
        for(button in listOf(start,stop,record)) {
            button.setTextColor(if(button==record)purple else white)
            button.background=if(button==record)rounded(pale) else
                GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0xff865bc7.toInt(),0xff6e45b4.toInt())).apply {cornerRadius=dp(16).toFloat()}
        }
        record.setOnClickListener { shownId?.let(showRecord) }
        listOf("单人入镜" to "仅限一人","拍摄距离" to "面部完整入框","朝向与光线" to "正对镜头，避免逆光").forEachIndexed { i,(key,value) ->
            if(i>0)checklist.addView(View(host).apply { setBackgroundColor(pale) },-1,dp(1))
            checklist.addView(LinearLayout(host).apply {
                gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(if(compact)31 else 39)
                addView(text((i+1).toString(),12,purple,true).apply {background=rounded(pale)},dp(21),dp(21))
                addView(text(key,14,ink,true).apply {setPadding(dp(10),0,0,0)})
                addView(text(value,13,muted).apply {gravity=Gravity.END},weight())
            })
        }
        for((i,label) in listOf("画面检查","活体检测","身份匹配").withIndex()) {
            val col=LinearLayout(host).apply {orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL}
            val row=LinearLayout(host).apply {gravity=Gravity.CENTER_VERTICAL}
            fun track(edge:Boolean) {
                val bar=View(host)
                if(!edge)tracks.add(bar)
                row.addView(bar,LinearLayout.LayoutParams(0,dp(2),1f))
            }
            track(i==0)
            val dot=text("",13,purple,true)
            dots.add(dot);row.addView(dot,LinearLayout.LayoutParams(dp(28),dp(28)).apply {setMargins(dp(4),0,dp(4),0)})
            track(i==2)
            col.addView(row,LinearLayout.LayoutParams(-1,-2))
            val item=text(label,13,ink,true).apply {setPadding(0,dp(7),0,0)}
            labels.add(item);col.addView(item);progress.addView(col,weight())
        }
        summary.background=rounded(white,18)
        summary.setPadding(0,dp(16),0,dp(16))
        for(label in listOf("核验模式","核验时间","用时")) {
            if(values.isNotEmpty())summary.addView(View(host).apply {setBackgroundColor(pale)},dp(1),dp(40))
            val value=text("",16,ink,true).apply {setPadding(0,dp(6),0,0)}
            values.add(value)
            summary.addView(LinearLayout(host).apply {
                orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL
                addView(text(label,12,muted));addView(value)
            },weight())
        }
    }
    private fun stageIndex(step:Int) {
        if(lastStep==step)return
        lastStep=step
        tracks.forEachIndexed { i,bar -> bar.setBackgroundColor(if(i/2<step)purple else 0xffded1f2.toInt()) }
        dots.forEachIndexed { i,dot ->
            dot.text=when {i<step -> "✓";i==step -> "●";else -> (i+1).toString()}
            dot.setTextColor(when {i<step -> white;i==step -> purple;else -> muted})
            dot.background=rounded(if(i<step)purple else white).apply {setStroke(dp(2),if(i<=step)purple else 0xffd7cbeb.toInt())}
            labels[i].setTextColor(if(i<=step)purple else muted)
        }
    }

    fun showDetection(frame:DetectionFrame) {
        if(stage.state!=OverlayView.State.LIVE)return
        stage.showFaces(frame)
        local.text=String.format(Locale.ROOT,"检测 %.1f ms",frame.ms)
        stage.removeCallbacks(expireDetection)
        stage.postDelayed(expireDetection,1500)
    }

    fun clearDetection() {
        stage.removeCallbacks(expireDetection)
        stage.showFaces(null)
        if(stage.state==OverlayView.State.LIVE)local.text="本机核验"
    }

    fun controls(running:Boolean, continuous:Boolean, request:DeviceCheck?, saving:Boolean,
                 completed:VerificationSession.Completed?, receipt:Bundle?) {
        val passed=completed?.passed==true && request==null
        val waiting=passed && running
        val idle=!running && !saving
        val failed=completed!=null && !passed && !saving
        val choice=if(continuous)"连续核验" else "单次核验"
        val header=v<TextView>(R.id.verify_title)
        header.text=if(request!=null)request.action.title+" · 本人核验" else "身份核验"
        for(t in listOf(header,local,v<Button>(R.id.verify_back)))t.setTextColor(if(passed)ink else white)
        mode.isVisible=idle && request==null
        mode.background=rounded(if(passed)pale else 0x765f438b,22)
        mode.setTextColor(if(passed)purple else white)
        mode.text=if(passed)"下一轮 · "+choice.take(2)+"  ▾" else choice+"  ▾"
        local.isVisible=!mode.isVisible
        val next=when {passed -> OverlayView.State.PASSED;running -> OverlayView.State.LIVE;else -> OverlayView.State.READY}
        if(stage.state!=next)clearDetection()
        if(next!=OverlayView.State.LIVE || stage.state!=next)local.text=if(waiting)"相机运行中" else "本机核验"
        stage.state=next
        caption.isVisible=!passed
        caption.background=if(running)rounded(0xdd40285d.toInt(),20) else null
        caption.text=when {running -> "请保持正脸";failed -> "本轮已结束";else -> "相机未开启"}
        checklist.isVisible=idle && !passed && !failed
        progress.isVisible=running && !passed
        summary.isVisible=passed
        title.gravity=if(passed)Gravity.CENTER else Gravity.START
        description.gravity=title.gravity
        description.isVisible=!checklist.isVisible
        hint.isVisible=!passed && !failed && !saving
        hint.text=if(running)choice else "本机核验"
        context.isVisible=!passed
        context.text=when {
            request!=null -> request.context
            running -> "主动停止不会生成核验记录"
            failed -> "本轮已结束，摄像头已停止采集"
            continuous -> "通过后等待下一位，未通过或超时后停止"
            else -> "本次仅确认身份，结束后自动停止"
        }
        start.isVisible=idle || waiting || saving
        start.isEnabled=!saving && start.isVisible
        start.text=when {saving -> "正在保存结果";passed -> "再次核验";failed -> "重新核验";else -> "开始核验"}
        stop.isVisible=running
        stop.isEnabled=running
        record.isVisible=passed && !running && receipt?.getBoolean("saved")==true
        start.layoutParams=(start.layoutParams as LinearLayout.LayoutParams).apply {
            leftMargin=if(record.isVisible)dp(10) else 0
            rightMargin=if(waiting)dp(10) else 0
        }
        scroll.scrollTo(0,0)
        val id=if(passed)receipt?.getString("record_id") else null
        if(shownId!=id) {
            shownId=id;stage.portrait=null
            if(id!=null && completed!=null)disk.execute {
                val bitmap=PersonAvatar.load(host,completed.name)
                host.runOnUiThread { if(!host.isDestroyed && shownId==id) stage.portrait=bitmap }
            }
        }
        if(passed && completed!=null) {
            title.text=completed.name+"，核验通过"
            description.text=when {
                waiting -> "正在等待下一位，同一人不会重复记录"
                receipt?.getBoolean("saved")==true -> "本轮已结束，核验记录已保存"
                receipt?.getBoolean("failed")==true -> "本轮已结束，记录保存失败"
                else -> "本轮已结束，正在保存核验记录"
            }
            values[0].text=if(receipt?.getBoolean("continuous")==true)"连续" else "单次"
            values[1].text=receipt?.let {ReportWriter.date(it.getLong("recorded_at_ms")).substring(11,16)} ?: "—"
            values[2].text=receipt?.let {String.format(Locale.ROOT,"%.2f 秒",it.getDouble("round_ms")/1000)} ?: "—"
        } else if(failed || saving) {
            title.text=if(saving)"正在保存结果" else if(completed?.outcome==VerificationSession.Outcome.TIMEOUT)"核验超时" else "核验未通过"
            description.text=completed?.message
        } else if(!running) title.text="开始前请确认"
    }

    fun message(label:String, detail:String, step:Int, samples:Int) {
        if(checklist.isVisible) {
            val warning=label=="相机权限未开启"
            description.isVisible=warning
            if(warning)description.text=detail
            return
        }
        if(!progress.isVisible)return
        stageIndex(step)
        title.text=if(step==2)"正在确认身份" else label
        description.text=if(step==2) {
            if(hint.text=="连续核验")"请保持不动，通过后将等待下一位" else "请保持不动，完成后自动停止"
        } else detail
        caption.text=when {
            step==2 && samples>0 -> "多帧确认  "+samples+" / 3"
            label=="等待单人入镜" -> "请单人入镜"
            label=="请调整采集条件" -> "请调整画面"
            else -> "请保持正脸"
        }
    }
}
