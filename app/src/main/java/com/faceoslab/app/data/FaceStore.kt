package com.faceoslab.app.data

import android.content.Context
import android.util.AtomicFile
import org.json.*
import java.io.File
import kotlin.math.sqrt

/** Only the currently bound inference service writes vectors. Thumbnails live separately in PersonAvatar. */
class FaceStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir,"faces.json"))
    private fun read(): JSONObject = if(file.baseFile.exists()) file.openRead().bufferedReader().use { JSONObject(it.readText()) } else JSONObject()
    private fun save(root: JSONObject) {
        val stream = file.startWrite()
        try { stream.write(root.toString().toByteArray()); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
    }
    @Synchronized fun enroll(name: String, vector: FloatArray): Boolean {
        return enrollMany(name,listOf(vector))
    }
    @Synchronized fun enrollMany(name: String,vectors: List<FloatArray>): Boolean {
        require(name.isNotBlank() && name.length<=32)
        require(vectors.size in 1..3 && vectors.all { it.size==512 && it.all(Float::isFinite) })
        val r=read(); if(r.has(name)) return false
        r.put(name,JSONObject().put("templates",JSONArray(vectors.map { v -> JSONArray(v.map { it.toDouble() }) })))
        save(r); return true
    }
    @Synchronized fun delete(name: String) { val r=read(); r.remove(name); save(r) }
    @Synchronized fun names() = read().keys().asSequence().toList().sorted()
    @Synchronized fun match(vector: FloatArray, threshold: Float): Pair<String,Float> {
        return TemplateVectors.match(templates(),vector,threshold)
    }
    @Synchronized fun templates(): Map<String,List<FloatArray>> {
        val root=read()
        fun vector(a: JSONArray)=FloatArray(a.length()) { a.getDouble(it).toFloat() }
        return root.keys().asSequence().associateWith { name ->
            val entry=root.get(name)
            if(entry is JSONArray) listOf(vector(entry)) // Existing v1.0.6 single-template data.
            else (entry as JSONObject).getJSONArray("templates").let { a -> (0 until a.length()).map { vector(a.getJSONArray(it)) } }
        }
    }
}
