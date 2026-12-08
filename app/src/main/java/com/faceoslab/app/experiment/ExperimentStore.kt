package com.faceoslab.app.experiment

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

class ExperimentStore(private val context: Context) {
    private val folder=File(context.filesDir,"experiments").apply { mkdirs() }
    fun save(result: JSONObject) {
        val id=result.getString("id");require(id.matches(Regex("[a-f0-9-]{36}")))
        val file=AtomicFile(File(folder,"$id.json"));val stream=file.startWrite()
        try {stream.write(result.toString().toByteArray(Charsets.UTF_8));file.finishWrite(stream)}
        catch(e: Exception) {file.failWrite(stream);throw e}
    }
    fun all(): List<JSONObject> = folder.listFiles().orEmpty().filter { it.extension=="json" }.mapNotNull {
        runCatching { AtomicFile(it).openRead().bufferedReader().use { r -> JSONObject(r.readText()) } }.getOrNull()
    }.sortedByDescending { it.optLong("time") }
    fun export(): File {
        val target=File(context.getExternalFilesDir(null),"experiments_${System.currentTimeMillis()}.csv")
        val fields=listOf("id","time","dataset_hash","config","mode","detection_threads","capacity","interval_ms","threshold","pid",
            "input","completed","dropped","errors","correct","known_total","known_correct","unknown_total","unknown_accepted",
            "wall_ms","mean_ms","p95_ms","queue_mean_ms","throughput","load_ms","model_ms")
        fun quote(v: String)="\""+v.replace("\"","\"\"")+"\""
        target.bufferedWriter().use { w ->
            w.append('\uFEFF');w.appendLine(fields.joinToString(",")+",sample_results_json")
            all().forEach { result -> w.appendLine(fields.joinToString(",") { quote(result.optString(it)) }+","+quote(result.optJSONArray("rows")?.toString() ?: "[]")) }
        }
        return target
    }
}
