package com.faceoslab.app.ui

import android.app.Activity
import android.app.Dialog
import com.faceoslab.app.data.VerificationHistory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.*
import androidx.core.view.isVisible
import com.faceoslab.app.R
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executor

internal class RecordDialogs(host:Activity,private val disk:Executor):RecordViews(host) {
    private val dialog=Dialog(host,android.R.style.Theme_Material_Light_Dialog_NoActionBar)
    private val body=col()
    private val paper=0xfff8f7fc.toInt()
    private fun show(full:Boolean) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val scroll=ScrollView(host).apply {
            isFillViewport=true;isVerticalScrollBarEnabled=false
            background=rounded(paper,if(full)0 else 24)
            clipToOutline=true
            body.pad(17,18)
            addView(body,-1,-2)
        }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(if(full)Gravity.CENTER else Gravity.BOTTOM)
            setLayout(-1,if(full)-1 else -2)
        }
        dialog.show()
    }
    private fun button(label:String,primary:Boolean=false,run:()->Unit)=text(
        label,14,if(primary)white else purple,true
    ).apply {
        background=surface(if(primary)purple else pale)
        minimumHeight=dp(48);gravity=Gravity.CENTER;pad(8,10);isFocusable=true
        setOnClickListener { run() }
    }
    private fun card()=col().apply {
        background=rounded(white,19);pad(15,6)
        body.addView(this,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(14) })
    }
    private fun LinearLayout.info(key:String,value:String,action:(()->Unit)?=null) {
        if(childCount>0)addView(View(host).apply { setBackgroundColor(pale) },-1,dp(1))
        addView(row().apply {
            minimumHeight=dp(46);pad(1,8)
            addView(text(key,13,muted))
            addView(text(value,14,if(action==null)ink else purple,true).apply {
                gravity=Gravity.END;setPadding(dp(10),0,0,0)
            },weight())
            if(action!=null) {
                isFocusable=true;background=surface()
                setOnClickListener {dialog.dismiss();action()}
            }
        },-1,-2)
    }
    fun person(p:Person,history:VerificationHistory,record:(String)->Unit,delete:(String)->Unit) {
        body.addView(row().apply {
            addView(ImageButton(host).apply {
                setImageResource(R.drawable.fol_ic_back);contentDescription="返回";background=surface(paper)
                setOnClickListener {dialog.dismiss()}
            },dp(44),dp(44))
            addView(text("人员档案",21,ink,true))
        },-1,-2)
        body.addView(FrameLayout(host).apply {
            background=wave(false);clipToOutline=true
            addView(portrait(p.name,disk),FrameLayout.LayoutParams(dp(118),dp(118),Gravity.CENTER))
        },-1,dp(144))
        body.addView(text(p.name,23,ink,true).apply {gravity=Gravity.CENTER;pad(0,12)},-1,-2)
        body.addView(text((if(p.sample)"公开样例" else "本机录入")+"  ·  ${p.count} 份人脸模板",13,muted)
            .apply {gravity=Gravity.CENTER;pad(0,6)},-1,-2)
        card().apply {
            if(p.count==3 && !p.sample) {
                info("采集角度","3 / 3")
                addView(row().apply {
                    pad(0,16)
                    for((i,angle) in listOf("正脸","轻微左转","轻微右转").withIndex()) {
                        addView(col().apply {
                            gravity=Gravity.CENTER_HORIZONTAL
                            addView(ImageView(host).apply {
                                setImageResource(listOf(R.drawable.fol_people_front,R.drawable.fol_people_left,R.drawable.fol_people_right)[i])
                            },dp(54),dp(54))
                            addView(text(angle,13,ink,true).apply {pad(0,9)},-2,-2)
                        },weight())
                    }
                },-1,-2)
            } else info("采集角度","未记录")
        }
        card().apply {
            info("最近核验",p.recent())
            if(p.last==null)info("核验历史","暂无通过记录")
            else info("核验历史","查看记录  ›") {
                RecordDialogs(host,disk).personHistory(p.name,history,record)
            }
        }
        body.addView(text("删除人员会移除模板与头像，历史记录保留。",12,muted)
            .apply {pad(0,20);gravity=Gravity.CENTER},-1,-2)
        body.addView(button("删除人员"){
            LabSurface(host).confirm("删除 ${p.name}？","删除后需要重新录入才能核验。",listOf(
                "头像与人脸模板" to "从本机移除","核验历史" to "保留","未使用的旧申请" to "可能失效"),
                "确认删除","取消") {dialog.dismiss();delete(p.name)}
        }.apply {setTextColor(red);background=surface()},-1,-2)
        show(true)
    }
    private fun personHistory(name:String,history:VerificationHistory,record:(String)->Unit) {
        body.addView(row().apply {
            addView(ImageButton(host).apply {
                setImageResource(R.drawable.fol_ic_back);contentDescription="返回";background=surface(paper)
                setOnClickListener {dialog.dismiss()}
            },dp(44),dp(44))
            addView(text("核验历史",21,ink,true))
        },-1,-2)
        body.addView(text("$name  ·  按姓名匹配的通过记录",13,muted).apply {pad(5,14)})
        val rows=col()
        body.addView(rows,-1,-2)
        val more=button("加载更多"){}
        body.addView(more,-1,-2)
        fun load() {
            val offset=rows.childCount
            more.text="读取中…";more.isEnabled=false
            disk.execute {
                val result=runCatching {history.personChecks(name,offset)}
                host.runOnUiThread {
                    if(!dialog.isShowing || host.isDestroyed)return@runOnUiThread
                    more.isEnabled=true
                    result.onFailure {more.text="读取失败，点击重试"}.onSuccess {list->
                        for(b in list.take(20)) {
                            rows.addView(row().apply {
                                background=surface();pad(16,16);isFocusable=true
                                addView(col().apply {
                                    addView(text(b.useLabel(),14,ink,true))
                                    addView(text(b.getLong("recorded_at_ms").stamp("yyyy/MM/dd  HH:mm:ss"),12,muted)
                                        .apply {setPadding(0,dp(7),0,0)})
                                },weight())
                                addView(chip("已通过"))
                                setOnClickListener {dialog.dismiss();record(requireNotNull(b.getString("record_id")))}
                            },LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(10)})
                        }
                        more.text="加载更多";more.isVisible=list.size>20
                    }
                }
            }
        }
        more.setOnClickListener {load()}
        show(true);load()
    }
    fun export(csv:()->Unit,pdf:()->Unit) {
        body.addView(View(host).apply {background=rounded(0xffd4cbe2.toInt())},
            LinearLayout.LayoutParams(dp(44),dp(4)).apply { gravity=Gravity.CENTER_HORIZONTAL })
        body.addView(text("导出核验记录",20,ink,true).apply {pad(3,14)})
        body.addView(text("请选择文件格式和记录范围",13,muted))
        fun option(id:Int,type:String,label:String,tip:String,action:()->Unit) {
            card().apply {
                this.id=id;isFocusable=true;background=surface()
                addView(row().apply {
                    pad(0,10)
                    addView(text(type,13,if(type=="PDF")purple else green,true).apply {
                        gravity=Gravity.CENTER;background=rounded(if(type=="PDF")pale else 0xffdef4ec.toInt(),13)
                    },dp(44),dp(44))
                    addView(col().apply {
                        pad(10,0);addView(text(label,16,ink,true))
                        addView(text(tip,12,muted).apply {setPadding(0,dp(5),0,0)})
                    },weight())
                    addView(text("›",20,muted))
                },-1,-2)
                setOnClickListener { dialog.dismiss();action() }
            }
        }
        option(R.id.record_pdf,"PDF","核验报告","可选日期、姓名、结果和任务时间线",pdf)
        option(R.id.history_export,"CSV","全部核验历史","包含全部历史，不受列表筛选限制",csv)
        body.addView(button("取消"){dialog.dismiss()},LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(16)})
        show(false)
    }
    fun detail(record:Bundle,details:JSONObject,booking:(Long)->Unit,retry:()->Unit,timeline:()->Unit) {
        val pass=record.getBoolean("passed")
        val name=record.getString("note")?.takeIf { pass && it.isNotBlank() }
        val title=if(pass)name?.let {"$it，核验通过"} ?: "核验通过" else record.reason()
        fun fmt(pattern:String,vararg args:Any)=String.format(Locale.CHINA,pattern,*args)
        body.addView(row().apply {
            addView(ImageButton(host).apply {
                setImageResource(R.drawable.fol_ic_back);contentDescription="返回";background=surface(paper)
                setOnClickListener {dialog.dismiss()}
            },dp(44),dp(44))
            addView(text("核验详情",21,ink,true))
        },-1,-2)
        body.addView(FrameLayout(host).apply {
            background=wave(false);clipToOutline=true
            addView(View(host).apply {background=rounded(white,52).apply {setStroke(dp(2),0xffb29bdc.toInt())}},
                FrameLayout.LayoutParams(dp(102),dp(102),Gravity.CENTER))
            addView(photo(name,90,disk),FrameLayout.LayoutParams(dp(90),dp(90),Gravity.CENTER))
            addView(text(if(pass)"✓" else "!",17,white,true).apply {
                background=rounded(if(pass)purple else red).apply {setStroke(dp(2),white)}
                gravity=Gravity.CENTER
                translationX=dp(37).toFloat();translationY=dp(34).toFloat()
            },FrameLayout.LayoutParams(dp(30),dp(30),Gravity.CENTER))
        },-1,dp(121))
        body.addView(text(title,21,ink,true).apply {gravity=Gravity.CENTER;pad(4,10)},-1,-2)
        body.addView(text(record.getLong("recorded_at_ms").stamp("yyyy 年 M 月 d 日   HH:mm:ss"),13,muted)
            .apply {gravity=Gravity.CENTER},-1,-2)
        card().apply {
            info("核验用途",record.useLabel())
            info("整轮用时",if(record.containsKey("round_ms"))fmt("%.2f 秒",record.getDouble("round_ms")/1000) else "未记录")
            val id=record.getLong("booking_id")
            if(id>0)info("关联申请","查看申请 A-$id  ›"){booking(id)}
            else if(!pass)info("身份结果","未确认身份")
        }
        body.addView(row().apply {
            setPadding(dp(2),dp(13),0,0)
            addView(text("核验过程",16,ink,true),weight())
            if((details.optJSONArray("tasks")?.length() ?: 0)>0)
                addView(button("任务时间线  ›"){dialog.dismiss();timeline()}.apply {background=surface(paper)})
            else addView(text("未保存任务时间线",12,muted))
        },-1,-2)
        fun score(key:String)=if(record.containsKey(key))fmt("%.3f",record.getDouble(key)) else "—"
        card().apply {
            if(!pass)addView(text(when(record.getString("decision")){
                "live_failed" -> "请本人正对镜头，保持面部清晰、光线均匀。"
                "timeout" -> "规定时间内未完成采集，请保持单人正脸入镜。"
                else -> "请检查本人是否已录入，再重新核验。"
            },13,red,true).apply {pad(2,10)})
            if(pass) {
                addView(row().apply {
                    pad(0,12)
                    val frames=if(details.has("valid_frames"))details.optInt("valid_frames").toString()+" / 3" else "—"
                    for((key,value) in listOf("平均活体分数" to score("score"),"平均身份分数" to score("similarity"),"一致确认帧" to frames)){
                        if(childCount>0)addView(View(host).apply {setBackgroundColor(pale)},dp(1),dp(42))
                        addView(col().apply {
                            gravity=Gravity.CENTER_HORIZONTAL
                            addView(text(key,12,muted),-2,-2)
                            addView(text(value,19,ink,true).apply {setPadding(0,dp(8),0,0)},-2,-2)
                        },weight())
                    }
                },-1,-2)
            } else if(details.has("last_live_score"))info("最近活体分数",fmt("%.3f",details.optDouble("last_live_score")))
            addView(text("分数是模型输出，不代表身份为真的概率。",12,muted)
                .apply {gravity=Gravity.CENTER;pad(0,9)},-1,-2)
        }
        if(details.has("version")) {
            val panel=card()
            val extra=col().apply {
                isVisible=false
                info("活体观测帧",details.optInt("live_observations").toString())
                if(!pass) {
                    info("一致确认帧",details.optInt("valid_frames").toString()+" / 3")
                    if(record.containsKey("score"))info("活体分数",score("score"))
                    if(record.containsKey("similarity"))info("身份分数",score("similarity"))
                } else if(details.has("last_live_score"))info("最近活体分数",fmt("%.3f",details.optDouble("last_live_score")))
                if(details.has("live_threshold"))info("当时活体阈值",fmt("%.2f",details.optDouble("live_threshold")))
                if(details.has("identity_threshold"))info("当时身份阈值",fmt("%.2f",details.optDouble("identity_threshold")))
                info("最后采集条件",details.optString("quality_hint","未记录"))
                addView(text(details.optString("quality_checklist"),13,muted).apply {pad(0,9)})
            }
            panel.addView(text("查看采样帧与判定条件  ›",14,ink,true).apply {
                minimumHeight=dp(44);gravity=Gravity.CENTER_VERTICAL;isFocusable=true;background=surface()
                setOnClickListener {
                    extra.isVisible=!extra.isVisible
                    text=if(extra.isVisible)"收起采样详情  ↑" else "查看采样帧与判定条件  ›"
                }
            },-1,-2)
            panel.addView(extra,-1,-2)
        }
        body.addView(row().apply {
            pad(0,20)
            addView(button("独立核验一次",!pass){dialog.dismiss();retry()},weight())
            addView(View(host),dp(9),1)
            addView(button("导出本次核验 PDF",pass){
                com.faceoslab.app.report.ReportActivity.single(host,requireNotNull(record.getString("record_id")))
            }.apply { id=R.id.record_pdf },weight().apply {weight=1.23f})
        },-1,-2)
        show(true)
    }
}
