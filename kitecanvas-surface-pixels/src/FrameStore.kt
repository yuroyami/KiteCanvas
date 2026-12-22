/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

/**
 * The shared state of a pixel client: the newest frame and the current surface.
 *
 * [convert] copies a buffer into a platform frame. It gets the spare frame to reuse, or null.
 * When it returns another frame, the store frees the spare one. With [keepsSpare] set to `false`, the store
 * frees an old frame at once, and [convert] always gets null.
 * [draw] shows a frame on a surface, and [free] frees a frame. [attach] runs before the first draw on a
 * surface and after each change of its size. [detach] runs when the surface goes.
 * One thread at a time calls [write]. The surface calls come from the main thread.
 * The lock covers one swap or one draw, so [gone] waits at most for one draw.
 */
internal class FrameStore<S : Any, F : Any>(
    private val convert: (pixels: PixelBuffer, reuse: F?) -> F,
    private val draw: (surface: S, frame: F) -> Unit,
    private val free: (F) -> Unit,
    private val attach: (surface: S) -> Unit = {},
    private val detach: (surface: S) -> Unit = {},
    private val keepsSpare: Boolean = true,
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
        val next = try {
            convert(pixels, reuse)
        } catch (failure: Throwable) {
            if (reuse != null) lock.withLock { retire(reuse) }
            throw failure
        }
        if (reuse != null && reuse !== next) free(reuse)
        lock.withLock {
            if (closed) {
                free(next)
                return
            }
            val old = current
            current = next
            if (old != null && old !== next) retire(old)
            surface?.let { drawLocked(it, next) }
        }
    }

    // Keeps a frame for the next write, or frees it.
    private fun retire(frame: F) {
        if (keepsSpare && !closed) spare = frame else free(frame)
    }

    /** Draws the newest frame on [surface], which is new or has a new size. */
    fun ready(surface: S) {
        lock.withLock {
            // One client draws on one surface, so a second surface takes the place of the first.
            this.surface?.let { if (it !== surface) detach(it) }
            this.surface = surface
            attach(surface)
            current?.let { drawLocked(surface, it) }
        }
    }

    /** Draws the newest frame again on the current surface. */
    fun redraw() {
        lock.withLock {
            val frame = current ?: return
            surface?.let { drawLocked(it, frame) }
        }
    }

    fun gone(surface: S) {
        lock.withLock {
            if (this.surface !== surface) return
            this.surface = null
            detach(surface)
        }
    }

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
