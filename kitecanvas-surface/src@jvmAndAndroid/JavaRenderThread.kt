/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * A [RenderThread] on a Java thread. A task that throws prints its error, and the thread goes on.
 *
 * When [runAndWait] waits longer than [slowAfterMs], it prints once what the thread is doing and waits on.
 */
internal class JavaRenderThread(private val name: String, private val slowAfterMs: Long = 2_000) : RenderThread {

    @Volatile private var thread: Thread? = null
    private val executor = ScheduledThreadPoolExecutor(1) { work ->
        Thread(work, name).apply {
            isDaemon = true
            thread = this
        }
    }

    /** True on the render thread. */
    val isCurrent: Boolean get() = Thread.currentThread() === thread

    override fun post(delayMs: Long, task: () -> Unit) {
        val guarded = Runnable {
            try {
                task()
            } catch (error: Throwable) {
                System.err.println("KiteCanvas: a task on the GL render thread failed")
                error.printStackTrace()
            }
        }
        try {
            executor.schedule(guarded, delayMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            // The thread has quit, so there is nothing left to draw.
        }
    }

    override fun runAndWait(task: () -> Unit) {
        if (isCurrent) return task()
        val job = FutureTask { task() }
        try {
            executor.execute(job)
        } catch (_: RejectedExecutionException) {
            return
        }
        // An interrupt must not end the wait: a stop that returned early would free the context under a running client.
        var interrupted = false
        var slow = false
        while (true) {
            try {
                if (slow) job.get() else job.get(slowAfterMs, TimeUnit.MILLISECONDS)
                break
            } catch (_: InterruptedException) {
                interrupted = true
            } catch (_: TimeoutException) {
                slow = true
                printWhatItDoes()
            } catch (failure: ExecutionException) {
                if (interrupted) Thread.currentThread().interrupt()
                throw failure.cause ?: failure
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
    }

    private fun printWhatItDoes() {
        val stack = thread?.stackTrace.orEmpty().joinToString("") { "\n\tat $it" }
        System.err.println(
            "KiteCanvas: ${Thread.currentThread().name} has waited $slowAfterMs ms for $name. " +
                "A GlSurfaceClient must not wait for the main thread. The render thread is here:$stack",
        )
    }

    override fun quit() {
        executor.shutdown()
    }

    /** Waits until the thread has ended. For tests. */
    fun join() {
        thread?.join()
    }
}
