package com.faceoslab.app.ui

import android.os.Bundle
import android.os.Process
import android.widget.TextView
import com.faceoslab.app.ipc.AiServiceClient
import com.faceoslab.app.perf.Events

/** A bind alone cannot prove inference is working. Send a synthetic, non-enrolling test tensor. */
internal class RecoveryPanel(host:android.app.Activity,private val view:TextView,private val record:(Bundle)->Unit):LabSurface(host) {
    private var panel:Panel?=null
    private var finishedAt=0L
    private fun draw(message:String,passed:Boolean=false) {
        val p=panel ?: return
        val ended=finishedAt>0L
        val steps=listOf("服务中断","重新连接","模型自检")
        val times=listOf(down,rebound,if(passed)finishedAt else 0L)
        val stage=times.count {it>0}
        with(p.top) {
            removeAllViews();background=wave(true,true)
            bar(p.title,p::close,chip("仅调试版"),true)
            note("独立 AI 服务   /   固定输入",pale)
            addView(text(when {passed->"自检通过";ended->"恢复未确认";else->steps[stage]+"中"},24,white,true))
            note("服务进程  $before  →  "+if(pid!=before && pid>0)pid else "等待新进程",white)
        }
        with(p.body) {
            removeAllViews();addView(heading("恢复过程","距中断请求"));gap()
            block {
                steps.forEachIndexed {i,name->
                    if(i>0)line()
                    val done=times[i]>0
                    val failed=i==stage && ended
                    pair((if(done)"✓    " else "○    ")+name,
                        when {
                            done->"${(times[i]-start)/1000000} ms"
                            failed->"未完成"
                            i==stage->"进行中"
                            else->"待执行"
                        },if(done)green else if(failed)red else muted)
                    note(when {
                        done -> listOf("原进程已断开","服务已重新绑定","已完成一次固定输入推理")[i]
                        failed -> message
                        i==stage && sent -> "等待推理回调"
                        else -> listOf("请求中断独立 AI 服务","等待自动重连","等待模型就绪")[i]
                    })
                }
            }
            block {
                pair("主进程","PID ${Process.myPid()}");line()
                pair("AI 服务",if(pid>0 && pid!=before)"PID $pid" else "—")
            }
            note("本次仅测试模型推理，不生成核验记录。")
            if(ended)addView(action("重新执行实验",true){p.close();host.findViewById<android.view.View>(com.faceoslab.app.R.id.crash).performClick()})
        }
    }
    private var pid=0
    private var before=0
    private var start=0L
    private var down=0L
    private var rebound=0L
    private var sent=false
    private var ready=false
    private val timeout=Runnable { finish("未在 15 秒内完成自检，可重试") }
    fun start(client:AiServiceClient?) {
        if(start!=0L){panel?.show();return}
        if(client==null || client.state!="已连接" || !ready || pid<=0 || pid==Process.myPid()) {
            view.text="正在等待独立服务就绪，请稍后再试"
            client?.poll();return
        }
        finishedAt=0L
        panel=Panel("服务恢复实验",true)
        before=pid;start=Events.now();down=0;rebound=0;sent=false
        view.text="服务正常   ·   PID $before\n正在请求中断…"
        draw("");panel?.show()
        view.postDelayed(timeout,15000);client.crash()
    }
    fun reset() {
        if(start!=0L)finish("观察中断，未确认恢复")
        pid=0;ready=false
    }
    fun observe(b:Bundle,client:AiServiceClient?) {
        val event=b.getString("event")
        if(event=="status") { pid=b.getInt("pid");ready=b.getBoolean("ready") }
        if(event=="disconnected")ready=false
        if(start==0L || b.getLong("t_ns")<start)return
        val wasSent=sent
        when(event) {
            "disconnected" -> {
                if(down>0L) {finish("服务再次断开，请重试");return}
                down=b.getLong("t_ns")
                view.text="✓ 服务中断   ·   原 PID $before\n正在等待自动重连…"
            }
            "bound" -> if(down>0) {
                rebound=b.getLong("t_ns")
                view.text="✓ 服务中断   →   ✓ 已重连\n正在加载模型…"
                client?.poll()
            }
            "status" -> if(rebound>0 && ready && pid!=before && !sent) {
                sent=true
                view.text="✓ 服务中断   →   ✓ 已重连\n正在执行活体模型自检…"
                val request=Bundle().apply {
                    putLong("seq",-1);putLong("epoch",start);putBoolean("probe",true)
                    putLong("deadline_ns",Events.now()+1_500_000_000L)
                    putByteArray("crop80",ByteArray(80*80*3));putByteArray("crop112",ByteArray(112*112*3))
                }
                if(client?.submit(request)!=true)finish("自检提交失败，请重试")
            }
            "live_pass","live_fail" -> if(sent && b.getLong("epoch")==start && b.getInt("pid")==pid) {
                finish("✓ 服务中断   →   ✓ 重连   →   ✓ 自检完成\n主进程 ${Process.myPid()}   ·   服务 $before → $pid\n"+
                    "重连 ${(rebound-down)/1000000} ms   ·   恢复推理 ${(b.getLong("callback_ns")-down)/1000000} ms\n固定输入自检，未进行身份核验",true)
            }
            "error","timeout","busy" -> if(b.getLong("epoch")==start)finish("已重连，自检未完成，请重试")
        }
        if(start!=0L && (event=="disconnected" || event=="bound" || (!wasSent && sent)))draw("")
    }
    private fun finish(message:String,passed:Boolean=false) {
        finishedAt=Events.now();draw(message,passed)
        view.removeCallbacks(timeout);view.text=if(passed)"模型自检通过    ·    ${(finishedAt-start)/1000000} ms" else message
        record(Events.make(0,start,"recovery",message.replace('\n',' ')))
        start=0
    }
}
