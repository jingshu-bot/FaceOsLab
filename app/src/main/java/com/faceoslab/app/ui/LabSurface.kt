package com.faceoslab.app.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.view.*
import android.widget.*
import androidx.lifecycle.*

/** Shared layout primitives for the lab pages and contextual actions. */
internal open class LabSurface(activity:Activity):RecordViews(activity) {
    val paper=0xfff7f5fc.toInt()
    fun LinearLayout.gap(h:Int=10)=addView(Space(host),1,dp(h))
    fun LinearLayout.line()=addView(View(host).apply { setBackgroundColor(0xffeeeaf5.toInt()) },-1,dp(1))
    fun LinearLayout.block(tint:Int=white,build:LinearLayout.()->Unit) = col().also {
        it.background=rounded(tint,19);it.pad(16,12)
        if(tint==white)it.softShadow()
        addView(it,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(11)})
        it.build()
    }
    fun LinearLayout.note(s:String,c:Int=muted)=text(s,13,c).also {
        it.setLineSpacing(dp(3).toFloat(),1f);it.pad(0,6);addView(it)
    }
    fun LinearLayout.pair(key:String,value:String,c:Int=purple)=row().also {
        it.pad(0,9);it.addView(text(key,14,ink,true),weight())
        it.addView(text(value,13,c,true).apply {maxWidth=host.resources.displayMetrics.widthPixels/2})
        addView(it)
    }
    fun action(s:String,primary:Boolean=false,danger:Boolean=false,click:()->Unit)=Button(host,null,0).apply {
        text=s;isAllCaps=false;textSize=15f;setTypeface(typeface,1);pad(10,8)
        minWidth=0;minimumWidth=0;minimumHeight=dp(49);gravity=Gravity.CENTER
        stateListAnimator=null
        setTextColor(android.content.res.ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),
            intArrayOf(0xff9f99ae.toInt(),if(danger)red else if(primary)white else purple)))
        background=surface(if(danger)0xffffedf1.toInt() else if(primary)purple else pale)
        setOnClickListener {click()}
    }
    fun tab(s:String,click:()->Unit)=action(s,click=click).apply {
        background=surface(white,22);minimumHeight=dp(39);textSize=13f;pad(12,6)
    }
    fun LinearLayout.bar(title:String,back:()->Unit,end:View?=null,dark:Boolean=false) {
        addView(row().apply {
            val c=if(dark)white else ink
            addView(action("‹",click=back).apply {
                background=null;setTextColor(c);textSize=31f;pad(0,0);gravity=Gravity.START or Gravity.CENTER_VERTICAL
                contentDescription="返回"
            },dp(34),dp(48))
            addView(text(title,20,c,true),weight())
            if(end!=null)addView(end)
        });gap()
    }
    fun tabs(labels:List<String>,selected:Int,change:(Int)->Unit)=row().apply {
        background=rounded(0xffeeeaf7.toInt(),14);pad(3,3)
        fun mark(idx:Int) {
            repeat(childCount) {
                val b=getChildAt(it) as TextView
                b.isSelected=it==idx;b.background=surface(if(b.isSelected)white else 0,11)
                b.setTextColor(if(b.isSelected)purple else muted)
            }
        }
        labels.forEachIndexed { i,label ->
            addView(action(label){ mark(i);change(i) }.apply {pad(2,6);minimumHeight=dp(38);textSize=13f},weight())
        }
        mark(selected)
    }
    fun LinearLayout.meter(fraction:Double,c:Int=purple)=addView(LinearLayout(host).apply {
        background=rounded(pale)
        addView(View(host).apply {background=rounded(c)},LinearLayout.LayoutParams(0,-1,fraction.coerceIn(0.0,1.0).toFloat()))
        weightSum=1f
    },-1,dp(7))

    inner class Panel(val title:String,val full:Boolean=false,val closeLabel:String="取消") {
        val dialog=Dialog(host,android.R.style.Theme_Material_Light_Dialog_NoActionBar)
        val body=col()
        val foot=col()
        val scroll=ScrollView(host)
        val top=col()
        fun close()=dialog.dismiss()
        init {
            val box=col().apply {background=rounded(if(full)paper else white,if(full)0 else 26);clipToOutline=true}
            top.pad(19,10)
            if(full)top.bar(title,::close)
            else {
                top.addView(View(host).apply {background=rounded(0xffdbd2ea.toInt())},
                    LinearLayout.LayoutParams(dp(38),dp(4)).apply {gravity=Gravity.CENTER_HORIZONTAL})
                top.gap()
                top.addView(row().apply {
                    addView(text(title,20,ink,true),weight())
                    if(closeLabel.isNotEmpty())addView(tab(closeLabel,::close))
                })
            }
            box.addView(top)
            body.setPadding(dp(18),0,dp(18),dp(14))
            scroll.addView(body,-1,-2);scroll.isVerticalScrollBarEnabled=false
            box.addView(scroll,LinearLayout.LayoutParams(-1,if(full)0 else -2,1f))
            box.addView(foot)
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            dialog.setContentView(box)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(0));setGravity(if(full)Gravity.CENTER else Gravity.BOTTOM)
                setLayout(-1,if(full)-1 else -2)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            dialog.setCanceledOnTouchOutside(!full)
        }
        fun show():Dialog {
            if(foot.childCount>0)foot.pad(18,14)
            val lifecycle=(host as? LifecycleOwner)?.lifecycle
            val observer=object:DefaultLifecycleObserver {
                override fun onDestroy(owner:LifecycleOwner)=close()
            }
            lifecycle?.addObserver(observer)
            top.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v:View) {}
                override fun onViewDetachedFromWindow(v:View) { lifecycle?.removeObserver(observer) }
            })
            dialog.show()
            return dialog
        }
    }

    fun choose(title:String,options:List<Pair<String,String>>,current:Int,help:String="",
               confirm:String?=null,change:(Int)->Unit):Dialog {
        val p=Panel(title)
        var pick=current
        val accept=action(confirm.orEmpty(),true){p.close();change(pick)}
        if(confirm!=null)p.foot.addView(accept)
        fun render():Unit=with(p.body) {
            removeAllViews()
            options.forEachIndexed { i,(name,desc) ->
                val selected=i==pick
                val c=if(selected)purple else muted
                addView(row().apply {
                    pad(15,14);background=rounded(if(selected)0xfff4efff.toInt() else paper,16).apply {
                        setStroke(dp(1),if(selected)purple else pale)
                    }
                    isSelected=selected
                    addView(col().apply {
                        addView(text(name,15,if(selected)purple else ink,true))
                        if(desc.isNotBlank()){gap(5);addView(text(desc,12,muted))}
                    },weight())
                    addView(text(if(selected)"  ●" else "  ○",19,c))
                    setOnClickListener {
                        if(confirm==null){p.close();change(i)}
                        else {pick=i;render()}
                    }
                });gap()
            }
            if(help.isNotBlank())note(help)
            if(confirm=="使用")accept.text="使用"+options[pick].first
        }
        render();return p.show()
    }
    fun confirm(title:String,message:String,details:List<Pair<String,String>>,ok:String,cancel:String,
                danger:Boolean=true,run:()->Unit):Dialog {
        val p=Panel(title,closeLabel="")
        p.body.apply {
            note(message);gap()
            if(details.isNotEmpty())block(paper){details.forEach { (name,desc)->pair(name,desc) }}
        }
        p.foot.addView(row().apply {
            addView(action(if(danger)ok else cancel,false,danger){p.close();if(danger)run()},weight())
            addView(Space(host),dp(9),1)
            addView(action(if(danger)cancel else ok,true){p.close();if(!danger)run()},weight())
        })
        return p.show()
    }
}
