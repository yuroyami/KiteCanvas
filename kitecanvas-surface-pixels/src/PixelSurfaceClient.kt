/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.surface.PlatformSurface
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceSize
import kotlin.jvm.JvmOverloads

/**
 * Shows pixel frames on a hosted surface, on every platform.
 *
 * Set it as the client of a host, for example `KiteSurface` in Compose. [write] copies a frame and shows it
 * when the host has a surface. A frame written with no surface stays, and it shows when the next surface is
 * ready. The client draws its newest frame again when the window system clears the surface.
 *
 * One thread at a time calls [write]. It can be any thread. Call [close] to free the frames.
 *
 * How it draws:
 * - Android: with a hardware canvas from API 26, and with a software canvas below.
 * - Apple: in a sublayer of the layer of the host, so any kind of layer works. A write off the main thread
 *   shows at the next turn of the main run loop. When the main thread is busy, only the newest frame shows.
 * - JVM: with Java2D, on the thread that calls [write].
 * - Browser: with the 2D context of the canvas.
 */
public class PixelSurfaceClient @JvmOverloads constructor(
    /** How the frame scales to the surface. */
    public val scale: FrameScale = FrameScale.Fit,
) : SurfaceClient, AutoCloseable {

    private val store = newFrameStore(scale)

    internal val draws: Int get() = store.draws

    /** `true`: the client draws with a canvas, not with a GPU context. */
    override val drawsWithCanvas: Boolean get() = true

    /**
     * Copies [pixels] and shows them. A later change to [pixels] does not show.
     * Throws [IllegalStateException] after [close].
     */
    public fun write(pixels: PixelBuffer) {
        store.write(pixels)
    }

    /** Frees the frames. A second call does nothing. The surface can keep the last frame that it shows. */
    override fun close() {
        store.close()
    }

    override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize): Unit = store.ready(surface)

    override fun onSurfaceResized(surface: PlatformSurface, size: SurfaceSize): Unit = store.ready(surface)

    override fun onSurfaceRedrawNeeded(surface: PlatformSurface): Unit = store.redraw()

    override fun onSurfaceGone(surface: PlatformSurface): Unit = store.gone(surface)
}

/** Makes the store that draws frames on the surfaces of this platform. */
internal expect fun newFrameStore(scale: FrameScale): FrameStore<PlatformSurface, *>
