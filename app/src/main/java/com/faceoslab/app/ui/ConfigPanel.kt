package com.faceoslab.app.ui

import android.app.Activity
import android.text.InputType
import android.view.Gravity
import android.widget.*
import com.faceoslab.app.LabConfig

internal class ConfigPanel(host:Activity):LabSurface(host) {
    fun open(current:LabConfig,applyConfig:(LabConfig)->Unit) {
        val panel=Panel("运行配置",true)
        fun render(config:LabConfig) {
            var draft=config
            val det=listOf(1,2,4)
            val live=listOf(1,2)
            fun LinearLayout.choice(name:String,values:List<String>,pick:Int,set:(Int)->Unit) {
                addView(row().apply {
                    pad(0,5);addView(text(name,14,ink,true),weight())
                    addView(tabs(values,pick,set),LinearLayout.LayoutParams(0,-2,1.55f))
                })
            }
            fun LinearLayout.field(name:String,value:String,number:Boolean=false):EditText {
                val input=EditText(host).apply {
                    setSingleLine();inputType=InputType.TYPE_CLASS_NUMBER or
                        if(number)0 else InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                    setText(value);textSize=15f;setTextColor(purple);gravity=Gravity.CENTER
                    pad(8,9);background=rounded(paper,12)
                }
                addView(row().apply {
                    pad(0,5);addView(text(name,14,ink,true),weight());addView(input,dp(128),-2)
                })
                return input
            }
            with(panel.body) {
                removeAllViews();addView(heading("进程与线程",""));gap()
                block {
                    choice("进程模式",listOf("单进程","双进程"),if(config.dual)1 else 0){draft=draft.copy(dual=it==1)}
                    choice("检测线程",det.map {it.toString()},det.indexOf(config.detectThreads)){draft=draft.copy(detectThreads=det[it])}
                    choice("活体线程",live.map {it.toString()},live.indexOf(config.liveThreads)){draft=draft.copy(liveThreads=live[it])}
                    line()
                    addView(Switch(host).apply {
                        text="MiniFAS 图优化模型";setTextColor(ink);pad(0,12);isChecked=config.optimized
                        setOnCheckedChangeListener { _,v ->draft=draft.copy(optimized=v)}
                    },-1,-2)
                }
                addView(heading("队列与采样",""));gap()
                val interval=block {
                    val n=text(config.capacity.toString(),16,purple,true)
                    fun adjust(d:Int) {
                        draft=draft.copy(capacity=(draft.capacity+d).coerceIn(1,8));n.text=draft.capacity.toString()
                    }
                    addView(row().apply {
                        addView(text("每段在途上限",14,ink,true),weight())
                        addView(tab("−"){adjust(-1)},dp(54),-2);addView(n);addView(tab("＋"){adjust(1)},dp(54),-2)
                    })
                }.field("采样间隔  /  ms",config.intervalMs.toString(),true)
                addView(heading("判定阈值",""));gap()
                val thresholds=block {}
                val match=thresholds.field("身份相似度",config.matchThreshold.toString())
                val liveScore=thresholds.field("活体分数",config.liveThreshold.toString())
                note("应用后先导出本轮数据，再重启处理流程。").gravity=Gravity.CENTER
                panel.foot.removeAllViews()
                panel.foot.addView(action("应用配置",true){
                    fun invalid(input:EditText,range:String){input.requestFocus();input.error="请输入 $range"}
                    val ms=interval.text.toString().toLongOrNull()
                    val m=match.text.toString().toFloatOrNull()
                    val l=liveScore.text.toString().toFloatOrNull()
                    when {
                        ms==null || ms !in 0L..1000L -> invalid(interval,"0 至 1000 的整数")
                        m==null || m !in -1f..1f -> invalid(match,"−1 至 1 的数值")
                        l==null || l !in 0f..1f -> invalid(liveScore,"0 至 1 的数值")
                        else -> {panel.close();applyConfig(draft.copy(intervalMs=ms,matchThreshold=m,liveThreshold=l))}
                    }
                })
            }
        }
        panel.top.removeAllViews()
        panel.top.bar("运行配置",panel::close,tab("恢复默认"){render(LabConfig())})
        render(current);panel.show()
    }
}
