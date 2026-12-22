/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import platform.QuartzCore.CALayer

internal actual fun testSurface(): PlatformSurface = CALayer()
