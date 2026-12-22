/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.platform.LocalWindowInfo
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceCanvas
import io.github.yuroyami.kitecanvas.surface.SurfaceClient

/**
 * Hosts a [KiteSurfaceCanvas] in a `SwingPanel`.
 *
 * Compose content in the same window cannot draw over the heavyweight canvas or get its clicks.
 * So [overlay] shows in a borderless, transparent window that the window of the canvas owns.
 * That window always has the bounds of the canvas on the screen, and it follows the canvas when the
 * canvas moves or changes size. Its transparent parts show the canvas.
 *
 * The [overlay] sees the composition locals of the caller. Its window takes the keyboard focus only while a
 * text field in it has the focus, so a click on a button leaves the keyboard to the window of the canvas.
 * The canvas, not the overlay window, decides the size of the surface.
 */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient,
    modifier: Modifier,
    options: SurfaceOptions,
    overlay: (@Composable () -> Unit)?,
) {
    val canvas = remember { KiteSurfaceCanvas() }
    SwingPanel(
        factory = { canvas },
        modifier = modifier,
        update = { it.client = client },
    )
    if (overlay != null) {
        val window = remember(canvas) { OverlayWindow(canvas) }
        val locals = currentCompositionLocalContext
        val ownerInfo = LocalWindowInfo.current
        DisposableEffect(window) {
            window.show()
            onDispose { window.dispose() }
        }
        SideEffect { window.update(overlay, locals, ownerInfo) }
    }
    // The client stops before SwingPanel removes the canvas, while the native window exists.
    DisposableEffect(canvas) {
        onDispose { canvas.client = null }
    }
}
