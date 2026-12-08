package com.faceoslab.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

/** Small enrollment thumbnail only, separate from matching vectors. No video frames are retained. */
object PersonAvatar {
    private fun file(context: Context,name: String): AtomicFile {
        val hash=MessageDigest.getInstance("SHA-256").digest(name.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
        val directory=File(context.filesDir,"avatars").apply { mkdirs() }
        return AtomicFile(File(directory,"$hash.jpg"))
    }
    fun save(context: Context,name: String,rgb: ByteArray) {
        require(rgb.size==112*112*3)
        val pixels=IntArray(112*112) { i -> 0xff000000.toInt() or
            ((rgb[3*i].toInt() and 255) shl 16) or ((rgb[3*i+1].toInt() and 255) shl 8) or (rgb[3*i+2].toInt() and 255) }
        val bitmap=Bitmap.createBitmap(pixels,112,112,Bitmap.Config.ARGB_8888)
        val target=file(context,name);val stream=target.startWrite()
        try { check(bitmap.compress(Bitmap.CompressFormat.JPEG,88,stream));target.finishWrite(stream) }
        catch(e: Exception) { target.failWrite(stream);throw e }
        finally { bitmap.recycle() }
    }
    fun load(context: Context,name: String): Bitmap? = runCatching {
        file(context,name).openRead().use { BitmapFactory.decodeStream(it) }
    }.getOrNull()
    fun delete(context: Context,name: String) = file(context,name).delete()
}
