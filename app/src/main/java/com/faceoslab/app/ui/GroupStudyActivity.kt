package com.faceoslab.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.faceoslab.app.ai.*
import com.faceoslab.app.camera.FrameTransform
import com.faceoslab.app.data.FaceStore
import java.util.Locale
import java.util.concurrent.Executors

/** Read-only experiment. Never sends verification events or persists camera frames. */
class GroupStudyActivity:ComponentActivity() {
    private val worker=Executors.newSingleThreadExecutor {Thread(it,"oslab-group")}
    private var camera:ProcessCameraProvider?=null
    private var analysis:ImageAnalysis?=null
    private var detector:ScrfdDetector?=null
    private var pad:MiniFasLiveness?=null
    private var encoder:EdgeFaceRecognizer?=null
    private var probe:ScaleProbe?=null
    @Volatile private var generation=0
    private lateinit var preview:PreviewView
    private lateinit var overlay:Marks
    private lateinit var status:TextView
    private lateinit var rows:TextView
    private lateinit var toggle:Button
    private var active=false
    private val purple=0xff6841ad.toInt()
    private val grant=registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if(it)begin() else status.text="需要相机权限才能实验"
    }
    private fun dp(v:Int)=(resources.displayMetrics.density*v).toInt()
    private fun label(s:String,size:Int)=TextView(this).apply {
        text=s;textSize=size.toFloat();setTextColor(0xff30283f.toInt());setPadding(dp(6),dp(6),dp(6),dp(6))
    }
    private fun fmt(x:Float)=String.format(Locale.ROOT,"%.2f",x)
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val layout=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setBackgroundColor(0xfff6f3fb.toInt())
            setPadding(dp(16),dp(8),dp(16),dp(12))
        }
        layout.setOnApplyWindowInsetsListener {v,i->
            v.setPadding(dp(16),dp(8)+i.systemWindowInsetTop,dp(16),dp(12)+i.systemWindowInsetBottom);i
        }
        val header=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        header.addView(label("‹  返回",16).apply {setTextColor(purple);setOnClickListener {finish()}})
        header.addView(label("多人识别实验",21).apply {setTypeface(null,Typeface.BOLD)})
        layout.addView(header)
        layout.addView(label("最多分析 4 张脸 · 仅读取本机档案，不写核验记录",12))
        preview=PreviewView(this).apply {implementationMode=PreviewView.ImplementationMode.COMPATIBLE}
        overlay=Marks()
        layout.addView(FrameLayout(this).apply {
            background=GradientDrawable().apply {setColor(0xff292338.toInt());cornerRadius=dp(20).toFloat()}
            clipToOutline=true;addView(preview,-1,-1);addView(this@GroupStudyActivity.overlay,-1,-1)
        },LinearLayout.LayoutParams(-1,0,1f))
        status=label("请征得入镜者同意后开始",15).apply {setTextColor(purple)}
        layout.addView(status)
        rows=label("",13)
        layout.addView(ScrollView(this).apply {addView(rows)},-1,dp(112))
        toggle=Button(this).apply {
            textSize=16f;setTextColor(Color.WHITE)
            background=GradientDrawable().apply {setColor(purple);cornerRadius=dp(17).toFloat()}
            setOnClickListener {
                if(active)stopStudy()
                else if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)begin()
                else grant.launch(Manifest.permission.CAMERA)
            }
        }
        layout.addView(toggle,-1,dp(48))
        setContentView(layout)
        stopStudy("等待开始")
    }
    private fun stopStudy(message:String="实验已停止") {
        generation++;active=false
        analysis?.clearAnalyzer();camera?.unbindAll();analysis=null
        overlay.show(emptyList(),1,1)
        status.text=message;toggle.text="开始实验"
        rows.text="按检测置信度选取前四张脸。分别计算 2.7 倍和 4 倍裁剪的活体分数，取较低分。视野相近时只算一次。活体低于 0.70 时不显示姓名。"
    }
    private fun begin() {
        if(active||isFinishing)return
        active=true;toggle.text="停止实验";status.text="正在准备相机";rows.text=""
        val id=++generation
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            if(generation!=id)return@addListener
            try {
                val provider=future.get()
                camera=provider
                val p=Preview.Builder().build().also {it.setSurfaceProvider(preview.surfaceProvider)}
                val a=ImageAnalysis.Builder().setTargetResolution(android.util.Size(960,720))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis=a
                a.setAnalyzer(worker) {image->process(image,id)}
                provider.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,UseCaseGroup.Builder()
                    .setViewPort(requireNotNull(preview.viewPort)).addUseCase(p).addUseCase(a).build())
            } catch(e:Exception){stopStudy("相机未就绪，请重试")}
        },ContextCompat.getMainExecutor(this))
    }
    private fun process(image:ImageProxy,id:Int) {
        var bitmap:Bitmap?=null
        try {
            if(generation!=id)return
            val start=System.nanoTime()
            val img=FrameTransform.upright(image.toBitmap(),image.cropRect,image.imageInfo.rotationDegrees)
            bitmap=img
            val det=detector?:ScrfdDetector(this).also {detector=it}
            val model=probe?:ScaleProbe(pad?:MiniFasLiveness(this,false).also {pad=it},
                encoder?:EdgeFaceRecognizer(this).also {encoder=it},FaceStore(this).templates()).also {probe=it}
            val faces=det.detect(img)
            val results=faces.take(4).sortedByDescending {it.left}.map {model.evaluate(img,it)}
            val w=img.width;val h=img.height
            val ms=(System.nanoTime()-start)/1000000
            runOnUiThread {
                if(generation==id) {
                    overlay.show(results,w,h)
                    status.text="检测 ${faces.size} 人   ·   分析 ${results.size} 人   ·   $ms ms"
                    rows.text=if(results.isEmpty())"请进入取景框，保持正脸" else results.mapIndexed {i,r->
                        val name=if(r.fused<.70f)"活体未通过" else r.identity.take(7)
                        val sim=if(r.fused>=.70f && r.similarity>=0)"  相似 ${fmt(r.similarity)}" else ""
                        "${i+1}  $name   活体 ${fmt(r.near)}/${r.wide?.let(::fmt)?:"—"}$sim"
                    }.joinToString("\n")
                }
            }
        } catch(e:Exception) {
            runOnUiThread {if(id==generation)stopStudy("图像分析失败，请重新开始")}
        } finally {bitmap?.recycle();image.close()}
    }
    override fun onStop(){stopStudy();super.onStop()}
    override fun onDestroy(){
        worker.execute {detector?.close();pad?.close();encoder?.close()}
        worker.shutdown();super.onDestroy()
    }
    private inner class Marks:View(this@GroupStudyActivity) {
        private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeWidth=dp(2).toFloat();textSize=dp(14).toFloat()}
        private var items=listOf<ScaleProbe.Result>()
        private var w=1
        private var h=1
        fun show(data:List<ScaleProbe.Result>,width:Int,height:Int) {items=data;w=width;h=height;invalidate()}
        override fun onDraw(canvas:Canvas) {
            val scale=maxOf(width.toFloat()/w,height.toFloat()/h)
            val dx=(width-w*scale)/2;val dy=(height-h*scale)/2
            items.forEachIndexed {i,r->
                val f=r.face
                val box=RectF(dx+(w-f.right)*scale,dy+f.top*scale,dx+(w-f.left)*scale,dy+f.bottom*scale)
                pen.color=Color.WHITE;pen.style=Paint.Style.STROKE
                canvas.drawRoundRect(box,18f,18f,pen)
                pen.style=Paint.Style.FILL;pen.color=purple
                canvas.drawCircle(box.left,box.top,dp(13).toFloat(),pen)
                pen.color=Color.WHITE;pen.textAlign=Paint.Align.CENTER
                canvas.drawText((i+1).toString(),box.left,box.top+dp(5),pen)
            }
        }
    }
}
