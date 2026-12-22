/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.browser.document
import org.w3c.dom.HTMLCanvasElement

internal actual fun testSurface(): PlatformSurface = PlatformSurface(document.createElement("canvas") as HTMLCanvasElement)
