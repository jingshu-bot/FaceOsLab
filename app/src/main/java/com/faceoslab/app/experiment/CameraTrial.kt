package com.faceoslab.app.experiment

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.camera.view.PreviewView
import com.faceoslab.app.LabConfig
import com.faceoslab.app.camera.*
import com.faceoslab.app.ipc.AiServiceClient
import com.faceoslab.app.perf.*
import com.faceoslab.app.sched.FramePolicy
import java.util.concurrent.Executor

/** Camera experiment only. Never passes its events to the verification or equipment workflows. */
class CameraTrial(private val activity:ComponentActivity,private val worker:Executor,
    private val preview:PreviewView,private val config:LabConfig,private val duration:Int,
    private val progress:(Int?,Int,Double?,Int)->Unit,private val onFrameResult:(String)->Unit,private val finished:(MetricsRecorder)->Unit,private val fail:(String)->Unit,
    private val study:FramePolicy?=null) {
    private val main=Handler(Looper.getMainLooper())
    private val epoch=Events.now()
    private var start=0L
    private var ready=false
    @Volatile private var detected=false
    @Volatile private var closed=false
    private val metrics=MetricsRecorder(config)
    private val meter=ResourceMeter(activity.window,worker)
    private val client=AiServiceClient(activity,config,::handle)
    private var hint="正在寻找人脸"
    private val frames=FrameProducer(activity,config,epoch,{client.submit(it)},{f->
        val guidance=f.quality?.hint ?: "请保持正脸"
        main.post {
            if(!closed && guidance!=hint) {
                hint=guidance
                onFrameResult(hint)
            }
        }
    },{ event ->
        if(!closed) {
            metrics.record(event)
            if(!detected && event.getString("event")=="detect_end")main.post {detected=true}
            if(event.getString("event")=="error" && event.getLong("seq")==0L)
                main.post {if(!closed)fail(event.getString("note").orEmpty())}
        }
    },{""},{},study=study)
    private val camera=CameraController(activity,activity,preview,frames) {if(!closed)fail(it)}
    private fun handle(b:Bundle) {
        if(closed)return
        when(b.getString("event")) {
            "disconnected" -> fail("推理服务已断开，本轮未完成")
            "status" -> {
                ready=b.getBoolean("ready")
                if(start>0)meter.sample(b,epoch,metrics::record)
            }
            else -> if(b.getLong("epoch")==epoch) {
                if(b.getString("event")=="live_fail")onFrameResult("活体未通过，请保持正脸并调整光线")
                metrics.record(Bundle(b).apply {remove("embedding");remove("names");if(getString("event")=="recognized")remove("note")})
                if(b.getString("event")=="recognized" && start>0 && b.getLong("frame_ns")>=start) {
                    onFrameResult("已处理第 ${b.getLong("seq")} 帧  ·  保持正脸")
                    metrics.record(Events.make(b.getLong("seq"),epoch,"display").apply {
                        putLong("frame_ns",b.getLong("frame_ns"))
                        putDouble("e2e_ms",(getLong("t_ns")-getLong("frame_ns"))/1e6)
                    })
                }
            }
        }
    }
    fun run() {
        metrics.monitor.begin(epoch)
        client.bind();camera.start();tick()
    }
    private fun tick() {
        if(closed)return
        val now=Events.now()
        if(start==0L && now-epoch>20_000_000_000L) {fail("未收到相机画面或模型未就绪，请检查权限后重试");return}
        if(start==0L && ready && detected && now-epoch>=5_000_000_000L) {
            start=now;meter.reset(true);metrics.begin(epoch,start)
        }
        if(start==0L) progress(null,0,0.0,0)
        else {
            val left=duration-((now-start)/1_000_000_000L).toInt()
            if(left<=0) {close();finished(metrics);return}
            metrics.stats()?.let { progress(left,it.detected,it.detectFps,it.full) }
        }
        client.poll();main.postDelayed(::tick,1000)
    }
    fun close() {
        if(closed)return
        closed=true;main.removeCallbacksAndMessages(null)
        meter.reset(false);metrics.end();metrics.monitor.end(Events.now())
        camera.close();frames.close();client.close()
    }
}
