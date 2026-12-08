package com.faceoslab.app.perf

import org.json.JSONArray
import org.json.JSONObject

/** Only timing/process metadata; no embedding or image bytes. */
object TaskArchive {
    fun encode(t: TaskMonitor.Task)=JSONObject().apply {
        put("epoch",t.key.epoch);put("seq",t.key.seq);put("session",t.session);put("arrival",t.arrival);put("last",t.last)
        put("outcome",t.outcome ?: "记录保存时仍在处理");put("ended",t.ended ?: t.last)
        put("spans",JSONArray(t.spans.map { s -> JSONObject().put("stage",s.stage).put("queued",s.queued)
            .put("running",s.running).put("released",s.released).put("state",s.state.name).put("pid",s.pid).put("tid",s.tid) }))
        put("marks",JSONArray(t.marks.map { m -> JSONObject().put("kind",m.kind).put("at",m.at).put("pid",m.pid).put("tid",m.tid) }))
    }
    fun decode(o: JSONObject): TaskMonitor.Task {
        val spans=o.getJSONArray("spans");val marks=o.getJSONArray("marks")
        return TaskMonitor.Task(TaskMonitor.Key(o.getLong("epoch"),o.getLong("seq")),o.getInt("session"),o.getLong("arrival"),o.getLong("last"),
            o.optString("outcome"),o.getLong("ended"),(0 until spans.length()).map { i -> spans.getJSONObject(i).let { s ->
                TaskMonitor.Span(s.getString("stage"),s.getLong("queued"),s.getLong("running"),s.getLong("released"),
                    TaskMonitor.State.valueOf(s.getString("state")),s.getInt("pid"),s.getInt("tid")) } },
            (0 until marks.length()).map { i -> marks.getJSONObject(i).let { m -> TaskMonitor.Mark(m.getString("kind"),m.getLong("at"),m.getInt("pid"),m.getInt("tid")) } },false)
    }
}
