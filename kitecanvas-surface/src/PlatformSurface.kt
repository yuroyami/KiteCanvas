/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * The native surface that a host gives to its [SurfaceClient].
 *
 * - Android: an `android.view.Surface`.
 * - iOS, tvOS and native macOS: a `CALayer`. A host with a Metal layer gives a `CAMetalLayer`, so cast it.
 * - JVM: a `java.awt.Canvas`.
 * - Browser: a small class that holds an `HTMLCanvasElement`, in its `canvas` property.
 */
public expect class PlatformSurface
