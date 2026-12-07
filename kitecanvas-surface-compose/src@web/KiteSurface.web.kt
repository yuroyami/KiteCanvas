/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.HtmlElementView
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceElement
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import kotlinx.browser.document
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement

/** Holds the canvas of a browser surface. One canvas has one [PlatformSurface] for its whole life. */
public actual class PlatformSurface internal constructor(
    /** The canvas that the client draws into. */
    public val canvas: HTMLCanvasElement,
)

/** Hosts a [KiteSurfaceElement] in an `HtmlElementView`. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier,
    kind: SurfaceKind,
) {
    val holder = remember { HostHolder() }
    HtmlElementView(
        factory = {
            val box = document.createElement("div") as HTMLElement
            holder.attach(KiteSurfaceElement(box))
            box
        },
        modifier = modifier,
        update = { holder.setClient(client) },
        // Disposing sends onSurfaceGone before the element leaves the page.
        onRelease = { holder.release() },
    )
}

// Hands the canvas events to the client as PlatformSurface events, with one PlatformSurface per canvas.
private class HostHolder {
    private var element: KiteSurfaceElement? = null
    private var client: SurfaceClient<PlatformSurface>? = null
    private var surface: PlatformSurface? = null

    // A new element gets the client at the next update.
    fun attach(next: KiteSurfaceElement) {
        element = next
        client = null
    }

    fun release() {
        element?.dispose()
        element = null
        client = null
    }

    fun setClient(next: SurfaceClient<PlatformSurface>) {
        if (next === client) return
        client = next
        element?.client = Adapter(next)
    }

    private fun wrap(canvas: HTMLCanvasElement): PlatformSurface =
        surface?.takeIf { it.canvas === canvas } ?: PlatformSurface(canvas).also { surface = it }

    private inner class Adapter(private val target: SurfaceClient<PlatformSurface>) : SurfaceClient<HTMLCanvasElement> {
        override fun onSurfaceReady(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int) =
            target.onSurfaceReady(wrap(surface), widthPx, heightPx)

        override fun onSurfaceResized(surface: HTMLCanvasElement, widthPx: Int, heightPx: Int) =
            target.onSurfaceResized(wrap(surface), widthPx, heightPx)

        override fun onSurfaceGone(surface: HTMLCanvasElement) = target.onSurfaceGone(wrap(surface))
    }
}
