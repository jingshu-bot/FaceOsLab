package com.faceoslab.app.data

import android.content.Context
import android.util.AtomicFile
import org.json.*
import java.io.File
import java.io.RandomAccessFile

/** Only the currently bound inference service writes vectors. Thumbnails live separately in PersonAvatar. */
class FaceStore @JvmOverloads constructor(context: Context, directory:File=context.filesDir) {
    enum class Registration(val warning: String) {
        SAVED(""),
        SAME_NAME("姓名已存在，请在人员列表查看原档案。"),
        SAME_FACE("该人脸已有档案，不能更换姓名重复录入。原档案已保留。")
    }

    // AtomicFile readers can discard an in-flight temporary file. Lock across processes too.
    private companion object { val access = Any() }
    private val lockFile = File(directory, "faces.lock")
    private fun <T> locked(action: (JSONObject) -> T): T = withFileLock { action(read()) }
    private fun <T> withFileLock(action: () -> T): T = synchronized(access) {
        RandomAccessFile(lockFile, "rw").use { stream ->
            stream.channel.lock().use { action() }
        }
    }

    private val file = AtomicFile(File(directory,"faces.json"))
    private fun read(): JSONObject = if(file.baseFile.exists()) file.openRead().bufferedReader().use { JSONObject(it.readText()) } else JSONObject()
    private fun save(root: JSONObject) {
        val stream = file.startWrite()
        try { stream.write(root.toString().toByteArray()); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
    }
    @Synchronized fun enroll(name: String, vector: FloatArray): Boolean {
        return enrollMany(name,listOf(vector))
    }
    fun enrollMany(name: String, vectors: List<FloatArray>) = register(name, vectors) == Registration.SAVED

    private fun conflict(root: JSONObject, name: String, vectors: List<FloatArray>): Registration? = when {
        root.has(name) -> Registration.SAME_NAME
        TemplateVectors.duplicate(decode(root), vectors) != null -> Registration.SAME_FACE
        else -> null
    }

    fun checkPortrait(name: String, portrait: FloatArray) = locked { conflict(it, name, listOf(portrait)) }

    fun register(name: String, vectors: List<FloatArray>): Registration = locked { root ->
        require(name.isNotBlank() && vectors.size in 1..3)
        require(vectors.all { v -> v.size==512 && v.all { it.isFinite() } && v.any { it != 0f } })
        conflict(root, name, vectors)?.let { return@locked it }
        val samples = JSONArray(vectors.map { v -> JSONArray(v.map { it.toDouble() }) })
        root.put(name, JSONObject().put("templates", samples))
        save(root)
        Registration.SAVED
    }

    fun delete(name: String) = locked { root -> root.remove(name); save(root) }
    fun names() = locked { it.keys().asSequence().toList().sorted() }
    // Same-length edits, deletes and changes from the other process must invalidate the cache.
    // Never hand cached mutable arrays to callers. A single snapshot supplies both match and names.
    private var savedBytes:ByteArray?=null
    private var index=emptyMap<String,List<FloatArray>>()
    fun identify(vector:FloatArray,threshold:Float)=withFileLock {
        val current=if(file.baseFile.exists()) file.openRead().use {it.readBytes()} else byteArrayOf()
        if(!current.contentEquals(savedBytes)) {
            index=if(current.isEmpty()) emptyMap() else decode(JSONObject(current.toString(Charsets.UTF_8)))
            savedBytes=current
        }
        TemplateVectors.match(index,vector,threshold) to index.keys.sorted().joinToString("、")
    }
    fun match(vector:FloatArray,threshold:Float)=identify(vector,threshold).first
    fun templates() = locked(::decode)
    private fun decode(root: JSONObject): Map<String,List<FloatArray>> {
        fun vector(a: JSONArray)=FloatArray(a.length()) { a.getDouble(it).toFloat() }
        return root.keys().asSequence().associateWith { name ->
            val entry=root.get(name)
            if(entry is JSONArray) listOf(vector(entry)) // Existing v1.0.6 single-template data.
            else (entry as JSONObject).getJSONArray("templates").let { a -> (0 until a.length()).map { vector(a.getJSONArray(it)) } }
        }
    }
}
