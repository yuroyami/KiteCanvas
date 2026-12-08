/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient

/**
 * Hosts an OpenGL [client] in Compose. The host owns the context and the render thread.
 *
 * On Android it shows a `KiteSurfaceView` with an `EglGlClient`, on iOS a `KiteGlUIView`, and on
 * the JVM a `KiteSurfaceCanvas` with an `AwtGlClient`.
 * When the composable leaves the composition, [client] gets [GlSurfaceClient.onContextLost]
 * before the view is released. A new [client] gets a new context after the old one gets
 * [GlSurfaceClient.onContextLost].
 *
 * Limits:
 * - The surface is not Compose content. Compose clip, alpha, rotation and shaders do not apply
 *   to it.
 * - On the JVM the limits of `KiteSurface` apply, and Windows has no context. The JVM overload with
 *   an `overlay` parameter shows controls over the surface.
 * - On native macOS and in the browser there is no host. The composable keeps its layout size,
 *   draws nothing and prints the reason once.
 */
@Composable
public expect fun KiteGlSurface(client: GlSurfaceClient, modifier: Modifier = Modifier)
