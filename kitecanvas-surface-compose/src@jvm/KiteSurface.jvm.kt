/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceCanvas
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import java.awt.Canvas

/** A `java.awt.Canvas`. */
public actual typealias PlatformSurface = Canvas

/** Hosts a [KiteSurfaceCanvas] in a `SwingPanel`. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier,
    kind: SurfaceKind,
) {
    CanvasHost(client, modifier, overlay = null)
}

/**
 * Hosts a [KiteSurfaceCanvas] in a `SwingPanel` and shows [overlay] over it.
 *
 * Compose content in the same window cannot draw over the heavyweight canvas and get clicks.
 * So [overlay] shows in a borderless, transparent window that the window of the canvas owns.
 * That window always has the bounds of the canvas on the screen, and it follows the canvas when the
 * canvas moves or changes size. Its transparent parts show the canvas.
 *
 * [overlay] runs in a composition of its own, so it does not see the composition locals of the
 * caller, for example the theme. Provide them again inside [overlay].
 * The canvas, not the overlay window, decides the size of the surface.
 *
 * @param kind Ignored on the JVM, as in the other `KiteSurface`.
 */
@Composable
public fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier = Modifier,
    kind: SurfaceKind = SurfaceKind.Overlay,
    overlay: @Composable () -> Unit,
) {
    CanvasHost(client, modifier, overlay)
}

@Composable
private fun CanvasHost(client: SurfaceClient<Canvas>, modifier: Modifier, overlay: (@Composable () -> Unit)?) {
    val canvas = remember { KiteSurfaceCanvas() }
    SwingPanel(
        factory = { canvas },
        modifier = modifier,
        update = { it.client = client },
    )
    if (overlay != null) {
        val content = rememberUpdatedState(overlay)
        DisposableEffect(canvas) {
            val window = OverlayWindow(canvas) { content.value() }
            onDispose { window.dispose() }
        }
    }
    // Releases before SwingPanel removes the canvas, so the client stops while the peer exists.
    DisposableEffect(canvas) {
        onDispose { canvas.release() }
    }
}
