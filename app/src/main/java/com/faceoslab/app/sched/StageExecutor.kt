package com.faceoslab.app.sched

import java.util.concurrent.*
import java.util.concurrent.atomic.*

/** Each stage owns its own queue, named workers and thread-local semaphore. */
class StageExecutor(val name: String, workers: Int, val limit: Int) {
    private val gate = Semaphore(limit)
    private val count = AtomicInteger()
    private val ids = AtomicInteger()
    val dropped = AtomicLong()
    val done = AtomicLong()
    private val pool = ThreadPoolExecutor(workers, workers, 0, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(limit), ThreadFactory { r ->
            Thread(r, "$name-${ids.incrementAndGet()}")
        }, ThreadPoolExecutor.AbortPolicy())
    /** A successful admission owns ONE permit until its actual task exits, even after UI timeout. */
    fun submit(block: () -> Unit): Boolean {
        if (!gate.tryAcquire()) { dropped.incrementAndGet(); return false }
        count.incrementAndGet()
        return try {
            pool.execute {
                try { block() } finally {
                    done.incrementAndGet(); count.decrementAndGet(); gate.release()
                }
            }; true
        } catch (_: RejectedExecutionException) {
            count.decrementAndGet(); gate.release(); dropped.incrementAndGet(); false
        }
    }
    fun snapshot() = "$name workers=${pool.corePoolSize} active=${pool.activeCount} queue=${pool.queue.size} permits=${gate.availablePermits()}/$limit inFlight=${count.get()} done=${done.get()} drop=${dropped.get()}"
    // Orderly drain: shutdownNow would discard queued Runnables and leak their permits/resources.
    fun shutdown() { pool.shutdown() }
    fun awaitDrained() {
        while (!pool.awaitTermination(1, TimeUnit.SECONDS)) { /* worker still owns its resources */ }
    }
}
