/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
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
    val canvas = remember { KiteSurfaceCanvas() }
    SwingPanel(
        factory = { canvas },
        modifier = modifier,
        update = { it.client = client },
    )
    // Releases before SwingPanel removes the canvas, so the client stops while the peer exists.
    DisposableEffect(canvas) {
        onDispose { canvas.release() }
    }
}
