package com.faceoslab.app.experiment

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import org.json.JSONArray
import org.json.JSONObject

/** SAF tree contains identity folders with enroll and test subfolders, plus _unknown/test. */
object DatasetFiles {
    fun scan(context: Context,tree: Uri): JSONObject {
        data class Entry(val id: String,val name: String,val directory: Boolean)
        fun children(id: String): List<Entry> {
            val uri=Docs.buildChildDocumentsUriUsingTree(tree,id)
            return context.contentResolver.query(uri,arrayOf(Docs.Document.COLUMN_DOCUMENT_ID,Docs.Document.COLUMN_DISPLAY_NAME,Docs.Document.COLUMN_MIME_TYPE),null,null,null)!!.use { c ->
                buildList { while(c.moveToNext()) add(Entry(c.getString(0),c.getString(1),c.getString(2)==Docs.Document.MIME_TYPE_DIR)) }
            }.sortedBy { it.name }
        }
        val rows=JSONArray()
        for(person in children(Docs.getTreeDocumentId(tree)).filter { it.directory }) {
            require(person.name.length<=64) { "人员目录名称过长" }
            for(role in children(person.id).filter { it.directory && it.name in setOf("enroll","test") }) {
                if(person.name=="_unknown" && role.name=="enroll") continue
                for(file in children(role.id).filter { !it.directory && it.name.substringAfterLast('.').lowercase() in setOf("jpg","jpeg","png","webp") }) {
                    require(rows.length()<200) { "每批最多 200 张图片，请分批评测" }
                    rows.put(JSONObject().put("identity",person.name).put("role",role.name)
                        .put("uri",Docs.buildDocumentUriUsingTree(tree,file.id).toString()).put("file",person.name+"/"+role.name+"/"+file.name))
                }
            }
        }
        require(rows.length()>0) { "没有找到图片。目录格式：姓名/enroll/图片 和 姓名/test/图片" }
        require((0 until rows.length()).any { rows.getJSONObject(it).getString("role")=="enroll" }) { "至少需要一张录入图片" }
        require((0 until rows.length()).any { rows.getJSONObject(it).getString("role")=="test" }) { "至少需要一张独立测试图片" }
        return JSONObject().put("title",tree.lastPathSegment ?: "用户数据集").put("rows",rows)
    }
}
