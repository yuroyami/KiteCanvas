/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalAtomicApi::class)

package io.github.yuroyami.kitecanvas.surface

import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** A thread that runs tasks in order. The GL hosts own one each. */
internal interface RenderThread {
    /** Runs [task] on the thread, [delayMs] milliseconds from now. Does nothing after [quit]. */
    fun post(delayMs: Long = 0, task: () -> Unit)

    /** Runs [task] on the thread and waits until it returns. Throws what [task] throws. Does nothing after [quit]. */
    fun runAndWait(task: () -> Unit)

    /** Stops the thread after the tasks that are posted now. */
    fun quit()
}

/**
 * The platform part of a GL host. Every call comes on the render thread.
 * [resize], [makeCurrent], [present] and [replaceWindow] throw when the context is lost.
 */
internal interface GlBackend {
    val api: GlApi
    val majorVersion: Int
    val minorVersion: Int

    /** The bits of the depth and stencil buffers, valid after [create]. */
    val depthBits: Int
    val stencilBits: Int

    /** The framebuffer that the client draws into, valid after [create]. */
    val framebuffer: Int

    /** Creates the context and the surface, and makes the context current. Throws on a failure, and frees what it made. */
    fun create(widthPx: Int, heightPx: Int)

    /** Gives the surface a new size. The context is current. */
    fun resize(widthPx: Int, heightPx: Int)

    /** Makes the context current before a call of the client. */
    fun makeCurrent()

    /** Finds a free buffer for the next frame. `false` while the display has not taken the newest frame. The context is current. */
    fun canDraw(): Boolean = true

    /** Shows the frame that the client drew. Returns `false` when the surface takes no frames any more. */
    fun present(): Boolean

    /** True when the backend keeps something running between frames, which [rest] stops. */
    val rests: Boolean get() = false

    /** Stops what runs between frames, because no frame came for a while. The next [present] starts it again. */
    fun rest() = Unit

    /** Frees the surface and the context. Safe without a context. */
    fun destroy()

    /** Lets go of the context with no GL call now. Only a platform that forbids GL calls at times has its own. */
    fun abandon(): Unit = destroy()

    /** Waits until the GPU has run every GL call so far. The context is current. */
    fun finish() = Unit

    /**
     * Draws into [window] from now on, with the same context when there is one. The old window surface
     * is freed before this returns. Only a backend that draws into a window supports it.
     */
    fun replaceWindow(window: Any): Unit = throw UnsupportedOperationException("This GL host has no window to replace")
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

    // Everything here except [frames] and [stopped] belongs to the render thread.
    private var size = NO_SIZE
    private var wantedSize = NO_SIZE

    // True from onContextReady to onContextGone.
    private var hasContext = false
    private var paused = false

    // No context starts any more: the start failed or the loop stopped.
    private var ended = false

    // The surface takes no frames until its size or its window changes.
    private var stalled = false
    private var restartsLeft = RESTARTS

    // The frames so far, and whether a task waits to see if more came.
    private var shownFrames = 0
    private var restWaits = false

    private val frames = AtomicInt(IDLE)
    private val stopped = AtomicBoolean(false)

    override val widthPx: Int get() = size.widthPx
    override val heightPx: Int get() = size.heightPx
    override val scale: Float get() = size.scale
    override val framebuffer: Int get() = backend.framebuffer
    override val depthBits: Int get() = backend.depthBits
    override val stencilBits: Int get() = backend.stencilBits
    override val api: GlApi get() = backend.api
    override val majorVersion: Int get() = backend.majorVersion
    override val minorVersion: Int get() = backend.minorVersion

    /** Starts the context, or waits for [resume] when [paused]. */
    fun start(size: SurfaceSize, paused: Boolean = false) {
        thread.post {
            wantedSize = size
            this.paused = paused
            if (!paused) open()
        }
    }

    /** Gives the surface a new size. While paused, [resume] applies the newest one. */
    fun resize(size: SurfaceSize) {
        thread.post {
            wantedSize = size
            if (!paused) applySize()
        }
    }

    /**
     * Moves the context to [window], which has the size [size]. The client gets
     * [GlSurfaceClient.onSurfaceResized], then one frame. [oldWindowFree] runs on the render thread
     * once the old window is free. The call does not wait: a draw that waits for a buffer of the old
     * window can need the caller's thread to free one.
     */
    fun replaceWindow(window: Any, size: SurfaceSize, oldWindowFree: () -> Unit) {
        thread.post {
            wantedSize = size
            val moved = try {
                !ended && moveTo(window)
            } finally {
                oldWindowFree()
            }
            if (!moved || !hasContext) return@post
            stalled = false
            this.size = size
            if (!paused) client.onSurfaceResized(this)
        }
        requestFrame()
    }

    private fun moveTo(window: Any): Boolean {
        try {
            if (hasContext) backend.makeCurrent()
            backend.replaceWindow(window)
            return true
        } catch (cause: Throwable) {
            lose(cause)
            return false
        }
    }

