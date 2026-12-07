/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.yuroyami.kitecanvas.surface

import kotlinx.browser.document
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement

private external class ResizeObserver(callback: (JsAny, JsAny) -> Unit) : JsAny {
    fun observe(target: HTMLElement)
    fun disconnect()
}

internal actual fun newCanvas(): HTMLCanvasElement = document.createElement("canvas").unsafeCast<HTMLCanvasElement>()

internal actual fun observeResize(target: HTMLElement, onResize: () -> Unit): () -> Unit {
    val observer = ResizeObserver { _, _ -> onResize() }
    observer.observe(target)
    return { observer.disconnect() }
}
