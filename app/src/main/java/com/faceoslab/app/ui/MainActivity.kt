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
import com.faceoslab.app.data.VerificationHistory
import com.faceoslab.app.equipment.*
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import com.faceoslab.app.ai.QualityRules
import org.json.JSONArray
import org.json.JSONObject

/** Main-thread UI; model work is delegated to three independent named executors. */
class MainActivity : ComponentActivity() {
    private lateinit var config: LabConfig
    private lateinit var metrics: MetricsRecorder
    private lateinit var result: TextView
    private lateinit var status: TextView
    private lateinit var preview: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var registration:EnrollmentView
    private lateinit var glassUi: GlassUiController
    private lateinit var meter:ResourceMeter
    private lateinit var recovery:RecoveryPanel
    private lateinit var taskUi: TaskMonitorController
    private lateinit var experiments: ExperimentController
    private lateinit var history: VerificationHistory
    private lateinit var equipment: EquipmentController
    private var booking: DeviceCheck? = null
    private var finalizing: DeviceCheck? = null
    private var previousMode: VerificationSession.Mode? = null
    private var captureReturn="verify"
    @Volatile private var historyRows: List<Bundle> = emptyList()
    private var frames: FrameProducer?=null
    private var camera: CameraController?=null
    private var client: AiServiceClient?=null
    private val main=Handler(Looper.getMainLooper())
    private val disk=Executors.newSingleThreadExecutor { r->Thread(r,"oslab-export") }
    private val enrollName=AtomicReference("")
    private val verification=VerificationSession()
    private val confirmation=FrameConfirmation()
    @Volatile private var enrollmentStep=0
    private var lastQuality: QualityRules.Report?=null
    private var liveObservations=0
    private var lastLiveScore: Double?=null
    @Volatile private var enrollmentLabel: String?=null
    private var enrollmentStartedNs=0L
    private var cancelEnrollmentDialog:AlertDialog?=null
    private var roundId=0L
    private var uiTitle="准备核验"
    private var uiMessage="点击开始核验，仅支持单人"
    private var uiStep=0
    private var active=false
    @Volatile private var recognitionRequested=false
    @Volatile private var epoch=0L
    private var lastFrame=0L
    private var lastNoFace=0L
    private var lastDecision=0L
    private var serviceStatus="等待服务状态"
    private var lastStatusRefreshNs=0L
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) {
            if(active && recognitionRequested) launchPreview()
        } else {
            enrollmentLabel?.let {
                endEnrollment("相机权限未开启","请重新授权，或在系统设置中允许使用相机")
                return@registerForActivityResult
            }
            recognitionRequested=false;enrollmentLabel=null;verification.cancel()
            val wasBooking=booking
            booking=null
            restoreStandaloneMode()
            updateRecognitionControls()
            present("相机权限未开启","点击开始核验重新授权，或在系统设置中开启")
            if(wasBooking!=null) {
                equipment.interrupted(wasBooking,"相机权限未开启，请授权后重试")
            } else if(captureReturn=="people") {
                glassUi.showPage("people")
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);setContentView(R.layout.activity_main)
        val root=findViewById<View>(R.id.root);val padding=(12*resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v,insets ->
            val sys=insets.getInsets(WindowInsetsCompat.Type.systemBars());v.setPadding(padding+sys.left,padding+sys.top,padding+sys.right,padding+sys.bottom);insets
        }
        recognitionRequested=savedInstanceState?.getBoolean("recognition_requested") ?: false
        captureReturn=savedInstanceState?.getString("capture_return") ?: "verify"
        verification.selectMode(runCatching {
            VerificationSession.Mode.valueOf(savedInstanceState?.getString("verification_mode").orEmpty())
        }.getOrDefault(VerificationSession.Mode.SINGLE))
        savedInstanceState?.getString("verified_name")?.let { name ->
            verification.restore(VerificationSession.Completed(name,
                savedInstanceState.getFloatArray("verified_embedding"),
                savedInstanceState.getString("verified_message").orEmpty(),
                runCatching { VerificationSession.Outcome.valueOf(savedInstanceState.getString("verified_outcome").orEmpty()) }
                    .getOrDefault(VerificationSession.Outcome.PASSED)))
        }
        uiTitle=savedInstanceState?.getString("ui_title") ?: uiTitle
        uiMessage=savedInstanceState?.getString("ui_message") ?: uiMessage
        uiStep=savedInstanceState?.getInt("ui_step") ?: 0
        if(savedInstanceState?.getBoolean("enrollment_active")==true) {
            recognitionRequested=false;verification.cancel()
            uiTitle="录入已中断";uiMessage="页面重建后请在人员管理重新录入";uiStep=0
        }
        config=readConfig();metrics=SessionRecorder.get(config)
        result=findViewById(R.id.result);status=findViewById(R.id.status)
        preview=findViewById(R.id.preview);overlay=findViewById(R.id.overlay)
        preview.scaleType=PreviewView.ScaleType.FIT_CENTER
        preview.implementationMode=PreviewView.ImplementationMode.COMPATIBLE
        findViewById<Button>(R.id.permission).setOnClickListener {
            if(finalizing==null) {
                if(booking==null && enrollmentLabel==null)captureReturn="verify"
                startRecognition()
            }
        }
        findViewById<Button>(R.id.stop_recognition).setOnClickListener { stopRecognition() }
        findViewById<Button>(R.id.verification_mode).setOnClickListener { chooseVerificationMode() }
        findViewById<Button>(R.id.enroll).setOnClickListener {
            stopRecognition("核验已暂停，人员录入将单独开始")
            registration.form()
        }
        findViewById<Button>(R.id.delete).setOnClickListener {
            stopRecognition("核验已暂停")
            inputName("删除模板","输入完整姓名") { client?.delete(it) }
        }
        findViewById<Button>(R.id.toggle).setOnClickListener { glassUi.showPage("system") }
        findViewById<Button>(R.id.settings).setOnClickListener { whenIdle { settings() } }
        findViewById<Button>(R.id.export).setOnClickListener { export() }
        meter=ResourceMeter(window,disk)
        recovery=RecoveryPanel(findViewById(R.id.recovery)) {metrics.record(it)}
        findViewById<Button>(R.id.show_events).setOnClickListener {
            val panel=findViewById<View>(R.id.statusPanel)
            panel.isVisible=!panel.isVisible
            (it as Button).text=if(panel.isVisible)"收起进程与线程明细" else "展开进程与线程明细"
        }
        findViewById<Button>(R.id.crash).isEnabled=BuildConfig.DEBUG
        findViewById<Button>(R.id.crash).setOnClickListener {
            whenIdle {
                AlertDialog.Builder(this).setTitle("AI 服务故障实验")
                    .setMessage("将中断独立 AI 服务并自动重连，再用固定输入测试活体模型能否运行。不会生成核验记录。")
                    .setPositiveButton("执行实验"){_,_->
                        if(config.dual)recovery.start(client) else Toast.makeText(this,"请切换双进程后执行故障实验",Toast.LENGTH_LONG).show()
                    }.setNegativeButton("取消",null).show()
            }
        }
        history=VerificationHistory(this)
        equipment=EquipmentController(this,disk,savedInstanceState,
            { glassUi.showPage(it) },::startEquipmentCheck,
            {glassUi.showPage("people");registration.form()},
            {glassUi.showPage("records");glassUi.selectRecords("applications")},::showRecordDetail) { record,id ->
                history.linkApplication(record,id)
                historyRows=history.snapshot()
            }
        findViewById<Button>(R.id.equipment_open).setOnClickListener {
            if(recognitionRequested) stopRecognition()
            glassUi.showPage("equipment")
        }
        glassUi=GlassUiController(this, { historyRows }, {
            serviceStatus.substringAfter("模板=","").split("、").map { it.trim() }.filter { it.isNotBlank() }
        }, savedInstanceState?.getString("ui_page") ?: "equipment", { page ->
            if(page=="equipment" || page=="system") equipment.refresh()
            if(::experiments.isInitialized && experiments.isRunning() && page!="experiments")
                experiments.cancel("已离开实验中心，未完成轮次取消")
            if(active && page in setOf("system","people") && client==null)ensureClient()
            if(page=="people" && recognitionRequested)
                stopRecognition("核验已暂停，返回核验页后可重新开始")
            if(page=="records" && ::glassUi.isInitialized)
                glassUi.selectRecords(glassUi.recordsCategory)
        }, { sampleId ->
            stopRecognition("采集已暂停，正在导入公开样例")
            client?.importSample(sampleId)
        }, { exportHistory() }, { showRecordDetail(it) }, { filter,query -> com.faceoslab.app.report.ReportActivity.history(this,filter,query) },
            ::navigateTo,::goBack,{category,query->equipment.records(category,query)},::showPerson)
        glassUi.selectRecords(savedInstanceState?.getString("records_category") ?: "checks")
        glassUi.restore(savedInstanceState)
        registration=EnrollmentView(this,disk,::goBack,::beginEnrollment) {
            captureReturn="verify"
            glassUi.showPage("verify")
            startRecognition()
        }
        registration.restore(savedInstanceState)
        taskUi=TaskMonitorController(this,{
            if(it=="tasks" && glassUi.currentPage=="task_detail")glassUi.showPage(glassUi.parentOfDetail())
            else navigateTo(it)
        },{
            captureReturn="verify";startRecognition()
        },{ stopRecognition() })
        experiments=ExperimentController(this,{glassUi.showPage(it)},{
            stopRecognition("采集已停止，准备离线评测");stopPipeline()
        },{config}) {encoded->
            taskUi.showArchived(TaskArchive.decode(encoded))
            glassUi.showPage("task_detail")
        }
        findViewById<Button>(R.id.experiment_open).setOnClickListener {
            whenIdle { stopRecognition("采集已停止，进入实验中心");glassUi.showPage("experiments");experiments.resume() }
        }
        findViewById<Button>(R.id.task_monitor_open).setOnClickListener {
            navigateTo("tasks");refreshTaskMonitor()
        }
        findViewById<Button>(R.id.resource_open).setOnClickListener { whenIdle { equipment.monitor() } }
        findViewById<Button>(R.id.queue_demo).setOnClickListener { whenIdle { QueueDemo(this).show() } }
        findViewById<Button>(R.id.dispatch_open).setOnClickListener { whenIdle { equipment.comparison() } }
        disk.execute {
            runCatching { history.snapshot() }.onSuccess { rows ->
                historyRows=rows
                main.post { if(!isDestroyed) glassUi.refreshRecords() }
            }.onFailure { main.post { if(!isDestroyed) storageError("历史记录读取失败",it) } }
        }
        present(uiTitle,uiMessage,uiStep)
        updateRecognitionControls()
        refreshTaskMonitor()
    }
    override fun onStart() {
        super.onStart();active=true
        equipment.refresh()
        ensureClient()
        if(recognitionRequested) startRecognition(resetSession=false)
        else present(uiTitle,uiMessage,uiStep)
        main.post(tick)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        if(::glassUi.isInitialized) outState.putString("ui_page",glassUi.currentPage)
        equipment.save(outState)
        glassUi.save(outState)
        registration.save(outState)
        outState.putString("records_category",glassUi.recordsCategory)
        outState.putString("capture_return",captureReturn)
        if(booking!=null || finalizing!=null) outState.putString("ui_page","equipment")
        outState.putBoolean("recognition_requested",recognitionRequested && booking==null)
        outState.putString("verification_mode",(previousMode ?: verification.mode).name)
        verification.snapshot()?.takeIf {booking==null && finalizing==null}?.let {
            outState.putString("verified_name",it.name)
            outState.putFloatArray("verified_embedding",it.embedding)
            outState.putString("verified_message",it.message)
            outState.putString("verified_outcome",it.outcome.name)
        }
        outState.putBoolean("enrollment_active",enrollmentLabel!=null)
        outState.putString("ui_title",uiTitle);outState.putString("ui_message",uiMessage);outState.putInt("ui_step",uiStep)
        super.onSaveInstanceState(outState)
    }
    override fun onStop() {
        active=false
        equipment.dismissOptions()
        if(booking!=null) {
            val request=booking!!
            stopRecognition("设备核验已中断，请重新发起",false)
            equipment.interrupted(request,"核验已中断，请重新操作")
        }
        if(::experiments.isInitialized)experiments.cancel()
        if(enrollmentLabel!=null) {
            cancelEnrollmentDialog?.dismiss()
            registration.form(enrollmentLabel.orEmpty(),warning="采集已中断，请重新开始")
            enrollmentLabel=null;recognitionRequested=false;verification.cancel()
            present("录入已中断","请在人员管理重新录入，本次不生成核验记录")
            glassUi.showPage("people")
        }
        stopPipeline();main.removeCallbacks(tick);super.onStop()
    }
    override fun onDestroy() {
        if(::experiments.isInitialized) experiments.close()
        if(::equipment.isInitialized) equipment.close()
        disk.execute { history.close() }
        disk.shutdown()
        super.onDestroy()
    }
    private fun startEquipmentCheck(request: DeviceCheck) {
        if(recognitionRequested || finalizing!=null || experiments.isRunning()) {
            Toast.makeText(this,"请先结束当前核验或实验",Toast.LENGTH_LONG).show()
            return
        }
        previousMode=verification.mode
        verification.selectMode(VerificationSession.Mode.SINGLE)
        captureReturn="equipment"
        booking=request
        glassUi.showPage("verify")
        startRecognition()
    }
    private fun restoreStandaloneMode() {
        previousMode?.let { verification.selectMode(it) }
        previousMode=null
    }
    private fun whenIdle(action: ()->Unit) {
        if(booking!=null || finalizing!=null || enrollmentLabel!=null || recognitionRequested ||
            (::experiments.isInitialized && experiments.isRunning())) {
            Toast.makeText(this,"请先结束或取消当前核验、录入或实验，再执行此操作",Toast.LENGTH_LONG).show()
        } else action()
    }
    private fun navigateTo(target: String) {
        if(target==glassUi.currentPage)return
        if(finalizing!=null) {
            Toast.makeText(this,"正在保存本次设备操作，请稍候",Toast.LENGTH_SHORT).show()
            return
        }
        val leaveCapture=booking!=null || enrollmentLabel!=null ||
            (recognitionRequested && target !in setOf("system","tasks","task_detail","verify"))
        if(leaveCapture) {
            AlertDialog.Builder(this).setTitle(if(enrollmentLabel!=null)"中断本次录入？" else "取消本次核验？")
                .setMessage(if(enrollmentLabel!=null)"未完成的三角度采集不会保存。" else "取消不生成失败记录，已有申请会保留。")
                .setPositiveButton("离开"){_,_->
                    stopRecognition(returnToOrigin=false)
                    if(target=="equipment")equipment.overview()
                    glassUi.showPage(target)
                }.setNegativeButton("继续当前操作",null).show()
        } else {
            if(target=="equipment")equipment.overview()
            glassUi.showPage(target)
        }
    }
    private fun goBack() {
        if(registration.showing && enrollmentLabel==null) {
            registration.close()
            glassUi.showPage("people")
            return
        }
        if(finalizing!=null){Toast.makeText(this,"正在保存本次上机结果，请稍候",Toast.LENGTH_SHORT).show();return}
        if(booking!=null || enrollmentLabel!=null) {
            val request=booking
            val destination=if(request!=null)"equipment" else "people"
            val dialog=AlertDialog.Builder(this).setTitle(if(request!=null)"取消本次设备核验？" else "中断本次录入？")
                .setMessage(if(request!=null)"已有申请保留，不生成失败记录。" else "未完成的采集不会保存。")
                .setPositiveButton("确认返回"){_,_->
                    stopRecognition(returnToOrigin=false)
                    if(request!=null)equipment.interrupted(request,"核验已取消，原状态保留")
                    else glassUi.showPage(destination)
                }.setNegativeButton("继续",null).show()
            if(request==null) {
                cancelEnrollmentDialog=dialog
                dialog.setOnDismissListener {cancelEnrollmentDialog=null}
            }
            return
        }
        when(glassUi.currentPage) {
            "equipment" -> if(!equipment.back())finish()
            "task_detail" -> glassUi.showPage(glassUi.parentOfDetail())
            "tasks","experiments" -> navigateTo("system")
            else -> navigateTo("equipment")
        }
    }
    private fun showPerson(name: String) {
        disk.execute {
            val count=runCatching {com.faceoslab.app.data.FaceStore(applicationContext).templates()[name]?.size}
            main.post {
                if(isDestroyed)return@post
                val avatar=ImageView(this).apply {
                    com.faceoslab.app.data.PersonAvatar.load(this@MainActivity,name)?.let {setImageBitmap(it)}
                        ?: setImageResource(R.drawable.fol_color_profile)
                    adjustViewBounds=true;maxHeight=(160*resources.displayMetrics.density).toInt()
                    scaleType=ImageView.ScaleType.FIT_CENTER
                }
                AlertDialog.Builder(this).setTitle(name).setView(avatar)
                    .setMessage("人脸模板："+(count.getOrNull()?.toString() ?: "未读取")+" 份\n头像为录入资料，不是核验抓拍。\n删除后历史保留，未使用的旧申请可能失效。")
                    .setPositiveButton("关闭",null)
                    .setNegativeButton("删除人员"){_,_->
                        AlertDialog.Builder(this).setTitle("删除 "+name+"？")
                            .setMessage("删除本机模板与头像，历史记录保留。")
                            .setPositiveButton("确认删除"){_,_->client?.delete(name)}
                            .setNegativeButton("取消",null).show()
                    }.show()
            }
        }
    }
    private fun storageError(title: String,cause: Throwable) {
        AlertDialog.Builder(this).setTitle(title).setMessage(cause.message ?: "请检查本机存储空间")
            .setPositiveButton("知道了",null).show()
    }
    private fun exportHistory() {
        disk.execute {
            runCatching { history.export(this) }.onSuccess { file -> main.post {
                if(!isDestroyed) AlertDialog.Builder(this).setTitle("核验历史已导出").setMessage(file.absolutePath)
                    .setPositiveButton("知道了",null).show()
            } }.onFailure { main.post { if(!isDestroyed) storageError("历史导出失败",it) } }
        }
    }
    private fun present(title: String,message: String,step: Int=0) {
        uiTitle=title;uiMessage=message;uiStep=step
        result.text=message
        if(::glassUi.isInitialized) glassUi.setVerificationState(title,step)
    }
    private fun startRecognition(resetSession: Boolean=true) {
        if(::experiments.isInitialized && experiments.isRunning()) {
            AlertDialog.Builder(this).setMessage("请先在实验中心取消评测，再开始相机核验").setPositiveButton("知道了",null).show();return
        }
        if(resetSession) {
            confirmation.clear();lastQuality=null;liveObservations=0;lastLiveScore=null
            enrollmentLabel=null;stopPipeline()
            verification.rearm(Events.now());roundId=Events.now()
        } else if(verification.snapshot()==null) {
            confirmation.clear();lastQuality=null;liveObservations=0;lastLiveScore=null
            verification.rearm(Events.now());roundId=Events.now()
        }
        recognitionRequested=true;updateRecognitionControls()
        if(!active) return
        if(verification.snapshot()?.passed==true) showWaiting()
        else present("正在核验","请正对摄像头，本轮最多等待 12 秒")
        requestCapture()
    }
    private fun requestCapture() {
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)
            launchPreview()
        else permission.launch(Manifest.permission.CAMERA)
    }
    private fun launchPreview() {
        val target=registration.camera ?: preview
        target.doOnLayout {
            if(target===(registration.camera ?: preview))startPipeline()
        }
    }
    private fun beginEnrollment(name: String) {
        captureReturn="people"
        stopPipeline();verification.cancel()
        enrollmentLabel=name;enrollmentStep=0;enrollmentStartedNs=Events.now();enrollName.set(name)
        recognitionRequested=true;updateRecognitionControls()
        registration.capture(name)
        present("录入 1/3 · 正脸","正在为 $name 采集正脸。\n"+QualityRules.instruction(0)+"\n三步全部完成后才保存人员")
        requestCapture()
    }
    private fun stopRecognition(message: String="本轮已取消，不生成核验记录。点击开始核验可重新开始",returnToOrigin: Boolean=true) {
        val cancelBooking=booking
        val wasEnrolling=enrollmentLabel!=null
        if(wasEnrolling)registration.close()
        booking=null
        recognitionRequested=false;enrollmentLabel=null;verification.cancel()
        restoreStandaloneMode()
        stopPipeline();if(active) ensureClient()
        updateRecognitionControls();present("核验已停止",message)
        if(returnToOrigin && active) {
            if(cancelBooking!=null)equipment.interrupted(cancelBooking,"核验已取消，原状态保留")
            else if(wasEnrolling)glassUi.showPage("people")
        }
    }
    private fun endEnrollment(title: String,message: String,avatarSaved:Boolean?=null) {
        val value=enrollmentLabel ?: return
        cancelEnrollmentDialog?.dismiss()
        recognitionRequested=false;enrollmentLabel=null;verification.cancel()
        stopPipeline();if(active) ensureClient()
        updateRecognitionControls();present(title,message,2)
        glassUi.refreshPeople()
        glassUi.showPage("people")
        if(avatarSaved!=null)registration.done(value,avatarSaved)
        else registration.form(value,true,message)
    }
    private fun showWaiting(extra: String="") {
        val completed=verification.snapshot() ?: return
        present("上一位已通过 · 等待下一位",
            "上一位：${completed.name}，核验通过\n${if(extra.isBlank()) "同一人不重复记录，发现新人后重新核验" else extra}",2)
    }
    private fun chooseVerificationMode() {
        if(recognitionRequested || booking!=null || finalizing!=null)return
        val labels=arrayOf("单次核验：本轮结束后停止（默认）","连续核验：通过后等待换人，未通过仍停止")
        AlertDialog.Builder(this).setTitle("选择核验模式")
            .setSingleChoiceItems(labels,verification.mode.ordinal) {dialog,which ->
                verification.selectMode(VerificationSession.Mode.entries[which])
                updateRecognitionControls();dialog.dismiss()
            }.setNegativeButton("取消",null).show()
    }
    private fun updateRecognitionControls() {
        val completed=verification.snapshot()
        val continuous=verification.mode==VerificationSession.Mode.CONTINUOUS
        findViewById<Button>(R.id.verification_mode).apply {
            visibility=if(booking!=null || finalizing!=null || enrollmentLabel!=null)View.GONE else View.VISIBLE
            text=if(continuous) "连续核验 ▾" else "单次核验（默认） ▾"
            isEnabled=!recognitionRequested
        }
        findViewById<TextView>(R.id.verification_mode_hint).text=when {
            booking!=null -> booking!!.label
            enrollmentLabel!=null -> "人员录入单独进行，三步全部完成后保存，不生成核验记录。"
            continuous -> "需点击开始；通过后低频等待换人。未通过或超时后停止。"
            else -> "每次点击核验一轮，结果保存后停止。主动停止不生成记录。"
        }
        val request=booking ?: finalizing
        findViewById<TextView>(R.id.verify_title).text=when {
            request!=null -> request.action.title+" · 本人核验"
            enrollmentLabel!=null -> "人员录入"
            else -> "独立身份核验"
        }
        findViewById<TextView>(R.id.verify_context).text=when {
            request!=null -> request.context
            enrollmentLabel!=null -> "录入 "+enrollmentLabel+" · 正脸 → 预览左侧 → 预览右侧\n三步全部完成才保存，不生成核验记录"
            else -> "本次仅确认身份，不分配设备。需要上机请从设备页进入。"
        }
        findViewById<Button>(R.id.permission).apply {
            isEnabled=finalizing==null && (!recognitionRequested || completed!=null)
            text=when {
                finalizing!=null -> "正在保存结果"
                enrollmentLabel!=null -> "录入中"
                completed?.passed==true && recognitionRequested -> "再次核验"
                completed?.passed==true -> "开始下一次核验"
                completed!=null -> "重新核验"
                recognitionRequested -> "核验中"
                else -> "开始本次核验"
            }
        }
        findViewById<Button>(R.id.stop_recognition).isEnabled=recognitionRequested
        findViewById<TextView>(R.id.recognition_paused).apply {
            visibility=if(recognitionRequested) View.GONE else View.VISIBLE
            text=if(completed!=null) "本轮已结束 · 相机已停止" else "相机未采集"
        }
    }
    private fun ensureClient() {
        if(client!=null) return
        client=AiServiceClient(this,config) { b->
            val event=b.getString("event")
            recovery.observe(b,client)
            if(event=="disconnected")serviceStatus="等待重连"
            // Template and system status remain available while camera capture is stopped.
            if(event in setOf("status","deleted","sample_imported","sample_error") ||
                (recognitionRequested && epoch!=0L && b.getLong("epoch")==epoch)) handleEvent(b)
        }.also { it.bind() }
    }
    private fun startPipeline() {
        if(!active || !recognitionRequested || frames!=null) return
        epoch=Events.now();val thisEpoch=epoch;lastFrame=0;lastDecision=0;lastNoFace=0
        metrics.monitor.begin(thisEpoch)
        metrics.begin(thisEpoch,thisEpoch);meter.reset(true)
        ensureClient()
        frames=FrameProducer(this,config,epoch,{ request ->
            if(!recognitionRequested || epoch!=thisEpoch) false
            else if(enrollmentLabel!=null && request.getString("enroll").isNullOrBlank()) {
                metrics.record(Events.make(request.getLong("seq"),thisEpoch,"task_end","录入等待 · 仅检测"));true
            }
            else if(enrollmentLabel==null && !verification.shouldSubmit(Events.now())) {
                metrics.record(Events.make(request.getLong("seq"),thisEpoch,"task_end","低频监测 · 仅检测"));true
            }
            else client?.submit(request) ?: false
        },{ f->
            main.post {
                if(!active || epoch!=thisEpoch || f.seq<lastFrame) return@post
                lastFrame=f.seq
                if(enrollmentLabel!=null) {
                    registration.quality(f.quality)
                    return@post
                }
                overlay.frame=f
                lastQuality=f.quality
                findViewById<TextView>(R.id.quality_checklist).text=f.quality?.let { it.checklist()+"\n"+it.hint } ?: "正在检查采集条件"
                if(f.quality?.accepted==false && verification.snapshot()==null) {
                    lastNoFace=f.seq
                    confirmation.clear()
                    present("请调整采集条件",f.quality.hint)
                }
                if(f.faces.size!=1) {
                    lastNoFace=f.seq
                    verification.clearCandidate()
                    val message=if(f.faces.isEmpty()) "没有检测到人脸，请正对摄像头" else "检测到${f.faces.size}张脸，请其他人员离开核验区域"
                    if(verification.snapshot()?.passed==true) showWaiting(message)
                    else present("等待单人入镜",message)
                }
            }
        },{ b->
            if(epoch==thisEpoch) metrics.record(b)
            if(b.getString("event")=="error") main.post {
                if(active && epoch==thisEpoch && verification.snapshot()==null) {
                    val reason=b.getString("note").orEmpty()
                    if(enrollmentLabel!=null && b.getLong("seq")==0L)endEnrollment("采集暂未就绪",reason)
                    else present("采集暂未就绪",reason)
                }
            }
        },
            { if(epoch==thisEpoch) enrollName.getAndSet("") else "" },
            { if(epoch==thisEpoch && enrollmentLabel!=null) enrollName.compareAndSet("",it) },
            { if(enrollmentLabel!=null) enrollmentStep else -1 })
        camera=CameraController(this,this,registration.camera ?: preview,frames!!) {
            if(active && epoch==thisEpoch && enrollmentLabel!=null)endEnrollment("相机暂未就绪",it)
            else if(active && recognitionRequested && epoch==thisEpoch && verification.snapshot()==null)
                present("相机暂未就绪",it)
        }.also { it.start() }
    }
    private fun stopPipeline() {
        if(epoch!=0L) {metrics.end();metrics.monitor.end(Events.now())}
        meter.reset(false);recovery.reset();serviceStatus="等待服务状态"
        epoch=0;camera?.close();camera=null;frames?.close();frames=null
        client?.close();client=null
        enrollName.set("");overlay.frame=null
    }
    private fun handleEvent(b: Bundle) {
        val event=b.getString("event")
        if(event=="status") {
            serviceStatus=b.getString("note").orEmpty()
            if(recognitionRequested || glassUi.currentPage=="system")meter.sample(b,epoch) {
                if(epoch!=0L && it.getLong("epoch")==epoch)metrics.record(it)
            }
            return
        }
        if(event=="deleted") {
            present("人员模板已更新",b.getString("note").orEmpty())
            glassUi.refreshPeople();equipment.refresh();client?.poll();return
        }
        if(event=="sample_imported" || event=="sample_error") {
            glassUi.refreshPeople()
            AlertDialog.Builder(this).setTitle(if(event=="sample_imported") "公开样例已导入" else "样例导入失败")
                .setMessage(b.getString("note").orEmpty()).setPositiveButton("知道了",null).show()
            client?.poll();return
        }
        if(!recognitionRequested || epoch==0L || b.getLong("epoch")!=epoch) return
        metrics.record(Bundle(b).apply { remove("embedding") })
        val seq=b.getLong("seq")
        if(enrollmentLabel==null && (seq<lastNoFace || seq<lastDecision)) return
        val frameNs=b.getLong("frame_ns")
        if(enrollmentLabel==null && frameNs>0 && Events.now()-frameNs>1_500_000_000L) return
        val enrolling=enrollmentLabel
        if(enrolling!=null) {
            if(Events.now()-enrollmentStartedNs>=60_000_000_000L) {
                endEnrollment("录入超时","60 秒内未完成三步录入，未完成的样本不保存。请重新录入")
                return
            }
            if(event=="enrollment_progress") {
                enrollmentStep=b.getInt("enroll_step");enrollName.set(enrolling)
                registration.advance(enrollmentStep)
                present("录入 ${enrollmentStep+1}/3 · "+(if(enrollmentStep==1) "预览左侧" else "预览右侧"),
                    "已完成 $enrollmentStep/3。\n"+QualityRules.instruction(enrollmentStep));return
            }
            if(event=="recognized" && b.getBoolean("enrollment")) {
                if(b.getBoolean("enrolled"))
                    endEnrollment("人员录入完成","已保存 $enrolling 的人脸模板。"+
                        (if(b.getBoolean("avatar_saved")) "头像已保存。" else "头像未保存，人员列表使用默认图标。")+
                        "\n采集已结束，请点击开始核验进行验证",b.getBoolean("avatar_saved"))
                else endEnrollment("本次未完成录入",b.getString("note").orEmpty())
            } else if(event=="live_fail" || event in setOf("error","timeout","busy")) {
                enrollName.compareAndSet("",enrolling)
                registration.notice(if(event=="live_fail")"活体尚未确认，请调整光线后保持稳定" else "正在重试，请保持稳定")
                present("录入尚未完成","请保持单人正脸；"+b.getString("note").orEmpty().ifBlank { "活体暂未通过，正在重试" })
            }
            return
        }
        if(verification.snapshot()==null) {
            val expired=verification.timeoutOutcome(Events.now())
            if(expired!=null) { finishRound(expired,null);return }
        }
        if(event=="live_fail" && verification.snapshot()==null) {
            liveObservations++;lastLiveScore=b.getDouble("score");confirmation.clear()
            verification.noteLiveFailure()
            present("活体尚未确认","请保持正脸并调整光线，正在继续确认\n本帧未通过不代表整轮已结束",1)
        }
        if(event=="live_pass" && verification.snapshot()==null) {
            liveObservations++;lastLiveScore=b.getDouble("score")
            verification.noteLivePass()
            present("正在确认身份","活体本帧通过，正在匹配已登记人员",1)
        }
        if(event=="recognized" && !b.getBoolean("enrollment")) {
            if(seq==lastDecision) return
            lastDecision=seq
            val name=b.getString("note").orEmpty()
            if(name.isBlank()) return
            val previous=verification.snapshot()
            if(previous!=null) {
                if(previous.passed && verification.observePerson(name,b.getFloatArray("embedding"),Events.now(),config.matchThreshold)) {
                    startRecognition()
                    present("检测到新人员 · 正在核验","已开始新一轮，请保持单人正脸",1)
                }
                return
            }
            verification.noteLivePass() // An identity result can only follow successful live inference.
            val accepted=confirmation.observe(FrameConfirmation.Sample(seq,if(frameNs>0) frameNs else Events.now(),name,
                b.getDouble("similarity"),b.getDouble("score"),b.getFloatArray("embedding")),config.matchThreshold)
            if(!accepted) {
                present("多帧确认 ${confirmation.count}/3","请保持正脸和稳定，正在累计一致的身份结果",1)
                display(b);return
            }
            val evidence=confirmation.snapshot()
            val fused=Bundle(b).apply {
                putDouble("similarity",evidence.map { it.similarity }.average());putDouble("score",evidence.map { it.live }.average())
            }
            finishRound(if(name=="未知身份") VerificationSession.Outcome.UNKNOWN else VerificationSession.Outcome.PASSED,fused)
        }
        if(event in setOf("error","timeout","busy") && verification.snapshot()==null)
            present("正在继续核验",b.getString("note").orEmpty()+"\n本轮超时前将继续尝试",1)
    }
    private fun finishRound(outcome: VerificationSession.Outcome,source: Bundle?) {
        val name=source?.getString("note") ?: "未确认"
        val message=when(outcome) {
            VerificationSession.Outcome.PASSED -> "$name，核验通过"
            VerificationSession.Outcome.UNKNOWN -> "身份未登记或未能确认，本次核验未通过。\n点击重新核验，或到人员管理录入"
            VerificationSession.Outcome.LIVE_FAILED -> "本轮未能确认活体，核验未通过。\n请调整光线、保持正脸后重新核验"
            VerificationSession.Outcome.TIMEOUT -> "12 秒内未完成核验，本次采集已结束。\n请准备好单人正脸后重新核验"
        }
        if(!verification.finish(name,source?.getFloatArray("embedding"),message,outcome,Events.now())) return
        if(source!=null && source.getLong("frame_ns")>0) {
            present("本轮核验结束",message,2)
            display(source)
        }
        val decision=Events.make(source?.getLong("seq") ?: lastFrame,epoch,"verification_result",name).apply {
            putString("decision",outcome.name.lowercase());putBoolean("passed",outcome==VerificationSession.Outcome.PASSED)
            putLong("round_id",roundId);putLong("recorded_at_ms",System.currentTimeMillis())
            putString("record_id",UUID.randomUUID().toString())
            putString("purpose",booking?.action?.purpose ?: "standalone")
            booking?.let {
                if(it.id>0)putLong("booking_id",it.id)
                putString("device",it.station.name)
            }
            putDouble("round_ms",(Events.now()-roundId)/1e6)
            if(source!=null) {
                putDouble("similarity",source.getDouble("similarity"));putDouble("score",source.getDouble("score"))
            }
            val evidence=confirmation.snapshot()
            val selected=evidence.map { it.seq }.toSet()+getLong("seq")
            val tasks=metrics.monitor.snapshot().tasks.filter { it.key.epoch==epoch && it.key.seq in selected }
            putString("details",JSONObject().apply {
                put("version",1);put("identity_threshold",config.matchThreshold.toDouble());put("live_threshold",config.liveThreshold.toDouble())
                put("valid_frames",evidence.size);put("live_observations",liveObservations)
                lastLiveScore?.let { put("last_live_score",it) }
                put("quality_hint",lastQuality?.hint ?: "未取得采集条件数据")
                put("quality_checklist",lastQuality?.checklist() ?: "")
                put("tasks",JSONArray(tasks.map { TaskArchive.encode(it) }))
                put("config",config.label())
                put("verification_mode",verification.mode.name)
            }.toString())
        }
        metrics.record(decision)
        val record=Bundle(decision)
        val request=booking
        booking=null
        finalizing=request
        disk.execute {
            runCatching { history.append(record);history.snapshot() }.onSuccess { rows ->
                historyRows=rows
                val passed=outcome==VerificationSession.Outcome.PASSED
                val recordId=requireNotNull(record.getString("record_id"))
                var owner: String?=null
                val allocation=if(request==null) null else if(!passed)
                    ClaimResult(false,message.substringBefore('\n'),request.entry)
                else runCatching {
                    EquipmentStore(applicationContext).use { store ->
                        when(request.action) {
                            DeviceAction.CLAIM -> store.claim(request.station,request.id,name,recordId)
                            DeviceAction.RETURN,DeviceAction.CANCEL -> {
                                val returned=request.action==DeviceAction.RETURN
                                val entry=store.finish(request.id,returned,name)
                                ClaimResult(true,if(returned)"已归还，设备已释放" else "申请已取消",entry)
                            }
                            DeviceAction.NOW,DeviceAction.APPLY -> {
                                owner=store.roster()[name]
                                check(owner!=null) { "请使用本机录入的本人档案，公开样例仅用于实验" }
                                ClaimResult(true,"身份已确认",null)
                            }
                        }
                    }
                }.getOrElse { ClaimResult(false,it.message ?: "设备操作失败，请重试",request.entry) }
                main.post {
                    if(!isDestroyed) {
                        glassUi.refreshRecords()
                        if(request!=null && allocation!=null) {
                            finalizing=null
                            verification.cancel()
                            restoreStandaloneMode()
                            captureReturn="verify"
                            present("准备核验","点击开始本次核验，进行独立身份确认")
                            updateRecognitionControls()
                            if(active || request.entry!=null) {
                                equipment.checked(request,passed,allocation,recordId,name,owner)
                            } else equipment.interrupted(request,"已离开设备页，请重新核验")
                        }
                    }
                }
            }.onFailure { cause->main.post {
                if(!isDestroyed) {
                    if(request!=null) {
                        finalizing=null;verification.cancel();restoreStandaloneMode()
                        captureReturn="verify";updateRecognitionControls()
                        equipment.interrupted(request,"记录保存失败，未执行设备操作。请重试。")
                    }
                    storageError("本次核验记录未保存",cause)
                }
            } }
        }
        if(request==null && outcome==VerificationSession.Outcome.PASSED && verification.mode==VerificationSession.Mode.CONTINUOUS) showWaiting()
        else {
            recognitionRequested=false;stopPipeline();if(active) ensureClient()
            present(when(outcome) {
                VerificationSession.Outcome.PASSED -> "核验通过 · 本轮已结束"
                VerificationSession.Outcome.TIMEOUT -> "核验超时"
                else -> "核验未通过"
            },message+(if(outcome==VerificationSession.Outcome.PASSED) "\n本次结果已生成，采集已停止。下一次请点击开始下一次核验" else ""),2)
        }
        updateRecognitionControls()
    }
    private fun display(b: Bundle) {
        metrics.record(Events.make(b.getLong("seq"),epoch,"display",b.getString("event").orEmpty()).apply {
            putLong("frame_ns",b.getLong("frame_ns"));putDouble("e2e_ms",(getLong("t_ns")-b.getLong("frame_ns"))/1e6)
        })
    }
    private fun checkRoundDeadline(nowNs: Long=Events.now()) {
        if(!recognitionRequested) return
        if(enrollmentLabel!=null) {
            if(nowNs-enrollmentStartedNs>=60_000_000_000L)
                endEnrollment("录入超时","录入已超时，未完成的样本未保存。请重新开始。")
        } else verification.timeoutOutcome(nowNs)?.let { finishRound(it,null) }
    }
    private val tick=object : Runnable { override fun run() {
        if(!active) return
        checkRoundDeadline();client?.poll()
        equipment.tick()
        val phase=when {
            enrollmentLabel!=null -> "人员录入中"
            !recognitionRequested -> "已停止"
            verification.snapshot()?.passed==true -> "上一位已通过，低频等待下一位"
            else -> "正在核验，剩余 ${verification.remainingSeconds(Events.now())} 秒"
        }
        if(glassUi.currentPage in setOf("system","people") && Events.now()-lastStatusRefreshNs>=1_400_000_000L) {
            lastStatusRefreshNs=Events.now()
            findViewById<TextView>(R.id.performance).text="$phase  ·  ${if(config.dual)"双进程" else "单进程"}\n"+metrics.overview()
            if(!findViewById<View>(R.id.statusPanel).isVisible) {
                findViewById<TextView>(R.id.main_pid).text=android.os.Process.myPid().toString()
                findViewById<TextView>(R.id.ai_pid).text=Regex("pid=(\\d+)").find(serviceStatus)?.groupValues?.get(1) ?: "—"
            }
            if(glassUi.currentPage=="people" || findViewById<View>(R.id.statusPanel).isVisible)
                status.text="采集 $phase\n配置 ${config.label()}\n主进程 ${meter.description}\n服务 ${client?.state} 请求=${client?.requests} 连接次数=${client?.reconnects}\n${frames?.snapshot() ?: "相机与检测已停止"}\n$serviceStatus\n${metrics.summary()}\n端到端=单帧回调后UI赋值；整轮耗时另见 round_ms\n单进程服务PID应等于主PID 双进程应不同"
        }
        refreshTaskMonitor()
        main.postDelayed(this,700)
    } }
    private fun refreshTaskMonitor() {
        if(::taskUi.isInitialized && glassUi.currentPage in setOf("tasks","task_detail"))
            taskUi.refresh(metrics.monitor.snapshot(),config,recognitionRequested,client?.state ?: "未连接",metrics.overview())
    }
    private fun showRecordDetail(id: String) {
        val record=historyRows.firstOrNull { it.getString("record_id")==id }
        if(record==null) {
            disk.execute {
                val loaded=runCatching { history.reportRows(0,Long.MAX_VALUE,"all","",id).single() }
                main.post {
                    if(!isDestroyed)loaded.onSuccess { showLoadedRecord(it) }
                        .onFailure {Toast.makeText(this,"关联核验记录不可用",Toast.LENGTH_LONG).show()}
                }
            }
            return
        }
        showLoadedRecord(record)
    }
    private fun showLoadedRecord(record: Bundle) {
        val details=runCatching { JSONObject(record.getString("details") ?: "{}") }.getOrDefault(JSONObject())
        val text=buildString {
            appendLine("用途："+when(record.getString("purpose")) {
                "equipment" -> "设备上机 · 申请 A-"+record.getLong("booking_id")
                "standalone" -> "独立身份核验"
                else -> "旧记录未保存用途"
            })
            appendLine("结果："+when(record.getString("decision")) {
                "passed" -> "核验通过 · "+record.getString("note")
                "unknown" -> "身份未确认";"live_failed" -> "本轮未能确认活体";else -> "采集超时"
            })
            appendLine("整轮耗时：%.1f ms".format(record.getDouble("round_ms")))
            if(record.containsKey("score")) appendLine("确认帧平均活体分数：%.3f".format(record.getDouble("score")))
            if(record.containsKey("similarity")) appendLine("确认帧平均身份分数：%.3f".format(record.getDouble("similarity")))
            if(details.has("version")) {
                appendLine("一致确认帧：${details.optInt("valid_frames")}/3")
                appendLine("活体观测帧：${details.optInt("live_observations")}")
                if(details.has("last_live_score")) appendLine("最近活体分数：%.3f".format(details.optDouble("last_live_score")))
                appendLine("当时阈值：活体 %.2f / 身份 %.2f".format(details.optDouble("live_threshold"),details.optDouble("identity_threshold")))
                appendLine("最后采集条件："+details.optString("quality_hint"));appendLine(details.optString("quality_checklist"))
            } else appendLine("旧版记录未保存采样详情和任务时间线。")
            appendLine("分数是模型输出，不是身份为真的概率。")
        }
        val tasks=details.optJSONArray("tasks") ?: JSONArray()
        lateinit var dialog: AlertDialog
        val actions=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL}
        actions.addView(Button(this).apply {
            this.text="导出本次核验 PDF";this.id=R.id.record_pdf
            setOnClickListener {com.faceoslab.app.report.ReportActivity.single(this@MainActivity,record.getString("record_id")!!)}
        })
        if(record.containsKey("booking_id"))
            actions.addView(Button(this).apply {
                this.text="查看关联申请"
                setOnClickListener {dialog.dismiss();equipment.open(record.getLong("booking_id"),glassUi.currentPage)}
            })
        dialog=AlertDialog.Builder(this).setTitle("核验详情").setMessage(text)
            .setView(actions)
            .setPositiveButton("关闭",null)
            .setNeutralButton("任务时间线") { _,_ ->
                if(tasks.length()==0) AlertDialog.Builder(this).setMessage("本条记录没有可用的任务时间线").setPositiveButton("知道了",null).show()
                else AlertDialog.Builder(this).setTitle("选择采样帧").setItems((0 until tasks.length()).map {
                    "帧 #${tasks.getJSONObject(it).optLong("seq")}" }.toTypedArray()) { _,i ->
                    taskUi.showArchived(TaskArchive.decode(tasks.getJSONObject(i)))
                }.show()
            }.setNegativeButton("独立核验一次") { _,_ ->
                whenIdle {captureReturn="verify";glassUi.showPage("verify");startRecognition()}
            }.create()
        dialog.show()
    }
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
                    stopPipeline();enrollmentLabel=null;verification.cancel();config=newConfig
                    getPreferences(0).edit().putBoolean("dual",config.dual).putInt("det",config.detectThreads)
                        .putInt("live",config.liveThreads).putInt("cap",config.capacity).putLong("interval",config.intervalMs)
                        .putFloat("mt",config.matchThreshold).putFloat("lt",config.liveThreshold).putBoolean("opt",config.optimized).apply()
                    metrics=SessionRecorder.reset(config)
                    if(active) ensureClient()
                    if(recognitionRequested) startRecognition()
                    else updateRecognitionControls()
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
