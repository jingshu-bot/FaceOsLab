package com.faceoslab.app.ai

import android.content.Context
import android.os.Bundle
import com.faceoslab.app.LabConfig
import com.faceoslab.app.data.FaceStore
import com.faceoslab.app.data.PersonAvatar
import com.faceoslab.app.data.PublicSamples
import android.graphics.BitmapFactory
import com.faceoslab.app.perf.*
import com.faceoslab.app.sched.StageExecutor
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

/** Service consumers: Binder never waits for a model. Liveness N+1 may overlap recognition N. */
class AiEngine(private val context: Context, private val config: LabConfig) : AutoCloseable {
    private val livePool=StageExecutor("oslab-live",config.liveThreads,config.capacity)
    private val recogPool=StageExecutor("oslab-rec",1,config.capacity)
    private val control=Executors.newSingleThreadExecutor { r -> Thread(r,"oslab-control") }
    private val store=FaceStore(context)
    private val open=AtomicBoolean(true)
    @Volatile private var ready=false
    @Volatile private var error="模型加载中"
    private var live: MiniFasLiveness?=null
    private var recog: EdgeFaceRecognizer?=null
    private var draft: EnrollmentSequence?=null // Accessed only by the single recognition consumer.
    private val evaluating=AtomicBoolean(false)
    private val cancelEvaluation=AtomicBoolean(false)
    init { control.execute {
        try { live=MiniFasLiveness(context,config.optimized);recog=EdgeFaceRecognizer(context);ready=true;error="" }
        catch(e: Exception) { error=e.message ?: e.javaClass.simpleName }
    } }
    private fun valid(req: Bundle) = open.get() && Events.now() <= req.getLong("deadline_ns")
    private fun event(req: Bundle, name: String, note: String="") = Events.make(req.getLong("seq"),req.getLong("epoch"),name,note).apply {
        putLong("frame_ns",req.getLong("frame_ns"));putLong("sent_ns",req.getLong("sent_ns")); putInt("scene",req.getInt("scene"))
    }
    fun submit(req: Bundle, emit: (Bundle) -> Unit) {
        if(evaluating.get()) { emit(event(req,"busy","离线评测运行中"));return }
        val receive=Events.now()
        val recv=event(req,"ipc_receive").apply { putLong("recv_ns",receive) };emit(recv)
        if(!ready || !valid(req)) { emit(event(req,"error",error.ifBlank { "过期请求或服务停止" }));return }
        val crop80=req.getByteArray("crop80");val crop112=req.getByteArray("crop112")
        if(crop80?.size!=80*80*3 || crop112?.size!=112*112*3) { emit(event(req,"error","裁剪数据尺寸不合法"));return }
        emit(event(req,"live_post"))
        val accepted=livePool.submit({ state -> emit(event(req,"live_$state")) }) liveTask@ {
            if(!valid(req)) { emit(event(req,"timeout","活体排队超时"));return@liveTask }
            try {
                val start=Events.now();emit(event(req,"live_start"))
                val score=Events.trace("live_model") { live!!.score(crop80) }
                val end=Events.now()
                if(!valid(req)) { emit(event(req,"timeout","活体完成但请求已过期"));return@liveTask }
                val passed=score>=config.liveThreshold
                emit(event(req,if(passed) "live_pass" else "live_fail").apply {
                    putDouble("score",score.toDouble());putLong("start_ns",start);putLong("done_ns",end)
                    putLong("recv_ns",receive);putDouble("stage_ms",(end-start)/1e6)
                })
                if(!passed || (req.getBoolean("probe") && com.faceoslab.app.BuildConfig.DEBUG)) return@liveTask
                emit(event(req,"recog_post"))
                if(!recogPool.submit({ state -> emit(event(req,"recog_$state")) }) recogTask@ {
                    if(!valid(req)) { emit(event(req,"timeout","识别排队超时"));return@recogTask }
                    try {
                        val t=Events.now();emit(event(req,"recog_start"))
                        val emb=Events.trace("recog_model") { recog!!.embed(crop112) }
                        emit(event(req,"recog_model_end").apply { putLong("start_ns",t);putLong("done_ns",Events.now()) })
                        if(!valid(req)) { emit(event(req,"timeout","识别完成但请求已过期"));return@recogTask }
                        val name=req.getString("enroll").orEmpty()
                        if(name.isNotBlank()) {
                            val step=req.getInt("enroll_step",-1)
                            if(!req.getBoolean("quality_passed") || !QualityRules.poseMatches(req.getFloat("yaw"),step) || step !in 0..2)
                                error("录入条件不符合当前角度，请按引导重试")
                            if(step==0) store.checkPortrait(name,emb)?.let { duplicate ->
                                draft=null
                                emit(event(req,"recognized",duplicate.warning).apply {
                                    putBoolean("enrollment",true);putBoolean("enrolled",false)
                                });return@recogTask
                            }
                            if(step==0) draft=EnrollmentSequence(name,req.getLong("epoch"),crop112.copyOf())
                            val pending=draft ?: error("正脸尚未采集，请重新录入")
                            require(pending.name==name && pending.epoch==req.getLong("epoch")) { "录入会话已变化，请重试" }
                            pending.add(step,req.getFloat("yaw"),emb)
                            if(step<2) {
                                emit(event(req,"enrollment_progress",QualityRules.instruction(step+1)).apply { putInt("enroll_step",step+1) })
                            } else {
                                check(valid(req)) { "录入会话已结束，未保存样本" }
                                val registration=store.register(name,pending.complete())
                                val saved=registration==FaceStore.Registration.SAVED
                                val avatarSaved=saved && runCatching { PersonAvatar.save(context,name,pending.avatar) }.isSuccess
                                draft=null
                                emit(event(req,"recognized",if(saved) "已保存 $name 的三个角度模板" else registration.warning).apply {
                                    putBoolean("enrollment",true);putBoolean("enrolled",saved);putBoolean("avatar_saved",avatarSaved)
                                })
                            }
                            return@recogTask
                        }
                        val (match,people)=store.identify(emb,config.matchThreshold)
                        if(!valid(req)) { emit(event(req,"timeout","身份匹配已过期"));return@recogTask }
                        emit(event(req,"recognized",match.first).apply {
                            putBoolean("enrollment",false)
                            putFloatArray("embedding",emb)
                            putDouble("similarity",match.second.toDouble());putLong("start_ns",t)
                            putLong("done_ns",Events.now());putDouble("stage_ms",(Events.now()-t)/1e6)
                            putDouble("score",score.toDouble()); putString("names",people)
                        })
                    } catch(e: Exception) { emit(event(req,"error",e.message ?: "识别异常")) }
                }) emit(event(req,"busy","识别阶段额度已满"))
            } catch(e: Exception) { emit(event(req,"error",e.message ?: "活体异常")) }
        }
        if(!accepted) emit(event(req,"busy","活体阶段额度已满"))
    }
    fun status(emit: (Bundle) -> Unit) {
        if(!open.get()) return
        runCatching { control.execute {
            val sample=ProcInfo.read()
            emit(Events.make(0,0,"status", "${sample.description()}\nready=$ready error=$error\n${livePool.snapshot()}\n${recogPool.snapshot()}\n模板=${store.names().joinToString("、")}").apply {
                putBoolean("ready",ready);putLong("cpu_ms",sample.cpu);putInt("pss_kb",sample.pss)
                putLong("sample_ns",sample.at)
            })
        } }
    }
    fun delete(name: String, emit: (Bundle) -> Unit) {
        if(!open.get()) return
        runCatching { control.execute {
            try { store.delete(name);PersonAvatar.delete(context,name);emit(Events.make(0,0,"deleted","已删除 $name")) }
            catch(e: Exception) { emit(Events.make(0,0,"delete_error",e.message ?: "删除失败")) }
        } }
    }
    fun importSample(id: String,emit: (Bundle)->Unit) {
        if(!open.get()) return
        control.execute {
            try {
                val sample=PublicSamples.all.single { it.id==id }
                val image=context.assets.open(sample.asset).use { BitmapFactory.decodeStream(it) }
                    ?: error("样例图片无法读取")
                try {
                    ScrfdDetector(context).use { detector ->
                        val faces=detector.detect(image)
                        require(faces.size==1) { "样例必须恰好包含一张人脸" }
                        val aligned=FaceAlign.align(image,faces.single().kps)
                        val rgb=try { ImageOps.bytes(aligned,false) } finally { aligned.recycle() }
                        // Explicit public-picture template import is separate from live-camera enrollment.
                        val vector=EdgeFaceRecognizer(context).use { it.embed(rgb) }
                        val registration=store.register(sample.name,listOf(vector))
                        check(registration!=FaceStore.Registration.SAME_FACE) { registration.warning }
                        val added=registration==FaceStore.Registration.SAVED
                        if(added)PersonAvatar.save(context,sample.name,rgb)
                        emit(Events.make(0,0,"sample_imported",if(added)
                            "已导入 ${sample.name}。来源：${sample.credit}。\n静态图片导入不是活体通过；相机核验仍执行活体检测。"
                            else "同名档案已经存在，已保留原档案和头像。"))
                    }
                } finally { image.recycle() }
            } catch(e: Exception) { emit(Events.make(0,0,"sample_error",e.message ?: "样例导入失败")) }
        }
    }
    fun evaluate(json: String,emit: (Bundle)->Unit) {
        if(!open.get() || !evaluating.compareAndSet(false,true)) {
            emit(Events.make(0,0,"evaluation_error","已有评测在运行"));return
        }
        cancelEvaluation.set(false)
        control.execute {
            try {
                val result=com.faceoslab.app.experiment.BatchEvaluator(context,config).run(org.json.JSONObject(json),cancelEvaluation) { done,total ->
                    emit(Events.make(0,0,"evaluation_progress","已处理 $done/$total 张测试图片"))
                }
                com.faceoslab.app.experiment.ExperimentStore(context).save(result)
                emit(Events.make(0,0,"evaluation_done",result.getString("id")))
            } catch(e: Exception) { emit(Events.make(0,0,"evaluation_error",e.message ?: "评测失败")) }
            finally { evaluating.set(false) }
        }
    }
    fun cancelEvaluation() { cancelEvaluation.set(true) }
    override fun close() {
        if(!open.compareAndSet(true,false)) return
        cancelEvaluation.set(true)
        livePool.shutdown()
        // Keep control alive until all live tasks have stopped producing recognition tasks.
        control.execute {
            livePool.awaitDrained();recogPool.shutdown();recogPool.awaitDrained()
            live?.close();recog?.close()
        };control.shutdown()
    }
}
