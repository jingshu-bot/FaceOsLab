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
    private class Job(val execute:()->Unit, val discard:(()->Unit)?):Runnable {
        override fun run()=execute()
    }

    val workers get()=pool.corePoolSize
    val inFlight get()=count.get()

    fun submit(observe: (String) -> Unit = {}, block: () -> Unit): Boolean {
        return offer(observe,null,block)
    }

    // Only replace a job we actually removed. If a worker won the race, it owns
    // the resource and the permit until it exits. Never interrupt running inference.
    internal fun offer(observe:(String)->Unit, onEvicted:(()->Unit)?, block:()->Unit):Boolean {
        // Monitoring must never interrupt a task or change permit ownership.
        fun report(state: String) { runCatching { observe(state) } }
        if (!gate.tryAcquire()) {
            val old=if(onEvicted!=null && !pool.isShutdown) pool.queue.peek() as? Job else null
            if(old?.discard!=null && pool.remove(old)) {
                // Transfer this permit to the replacement, without opening a race for it.
                count.decrementAndGet()
                dropped.incrementAndGet()
                runCatching { old.discard.invoke() }
            } else {
                dropped.incrementAndGet();report("rejected");return false
            }
        }
        count.incrementAndGet()
        report("queued")
        return try {
            pool.execute(Job({
                report("running")
                try { block() } finally {
                    done.incrementAndGet(); count.decrementAndGet(); gate.release()
                    report("released")
                }
            },onEvicted)); true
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
