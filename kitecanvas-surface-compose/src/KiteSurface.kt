/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.SurfaceClient

/**
 * Hosts a native surface in Compose and reports its life cycle to [client].
 *
 * On Android it shows a `KiteSurfaceView`, on iOS a `KiteSurfaceUIView`, on the JVM a
 * `KiteSurfaceCanvas` and in the browser a `KiteSurfaceElement`.
 * When the composable leaves the composition, [client] gets [SurfaceClient.onSurfaceGone]
 * before the view is released. A new [client] gets the surface after the old one gets
 * [SurfaceClient.onSurfaceGone].
 *
 * Limits:
 * - The surface is not Compose content. Compose clip, alpha, rotation and shaders do not apply
 *   to it.
 * - On the JVM and in the browser, other Compose content cannot draw over the surface. Use [overlay] there.
 * - On native macOS, Compose cannot host an AppKit view. The composable keeps its layout size,
 *   shows only the [overlay] and prints the reason once.
 *
 * @param options What this platform lets you choose about the surface.
 * @param overlay Content over the surface, for example the controls of a player. It has the size of the surface.
 *   On the JVM it shows in a transparent window that follows the surface, so it cannot draw outside of it.
 */
@Composable
public expect fun KiteSurface(
    client: SurfaceClient,
    modifier: Modifier = Modifier,
    options: SurfaceOptions = SurfaceOptions.Default,
    overlay: (@Composable () -> Unit)? = null,
)

/** Shows [surface], and [overlay] on top of it, for the platforms where Compose content can cover a native view. */
@Composable
internal fun SurfaceWithOverlay(modifier: Modifier, overlay: (@Composable () -> Unit)?, surface: @Composable (Modifier) -> Unit) {
    if (overlay == null) return surface(modifier)
    Box(modifier) {
        surface(Modifier.fillMaxSize())
        Box(Modifier.matchParentSize()) { overlay() }
    }
}
