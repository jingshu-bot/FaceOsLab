package com.faceoslab.app.ui

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.*
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.*
import com.faceoslab.app.*
import com.faceoslab.app.camera.*
import com.faceoslab.app.ipc.AiServiceClient
import com.faceoslab.app.perf.*
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/** Main-thread UI; model work is delegated to three independent named executors. */
class MainActivity : ComponentActivity() {
    private lateinit var config: LabConfig
    private lateinit var metrics: MetricsRecorder
    private lateinit var result: TextView
    private lateinit var status: TextView
    private lateinit var preview: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var glassUi: GlassUiController
    private var frames: FrameProducer?=null
    private var camera: CameraController?=null
    private var client: AiServiceClient?=null
    private val main=Handler(Looper.getMainLooper())
    private val disk=Executors.newSingleThreadExecutor { r->Thread(r,"oslab-export") }
    private val enrollName=AtomicReference("")
    private val verification=VerificationSession()
    private var active=false
    @Volatile private var recognitionRequested=false
    @Volatile private var epoch=0L
    private var lastFrame=0L
    private var lastNoFace=0L
    private var lastDecision=0L
    private var serviceStatus="等待服务状态"
    private var liveText=""
    private var identity=""
    private val liveHistory=ArrayDeque<Boolean>()
    private var lastLiveNs=0L
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) {
            if(active && recognitionRequested) preview.post { startPipeline() }
        } else {
            recognitionRequested=false;updateRecognitionControls()
            result.text="相机权限未授予 请点击开始核验 或在系统设置中开启"
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);setContentView(R.layout.activity_main)
        val root=findViewById<View>(R.id.root);val padding=(12*resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v,insets ->
            val sys=insets.getInsets(WindowInsetsCompat.Type.systemBars());v.setPadding(padding+sys.left,padding+sys.top,padding+sys.right,padding+sys.bottom);insets
        }
        recognitionRequested=savedInstanceState?.getBoolean("recognition_requested") ?: false
        savedInstanceState?.getString("verified_name")?.let { name ->
            verification.restore(VerificationSession.Completed(name,
                savedInstanceState.getFloatArray("verified_embedding"),
                savedInstanceState.getString("verified_message").orEmpty()))
        }
        config=readConfig();metrics=SessionRecorder.get(config)
        result=findViewById(R.id.result);status=findViewById(R.id.status)
        preview=findViewById(R.id.preview);overlay=findViewById(R.id.overlay)
        preview.scaleType=PreviewView.ScaleType.FIT_CENTER
        preview.implementationMode=PreviewView.ImplementationMode.COMPATIBLE
        findViewById<Button>(R.id.permission).setOnClickListener { startRecognition() }
        findViewById<Button>(R.id.stop_recognition).setOnClickListener { stopRecognition() }
        findViewById<Button>(R.id.enroll).setOnClickListener { inputName("注册身份", "注册将保存本地人脸特征 不保存照片 请确认已征得本人同意") { name->
            glassUi.showPage("verify");enrollName.set(name);startRecognition()
            result.text="等待下一张单人活体画面注册 $name 如失败请重新点击注册"
        } }
        findViewById<Button>(R.id.delete).setOnClickListener { inputName("删除模板", "输入完整姓名 删除后下次识别将重新查询模板库") { client?.delete(it) } }
        findViewById<Button>(R.id.toggle).setOnClickListener { glassUi.showPage("system") }
        findViewById<Button>(R.id.settings).setOnClickListener { settings() }
        findViewById<Button>(R.id.export).setOnClickListener { export() }
        findViewById<Button>(R.id.crash).setOnClickListener { if(config.dual) client?.crash() else result.text="请切换双进程后执行故障实验" }
        glassUi=GlassUiController(this, { metrics.snapshot() }, {
            serviceStatus.substringAfter("模板=","").split("、").map { it.trim() }.filter { it.isNotBlank() }
        }, savedInstanceState?.getString("ui_page") ?: "home")
        updateRecognitionControls()
    }
    override fun onStart() {
        super.onStart();active=true
        ensureClient()
        if(recognitionRequested) startRecognition(resetSession=false)
        else result.text="已停止核验，点击开始核验继续"
        main.post(tick)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        if(::glassUi.isInitialized) outState.putString("ui_page",glassUi.currentPage)
        outState.putBoolean("recognition_requested",recognitionRequested)
        verification.snapshot()?.let {
            outState.putString("verified_name",it.name)
            outState.putFloatArray("verified_embedding",it.embedding)
            outState.putString("verified_message",it.message)
        }
        super.onSaveInstanceState(outState)
    }
    override fun onStop() { active=false;stopPipeline();main.removeCallbacks(tick);super.onStop() }
    override fun onDestroy() { disk.shutdown();super.onDestroy() }
    private fun startRecognition(resetSession: Boolean=true) {
        if(resetSession) {
            val pendingName=enrollName.getAndSet("")
            stopPipeline()
            enrollName.set(pendingName)
            verification.rearm()
        }
        recognitionRequested=true;updateRecognitionControls()
        if(!active) return
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) {
            result.text=verification.snapshot()?.message ?: "正在启动核验，请正对摄像头"
            preview.post { startPipeline() }
        } else permission.launch(Manifest.permission.CAMERA)
    }
    private fun stopRecognition() {
        recognitionRequested=false;verification.rearm();stopPipeline();ensureClient()
        identity="";liveText="";liveHistory.clear();lastLiveNs=0
        updateRecognitionControls()
        result.text="已停止核验，点击开始核验继续"
    }
    private fun updateRecognitionControls() {
        findViewById<Button>(R.id.permission).apply {
            val completed=verification.snapshot()!=null
            isEnabled=!recognitionRequested || completed
            text=if(completed && recognitionRequested) "再次核验" else if(recognitionRequested) "核验中" else "开始核验"
        }
        findViewById<Button>(R.id.stop_recognition).isEnabled=recognitionRequested
        findViewById<View>(R.id.recognition_paused).visibility=if(recognitionRequested) View.GONE else View.VISIBLE
    }
    private fun ensureClient() {
        if(client!=null) return
        client=AiServiceClient(this,config) { b->
            val event=b.getString("event")
            // Template and system status remain available while camera capture is stopped.
            if(event=="status" || event=="deleted" ||
                (recognitionRequested && epoch!=0L && b.getLong("epoch")==epoch)) handleEvent(b)
        }.also { it.bind() }
    }
    private fun startPipeline() {
        if(!active || !recognitionRequested || frames!=null) return
        epoch=Events.now();val thisEpoch=epoch;lastFrame=0;lastDecision=0;lastNoFace=0;liveHistory.clear();identity="";liveText=""
        ensureClient()
        frames=FrameProducer(this,config,epoch,{ request ->
            if(!recognitionRequested || epoch!=thisEpoch) false
            else if(request.getString("enroll").isNullOrBlank() && !verification.shouldSubmit(Events.now())) true
            else client?.submit(request) ?: false
        },{ f->
            main.post {
                if(!active || epoch!=thisEpoch || f.seq<lastFrame) return@post
                lastFrame=f.seq;overlay.frame=f
                if(f.faces.size!=1) {
                    lastNoFace=f.seq;liveHistory.clear();identity="";liveText=""
                    verification.clearCandidate()
                    if(verification.snapshot()==null)
                        result.text=if(f.faces.isEmpty()) "没有检测到人脸" else "检测到${f.faces.size}张脸 仅单人时执行活体和识别"
                }
            }
        },{ b->if(epoch==thisEpoch) metrics.record(b);if(b.getString("event")=="error") main.post { if(active && epoch==thisEpoch) result.text=b.getString("note") } },
            { if(epoch==thisEpoch) enrollName.getAndSet("") else "" },
            { if(epoch==thisEpoch) enrollName.compareAndSet("",it) })
        camera=CameraController(this,this,preview,frames!!) {
            if(active && recognitionRequested && epoch==thisEpoch) result.text=it
        }.also { it.start() }
    }
    private fun stopPipeline() {
        epoch=0;camera?.close();camera=null;frames?.close();frames=null
        client?.close();client=null
        enrollName.set("");overlay.frame=null
    }
    private fun handleEvent(b: Bundle) {
        val event=b.getString("event")
        if(event=="status") { serviceStatus=b.getString("note").orEmpty();return }
        if(event=="deleted") { identity="";result.text=b.getString("note");return }
        metrics.record(Bundle(b).apply { remove("embedding") })
        val seq=b.getLong("seq")
        if(b.getLong("epoch")!=epoch || seq<lastNoFace || seq<lastDecision) return
        val frameNs=b.getLong("frame_ns")
        if(frameNs>0 && Events.now()-frameNs>1500000000L) return
        if((event=="live_pass" || event=="live_fail") && verification.snapshot()==null) {
            if(Events.now()-lastLiveNs>800000000) liveHistory.clear()
            lastLiveNs=Events.now();liveHistory.addLast(event=="live_pass");if(liveHistory.size>3) liveHistory.removeFirst()
            val stable=liveHistory.size>=3 && liveHistory.count { it }>=2
            liveText="活体分数 %.3f 连续帧%s".format(b.getDouble("score"),if(stable) "通过" else "确认中或攻击风险")
            if(event=="live_fail") { identity="";lastDecision=seq }
            result.text="$liveText\n$identity"
        }
        if(event=="recognized") {
            if(seq==lastDecision) return
            lastDecision=seq
            val name=b.getString("note").orEmpty()
            val text="$name 相似度 %.3f".format(b.getDouble("similarity"))
            if(name.startsWith("已注册") || name.startsWith("姓名重复")) {
                lastDecision=seq;result.text=text;display(b);return
            }
            val message="本次核验完成\n$text\n同一人不再重复记录，换人后自动核验"
            if(verification.accept(name,b.getFloatArray("embedding"),message,Events.now(),config.matchThreshold)) {
                lastDecision=seq;identity=text;liveText=""
                recordVerification(b)
                updateRecognitionControls()
                result.text=message
                display(b)
            }
        }
        if(event=="live_fail" && verification.recordFailure()) { recordVerification(b);display(b) }
        if(event in setOf("error","timeout","busy") && verification.snapshot()==null) {
            identity="";result.text="${b.getString("note")}\n注册未成功时请重新点击注册"
        }
    }
    private fun recordVerification(b: Bundle) {
        metrics.record(Bundle(b).apply {
            putString("decision",b.getString("event"))
            putString("event","verification_result")
            remove("embedding")
        })
    }
    private fun display(b: Bundle) {
        // This timestamps TextView assignment, not the physical screen presentation.
        metrics.record(Events.make(b.getLong("seq"),epoch,"display",b.getString("event").orEmpty()).apply {
            putLong("frame_ns",b.getLong("frame_ns"));putDouble("e2e_ms",(Events.now()-b.getLong("frame_ns"))/1e6)
        })
    }
    private val tick=object : Runnable { override fun run() {
        if(!active) return
        client?.poll()
        if(verification.snapshot()==null && identity.isNotBlank() && Events.now()-lastLiveNs>1500000000L) {
            identity="";liveText="";result.text="等待新的有效人脸结果"
        }
        status.text="采集 ${if(!recognitionRequested) "已停止" else if(verification.snapshot()!=null) "本次已完成，低频等待换人" else "核验中"}\n配置 ${config.label()}\n主进程 ${ProcInfo.summary()}\n服务 ${client?.state} 请求=${client?.requests} 连接次数=${client?.reconnects}\n${frames?.snapshot() ?: "相机与检测已停止"}\n$serviceStatus\n${metrics.summary()}\n端到端=回调收到后UI赋值时间 准确呈现时间请用系统Trace\n单进程服务PID应等于主PID 双进程应不同"
        main.postDelayed(this,700)
    } }
    private fun inputName(title: String,message: String,fn: (String)->Unit) {
        val input=EditText(this).apply { hint="姓名 最多32字";setSingleLine(true) }
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setView(input)
            .setPositiveButton("确认") { _,_-> val name=input.text.toString().trim();if(name.length in 1..32) fn(name) else result.text="请输入1至32字姓名" }
            .setNegativeButton("取消",null).show()
    }
    private fun settings() {
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(32,12,32,12) }
        val dual=CheckBox(this).apply { text="独立AI进程";isChecked=config.dual };box.addView(dual)
        val opt=CheckBox(this).apply { text="加载MiniFAS图优化模型 须先导出";isChecked=config.optimized };box.addView(opt)
        fun field(label: String,value: String): EditText {
            box.addView(TextView(this).apply { text=label })
            return EditText(this).apply { setText(value);setSingleLine(true);box.addView(this) }
        }
        val det=field("检测线程 1 2 4",config.detectThreads.toString())
        val live=field("活体线程 1 2",config.liveThreads.toString())
        val cap=field("每段在途上限 建议2 对照8",config.capacity.toString())
        val interval=field("采样间隔毫秒 默认120",config.intervalMs.toString())
        val mt=field("身份余弦阈值 待校准",config.matchThreshold.toString())
        val lt=field("活体阈值 待校准",config.liveThreshold.toString())
        AlertDialog.Builder(this).setTitle("实验配置 修改后重启流水线").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("应用") { _,_->
                val d=det.text.toString().toIntOrNull();val l=live.text.toString().toIntOrNull()
                val c=cap.text.toString().toIntOrNull();val i=interval.text.toString().toLongOrNull()
                val m=mt.text.toString().toFloatOrNull();val t=lt.text.toString().toFloatOrNull()
                if(d !in listOf(1,2,4) || l !in listOf(1,2) || c !in 1..8 || i==null || i !in 0..1000 || m==null || !m.isFinite() || m !in -1f..1f || t==null || !t.isFinite() || t !in 0f..1f) {
                    result.text="配置无效 请检查范围";return@setPositiveButton
                }
                val newConfig=LabConfig(dual.isChecked,d!!,l!!,c!!,i,m,t,opt.isChecked)
                val next={
                    stopPipeline();verification.rearm();updateRecognitionControls();config=newConfig
                    getPreferences(0).edit().putBoolean("dual",config.dual).putInt("det",config.detectThreads)
                        .putInt("live",config.liveThreads).putInt("cap",config.capacity).putLong("interval",config.intervalMs)
                        .putFloat("mt",config.matchThreshold).putFloat("lt",config.liveThreshold).putBoolean("opt",config.optimized).apply()
                    metrics=SessionRecorder.reset(config)
                    if(active) ensureClient()
                    preview.postDelayed({ startPipeline() },600)
                }
                // Export previous configuration before clearing its in-memory sample ring.
                disk.execute { val saved=runCatching { metrics.export(this) };main.post {
                    if(saved.isSuccess) next() else result.text="旧数据导出失败 请先重试导出CSV"
                } }
            }.setNegativeButton("取消",null).show()
    }
    private fun readConfig(): LabConfig {
        val p=getPreferences(0)
        // Apply the requested 0.7 setting once on upgrade; preserve subsequent manual edits.
        if(p.getInt("live_threshold_revision",0)<1) {
            p.edit().putFloat("lt",LabConfig.DEFAULT_LIVE_THRESHOLD)
                .putInt("live_threshold_revision",1).apply()
        }
        return LabConfig(p.getBoolean("dual",true),p.getInt("det",1),p.getInt("live",1),
            p.getInt("cap",2),p.getLong("interval",120),p.getFloat("mt",.6f),
            p.getFloat("lt",LabConfig.DEFAULT_LIVE_THRESHOLD),p.getBoolean("opt",false))
    }
    private fun export() { val current=metrics;disk.execute { val r=runCatching { current.export(this) };main.post { result.text=r.fold({"已导出 ${it.absolutePath}\n使用ADB拉取 详见README"},{"导出失败 ${it.message}"}) } } }
}

/** Retain recorded samples through Activity recreation, while each new camera session gets a fresh epoch. */
private object SessionRecorder {
    private var current: MetricsRecorder?=null
    private var label=""
    fun get(config: LabConfig): MetricsRecorder = if(current==null || label!=config.label()) reset(config) else current!!
    fun reset(config: LabConfig): MetricsRecorder { label=config.label();return MetricsRecorder(config).also { current=it } }
}
