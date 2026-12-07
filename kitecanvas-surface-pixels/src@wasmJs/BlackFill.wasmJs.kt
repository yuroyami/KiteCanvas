/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */
@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.yuroyami.kitecanvas.surface.pixels

import org.w3c.dom.CanvasRenderingContext2D

internal actual fun CanvasRenderingContext2D.setBlackFill() {
    fillStyle = "black".toJsString()
}
