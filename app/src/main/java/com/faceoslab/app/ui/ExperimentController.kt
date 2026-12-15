package com.faceoslab.app.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import com.faceoslab.app.LabConfig
import com.faceoslab.app.R
import com.faceoslab.app.experiment.CameraTrial
import com.faceoslab.app.experiment.Course
import com.faceoslab.app.experiment.DatasetFiles
import com.faceoslab.app.experiment.ExperimentStore
import com.faceoslab.app.ipc.AiServiceClient
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** Existing batch lifecycle with a workbench entry and a dedicated comparison view. */
class ExperimentController(private val activity: ComponentActivity,private val navigate: (String)->Unit,
    private val pauseCapture: ()->Unit,private val currentConfig: ()->LabConfig,private val trace:(JSONObject)->Unit) {
    private val main=Handler(Looper.getMainLooper())
    private val disk=Executors.newSingleThreadExecutor()
    private val store=ExperimentStore(activity)
    private val ui=ExperimentWorkbenchView(activity)
    private val coursePrefs=activity.getSharedPreferences("camera_course",0)
    private var trial:CameraTrial?=null
    private var selected:Course?=null
    private var permissionAction:(()->Unit)?=null
    private val cameraPermission=activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action=permissionAction;permissionAction=null
        if(granted && !closed && ui.screen=="trial" && activity.findViewById<View>(R.id.experimentsPage).isShown)
            action?.invoke()
        else if(!granted)message("未开启相机权限，无法开始前摄实验。")
    }
    private fun groupFor(c:Course)=coursePrefs.getString(c.name,null)?.let {JSONObject(it)}
    private fun courses() {
        ui.courseList(Course.values().mapNotNull {c->groupFor(c)?.let {c to it}}.toMap(),::details) {
            activity.startActivity(Intent(activity,com.faceoslab.app.report.ReportActivity::class.java).putExtra("kind","course"))
        }
    }
    private fun details(c:Course) {
        selected=c
        ui.courseDetail(c,groupFor(c),{n,seconds->
            if(activity.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)
                collect(c,n,seconds)
            else {
                permissionAction={collect(c,n,seconds)}
                cameraPermission.launch(android.Manifest.permission.CAMERA)
            }
        },trace)
    }
    private fun collect(c:Course,n:Int,seconds:Int) {
        if(running || closed)return
        pauseCapture();running=true
        val order=c.order(n)
        val runs=org.json.JSONArray()
        val (progress,frameStatus)=ui.courseProgress(c.title) { cancel() }
        fun next(i:Int) {
            if(closed || !running)return
            if(i==order.size) {
                running=false
                val data=JSONObject().put("runs",runs).put("time",System.currentTimeMillis())
                    .put("version",com.faceoslab.app.BuildConfig.VERSION_NAME)
                coursePrefs.edit().putString(c.name,data.toString()).apply()
                trial=null;details(c);return
            }
            val variant=order[i]
            val prefix="第 ${i+1} / ${order.size} 轮   ·   ${c.labels[variant]}\n"
            val cfg=c.config(variant)
            frameStatus.text="等待身份帧"
            val current=CameraTrial(activity,disk,activity.findViewById(R.id.preview),cfg,seconds,
                {progress.text=prefix+it},{frameStatus.text=it},{metrics->
                    progress.text=prefix+"正在保存数据"
                    val completed=trial
                    disk.execute {
                        val result=runCatching {c.result(variant,metrics,metrics.export(activity).name)}
                        main.post {
                            if(!closed && running && trial===completed) result.onSuccess {
                                runs.put(it);next(i+1)
                            }.onFailure {cancel();message("本轮保存失败："+it.message)}
                        }
                    }
                },{reason->cancel();message(reason)})
            trial=current;current.run()
        }
        next(0)
    }
    private var dataset: JSONObject?=null
    private var client: AiServiceClient?=null
    private var pending=listOf<LabConfig>()
    private var running=false
    private var closed=false
    private var group=""
    private var batchIndex=0
    private var totalRounds=0
    private var repeatCount=1
    private var compareMode=true
    private var variable=0
    private var currentRound: LabConfig?=null
    private var saved=listOf<JSONObject>()
    private val datasetFile=File(activity.filesDir,"selected_dataset.json")
    private val picker=activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) {
            pauseCapture()
            runCatching {activity.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
            ui.updateProgress(false,"","正在读取目录结构……")
            disk.execute {
                val parsed=runCatching {DatasetFiles.scan(activity,uri)}
                parsed.onSuccess {data -> runCatching {datasetFile.writeText(data.toString())}}
                main.post {
                    if(closed)return@post
                    parsed.onSuccess {
                        dataset=it;ui.updateDataset(it)
                        ui.updateProgress(false,"","目录已读取。运行前将检查分组与重复图片。")
                    }.onFailure {ui.updateProgress(false,"","数据集读取失败："+it.message)}
                }
            }
        }
    }
    init {
        ui.onCourse={if(!running)courses()}
        ui.onBack={
            when(ui.screen) {
                "home"->navigate("system")
                "trial"->courses()
                "sampling"->cancel()
                else->ui.showHome()
            }
        }
        ui.onPick={if(!running)picker.launch(null) else message("请先取消当前实验")}
        ui.onHelp={help()};ui.onHistory={ui.showHistory(saved)}
        ui.onMode={if(!running) {compareMode=it;updateSetup()}}
        ui.onVariable={chooseVariable()};ui.onConfig={showConfig()}
        ui.onRepeat={if(!running) {repeatCount=it;updateSetup()}}
        ui.onRun={start(configurations())}
        ui.onCancel={cancel("本组已取消，已完成轮次保留；未完成轮次不保存")}
        ui.onExport={export()};ui.onResult={showGroup(it)}
        ui.onPdf={runs -> if(running)message("请等待实验结束或取消后再导出") else com.faceoslab.app.report.ReportActivity.experiments(activity,runs.map {it.optString("id")})}
        ui.onRows={showRows(it)};ui.onRunDetails={showRuns(it)};ui.onCompareDataset={compare(it)}
        activity.onBackPressedDispatcher.addCallback(activity,object: OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if(activity.findViewById<View>(R.id.experimentsPage).visibility==View.VISIBLE && ui.screen!="home")ui.onBack()
                else {isEnabled=false;activity.onBackPressedDispatcher.onBackPressed();isEnabled=true}
            }
        })
        updateSetup()
        disk.execute {
            val selected=runCatching {JSONObject(datasetFile.readText())}.getOrNull()
            main.post {if(!closed) {dataset=selected;ui.updateDataset(selected)}}
        }
        reload()
    }
    private fun message(value: String) {if(!closed)AlertDialog.Builder(activity).setMessage(value).setPositiveButton("知道了",null).show()}
    private fun help() {message("目录示例：\n数据集/\n  张三/enroll/正脸.jpg\n  张三/test/另一次拍摄.jpg\n  李四/enroll/正脸.jpg\n  李四/test/另一次拍摄.jpg\n  _unknown/test/未录入人员.jpg\n\n每人 1–3 张录入照片。测试照片必须独立，不能用同一张照片重命名、重编码或变换后充当独立测试。最多 200 张，系统会限制解码总量。请使用有适当许可的数据。\n\n没有独立测试照片时不会自动生成实验数据。公开样例仅用于导入演示。")}
    private fun configurations(): List<LabConfig> {
        val c=currentConfig();if(!compareMode)return listOf(c)
        return when(variable) {
            1 -> listOf(c.copy(detectThreads=1),c.copy(detectThreads=2))
            2 -> listOf(c.copy(capacity=2),c.copy(capacity=8))
            else -> listOf(c.copy(dual=false),c.copy(dual=true))
        }
    }
    private fun updateSetup() {
        val plan=if(!compareMode) "当前配置 · "+(if(currentConfig().dual) "双进程" else "单进程") else when(variable) {
            1 -> "1 线程 / 2 线程";2 -> "容量 2 / 容量 8";else -> "单进程 / 双进程"
        }
        ui.updateSetup(compareMode,listOf("进程模式","检测线程","在途容量")[variable],plan,repeatCount,running)
    }
    private fun chooseVariable() {
        if(running)return
        AlertDialog.Builder(activity).setTitle("选择对照变量")
            .setSingleChoiceItems(arrayOf("进程模式 · 单进程 / 双进程","检测线程 · 1 / 2","在途容量 · 2 / 8"),variable) {dialog,index ->
                variable=index;dialog.dismiss();updateSetup()
            }.setNegativeButton("取消",null).show()
    }
    private fun showConfig() {
        val configs=configurations()
        message(configs.mapIndexed {i,c ->
            "${if(configs.size==1) "当前方案" else "方案 ${i+1}"}\n${if(c.dual) "双进程" else "单进程"} · 检测 ${c.detectThreads} 线程 · 识别 1 线程\n"+
                "在途容量 ${c.capacity} · 采样间隔 ${c.intervalMs} ms\n身份阈值 %.2f".format(c.matchThreshold)
        }.joinToString("\n\n")+"\n\n离线身份评测不运行活体。通用参数可在系统页的实验配置修改。")
    }
    private fun start(configs: List<LabConfig>) {
        if(running) {message("已有实验运行中");return}
        if(dataset==null) {help();return}
        pauseCapture();group=UUID.randomUUID().toString();batchIndex=0
        pending=configs.flatMap {c -> List(repeatCount) {c} };totalRounds=pending.size;running=true
        updateSetup();next()
    }
    private fun next() {
        client?.close();client=null
        if(pending.isEmpty() || !running) {
            running=false;updateSetup();ui.updateProgress(false,"","实验完成，结果已保存在本机")
            reload(group);return
        }
        val cfg=pending.first();pending=pending.drop(1);batchIndex++;currentRound=cfg
        val req=JSONObject(dataset.toString()).put("main_pid",Process.myPid()).put("group",group).put("run_index",batchIndex)
        ui.updateProgress(true,"第 $batchIndex / $totalRounds 轮 · 准备中",roundDescription(cfg))
        client=AiServiceClient(activity,cfg) {event -> handle(event)}.also {it.bind();it.evaluate(req.toString())}
    }
    private fun roundDescription(cfg: LabConfig)="${if(cfg.dual) "双进程" else "单进程"} · 检测 ${cfg.detectThreads} 线程 · 容量 ${cfg.capacity} · ${cfg.intervalMs} ms 采样"
    private fun handle(event: Bundle) {
        if(!running || closed)return
        when(event.getString("event")) {
            "evaluation_progress" -> {
                val note=event.getString("note").orEmpty();val match=Regex("(\\d+)/(\\d+)").find(note)
                val done=match?.groupValues?.get(1)?.toIntOrNull() ?: 0;val total=match?.groupValues?.get(2)?.toIntOrNull() ?: 0
                val progress=if(total>0) (((batchIndex-1)+done.toDouble()/total)/totalRounds*1000).toInt() else -1
                ui.updateProgress(true,"第 $batchIndex / $totalRounds 轮 · $note",currentRound?.let {roundDescription(it)}.orEmpty(),progress)
            }
            "evaluation_done" -> {reload();next()}
            "evaluation_error" -> cancel("实验未完成："+event.getString("note").orEmpty())
        }
    }
    fun cancel(message: String="进入后台，未完成实验已取消") {
        if(!running)return
        if(trial!=null) {
            trial?.close();trial=null;running=false
            selected?.let {details(it)}
            return
        }
        running=false;pending=emptyList();client?.cancelEvaluation();client?.close();client=null
        updateSetup();ui.updateProgress(false,"",message);reload()
    }
    fun isRunning()=running
    fun resume() {updateSetup();reload()}
    private fun reload(openGroup: String?=null) {
        if(closed)return
        disk.execute {
            val all=store.all()
            main.post {if(!closed) {
                saved=all;ui.updateRecent(saved)
                if(openGroup!=null && activity.findViewById<View>(R.id.experimentsPage).visibility==View.VISIBLE)
                    saved.firstOrNull {it.optString("group")==openGroup}?.let {showGroup(it)}
                else if(ui.screen=="history")ui.showHistory(saved)
            }}
        }
    }
    private fun compatible(a: JSONObject,b: JSONObject)=a.optString("dataset_hash").isNotBlank() &&
        a.optString("dataset_hash")==b.optString("dataset_hash") && a.optDouble("threshold")==b.optDouble("threshold") &&
        a.optString("protocol")==b.optString("protocol")
    private fun showGroup(reference: JSONObject) {
        val groupId=reference.optString("group")
        val runs=saved.filter {compatible(it,reference) &&
            (if(groupId.isNotBlank()) it.optString("group")==groupId else it.optString("id")==reference.optString("id"))}
        ui.showResults((if(runs.isEmpty())listOf(reference) else runs).sortedBy {it.optInt("run_index")},reference)
    }
    private fun compare(reference: JSONObject) {
        val same=saved.filter {compatible(it,reference)}
        val choices=same.groupBy {it.optString("config")}.filterKeys {it!=reference.optString("config")}.entries.toList()
        if(choices.isEmpty()) {message("这个数据集还没有其他配置的结果。使用相同图片、分组、阈值与协议运行后可比较。");return}
        AlertDialog.Builder(activity).setTitle("选择要比较的配置")
            .setItems(choices.map {it.key+" · ${it.value.size} 轮"}.toTypedArray()) {_,i ->
                ui.showResults(same.filter {it.optString("config") in setOf(reference.optString("config"),choices[i].key)},reference)
            }.setNegativeButton("取消",null).show()
    }
    private fun showRuns(runs: List<JSONObject>) {
        AlertDialog.Builder(activity).setTitle("各轮实验")
            .setItems(runs.map {"第 ${it.optInt("run_index",1)} 轮 · ${it.optString("mode")} · 检测 ${it.optInt("detection_threads")} · 容量 ${it.optInt("capacity")}"}.toTypedArray()) {_,i ->
                val r=runs[i]
                message("${r.optString("config")}\n主进程 PID ${r.optInt("main_pid")} / 执行 PID ${r.optInt("pid")}\n"+
                    "测试 ${r.optInt("input")} · 完成 ${r.optInt("completed")} · 丢弃 ${r.optInt("dropped")} · 异常 ${r.optInt("errors")}\n"+
                    "平均 ${number(r,"mean_ms")} ms · P95 ${number(r,"p95_ms")} ms\n排队 ${number(r,"queue_mean_ms")} ms · 吞吐 ${number(r,"throughput")} 张/秒\n"+
                    "模型加载 ${number(r,"load_ms")} ms（不计测试时段）\n\n协议：${r.optString("protocol")}")
            }.setPositiveButton("关闭",null).show()
    }
    private fun number(r: JSONObject,key: String,digits: Int=1)=if(!r.has(key) || r.isNull(key)) "—" else ("%."+digits+"f").format(r.optDouble(key))
    private fun showRows(runs: List<JSONObject>) {
        if(runs.size>1)AlertDialog.Builder(activity).setTitle("选择实验轮次")
            .setItems(runs.map {"第 ${it.optInt("run_index",1)} 轮 · ${it.optString("mode")} · 容量 ${it.optInt("capacity")}"}.toTypedArray()) {_,i -> rows(runs[i])}
            .setNegativeButton("取消",null).show()
        else runs.firstOrNull()?.let {rows(it)}
    }
    private fun rows(r: JSONObject) {
        val array=r.optJSONArray("rows") ?: return
        val items=(0 until array.length()).map {array.getJSONObject(it)}
        AlertDialog.Builder(activity).setTitle("逐图结果")
            .setItems(items.map {it.optString("file")+" · "+it.optString("status")}.toTypedArray()) {_,i ->
                val v=items[i]
                message("文件：${v.optString("file")}\n预期：${v.optString("expected")}\n预测：${v.optString("predicted")}\n分数：${number(v,"score",3)}\n耗时：${number(v,"elapsed_ms")} ms\n状态：${v.optString("status")}")
            }.setPositiveButton("关闭",null).show()
    }
    private fun export() {
        if(closed)return
        disk.execute {val result=runCatching {store.export()};main.post {if(!closed)result.onSuccess {message("已导出："+it.absolutePath)}.onFailure {message("导出失败："+it.message)}}}
    }
    fun close() {cancel();closed=true;disk.shutdown()}
}
