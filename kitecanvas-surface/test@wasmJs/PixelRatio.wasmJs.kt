/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.yuroyami.kitecanvas.surface

private fun overridePixelRatio(ratio: Double): Unit =
    js("Object.defineProperty(window, 'devicePixelRatio', { value: ratio, configurable: true })")

internal actual fun setPixelRatio(ratio: Double) {
    overridePixelRatio(ratio)
}