    /**
     * Stops every GL call until [resume], and waits until the GPU has run the calls so far.
     * Frame requests while paused give no draw.
     */
    fun pause() {
        thread.runAndWait {
            if (paused) return@runAndWait
            paused = true
            if (!hasContext) return@runAndWait
            try {
                backend.makeCurrent()
                backend.finish()
            } catch (cause: Throwable) {
                lose(cause)
            }
        }
    }

    /** Ends a [pause]: starts a context that waited, applies a size that came while paused, and draws one frame. */
    fun resume() {
        thread.post {
            if (!paused) return@post
            paused = false
            if (hasContext) applySize() else open()
        }
        requestFrame()
    }

    /** Gives the client [GlSurfaceClient.onContextGone], frees the context, and stops the thread. A second call returns at once. */
    fun stop() {
        if (!stopped.compareAndSet(expectedValue = false, newValue = true)) return
        try {
            thread.runAndWait {
                ended = true
                if (!hasContext) return@runAndWait
                hasContext = false
                val isCurrent = !paused && runCatching { backend.makeCurrent() }.isSuccess
                try {
                    client.onContextGone(this, isCurrent)
                } finally {
                    if (paused) backend.abandon() else backend.destroy()
                }
            }
        } finally {
            thread.quit()
        }
    }

    private fun open() {
        if (ended || hasContext) return
        try {
            backend.create(wantedSize.widthPx, wantedSize.heightPx)
        } catch (cause: Throwable) {
            ended = true
            client.onContextFailed(cause)
            return
        }
        size = wantedSize
        hasContext = true
        stalled = false
        client.onContextReady(this)
    }

    private fun applySize() {
        if (!hasContext || size == wantedSize) return
        val sameBuffers = size.widthPx == wantedSize.widthPx && size.heightPx == wantedSize.heightPx
        try {
            backend.makeCurrent()
            if (!sameBuffers) backend.resize(wantedSize.widthPx, wantedSize.heightPx)
        } catch (cause: Throwable) {
            return lose(cause)
        }
        size = wantedSize
        stalled = false
        client.onSurfaceResized(this)
    }

    // The context is lost. A new one starts, but not again and again when no frame gets through.
    private fun lose(cause: Throwable) {
        val had = hasContext
        hasContext = false
        try {
            if (had) client.onContextGone(this, isCurrent = false)
        } finally {
            if (paused) backend.abandon() else { val _ = runCatching { backend.destroy() } }
            if (restartsLeft-- <= 0) ended = true
            try {
                client.onContextFailed(cause)
            } finally {
                if (!paused) open()
            }
        }
        requestFrame()
    }

    override fun requestFrame() {
        while (true) {
            when (frames.load()) {
                IDLE -> if (frames.compareAndSet(IDLE, SCHEDULED)) {
                    thread.post(task = ::draw)
                    return
                }
                DRAWING -> if (frames.compareAndSet(DRAWING, DRAWING_AGAIN)) return
                else -> return // SCHEDULED or DRAWING_AGAIN: a draw comes anyway.
            }
        }
    }

    private fun draw() {
        frames.store(DRAWING)
        var displayIsBusy = false
        try {
            if (hasContext && !paused && !stalled) displayIsBusy = !drawNow()
        } finally {
            if (displayIsBusy) {
                frames.store(SCHEDULED)
                thread.post(BUSY_DELAY_MS, ::draw)
            } else if (!frames.compareAndSet(DRAWING, IDLE)) {
                // A request came during the draw.
                frames.store(SCHEDULED)
                thread.post(task = ::draw)
            }
        }
    }

    /** Draws one frame. Returns `false` when the display holds every buffer, so the draw must come later. */
    private fun drawNow(): Boolean {
        try {
            backend.makeCurrent()
            if (!backend.canDraw()) return false
        } catch (cause: Throwable) {
            lose(cause)
            return true
        }
        if (!client.onDrawFrame(this)) return true
        try {
            stalled = !backend.present()
        } catch (cause: Throwable) {
            lose(cause)
            return true
        }
        restartsLeft = RESTARTS
        shownFrames++
        if (backend.rests && !restWaits) restLater()
        return true
    }

    // A video asks for a frame many times per second, so the backend rests only after a longer gap.
    private fun restLater() {
        restWaits = true
        val seen = shownFrames
        thread.post(REST_DELAY_MS) {
            restWaits = false
            if (hasContext) { if (shownFrames == seen) backend.rest() else restLater() }
        }
    }

    private companion object {
        const val IDLE = 0
        const val SCHEDULED = 1
        const val DRAWING = 2
        const val DRAWING_AGAIN = 3

        /** New contexts after a loss, before a frame shows again. */
        const val RESTARTS = 1

        /** A short part of a frame, so that a draw comes soon after the display is free. */
        const val BUSY_DELAY_MS = 2L

        const val REST_DELAY_MS = 500L

        val NO_SIZE = SurfaceSize(1, 1)
    }
}
