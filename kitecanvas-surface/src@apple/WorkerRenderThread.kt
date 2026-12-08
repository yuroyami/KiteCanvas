/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ObsoleteWorkersApi::class)

package io.github.yuroyami.kitecanvas.surface

import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

/** A [RenderThread] on a Kotlin/Native worker. A task that throws prints its error, and the worker goes on. */
internal class WorkerRenderThread(name: String) : RenderThread {

    private val worker = Worker.start(name = name)

    private fun guarded(task: () -> Unit) {
        try {
            task()
        } catch (error: Throwable) {
            println("KiteCanvas: a task on the GL render thread failed")
            error.printStackTrace()
        }
    }

    override fun post(task: () -> Unit) {
        worker.executeAfter(0L) { guarded(task) }
    }

    override fun runAndWait(task: () -> Unit) {
        if (Worker.current == worker) return task()
        val failure = worker.execute(TransferMode.SAFE, { task }) { job ->
            try {
                job()
                null
            } catch (error: Throwable) {
                error
            }
        }.result
        failure?.let { throw it }
    }

    override fun quit() {
        val _ = worker.requestTermination(processScheduledJobs = true)
    }
}
