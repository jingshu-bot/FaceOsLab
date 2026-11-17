package com.faceoslab.app.ai

import android.content.Context
import android.os.Bundle
import com.faceoslab.app.LabConfig
import com.faceoslab.app.data.FaceStore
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
    init { control.execute {
        try { live=MiniFasLiveness(context,config.optimized);recog=EdgeFaceRecognizer(context);ready=true;error="" }
        catch(e: Exception) { error=e.message ?: e.javaClass.simpleName }
    } }
    private fun valid(req: Bundle) = open.get() && Events.now() <= req.getLong("deadline_ns")
    private fun event(req: Bundle, name: String, note: String="") = Events.make(req.getLong("seq"),req.getLong("epoch"),name,note).apply {
        putLong("frame_ns",req.getLong("frame_ns"));putLong("sent_ns",req.getLong("sent_ns")); putInt("scene",req.getInt("scene"))
    }
    fun submit(req: Bundle, emit: (Bundle) -> Unit) {
        val receive=Events.now()
        val recv=event(req,"ipc_receive").apply { putLong("recv_ns",receive) };emit(recv)
        if(!ready || !valid(req)) { emit(event(req,"error",error.ifBlank { "过期请求或服务停止" }));return }
        val crop80=req.getByteArray("crop80");val crop112=req.getByteArray("crop112")
        if(crop80?.size!=80*80*3 || crop112?.size!=112*112*3) { emit(event(req,"error","裁剪数据尺寸不合法"));return }
        emit(event(req,"live_post"))
        val accepted=livePool.submit liveTask@ {
            if(!valid(req)) { emit(event(req,"timeout","活体排队超时"));return@liveTask }
            try {
                val start=Events.now();emit(event(req,"live_start"))
                val score=Events.trace("live_model") { live!!.score(crop80) }
                val end=Events.now();val passed=score>=config.liveThreshold
                emit(event(req,if(passed) "live_pass" else "live_fail").apply {
                    putDouble("score",score.toDouble());putLong("start_ns",start);putLong("done_ns",end)
                    putLong("recv_ns",receive);putDouble("stage_ms",(end-start)/1e6)
                })
                if(!passed) return@liveTask
                if(!valid(req)) { emit(event(req,"timeout","活体完成但请求已过期"));return@liveTask }
                emit(event(req,"recog_post"))
                if(!recogPool.submit recogTask@ {
                    if(!valid(req)) { emit(event(req,"timeout","识别排队超时"));return@recogTask }
                    try {
                        val t=Events.now();emit(event(req,"recog_start"))
                        val emb=Events.trace("recog_model") { recog!!.embed(crop112) }
                        if(!valid(req)) { emit(event(req,"timeout","识别完成但请求已过期"));return@recogTask }
                        val name=req.getString("enroll").orEmpty()
                        val match=if(name.isNotBlank()) {
                            if(store.enroll(name,emb)) "已注册 $name" to 1f else "姓名重复 请先删除" to 0f
                        } else store.match(emb,config.matchThreshold)
                        emit(event(req,"recognized",match.first).apply {
                            putFloatArray("embedding",emb)
                            putDouble("similarity",match.second.toDouble());putLong("start_ns",t)
                            putLong("done_ns",Events.now());putDouble("stage_ms",(Events.now()-t)/1e6)
                            putDouble("score",score.toDouble()); putString("names",store.names().joinToString("、"))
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
            emit(Events.make(0,0,"status", "${ProcInfo.summary()}\nready=$ready error=$error\n${livePool.snapshot()}\n${recogPool.snapshot()}\n模板=${store.names().joinToString("、")}"))
        } }
    }
    fun delete(name: String, emit: (Bundle) -> Unit) {
        if(!open.get()) return
        runCatching { control.execute {
            try { store.delete(name);emit(Events.make(0,0,"deleted","已删除 $name")) }
            catch(e: Exception) { emit(Events.make(0,0,"error",e.message ?: "删除失败")) }
        } }
    }
    override fun close() {
        if(!open.compareAndSet(true,false)) return
        livePool.shutdown()
        // Keep control alive until all live tasks have stopped producing recognition tasks.
        control.execute {
            livePool.awaitDrained();recogPool.shutdown();recogPool.awaitDrained()
            live?.close();recog?.close()
        };control.shutdown()
    }
}
