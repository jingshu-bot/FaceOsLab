package com.faceoslab.app.data

import android.content.Context
import android.util.AtomicFile
import org.json.*
import java.io.File
import kotlin.math.sqrt

/** Only the currently bound inference service writes templates. No raw camera image is stored. */
class FaceStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir,"faces.json"))
    private fun read(): JSONObject = if(file.baseFile.exists()) file.openRead().bufferedReader().use { JSONObject(it.readText()) } else JSONObject()
    private fun save(root: JSONObject) {
        val stream = file.startWrite()
        try { stream.write(root.toString().toByteArray()); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
    }
    @Synchronized fun enroll(name: String, vector: FloatArray): Boolean {
        require(name.isNotBlank() && name.length<=32)
        val r=read(); if(r.has(name)) return false
        r.put(name,JSONArray(vector.map { it.toDouble() })); save(r); return true
    }
    @Synchronized fun delete(name: String) { val r=read(); r.remove(name); save(r) }
    @Synchronized fun names() = read().keys().asSequence().toList().sorted()
    @Synchronized fun match(vector: FloatArray, threshold: Float): Pair<String,Float> {
        var best=-1f; var who="未知身份"; val r=read()
        for(name in r.keys()) {
            val a=r.getJSONArray(name); if(a.length()!=vector.size) continue
            var dot=0.0; var norm=0.0
            for(i in vector.indices) { val v=a.getDouble(i); dot+=v*vector[i]; norm+=v*v }
            val sim=(dot/sqrt(norm.coerceAtLeast(1e-12))).toFloat()
            if(sim>best) { best=sim; who=name }
        }; return (if(best>=threshold) who else "未知身份") to best
    }
}
