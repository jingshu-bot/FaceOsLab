package com.faceoslab.app.sched

enum class FramePolicy(val title:String, val workers:Int) {
    BASE("原有限流",1),
    LATEST("最新帧优先",1),
    DUAL("固定双线程",2)
}

/** Shared by fixed-image and camera experiments. Admission never preempts a running job. */
class FrameScheduler(private val pool:StageExecutor, private val policy:FramePolicy) {
    init {
        require(pool.limit==2 && pool.workers==policy.workers)
    }

    // Both permits belong to workers in DUAL. Avoid preparing a bitmap just to reject it.
    // The semaphore in offer remains authoritative if the queue changes meanwhile.
    fun atCapacity()=policy==FramePolicy.DUAL && pool.inFlight>=pool.limit

    fun offer(observe:(String)->Unit={}, onEvicted:()->Unit, block:()->Unit):Boolean =
        pool.offer(observe,if(policy==FramePolicy.LATEST) onEvicted else null,block)
}
