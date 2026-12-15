package com.faceoslab.app.ipc

import android.content.*
import android.os.*
import com.faceoslab.app.LabConfig
import com.faceoslab.app.ai.*
import com.faceoslab.app.perf.Events
import java.util.concurrent.*
import java.util.concurrent.atomic.*

/** One-way AIDL; deadlines expire UI requests, never release a service-owned stage permit. */
class AiServiceClient(private val context: Context, private val config: LabConfig,
    private val onEvent: (Bundle) -> Unit) : AutoCloseable {
    private val main=Handler(Looper.getMainLooper())
    private val io=Executors.newSingleThreadExecutor { r -> Thread(r,"oslab-ipc") }
    private val pending=ConcurrentHashMap<Long,Bundle>()
    private val closed=AtomicBoolean(false)
    private val statusPending=AtomicBoolean(false)
    private val evaluationPending=AtomicBoolean(false)
    private var bound=false
    @Volatile private var service: IAiService?=null
    private var death: IBinder.DeathRecipient?=null
    @Volatile var requests=0L; private set
    @Volatile var reconnects=0L; private set
    @Volatile var state="未连接";private set
    private val intent=Intent(context,if(config.dual) AiInferenceService::class.java else LocalInferenceService::class.java)
        .setAction("com.faceoslab.app.CONFIG."+config.label()).putExtra("config",config.bundle())
    private fun deliver(b: Bundle) { main.post { if(!closed.get()) onEvent(b) } }
    private val callback=object : IAiCallback.Stub() {
        override fun onEvent(event: Bundle) {
            if(event.getString("event")=="status") statusPending.set(false)
            if(event.getString("event") in setOf("evaluation_done","evaluation_error")) evaluationPending.set(false)
            if((event.getLong("seq")==-1L && event.getString("event")=="live_pass") ||
                event.getString("event") in setOf("recognized","enrollment_progress","live_fail","busy","error","timeout")) pending.remove(event.getLong("seq"))
            event.putLong("callback_ns",Events.now());deliver(event)
        }
    }
    private val connection=object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if(closed.get()) return
            service=IAiService.Stub.asInterface(binder);state="已连接";reconnects++
            val recipient=IBinder.DeathRecipient { main.post { if(service?.asBinder()===binder) disconnected() } };death=recipient
            deliver(Events.make(0,0,"bound"))
            try { binder.linkToDeath(recipient,0) } catch(_: RemoteException) { disconnected() }
        }
        override fun onServiceDisconnected(name: ComponentName) { disconnected() }
        override fun onBindingDied(name: ComponentName) { disconnected();rebind() }
        override fun onNullBinding(name: ComponentName) { state="服务拒绝绑定";rebind() }
    }
    private fun disconnected() {
        if(closed.get()) return
        if(service==null)return
        deliver(Events.make(0,0,"disconnected"))
        service=null;state="服务断开 等待重连";statusPending.set(false)
        if(evaluationPending.getAndSet(false)) deliver(Events.make(0,0,"evaluation_error","评测服务断开，本轮未完成，请重新运行"))
        pending.values.toList().forEach { b ->deliver(Events.make(b.getLong("seq"),b.getLong("epoch"),"error","AI进程已断开")) };pending.clear()
        // Android normally reconnects a live binding; a timed explicit rebind covers binding death.
        main.removeCallbacks(retry);main.postDelayed(retry,1000)
    }
    private val retry=Runnable { if(service==null && !closed.get()) rebind() }
    private fun rebind() {
        if(closed.get()) return
        if(bound) { runCatching { context.unbindService(connection) };bound=false }
        bind()
    }
    fun bind() {
        if(closed.get() || bound) return
        state="连接中";bound=context.bindService(intent,connection,Context.BIND_AUTO_CREATE)
        if(!bound) { state="绑定失败";main.postDelayed(retry,1000) }
    }
    @Synchronized fun submit(req: Bundle): Boolean {
        if(closed.get() || pending.size>=config.capacity) return false
        val seq=req.getLong("seq");pending[seq]=req;requests++
        return try {
            io.execute {
                try {
                    val s=service ?: throw IllegalStateException("AI服务未连接")
                    req.putLong("sent_ns",Events.now());deliver(Events.make(seq,req.getLong("epoch"),"ipc_send").apply { putLong("sent_ns",req.getLong("sent_ns")) })
                    s.submit(req,callback)
                } catch(e: Exception) { pending.remove(seq);deliver(Events.make(seq,req.getLong("epoch"),"error",e.message ?: "IPC错误")) }
            }
            main.postDelayed({ val old=pending.remove(seq);if(old!=null) deliver(Events.make(seq,req.getLong("epoch"),"timeout","请求超时 丢弃迟到结果")) },1600)
            true
        } catch(_: RejectedExecutionException) { pending.remove(seq);false }
    }
    fun poll() {
        if(closed.get() || !statusPending.compareAndSet(false,true)) return
        try { io.execute { try { service?.status(callback) ?: statusPending.set(false) } catch(_: Exception) { statusPending.set(false) } } }
        catch(_: RejectedExecutionException) { statusPending.set(false) }
    }
    fun delete(name: String) { if(!closed.get()) io.execute { runCatching { service?.deleteTemplate(name,callback) } } }
    fun importSample(id: String,attempts: Int=40) {
        if(closed.get()) return
        if(service==null && attempts>0) {
            main.postDelayed({ importSample(id,attempts-1) },250)
            return
        }
        io.execute {
            try { (service ?: error("AI 服务连接中，请稍后重试")).importSample(id,callback) }
            catch(e: Exception) { deliver(Events.make(0,0,"sample_error",e.message ?: "导入失败")) }
        }
    }
    fun evaluate(json: String,attempts: Int=40) {
        if(closed.get())return
        if(service==null && attempts>0) { main.postDelayed({ evaluate(json,attempts-1) },250);return }
        evaluationPending.set(true)
        io.execute {
            try { (service ?: error("评测服务未连接")).evaluate(json,callback) }
            catch(e: Exception) {evaluationPending.set(false);deliver(Events.make(0,0,"evaluation_error",e.message ?: "评测连接失败"))}
        }
        main.postDelayed({ if(evaluationPending.getAndSet(false)) {
            cancelEvaluation();deliver(Events.make(0,0,"evaluation_error","单轮评测超过 5 分钟，已请求取消，请减少图片数量"))
        } },300_000)
    }
    fun cancelEvaluation() { if(!closed.get()) io.execute {runCatching {service?.cancelEvaluation()}} }
    fun crash() { if(!closed.get() && config.dual) io.execute { runCatching { service?.crashForTest() } } }
    override fun close() {
        if(!closed.compareAndSet(false,true)) return
        main.removeCallbacksAndMessages(null)
        death?.let { d -> runCatching { service?.asBinder()?.unlinkToDeath(d,0) } }
        if(bound) runCatching { context.unbindService(connection) }
        context.stopService(intent);bound=false;service=null;pending.clear();io.shutdown()
    }
}
