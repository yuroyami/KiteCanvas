/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.HtmlElementView
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceElement
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import kotlinx.browser.document
import org.w3c.dom.HTMLElement

/**
 * Hosts a [KiteSurfaceElement] in an `HtmlElementView`.
 *
 * Compose shows an HTML element over its own canvas. With an [overlay], the surface goes behind the canvas
 * of Compose, and Compose keeps the area of the surface clear.
 */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient,
    modifier: Modifier,
    options: SurfaceOptions,
    overlay: (@Composable () -> Unit)?,
) {
    if (overlay == null) return HostElement(client, modifier, isBehind = false)
    Box(modifier) {
        HostElement(client, Modifier.fillMaxSize(), isBehind = true)
        Canvas(Modifier.matchParentSize()) { drawRect(Color.Transparent, blendMode = BlendMode.Clear) }
        Box(Modifier.matchParentSize()) { overlay() }
    }
}

@Composable
private fun HostElement(client: SurfaceClient, modifier: Modifier, isBehind: Boolean) {
    val holder = remember { HostHolder() }
    HtmlElementView(
        factory = holder::create,
        modifier = modifier,
        update = {
            holder.placeBehind(isBehind)
            holder.element?.client = client
        },
        // Disposing sends onSurfaceGone before the element leaves the page.
        onRelease = { holder.release() },
    )
}

/** Keeps the [KiteSurfaceElement] that belongs to the HTML element of one `HtmlElementView`. */
private class HostHolder {
    var element: KiteSurfaceElement? = null
        private set

    fun create(): HTMLElement {
        val box = document.createElement("div") as HTMLElement
        element = KiteSurfaceElement(box)
        return box
    }

    /** Puts the element behind the canvas of Compose, or over it as Compose does. */
    fun placeBehind(behind: Boolean) {
        // Compose wraps the element in a group, in a layer that sits next to its canvas in one container.
        val group = element?.parent?.parentElement as? HTMLElement ?: return
        val container = group.parentElement?.parentElement as? HTMLElement ?: return
        group.style.zIndex = if (behind) "-1" else ""
        // The container keeps the negative index inside, so the element stays in front of the page.
        if (behind) container.style.setProperty("isolation", "isolate")
    }

    fun release() {
        element?.dispose()
        element = null
    }
}
