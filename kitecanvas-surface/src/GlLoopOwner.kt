/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * Runs one [GlRenderLoop] at a time for a GL host, so its client has one context at a time.
 *
 * A new surface stops the loop of the old one first. A call about a surface that is not the newest
 * does nothing. Use it on the main thread only.
 */
internal class GlLoopOwner {

    private var surface: PlatformSurface? = null

    /** The loop of the newest surface. */
    var loop: GlRenderLoop? = null
        private set

    /** Starts the loop that [newLoop] makes. It waits for [GlRenderLoop.resume] when [paused]. */
    fun ready(surface: PlatformSurface, size: SurfaceSize, paused: Boolean = false, newLoop: () -> GlRenderLoop) {
        stop()
        this.surface = surface
        loop = newLoop().also { it.start(size, paused) }
    }

    fun resized(surface: PlatformSurface, size: SurfaceSize) {
        if (surface === this.surface) loop?.resize(size)
    }

    fun redrawNeeded(surface: PlatformSurface) {
        if (surface === this.surface) loop?.requestFrame()
    }

    fun gone(surface: PlatformSurface) {
        if (surface === this.surface) stop()
    }

    /** Moves the loop of [old] to [next]. Returns `false` when [old] is not the newest surface. */
    fun move(old: PlatformSurface, next: PlatformSurface): Boolean {
        if (old !== surface || loop == null) return false
        surface = next
        return true
    }

    private fun stop() {
        val last = loop
        loop = null
        surface = null
        last?.stop()
    }
}
