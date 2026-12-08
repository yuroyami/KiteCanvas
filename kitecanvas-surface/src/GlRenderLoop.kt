/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalAtomicApi::class)

package io.github.yuroyami.kitecanvas.surface

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** A thread that runs tasks in order. The GL hosts own one each. */
internal interface RenderThread {
    /** Runs [task] on the thread later. */
    fun post(task: () -> Unit)

    /** Runs [task] on the thread and waits until it returns. Throws what [task] throws. */
    fun runAndWait(task: () -> Unit)

    /** Stops the thread after the tasks that are posted now. */
    fun quit()
}

/** The platform part of a GL host. Every call comes on the render thread. */
internal interface GlBackend {
    val api: GlApi
    val majorVersion: Int
    val minorVersion: Int

    /** The framebuffer that the client draws into, valid after [create]. */
    val framebuffer: Int

    /** Creates the context and the surface, and makes the context current. Throws on a failure. */
    fun create(widthPx: Int, heightPx: Int)

    /** Gives the surface a new size. The context is current. */
    fun resize(widthPx: Int, heightPx: Int)

    /** Makes the context current before a call of the client. */
    fun makeCurrent()

    /** Shows the frame that the client drew. */
    fun present()

    /** Frees the surface and the context. */
    fun destroy()

    /** Waits until the GPU has run every GL call so far. The context is current. */
    fun finish() = Unit
}

/**
 * Drives a [GlSurfaceClient] on a [RenderThread] with a [GlBackend]. The platform hosts share it.
 *
 * Call [start], [resize] and [stop] on the main thread of the platform. [stop] waits until the
 * client has freed its GL objects.
 */
internal class GlRenderLoop(
    private val client: GlSurfaceClient,
    private val thread: RenderThread,
    private val backend: GlBackend,
) : GlSurface {

    override var widthPx: Int = 0
        private set
    override var heightPx: Int = 0
        private set
    override val framebuffer: Int get() = backend.framebuffer
    override val api: GlApi get() = backend.api
    override val majorVersion: Int get() = backend.majorVersion
    override val minorVersion: Int get() = backend.minorVersion

    // Set and read on the render thread only.
    private var ready = false
    private var paused = false
    private var pausedWidthPx = 0
    private var pausedHeightPx = 0
    private val frames = AtomicInt(IDLE)

    fun start(widthPx: Int, heightPx: Int) {
        thread.post {
            backend.create(widthPx, heightPx)
            this.widthPx = widthPx
            this.heightPx = heightPx
            ready = true
            client.onContextReady(this)
        }
    }

    fun resize(widthPx: Int, heightPx: Int) {
        thread.post {
            if (paused) {
                // No GL call while paused. resume applies the newest size.
                pausedWidthPx = widthPx
                pausedHeightPx = heightPx
                return@post
            }
            if (!ready || (widthPx == this.widthPx && heightPx == this.heightPx)) return@post
            backend.makeCurrent()
            backend.resize(widthPx, heightPx)
            this.widthPx = widthPx
            this.heightPx = heightPx
            client.onSurfaceResized(this)
        }
    }

    /**
     * Stops every GL call until [resume], and waits until the GPU has run the calls so far.
     * Frame requests while paused give no draw.
     */
    fun pause() {
        thread.runAndWait {
            if (paused) return@runAndWait
            if (ready) {
                backend.makeCurrent()
                backend.finish()
            }
            pausedWidthPx = widthPx
            pausedHeightPx = heightPx
            paused = true
        }
    }

    /** Ends a [pause]: applies a size that came while paused, and draws one frame. */
    fun resume() {
        thread.post {
            if (!paused) return@post
            paused = false
            if (ready && (pausedWidthPx != widthPx || pausedHeightPx != heightPx)) {
                backend.makeCurrent()
                backend.resize(pausedWidthPx, pausedHeightPx)
                widthPx = pausedWidthPx
                heightPx = pausedHeightPx
                client.onSurfaceResized(this)
            }
        }
        requestFrame()
    }

    /** Gives the client [GlSurfaceClient.onContextLost], frees the context, and stops the thread. */
    fun stop() {
        try {
            thread.runAndWait {
                if (!ready) return@runAndWait
                ready = false
                try {
                    backend.makeCurrent()
                    client.onContextLost()
                } finally {
                    backend.destroy()
                }
            }
        } finally {
            thread.quit()
        }
    }

    override fun requestFrame() {
        while (true) {
            when (val state = frames.load()) {
                IDLE -> if (frames.compareAndSet(IDLE, SCHEDULED)) {
                    thread.post(::draw)
                    return
                }
                DRAWING -> if (frames.compareAndSet(DRAWING, DRAWING_AGAIN)) return
                else -> return // SCHEDULED or DRAWING_AGAIN: a draw comes anyway.
            }
        }
    }

    private fun draw() {
        frames.store(DRAWING)
        try {
            if (ready && !paused) {
                backend.makeCurrent()
                if (client.onDrawFrame(this)) backend.present()
            }
        } finally {
            if (!frames.compareAndSet(DRAWING, IDLE)) {
                // A request came during the draw.
                frames.store(SCHEDULED)
                thread.post(::draw)
            }
        }
    }

    private companion object {
        const val IDLE = 0
        const val SCHEDULED = 1
        const val DRAWING = 2
        const val DRAWING_AGAIN = 3
    }
}
