package com.faceoslab.app.ui

import android.os.Bundle
import android.os.Process
import android.widget.TextView
import com.faceoslab.app.ipc.AiServiceClient
import com.faceoslab.app.perf.Events

/** A bind alone cannot prove inference is working. Send a synthetic, non-enrolling test tensor. */
class RecoveryPanel(private val view:TextView,private val record:(Bundle)->Unit) {
    private var pid=0
    private var before=0
    private var start=0L
    private var down=0L
    private var rebound=0L
    private var sent=false
    private var ready=false
    private val timeout=Runnable { finish("未在 15 秒内完成自检，可重试") }
    fun start(client:AiServiceClient?) {
        if(start!=0L)return
        if(client==null || client.state!="已连接" || !ready || pid<=0 || pid==Process.myPid()) {
            view.text="正在等待独立服务就绪，请稍后再试"
            client?.poll();return
        }
        before=pid;start=Events.now();down=0;rebound=0;sent=false
        view.text="服务正常   ·   PID $before\n正在请求中断…"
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
                    "重连 ${(rebound-down)/1000000} ms   ·   恢复推理 ${(b.getLong("callback_ns")-down)/1000000} ms\n固定输入自检，未进行身份核验")
            }
            "error","timeout","busy" -> if(b.getLong("epoch")==start)finish("已重连，自检未完成，请重试")
        }
    }
    private fun finish(message:String) {
        view.removeCallbacks(timeout);view.text=message
        record(Events.make(0,start,"recovery",message.replace('\n',' ')))
        start=0
    }
}
