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
internal class ExperimentController(private val activity: ComponentActivity,private val panel:SystemPanel,private val navigate: (String)->Unit,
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
    private var resultId:String?=null
    private var restoreId:String?=null
    private var fromHistory=false
    private var fromOffline=false
    private fun enter() {navigate("experiments");fromOffline=false;fromHistory=false}
    private fun cameraGroups()=Course.entries.mapNotNull {c->groupFor(c)?.let {c to it}}.toMap()
    private fun updateOverview() {
        val groups=cameraGroups()
        val pending=Course.entries.filterNot {it.valid(Course.runs(groups[it]))}
        val latest=groups.maxByOrNull {it.value.optLong("time")}
        val batch=saved.maxByOrNull {it.optLong("time")}
        val completed=Course.entries.size-pending.size
        val next=pending.firstOrNull()
        if(latest!=null && latest.value.optLong("time")>=(batch?.optLong("time") ?: 0L)) {
            panel.summary(completed,next,latest.key.title+" · 前摄",latest.value.optLong("time")) {
                enter();details(latest.key)
            }
        } else {
            panel.summary(completed,next,batch?.let {ui.groupTitle(saved,it)},batch?.optLong("time") ?: 0L) {
                if(batch!=null) {enter();showGroup(batch)}
            }
        }
    }
    private fun history() {
        ui.showHistory(saved,cameraGroups()) {
            fromHistory=true;details(it)
        }
    }
    fun save(out:Bundle) {
        out.putInt("lab_variable",variable)
        out.putInt("lab_repeat",repeatCount)
        out.putBoolean("lab_compare",compareMode)
        out.putBoolean("lab_quick",ui.quick)
        out.putString("lab_screen",ui.screen)
        out.putString("lab_result",resultId)
        out.putString("lab_course",selected?.name)
        out.putBoolean("lab_offline",fromOffline)
        out.putBoolean("lab_history",fromHistory)
    }
    fun restore(savedState:Bundle?) {
        variable=savedState?.getInt("lab_variable") ?: 0
        repeatCount=savedState?.getInt("lab_repeat",1) ?: 1
        compareMode=savedState?.getBoolean("lab_compare",true) ?: true
        ui.quick=savedState?.getBoolean("lab_quick",true) ?: true
        updateSetup()
        fromOffline=savedState?.getBoolean("lab_offline")==true
        fromHistory=savedState?.getBoolean("lab_history")==true
        when(savedState?.getString("lab_screen")) {
            "course"->courses()
            "trial","sampling","courseResult"->Course.entries.find {it.name==savedState.getString("lab_course")}?.let {details(it,savedState.getString("lab_screen")!="courseResult")} ?: courses()
            "history"->history()
            "result"->{
                restoreId=savedState.getString("lab_result")
                history()
            }
        }
    }
    private fun courses() {
        ui.courseList(cameraGroups(),::details) {
            activity.startActivity(Intent(activity,com.faceoslab.app.report.ReportActivity::class.java).putExtra("kind","course"))
        }
    }
    private fun details(c:Course,prepare:Boolean=false,preview:JSONObject?=null) {
        selected=c
        ui.courseDetail(c,preview ?: groupFor(c),{n,seconds->
            if(activity.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)
                collect(c,n,seconds)
            else {
                permissionAction={collect(c,n,seconds)}
                cameraPermission.launch(android.Manifest.permission.CAMERA)
            }
        },trace,prepare)
    }
    private fun collect(c:Course,n:Int,seconds:Int) {
        if(running || closed)return
        pauseCapture();running=true
        val order=c.order(n)
        val runs=org.json.JSONArray()
        val progress=ui.courseProgress(c.title,seconds) { cancel() }
        fun next(i:Int) {
            if(closed || !running)return
            if(i==order.size) {
                running=false
                val data=JSONObject().put("runs",runs).put("time",System.currentTimeMillis())
                    .put("version",com.faceoslab.app.BuildConfig.VERSION_NAME)
                val preserve=c.valid(Course.runs(groupFor(c))) && !c.valid(Course.runs(data))
                if(!preserve)coursePrefs.edit().putString(c.name,data.toString()).apply()
                trial=null;details(c,preview=data)
                if(preserve)message("已保留此前的三轮有效结果，本次数据另存为 CSV")
                updateOverview()
                return
            }
            val variant=order[i]
            val cfg=c.config(variant)
            progress.begin(i+1,order.size,c.labels[variant])
            val current=CameraTrial(activity,disk,activity.findViewById(R.id.preview),cfg,seconds,
                progress::update,{progress.hint.text=it},{metrics->
                    progress.hint.text="正在保存数据"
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
        fun launch(id:Int,action:()->Unit) {
            activity.findViewById<View>(id).setOnClickListener {if(!running) {enter();action()}}
        }
        launch(R.id.system_continue) {Course.entries.firstOrNull { !it.valid(Course.runs(groupFor(it))) }?.let(::details) ?: courses()}
        launch(R.id.system_course) {courses()}
        launch(R.id.system_offline) {fromOffline=true;ui.showHome();resume()}
        launch(R.id.system_history) {history();resume()}
        ui.onBack={
            when(ui.screen) {
                "home","course"->navigate("system")
                "trial","courseResult"->if(fromHistory)history() else courses()
                "sampling"->cancel()
                "batch"->ui.onCancel()
                "result"->if(fromHistory)history() else if(fromOffline)ui.showHome() else navigate("system")
                else->if(fromOffline)ui.showHome() else navigate("system")
            }
        }
        ui.onPick={if(!running)picker.launch(null) else message("请先取消当前实验")}
        ui.onHelp={help()};ui.onHistory={if(!running)history()}
        ui.onMode={if(!running) {compareMode=it;updateSetup()}}
        ui.onVariable={chooseVariable()};ui.onConfig={showConfig()}
        ui.onRepeat={if(!running) {repeatCount=it;updateSetup()}}
        ui.onRun={fromOffline=true;fromHistory=false;start(configurations())}
        ui.onCancel={
            val batch=group
            LabSurface(activity).confirm("取消本组评测？","已完成的轮次保留，当前未完成轮次不保存。",
                emptyList(),"取消评测","继续评测") {
                if(running && group==batch)cancel("本组已取消，可在历史实验中查看已完成轮次。")
            }
        }
        ui.onExport={export()};ui.onResult={fromHistory=ui.screen=="history";showGroup(it)}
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
    private fun help()=with(LabSurface(activity)) {
        val p=Panel("图片目录说明")
        with(p.body) {
            note("选择包含所有人员子目录的文件夹。")
            block(paper) {
                pair("数据集 /","根目录")
                for(person in listOf("张三","李四","_unknown")) {
                    note("    └  $person /",purple)
                    if(person!="_unknown")note("            enroll /  正脸.jpg",ink)
                    note("            test /  "+if(person=="_unknown")"未录入人员.jpg" else "另一次拍摄.jpg",ink)
                }
            }
            note("每人 1–3 张录入照，测试照需独立拍摄。请勿重复、改名或变换同一张照片。")
            note("总计最多 200 张，解码总量有限。请使用已获授权的图片。")
        }
        p.foot.addView(action("选择文件夹",true){p.close();ui.onPick()})
        p.show()
        Unit
    }
    private fun configurations(): List<LabConfig> {
        val c=currentConfig();if(!compareMode)return listOf(c)
        return when(variable) {
            1 -> listOf(1,2,4).map { c.copy(detectThreads=it,capacity=8) }
            2 -> listOf(c.copy(capacity=2),c.copy(capacity=8))
            else -> listOf(c.copy(dual=false),c.copy(dual=true))
        }
    }
    private fun updateSetup() {
        val plan=if(!compareMode) "当前配置 · "+(if(currentConfig().dual) "双进程" else "单进程") else when(variable) {
            1 -> "1 / 2 / 4 线程 · 容量 8";2 -> "容量 2 / 容量 8";else -> "单进程 / 双进程"
        }
        ui.updateSetup(compareMode,listOf("进程模式","检测线程","在途容量")[variable],plan,repeatCount,running,currentConfig().matchThreshold)
    }
    private fun chooseVariable() {
        if(running)return
        LabSurface(activity).choose("对照变量",listOf("进程模式" to "单进程   /   双进程",
            "检测线程" to "1 / 2 / 4 线程 · 固定容量 8","在途容量" to "容量 2   /   容量 8"),variable,
            "每次仅改变一个变量。") {variable=it;updateSetup()}
    }
    private fun showConfig()=with(LabSurface(activity)) {
        val p=Panel("比较配置")
        configurations().forEachIndexed {i,c->
            p.body.block(paper) {
                pair("方案 ${i+1}",if(c.dual)"双进程" else "单进程")
                note("检测 ${c.detectThreads} 线程   ·   识别 1 线程")
                note("容量 ${c.capacity}   ·   采样 ${c.intervalMs} ms   ·   阈值 ${c.matchThreshold}")
            }
        }
        p.body.note("离线评测只测试身份匹配。通用参数可在运行配置修改。")
        if(compareMode)p.foot.addView(action("更换对照变量",true){p.close();chooseVariable()})
        p.show()
        Unit
    }
    private fun start(configs: List<LabConfig>) {
        if(running) {message("已有实验运行中");return}
        if(dataset==null) {help();return}
        pauseCapture();group=UUID.randomUUID().toString();batchIndex=0
        pending=configs.flatMap {c -> List(repeatCount) {c} };totalRounds=pending.size;running=true
        ui.beginBatch(pending.map {c->when {
            !compareMode || variable==0 -> if(c.dual)"双进程" else "单进程"
            variable==1->"检测 ${c.detectThreads} 线程"
            else->"容量 ${c.capacity}"
        }})
        updateSetup();next()
    }
    private fun next() {
        client?.close();client=null
        if(pending.isEmpty() || !running) {
            running=false;updateSetup();ui.updateProgress(false,"","实验完成，结果已保存在本机")
            reload(group);return
        }
        val cfg=pending.first();pending=pending.drop(1);batchIndex++;currentRound=cfg
        val batch=group
        val round=batchIndex
        val req=JSONObject(dataset.toString()).put("main_pid",Process.myPid()).put("group",group).put("run_index",batchIndex)
        ui.updateProgress(true,"第 $batchIndex / $totalRounds 轮 · 准备中",roundDescription(cfg),index=batchIndex)
        client=AiServiceClient(activity,cfg) {event -> if(group==batch && batchIndex==round && trial==null)handle(event)}.also {it.bind();it.evaluate(req.toString())}
    }
    private fun roundDescription(cfg: LabConfig)="${if(cfg.dual) "双进程" else "单进程"} · 检测 ${cfg.detectThreads} 线程 · 容量 ${cfg.capacity} · ${cfg.intervalMs} ms 采样"
    private fun handle(event: Bundle) {
        if(!running || closed)return
        when(event.getString("event")) {
            "evaluation_progress" -> {
                val note=event.getString("note").orEmpty();val match=Regex("(\\d+)/(\\d+)").find(note)
                val done=match?.groupValues?.get(1)?.toIntOrNull() ?: 0;val total=match?.groupValues?.get(2)?.toIntOrNull() ?: 0
                val progress=if(total>0) (((batchIndex-1)+done.toDouble()/total)/totalRounds*1000).toInt() else -1
                ui.updateProgress(true,"第 $batchIndex / $totalRounds 轮 · $note",currentRound?.let {roundDescription(it)}.orEmpty(),progress,batchIndex)
            }
            "evaluation_done" -> {reload();next()}
            "evaluation_error" -> cancel("实验未完成："+event.getString("note").orEmpty())
        }
    }
    fun cancel(message: String="进入后台，未完成实验已取消") {
        if(!running)return
        if(trial!=null) {
            trial?.close();trial=null;running=false
            selected?.let {details(it,true)}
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
                saved=all;updateOverview()
                if(openGroup!=null && activity.findViewById<View>(R.id.experimentsPage).visibility==View.VISIBLE)
                    saved.firstOrNull {it.optString("group")==openGroup}?.let {showGroup(it)}
                else if(ui.screen=="history") {
                    val requested=restoreId
                    restoreId=null
                    val ref=saved.firstOrNull {it.optString("id")==requested}
                    if(ref!=null)showGroup(ref) else history()
                }
            }}
        }
    }
    private fun compatible(a: JSONObject,b: JSONObject)=a.optString("dataset_hash").isNotBlank() &&
        a.optString("dataset_hash")==b.optString("dataset_hash") && a.optDouble("threshold")==b.optDouble("threshold") &&
        a.optString("protocol")==b.optString("protocol")
    private fun showGroup(reference: JSONObject) {
        resultId=reference.optString("id")
        val groupId=reference.optString("group")
        val runs=saved.filter {compatible(it,reference) &&
            (if(groupId.isNotBlank()) it.optString("group")==groupId else it.optString("id")==reference.optString("id"))}
        ui.showResults((if(runs.isEmpty())listOf(reference) else runs).sortedBy {it.optInt("run_index")},reference)
    }
    private fun compare(reference: JSONObject) {
        val same=saved.filter {compatible(it,reference)}
        val choices=same.groupBy {it.optString("config")}.filterKeys {it!=reference.optString("config")}.entries.toList()
        if(choices.isEmpty()) {message("这个数据集还没有其他配置的结果。使用相同图片、分组、阈值与协议运行后可比较。");return}
        LabSurface(activity).choose("选择要比较的配置",choices.map {
            val r=it.value.first()
            "${r.optString("mode")} · ${it.value.size} 轮" to
                "检测 ${r.optInt("detection_threads")} 线程 · 容量 ${r.optInt("capacity")} · 采样 ${r.optInt("interval_ms")} ms"
        },-1,"仅列出相同数据集、阈值和测量协议的结果。") {i->
            ui.showResults(same.filter {it.optString("config") in setOf(reference.optString("config"),choices[i].key)},reference)
        }
    }
    private fun showRuns(runs:List<JSONObject>)=BatchDetails(activity,runs).show(false)
    private fun showRows(runs:List<JSONObject>)=BatchDetails(activity,runs).show(true)
    private fun export() {
        if(closed)return
        disk.execute {val result=runCatching {store.export()};main.post {if(!closed)result.onSuccess {message("已导出："+it.absolutePath)}.onFailure {message("导出失败："+it.message)}}}
    }
    fun close() {cancel();closed=true;disk.shutdown()}
}
