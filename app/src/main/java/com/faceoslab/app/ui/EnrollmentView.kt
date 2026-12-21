package com.faceoslab.app.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.camera.view.PreviewView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.faceoslab.app.R
import com.faceoslab.app.ai.QualityRules
import com.faceoslab.app.data.PersonAvatar
import java.util.concurrent.Executor

/** Registration owns the preview while visible. Only model events advance the steps. */
class EnrollmentView(
    private val host:Activity, private val disk:Executor, private val back:()->Unit,
    private val start:(String)->Unit, private val verify:()->Unit
) {
    private val ink=Color.rgb(40,37,65)
    private val muted=Color.rgb(107,103,136)
    private val purple=Color.rgb(114,75,193)
    private val lilac=Color.rgb(232,225,250)
    private val white=Color.WHITE
    private val shell=host.findViewById<FrameLayout>(R.id.people_shell)
    private val peopleList=host.findViewById<View>(R.id.peoplePage)
    private val nav=host.findViewById<View>(R.id.nav_people).parent as View
    private val scroll=ScrollView(host).apply {
        isFillViewport=true
        isVerticalScrollBarEnabled=false
        isSaveEnabled=false
    }
    private val body=column().apply {setPadding(dp(9),0,dp(9),dp(12))}
    private val steps=mutableListOf<Pair<TextView,TextView>>()
    private val links=mutableListOf<View>()
    private val checks=mutableListOf<TextView>()
    private lateinit var title:TextView
    private lateinit var hint:TextView
    private lateinit var direction:TextView
    private lateinit var foot:TextView
    private val resetNotice=Runnable { if(camera!=null)showStepNumber() }
    private var current=-1
    private var name=""
    private var input:EditText?=null
    private var consent:CheckBox?=null
    private var warningText:TextView?=null
    private var savedAvatar=false
    val showing get()=scroll.parent!=null
    var camera:PreviewView?=null
        private set

    private fun dp(n:Int)=(n*host.resources.displayMetrics.density+.5f).toInt()
    private fun column()=LinearLayout(host).apply {orientation=LinearLayout.VERTICAL}
    private fun row()=LinearLayout(host).apply {gravity=Gravity.CENTER_VERTICAL}
    private fun text(s:String,size:Int=14,color:Int=ink,bold:Boolean=false)=TextView(host).apply {
        text=s;textSize=size.toFloat();setTextColor(color)
        if(bold)setTypeface(typeface,Typeface.BOLD)
        gravity=Gravity.CENTER_VERTICAL
    }
    private fun middle(s:String,size:Int=14,color:Int=ink,bold:Boolean=false)=text(s,size,color,bold).apply {gravity=Gravity.CENTER}
    private fun icon(res:Int)=ImageView(host).apply {setImageResource(res);scaleType=ImageView.ScaleType.FIT_CENTER}
    private fun shape(c:Int,r:Int=18,edge:Int?=null,stroke:Int=1)=GradientDrawable().apply {
        setColor(c);cornerRadius=dp(r).toFloat();edge?.let {setStroke(dp(stroke),it)}
    }
    private fun LinearLayout.item(view:View,width:Int=-1,height:Int=-2,weight:Float=0f) {
        addView(view,LinearLayout.LayoutParams(if(width<0)width else dp(width),if(height<0)height else dp(height),weight))
    }
    private fun LinearLayout.space(size:Int,flex:Boolean=false)=item(Space(host),1,size,if(flex)1f else 0f)
    private fun card()=column().apply {
        background=shape(white,20);setPadding(dp(16),dp(16),dp(16),dp(16));elevation=dp(2).toFloat()
    }
    private fun action(label:String,primary:Boolean=false,click:()->Unit)=Button(host,null,0,android.R.attr.borderlessButtonStyle).apply {
        text=label;gravity=Gravity.CENTER;isAllCaps=false;minWidth=0;minimumWidth=0;minimumHeight=dp(46);textSize=if(primary)16f else 14f
        setPadding(dp(6),dp(8),dp(6),dp(8));setTextColor(if(primary)white else purple)
        if(primary) {background=shape(purple,16);setTypeface(typeface,Typeface.BOLD)}
        setOnClickListener {click()}
    }
    private fun hideKeyboard() {
        host.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(scroll.windowToken,0)
        input?.clearFocus()
    }
    fun close() {
        scroll.removeCallbacks(resetNotice)
        if(!showing)return
        hideKeyboard();shell.removeView(scroll);body.removeAllViews()
        peopleList.isVisible=true
        camera=null;input=null;consent=null;warningText=null;steps.clear();checks.clear()
    }
    private fun page(label:String,cancel:Boolean=false,showNavigation:Boolean=false) {
        scroll.removeCallbacks(resetNotice)
        if(!showing) {
            peopleList.isVisible=false
            if(scroll.childCount==0)scroll.addView(body,FrameLayout.LayoutParams(-1,-2))
            shell.addView(scroll,FrameLayout.LayoutParams(-1,-1))
        } else hideKeyboard()
        nav.isVisible=showNavigation
        scroll.layoutParams=FrameLayout.LayoutParams(-1,-1).apply {
            setMargins(dp(12),dp(12),dp(12),if(showNavigation)
                (peopleList.layoutParams as FrameLayout.LayoutParams).bottomMargin else dp(12))
        }
        camera=null;input=null;consent=null;warningText=null;steps.clear();checks.clear()
        body.removeAllViews();scroll.scrollTo(0,0)
        val toolbar=row()
        toolbar.item(ImageButton(host,null,0,android.R.attr.borderlessButtonStyle).apply {
            setImageResource(R.drawable.fol_ic_back);contentDescription="返回";setOnClickListener {back()}
        },42,48)
        toolbar.item(text(label,18,ink,true),0,-2,1f)
        if(cancel)toolbar.item(action("取消",click=back),60)
        body.item(toolbar)
    }
    fun form(initial:String="",agreed:Boolean=false,warning:String="") {
        page("注册身份",showNavigation=warning.isNotBlank())
        body.space(12,true)
        val hero=row().apply {
            setBackgroundResource(R.drawable.fol_glass_hero)
            setPadding(dp(18),dp(15),dp(8),dp(15))
        }
        hero.item(column().apply {
            item(text("录入我的人脸",21,ink,true));space(10)
            item(text("跟随提示采集三个角度",13,muted));space(4)
            item(text("完成后即可刷脸核验",13,muted))
        },0,-2,1f)
        hero.item(icon(R.drawable.fol_hero_face_portal),100,108)
        body.item(hero);body.space(17,true)
        body.item(text("姓名",14,ink,true));body.space(7)
        val field=row().apply {background=shape(white,14,purple);setPadding(dp(15),0,dp(15),0)}
        val counter=text("${initial.length} / 32",13,muted)
        val error=text(warning,13,Color.rgb(173,49,75)).apply {isVisible=warning.isNotBlank()}
        warningText=error
        val edit=EditText(host).apply {
            background=null;hint="请输入姓名";textSize=16f;setSingleLine(true);setTextColor(ink);setHintTextColor(muted)
            setPadding(0,dp(12),0,dp(12));minHeight=dp(54);imeOptions=EditorInfo.IME_ACTION_DONE
            filters=arrayOf(InputFilter.LengthFilter(32));setText(initial);setSelection(length())
            doAfterTextChanged {counter.text="${it?.length ?: 0} / 32";error.isVisible=false}
        }
        input=edit;field.item(edit,0,-2,1f);field.item(counter,-2)
        body.item(field);body.item(error);body.space(16,true)
        val info=card()
        info.item(text("录入前请准备",15,ink,true))
        listOf(R.drawable.fol_color_camera to "单人入镜，保持光线均匀",
            R.drawable.fol_color_scan to "先正脸，再按箭头轻轻转头",
            R.drawable.fol_color_shield to "仅在本机保存，不录制视频").forEach {(res,label)->
            info.space(12)
            info.item(row().apply {item(icon(res),22,22);item(Space(host),12,1);item(text(label,13,muted))})
        }
        body.item(info);body.space(14,true)
        val agree=CheckBox(host).apply {
            text="我同意在本机保存人脸特征和头像";textSize=13f;setTextColor(ink)
            isChecked=agreed;minHeight=dp(48);buttonTintList=android.content.res.ColorStateList.valueOf(purple)
        }
        consent=agree;body.item(agree);body.space(8)
        val submit=action("开始人脸录入",true) {
            val value=edit.text.toString().trim()
            if(value.isEmpty()) {
                error.text="请输入姓名";error.isVisible=true;edit.requestFocus()
            } else if(value=="未知身份" || value.startsWith("公开样例 · ")) {
                error.text="该名称由系统保留，请输入其他姓名";error.isVisible=true;edit.requestFocus()
            } else if(agree.isChecked)start(value)
        }
        fun enable() {submit.isEnabled=agree.isChecked;submit.alpha=if(agree.isChecked)1f else .48f}
        agree.setOnCheckedChangeListener {_,_->enable()};enable()
        body.item(submit);body.space(10,true)
    }

    private fun steps(parent:LinearLayout) {
        val track=FrameLayout(host)
        val bar=row()
        val labels=row()
        for(label in listOf("正脸","向左轻转","向右轻转")) {
            val number=middle("",14,white,true)
            val item=middle(label,13,muted,true)
            steps.add(number to item)
            bar.item(FrameLayout(host).apply {
                addView(number,FrameLayout.LayoutParams(dp(29),dp(29),Gravity.CENTER))
            },0,31,1f)
            labels.item(item,0,-2,1f)
        }
        val line=row()
        links.clear()
        line.item(Space(host),0,2,1f)
        repeat(2) {
            val segment=View(host)
            links.add(segment)
            line.item(segment,0,2,2f)
        }
        line.item(Space(host),0,2,1f)
        track.addView(line,FrameLayout.LayoutParams(-1,-2,Gravity.CENTER))
        track.addView(bar)
        parent.item(track);parent.space(6);parent.item(labels)
    }
    private fun mark(step:Int) {
        links.forEachIndexed {i,v->v.setBackgroundColor(if(i<step)purple else lilac)}
        steps.forEachIndexed {i,(number,label)->
            val c=if(i<=step)purple else muted
            number.text=if(i<step)"✓" else (i+1).toString()
            number.background=shape(if(i<step)purple else white,32,c,if(i==step)2 else 1)
            number.setTextColor(if(i<step)white else c)
            label.setTextColor(c)
        }
    }
    fun capture(value:String) {
        name=value
        page("人脸录入",true)
        body.space(10,true);steps(body);body.space(15,true)
        title=middle("",23,ink,true).apply { accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE }
        hint=middle("",14,muted).apply {minLines=2}
        body.item(title);body.space(5);body.item(hint);body.space(8,true)
        val frame=FrameLayout(host)
        val side=minOf(284,host.resources.configuration.screenWidthDp-76,
            (host.resources.configuration.screenHeightDp-365).coerceAtLeast(194))
        val lens=PreviewView(host).apply {
            implementationMode=PreviewView.ImplementationMode.COMPATIBLE
            scaleType=PreviewView.ScaleType.FILL_CENTER
        }
        val circle=FrameLayout(host).apply {
            background=shape(ink,side)
            clipToOutline=true
            addView(lens,FrameLayout.LayoutParams(-1,-1))
        }
        frame.addView(View(host).apply {background=shape(white,side,lilac,8)},
            FrameLayout.LayoutParams(dp(side),dp(side),Gravity.CENTER))
        frame.addView(circle,FrameLayout.LayoutParams(dp(side-24),dp(side-24),Gravity.CENTER))
        direction=middle("",27,white,true).apply {background=shape(purple,40,white,3)}
        frame.addView(direction,FrameLayout.LayoutParams(dp(49),dp(49),Gravity.CENTER_VERTICAL))
        body.addView(frame,LinearLayout.LayoutParams(dp(side+42),dp(side)).apply {gravity=Gravity.CENTER_HORIZONTAL})
        camera=lens
        body.space(16,true)
        val panel=card()
        val quality=row()
        for(label in listOf("单人入镜","距离合适","光线合适")) {
            val check=middle("·",15,muted,true)
            checks.add(check)
            quality.item(column().apply {
                gravity=Gravity.CENTER_HORIZONTAL
                item(check,22,22);space(6);item(middle(label,13))
            },0,-2,1f)
        }
        panel.item(quality);body.item(panel);body.space(14,true)
        foot=middle("",13,muted)
        body.item(foot);body.space(10,true)
        advance(0)
    }
    fun advance(step:Int) {
        if(camera==null)return
        current=step;mark(step)
        title.text=listOf("请正对摄像头","请向画面左侧轻转","请向画面右侧轻转")[step]
        direction.isVisible=step>0
        direction.text=if(step==1)"←" else "→"
        (direction.layoutParams as FrameLayout.LayoutParams).gravity=Gravity.CENTER_VERTICAL or
            (if(step==1)Gravity.START else Gravity.END)
        direction.requestLayout()
        scroll.removeCallbacks(resetNotice)
        showStepNumber()
        quality(null)
    }
    private fun showStepNumber() {
        foot.text="第 ${current+1} 步，共 3 步  ·  达标后自动采集"
    }
    fun quality(report:QualityRules.Report?) {
        if(camera==null)return
        val single=report?.count==1
        val states=listOf(single,single && report?.distance==true,single && report?.light==true)
        checks.forEachIndexed {i,v->
            val ok=states[i]
            val value=if(ok)"✓" else "–"
            if(v.text!=value) {
                v.text=value
                v.background=shape(if(ok)Color.rgb(220,248,239) else lilac,20)
                v.setTextColor(if(ok)Color.rgb(17,127,101) else muted)
            }
        }
        val message=when {
            report==null -> if(current==0)"请将面部放在圆框内" else "让鼻尖朝向箭头，保持片刻"
            !single || !report.distance || !report.light || !report.sharp -> report.hint
            !QualityRules.poseMatches(report.yaw,current) && current>0 -> "让鼻尖朝向箭头，保持片刻"
            !report.pose -> "保持头部端正，眼睛尽量水平"
            else -> "请保持稳定，正在采集"
        }
        if(hint.text!=message)hint.text=message
    }
    fun notice(message:String) {
        if(camera==null)return
        foot.text=message
        scroll.removeCallbacks(resetNotice)
        scroll.postDelayed(resetNotice,2500)
    }
    fun done(value:String,avatar:Boolean) {
        name=value;savedAvatar=avatar
        page("注册身份")
        body.space(25,true)
        val seal=FrameLayout(host).apply {
            background=shape(lilac,60)
            addView(middle("✓",42,white,true).apply {background=shape(purple,50)},
                FrameLayout.LayoutParams(dp(74),dp(74),Gravity.CENTER))
        }
        body.addView(seal,LinearLayout.LayoutParams(dp(96),dp(96)).apply {gravity=Gravity.CENTER_HORIZONTAL})
        body.space(18);body.item(middle("身份录入成功",26,ink,true))
        body.space(10);body.item(middle("下次使用设备时，可以直接刷脸核验",14,muted))
        body.space(22,true)
        val info=card()
        val portrait=icon(R.drawable.fol_color_profile).apply {
            background=shape(lilac,64);clipToOutline=true;scaleType=ImageView.ScaleType.CENTER_CROP
        }
        if(avatar)disk.execute {
            val image=PersonAvatar.load(host,value)
            host.runOnUiThread {if(image!=null)portrait.setImageBitmap(image)}
        }
        info.item(row().apply {
            item(portrait,62,62);item(Space(host),14,1)
            item(column().apply {
                item(text(name,19,ink,true));space(6)
                item(text(if(avatar)"头像和特征已保存到本机" else "特征已保存，头像使用默认图标",13,muted))
            },0,-2,1f)
        })
        info.space(17);info.item(View(host).apply {setBackgroundColor(lilac)},-1,1);info.space(16)
        steps(info);mark(3);body.item(info)
        body.space(19,true);body.item(middle("可在「人员」中查看或删除档案",13,muted))
        body.space(20,true);body.item(action("立即核验",true) {close();verify()})
        body.space(6);body.item(action("返回人员列表",click=back));body.space(6)
    }
    fun save(out:Bundle) {
        if(!showing)return
        out.putString("registration_name",input?.text?.toString() ?: name)
        out.putBoolean("registration_done",camera==null && input==null)
        out.putBoolean("registration_avatar",savedAvatar)
        out.putBoolean("registration_consent",consent?.isChecked==true)
        warningText?.takeIf {it.isVisible}?.let {out.putString("registration_warning",it.text.toString())}
    }
    fun restore(out:Bundle?) {
        val value=out?.getString("registration_name") ?: return
        if(out.getBoolean("registration_done"))done(value,out.getBoolean("registration_avatar"))
        else form(value,out.getBoolean("registration_consent"),if(out.getBoolean("enrollment_active"))"录入已中断，请重新开始"
            else out.getString("registration_warning").orEmpty())
    }
}
