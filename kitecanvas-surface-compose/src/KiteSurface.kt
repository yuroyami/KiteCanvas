/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind

/**
 * The native surface type of the platform: `android.view.Surface` on Android, `CALayer` on
 * iOS and `java.awt.Canvas` on the JVM.
 * In the browser it is a small class that holds the `HTMLCanvasElement`, because an abstract
 * browser type cannot be the actual type of this class.
 * Native macOS has no host, so the type there is a placeholder that no surface has.
 */
public expect class PlatformSurface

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
 * - On the JVM the surface is a heavyweight AWT component. Compose content drawn over it does not
 *   show and does not get mouse input. The JVM overload with an `overlay` parameter shows controls
 *   over the surface.
 * - On native macOS, Compose cannot host an AppKit view. The composable keeps its layout size,
 *   draws nothing and prints the reason once.
 *
 * @param kind the kind of surface on Android. Other platforms ignore it.
 */
@Composable
public expect fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier = Modifier,
    kind: SurfaceKind = SurfaceKind.Overlay,
)
