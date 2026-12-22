/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ObsoleteWorkersApi::class, ExperimentalAtomicApi::class)

package io.github.yuroyami.kitecanvas.surface

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

/** A [RenderThread] on a Kotlin/Native worker. A task that throws prints its error, and the worker goes on. */
internal class WorkerRenderThread(name: String) : RenderThread {

    private val worker = Worker.start(name = name)
    private val hasQuit = AtomicBoolean(false)

    override fun post(delayMs: Long, task: () -> Unit) {
        if (hasQuit.load()) return
        try {
            worker.executeAfter(delayMs * 1_000) {
                try {
                    task()
                } catch (error: Throwable) {
                    println("KiteCanvas: a task on the GL render thread failed")
                    error.printStackTrace()
                }
            }
        } catch (_: IllegalStateException) {
            // The worker ended between the check and the call, so there is nothing left to draw.
        }
    }

    override fun runAndWait(task: () -> Unit) {
        if (Worker.current == worker) return task()
        if (hasQuit.load()) return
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
        if (!hasQuit.compareAndSet(expectedValue = false, newValue = true)) return
        val _ = worker.requestTermination(processScheduledJobs = true)
    }
}
