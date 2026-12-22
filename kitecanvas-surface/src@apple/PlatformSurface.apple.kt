/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import platform.QuartzCore.CALayer

/** A `CALayer`. A host with [LayerKind.Metal] gives a `CAMetalLayer`, so cast it. */
public actual typealias PlatformSurface = CALayer
