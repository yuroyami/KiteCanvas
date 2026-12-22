/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.GlOptions
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient

/**
 * Hosts an OpenGL [client] in Compose. The host owns the context and the render thread.
 *
 * On Android it shows a `KiteSurfaceView` with an `EglGlClient`, on iOS a `KiteGlUIView`, and on
 * the JVM a `KiteSurfaceCanvas` with an `AwtGlClient`.
 * When the composable leaves the composition, [client] gets [GlSurfaceClient.onContextGone]
 * before the view is released. A new [client] or new [glOptions] make a new context after the old one goes.
 *
 * The limits of [KiteSurface] apply. Where [hasGlSurface] is `false`, [client] gets one call of
 * [GlSurfaceClient.onContextFailed] on the main thread. Show pixel frames through [KiteSurface] there.
 *
 * @param options What this platform lets you choose about the surface.
 * @param glOptions The buffers that [client] needs besides colour, for example a depth buffer.
 * @param overlay Content over the surface, as in [KiteSurface].
 */
@Composable
public expect fun KiteGlSurface(
    client: GlSurfaceClient,
    modifier: Modifier = Modifier,
    options: SurfaceOptions = SurfaceOptions.Default,
    glOptions: GlOptions = GlOptions(),
    overlay: (@Composable () -> Unit)? = null,
)

/**
 * `true` where [KiteGlSurface] has an OpenGL host: on Android, on iOS, and on the JVM on macOS and Linux with
 * the native library of KiteCanvas. The context can still fail to start, so handle
 * [GlSurfaceClient.onContextFailed] too.
 */
public expect val hasGlSurface: Boolean
