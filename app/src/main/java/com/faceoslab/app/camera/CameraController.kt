package com.faceoslab.app.camera

import android.content.Context
import android.util.Size
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors

class CameraController(private val context: Context, private val owner: LifecycleOwner,
    private val preview: PreviewView, private val frames: FrameProducer,
    private val error: (String)->Unit) : AutoCloseable {
    private val executor=Executors.newSingleThreadExecutor { r->Thread(r,"oslab-camera") }
    private var provider: ProcessCameraProvider?=null
    private var closed=false
    fun start() {
        val future=ProcessCameraProvider.getInstance(context)
        future.addListener({
            if(closed) return@addListener
            try {
                provider=future.get()
                if(!provider!!.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) { error("设备没有可用前置摄像头");return@addListener }
                val p=Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val a=ImageAnalysis.Builder().setTargetResolution(Size(640,480))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                a.setAnalyzer(executor) { image->frames.analyze(image) }
                // Shared ViewPort ensures cropRect and PreviewView describe the same field of view.
                val viewport=preview.viewPort ?: throw IllegalStateException("预览尺寸尚未就绪 请重新启动")
                val group=UseCaseGroup.Builder().setViewPort(viewport).addUseCase(p).addUseCase(a).build()
                provider!!.bindToLifecycle(owner,CameraSelector.DEFAULT_FRONT_CAMERA,group)
            } catch(e: Exception) { error(e.message ?: "相机启动失败") }
        },ContextCompat.getMainExecutor(context))
    }
    override fun close() { closed=true;provider?.unbindAll();executor.shutdown() }
}
