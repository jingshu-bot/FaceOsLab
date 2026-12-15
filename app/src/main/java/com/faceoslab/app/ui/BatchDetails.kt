package com.faceoslab.app.ui

import android.app.Activity
import android.view.View
import android.widget.*
import org.json.JSONObject

/** All rounds stay in the same panel, including comparisons across saved groups. */
internal class BatchDetails(host:Activity,private val runs:List<JSONObject>):LabSurface(host) {
    private var index=0
    private var filter=0
    private var samples=false
    private val page=Panel("各轮与进程",true)
    fun show(rows:Boolean) {
        if(runs.isEmpty())return
        samples=rows;render();page.show()
    }
    private fun render() {
        val run=runs[index]
        val mode=run.optString("mode").replace("同进程服务","单进程").replace("双进程服务","双进程")
        page.top.removeAllViews()
        page.top.bar(if(samples)"逐图结果" else "各轮与进程",page::close,
            tab(if(samples)"各轮与进程" else "逐图结果"){samples=!samples;render()})
        page.top.addView(row().apply {
            addView(tab("上一轮"){index--;render()}.apply {isEnabled=index>0;alpha=if(isEnabled)1f else .35f})
            addView(text("${index+1} / ${runs.size}   ·   $mode",14,purple,true).apply {gravity=android.view.Gravity.CENTER},weight())
            addView(tab("下一轮"){index++;render()}.apply {isEnabled=index<runs.lastIndex;alpha=if(isEnabled)1f else .35f})
        })
        page.scroll.scrollTo(0,0)
        with(page.body) {
            removeAllViews()
            block {
                pair("第 ${run.optInt("run_index",1)} 轮",run.optLong("time").stamp("MM-dd HH:mm:ss"))
                note("检测 ${run.optInt("detection_threads")} 线程   ·   容量 ${run.optInt("capacity")}   ·   ${run.optInt("interval_ms")} ms 采样")
                line();pair("完成 / 输入","${run.optInt("completed")} / ${run.optInt("input")} 张")
                pair("丢弃 / 异常","${run.optInt("dropped")} / ${run.optInt("errors")} 张")
            }
            if(samples) {
                val list=col()
                val rows=run.optJSONArray("rows")
                val items=List(rows?.length() ?: 0){rows!!.getJSONObject(it)}
                fun populate()=with(list) {
                    removeAllViews()
                    val filtered=items.filter {v->
                        when(filter) {
                            1->v.optString("status")=="completed" && !v.optBoolean("correct")
                            2->v.optString("status").startsWith("dropped")
                            else->true
                        }
                    }
                    addView(heading("图片明细","${filtered.size} 张"));gap()
                    if(filtered.isEmpty())note("当前筛选没有图片")
                    for(v in filtered)block {
                        val state=v.optString("status")
                        val result=when {
                            state.startsWith("dropped")->"已丢弃"
                            state!="completed"->"异常"
                            v.optBoolean("correct") && v.optString("expected")=="_unknown"->"正确拒识"
                            v.optBoolean("correct")->"匹配"
                            else->"不匹配"
                        }
                        val title=pair(v.optString("file"),"  $result   ›",if(result=="匹配" || result=="正确拒识")green else red)
                        val info=col().apply {visibility=View.GONE}
                        addView(info)
                        title.setOnClickListener {
                            if(info.childCount==0)with(info) {
                                line();pair("预期身份",v.optString("expected").replace("_unknown","未知身份"))
                                pair("预测身份",v.optString("predicted").ifBlank {"—"})
                                pair("相似度 / 耗时",v.number("score",3)+"   /   "+v.number("elapsed_ms")+" ms")
                                if(state!="completed")note(state)
                            }
                            info.visibility=if(info.visibility==View.GONE)View.VISIBLE else View.GONE
                        }
                    }
                }
                addView(tabs(listOf("全部","不匹配","已丢弃"),filter){filter=it;populate()})
                addView(list);populate()
            } else {
                block {
                    pair("主进程","PID "+run.optInt("main_pid"));line()
                    pair("执行进程","PID "+run.optInt("pid"))
                }
                block {
                    pair("平均耗时",run.number("mean_ms")+" ms")
                    pair("P95",run.number("p95_ms")+" ms")
                    pair("排队",run.number("queue_mean_ms")+" ms")
                    pair("吞吐",run.number("throughput")+" 张/秒")
                    pair("模型加载（单独统计）",run.number("load_ms")+" ms")
                }
                val raw=note("协议  ·  "+run.optString("protocol")+"\n配置  ·  "+run.optString("config"))
                raw.visibility=View.GONE
                val more=pair("测量协议与配置","展开  ›")
                more.setOnClickListener {
                    raw.visibility=if(raw.visibility==View.GONE)View.VISIBLE else View.GONE
                    (more.getChildAt(1) as TextView).text=if(raw.visibility==View.VISIBLE)"收起  ⌃" else "展开  ›"
                }
                gap()
                addView(action("查看本轮逐图结果",true){samples=true;render()})
            }
        }
    }
    private fun JSONObject.number(key:String,digits:Int=1)=optDouble(key).takeIf {it.isFinite()}?.let {("%."+digits+"f").format(it)} ?: "—"
}
