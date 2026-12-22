/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * The state of one host: its surface, the size of it and its client. Every host view uses one.
 *
 * The host says what is true now, and [settle] tells the client, one call at a time. A change that
 * comes during a call of the client waits until that call returns. Use it on the main thread only.
 */
internal class SurfaceLifecycle {

    // A new object for each surface, because Android can give the same Surface object to two surfaces.
    private class Hosted(val surface: PlatformSurface)

    private class Told(val client: SurfaceClient, val hosted: Hosted, var size: SurfaceSize)

    private var hosted: Hosted? = null
    private var size: SurfaceSize? = null
    private var redraw = false
    private val frees = ArrayDeque<() -> Unit>()

    // What the client knows. It has a surface while this is not null.
    private var told: Told? = null
    private var settling = false

    /** The client of the host. The old client loses the surface before the new one gets it. */
    var client: SurfaceClient? = null
        set(value) {
            field = value
            settle()
        }

    /** The host has [surface] of [size]. A null [size] is an empty surface, which is not ready. */
    fun show(surface: PlatformSurface, size: SurfaceSize?) {
        if (hosted?.surface !== surface) hosted = Hosted(surface)
        this.size = size
        settle()
    }

    /** The system lost the picture of the surface. */
    fun redraw() {
        redraw = true
        settle()
    }

    /** The surface of the host goes. [free] runs once the client has let go of it, also when the client throws. */
    fun drop(free: () -> Unit = {}) {
        hosted = null
        size = null
        frees.addLast(free)
        settle()
    }

    // Moves what the client knows to what is true, and throws the first failure of the client at the end.
    private fun settle() {
        if (settling) return
        settling = true
        var failure: Throwable? = null
        while (true) {
            val step = nextStep() ?: break
            try {
                step()
            } catch (error: Throwable) {
                val first = failure
                if (first == null) failure = error else first.addSuppressed(error)
            }
        }
        settling = false
        failure?.let { throw it }
    }

    private fun nextStep(): (() -> Unit)? {
        val told = told
        val client = client
        val hosted = hosted
        val size = size
        if (told != null && (told.client !== client || told.hosted !== hosted || size == null)) {
            this.told = null
            return { told.client.onSurfaceGone(told.hosted.surface) }
        }
        if (frees.isNotEmpty()) return frees.removeFirst()
        if (client == null || hosted == null || size == null) {
            redraw = false
            return null
        }
        if (told == null) {
            this.told = Told(client, hosted, size)
            redraw = false
            return { client.onSurfaceReady(hosted.surface, size) }
        }
        if (told.size != size) {
            told.size = size
            return { client.onSurfaceResized(hosted.surface, size) }
        }
        if (redraw) {
            redraw = false
            return { client.onSurfaceRedrawNeeded(hosted.surface) }
        }
        return null
    }
}
