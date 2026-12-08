package com.faceoslab.app.ai

import kotlin.math.abs
import kotlin.math.sqrt

/** Five-point coarse pose and image-quality heuristics, not a gaze/3D pose estimator. */
object QualityRules {
    data class Report(val count: Int,val distance: Boolean=false,val pose: Boolean=false,
        val sharp: Boolean=false,val light: Boolean=false,val yaw: Float=0f,
        val brightness: Double=0.0,val texture: Double=0.0,val hint: String="等待单人入镜") {
        val accepted get()=count==1 && distance && pose && sharp && light
        fun checklist()=listOf(
            "${if(count==1) "✓" else "○"} 单人入镜",
            "${if(distance) "✓" else "○"} 距离合适",
            "${if(pose) "✓" else "○"} 朝向合适（粗略判断）",
            "${if(sharp) "✓" else "○"} 画面清晰",
            "${if(light) "✓" else "○"} 亮度合适"
        ).joinToString("   ")
    }
    fun poseMatches(yaw: Float,step: Int): Boolean=when(step) {
        1 -> yaw in .12f.. .48f // Front preview is mirrored; positive source yaw points preview-left.
        2 -> yaw in -.48f.. -.12f
        else -> abs(yaw)<=.13f
    }
    fun evaluate(count: Int,widthRatio: Float,eyeDx: Float,eyeDy: Float,yaw: Float,
        brightness: Double,texture: Double,step: Int=-1): Report {
        if(count!=1) return Report(count,hint=if(count==0) "未发现人脸，请正对摄像头" else "只允许一人入镜，请其他人员离开")
        val distance=widthRatio in .18f.. .78f
        val pose=eyeDx>1 && abs(eyeDy)/eyeDx<.25f && poseMatches(yaw,step)
        val sharp=texture>=35.0;val light=brightness in 40.0..220.0
        val hint=when {
            !distance -> if(widthRatio<.18f) "请靠近一些" else "请稍微远离摄像头"
            !light -> "请调整光线，避免过暗或过曝"
            !sharp -> "画面不够清晰，请保持稳定并擦拭镜头"
            !pose -> instruction(step)
            else -> "采集条件合适，请保持稳定"
        }
        return Report(count,distance,pose,sharp,light,yaw,brightness,texture,hint)
    }
    fun instruction(step: Int)=when(step) {
        1 -> "← 轻微转头，让鼻尖朝预览画面的左侧"
        2 -> "轻微转头，让鼻尖朝预览画面的右侧 →"
        else -> "请保持正脸，眼睛尽量水平"
    }
    fun lumaTexture(rgb: ByteArray,size: Int): Pair<Double,Double> {
        require(rgb.size==size*size*3 && size>=3)
        val luma=DoubleArray(size*size) { i ->
            .299*(rgb[i*3].toInt() and 255)+.587*(rgb[i*3+1].toInt() and 255)+.114*(rgb[i*3+2].toInt() and 255)
        }
        var sum=0.0;var sq=0.0;var n=0
        for(y in 1 until size-1) for(x in 1 until size-1) {
            val i=y*size+x
            val v=luma[i-1]+luma[i+1]+luma[i-size]+luma[i+size]-4*luma[i]
            sum+=v;sq+=v*v;n++
        }
        return luma.average() to (sq/n-(sum/n)*(sum/n)).coerceAtLeast(0.0)
    }
}
