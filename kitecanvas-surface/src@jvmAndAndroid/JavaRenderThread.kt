/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue

/** A [RenderThread] on a Java thread. A task that throws prints its error, and the thread goes on. */
internal class JavaRenderThread(name: String) : RenderThread {

    private val tasks = LinkedBlockingQueue<() -> Unit>()
    private val quitTask: () -> Unit = {}
    private val thread = Thread(::loop, name).apply {
        isDaemon = true
        start()
    }

    private fun loop() {
        while (true) {
            val task = tasks.take()
            if (task === quitTask) return
            try {
                task()
            } catch (error: Throwable) {
                System.err.println("KiteCanvas: a task on the GL render thread failed")
                error.printStackTrace()
            }
        }
    }

    /** True on the render thread. */
    val isCurrent: Boolean get() = Thread.currentThread() === thread

    override fun post(task: () -> Unit) {
        tasks.put(task)
    }

    override fun runAndWait(task: () -> Unit) {
        if (isCurrent) return task()
        if (!thread.isAlive) return
        val done = CountDownLatch(1)
        var failure: Throwable? = null
        tasks.put {
            try {
                task()
            } catch (error: Throwable) {
                failure = error
            } finally {
                done.countDown()
            }
        }
        done.await()
        failure?.let { throw it }
    }

    override fun quit() {
        tasks.put(quitTask)
    }

    /** Waits until the thread has ended. For tests. */
    fun join() {
        thread.join()
    }
}
