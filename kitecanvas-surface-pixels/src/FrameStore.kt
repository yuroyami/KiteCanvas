/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

/**
 * The shared state of a pixel client: the newest frame and the current surface.
 *
 * [convert] copies a buffer into a platform frame. It gets the spare frame to reuse, or null.
 * When it returns another frame, the store frees the spare one.
 * [draw] shows a frame on a surface, and [free] frees a frame.
 * One thread at a time calls [write]. The surface calls come from the main thread.
 * The lock covers one swap or one draw, so [gone] waits at most for one draw.
 */
internal class FrameStore<S : Any, F : Any>(
    private val convert: (pixels: PixelBuffer, reuse: F?) -> F,
    private val draw: (surface: S, frame: F) -> Unit,
    private val free: (F) -> Unit,
) {
    private val lock = reentrantLock()
    private var current: F? = null
    private var spare: F? = null
    private var surface: S? = null
    private var closed = false

    /** The number of draws, for tests. */
    var draws: Int = 0
        private set

    fun write(pixels: PixelBuffer) {
        val reuse = lock.withLock {
            check(!closed) { "The pixel client is closed" }
            spare.also { spare = null }
        }
        // Only the writer touches the spare frame, so the copy runs outside the lock.
        val next = convert(pixels, reuse)
        if (reuse != null && reuse !== next) free(reuse)
        lock.withLock {
            if (closed) {
                free(next)
                return
            }
            spare = current?.takeIf { it !== next }
            current = next
            surface?.let { drawLocked(it, next) }
        }
    }

    fun ready(surface: S) {
        lock.withLock {
            this.surface = surface
            current?.let { drawLocked(surface, it) }
        }
    }

    fun gone(surface: S) {
        lock.withLock { if (this.surface === surface) this.surface = null }
    }

    /** True when [surface] is the current surface. */
    fun isCurrent(surface: S): Boolean = lock.withLock { this.surface === surface }

    fun close() {
        lock.withLock {
            if (closed) return
            closed = true
            surface = null
            current?.let(free)
            spare?.let(free)
            current = null
            spare = null
        }
    }

    private fun drawLocked(surface: S, frame: F) {
        draws++
        draw(surface, frame)
    }
}
