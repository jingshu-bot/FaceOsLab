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
    fun submit(observe: (String) -> Unit = {}, block: () -> Unit): Boolean {
        // Monitoring must never interrupt a task or change permit ownership.
        fun report(state: String) { runCatching { observe(state) } }
        if (!gate.tryAcquire()) { dropped.incrementAndGet();report("rejected"); return false }
        count.incrementAndGet()
        report("queued")
        return try {
            pool.execute {
                report("running")
                try { block() } finally {
                    done.incrementAndGet(); count.decrementAndGet(); gate.release()
                    report("released")
                }
            }; true
        } catch (_: RejectedExecutionException) {
            count.decrementAndGet(); gate.release(); dropped.incrementAndGet();report("rejected"); false
        }
    }
    fun snapshot() = "$name workers=${pool.corePoolSize} active=${pool.activeCount} queue=${pool.queue.size} permits=${gate.availablePermits()}/$limit inFlight=${count.get()} done=${done.get()} drop=${dropped.get()}"
    // Orderly drain: shutdownNow would discard queued Runnables and leak their permits/resources.
    fun shutdown() { pool.shutdown() }
    fun awaitDrained() {
        while (!pool.awaitTermination(1, TimeUnit.SECONDS)) { /* worker still owns its resources */ }
    }
}
