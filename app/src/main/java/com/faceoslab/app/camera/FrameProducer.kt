package com.faceoslab.app.camera

import android.content.Context
import android.graphics.*
import android.os.Bundle
import androidx.camera.core.ImageProxy
import com.faceoslab.app.LabConfig
import com.faceoslab.app.ai.*
import com.faceoslab.app.perf.Events
import com.faceoslab.app.sched.StageExecutor
import com.faceoslab.app.sched.FramePolicy
import com.faceoslab.app.sched.FrameScheduler
import java.util.concurrent.atomic.*

data class DetectionFrame(val seq: Long,val width: Int,val height: Int,val faces: List<FaceBox>,val ms: Double,
    val quality: QualityRules.Report?=null)

/** Camera callback copies its crop then closes ImageProxy exactly once before the model starts. */
class FrameProducer(private val context: Context, private val config: LabConfig, private val epoch: Long,
    private val submit: (Bundle)->Boolean, private val onFrame: (DetectionFrame)->Unit,
    private val event: (Bundle)->Unit, private val takeEnroll: ()->String,
    private val restoreEnroll: (String)->Unit,private val guidedStep: ()->Int = { -1 },
    study:FramePolicy?=null) : AutoCloseable {
    private val pool=StageExecutor("oslab-det",config.detectThreads,config.capacity)
    private val scheduler=study?.let {
        require(config.intervalMs==0L || config.intervalMs==120L)
        FrameScheduler(pool,it)
    }
    private val open=AtomicBoolean(true)
    private val sequence=AtomicLong()
    val skipped=AtomicLong()
    @Volatile private var detector: ScrfdDetector?=null
    @Volatile private var loadError="检测模型加载中"
    private var last=0L
    private val loader=java.util.concurrent.Executors.newSingleThreadExecutor { r->Thread(r,"oslab-load") }
    init { loader.execute {
        try { detector=ScrfdDetector(context);loadError="" }
        catch(e: Exception) { loadError=e.message ?: "检测模型加载失败"; event(Events.make(0,epoch,"error",loadError)) }
    } }
    fun analyze(image: ImageProxy) {
        val now=Events.now();val seq=sequence.incrementAndGet()
        var owned: Bitmap?=null
        try {
            if(!open.get()) return
            if(detector==null || now-last<config.intervalMs*1000000 || scheduler?.atCapacity()==true) {
                skipped.incrementAndGet()
                event(Events.make(seq,epoch,if(detector==null) "model_wait" else "sample_skip").apply {
                    putLong("frame_ns",now);putLong("sensor_ns",image.imageInfo.timestamp)
                })
                return
            }
            last=now
            event(Events.make(seq,epoch,"frame_arrival").apply { putLong("frame_ns",now);putLong("sensor_ns",image.imageInfo.timestamp) })
            val upright=Events.trace("prepare_$seq") { FrameTransform.upright(image.toBitmap(),image.cropRect,image.imageInfo.rotationDegrees) }
            owned=upright
            event(Events.make(seq,epoch,"detect_post").apply { putLong("frame_ns",now) })
            val observer:(String)->Unit={ state -> event(Events.make(seq,epoch,"detect_$state").apply { putLong("frame_ns",now) }) }
            val work:()->Unit=submit@ {
                try {
                    if(!open.get()) return@submit
                    val start=Events.now();event(Events.make(seq,epoch,"detect_start").apply { putLong("frame_ns",now) })
                    val boxes=Events.trace("detect_model") { detector!!.detect(upright) }
                    val end=Events.now()
                    if(!open.get()) return@submit
                    event(Events.make(seq,epoch,"detect_end").apply { putLong("frame_ns",now);putLong("start_ns",start);putLong("done_ns",end);putDouble("stage_ms",(end-start)/1e6) })
                    val step=guidedStep()
                    val quality=FaceQuality.assess(upright,boxes,step)
                    onFrame(DetectionFrame(seq,upright.width,upright.height,boxes,(end-start)/1e6,quality))
                    if(boxes.size!=1) {
                        event(Events.make(seq,epoch,"task_end",if(boxes.isEmpty()) "无人脸 · 仅检测" else "多人入镜 · 仅检测"))
                        return@submit
                    }
                    if(!quality.accepted) {
                        event(Events.make(seq,epoch,"task_end",quality.hint+" · 等待合格画面"));return@submit
                    }
                    val live=ImageOps.liveCrop(upright,boxes[0]);val aligned=FaceAlign.align(upright,boxes[0].kps)
                    val req=try { Bundle().apply {
                        putLong("seq",seq);putLong("epoch",epoch);putLong("frame_ns",now)
                        putLong("deadline_ns",now+1500000000L)
                        putFloat("yaw",quality.yaw);putInt("enroll_step",step);putBoolean("quality_passed",true)
                        putByteArray("crop80",ImageOps.bytes(live,true));putByteArray("crop112",ImageOps.bytes(aligned,false))
                    } } finally { live.recycle();aligned.recycle() }
                    val name=takeEnroll();req.putString("enroll",name)
                    if(!submit(req)) { if(name.isNotBlank()) restoreEnroll(name); event(Events.make(seq,epoch,"client_drop","IPC客户端额度已满")) }
                } catch(e: Exception) { event(Events.make(seq,epoch,"error",e.message ?: "检测或裁剪异常")) }
                finally { upright.recycle() }
            }
            val accepted=if(scheduler==null) pool.submit(observer,work) else scheduler.offer(observer,{
                upright.recycle()
                event(Events.make(seq,epoch,"detect_drop","新帧替换等待帧").apply { putLong("frame_ns",now) })
            },work)
            if(accepted) owned=null else event(Events.make(seq,epoch,"detect_drop","检测额度已满"))
        } catch(e: Exception) { event(Events.make(seq,epoch,"error",e.message ?: "帧转换异常")) }
        finally { owned?.recycle();image.close() }
    }
    fun snapshot() = "${pool.snapshot()} skipped=${skipped.get()} $loadError"
    override fun close() {
        if(!open.compareAndSet(true,false)) return
        pool.shutdown();loader.execute { pool.awaitDrained();detector?.close() };loader.shutdown()
    }
}
