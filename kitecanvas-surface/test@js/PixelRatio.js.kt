/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

internal actual fun setPixelRatio(ratio: Double) {
    js("Object.defineProperty(window, 'devicePixelRatio', { value: ratio, configurable: true })")
}
