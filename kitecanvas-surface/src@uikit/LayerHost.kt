/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSizeMake
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAMetalLayer
import platform.QuartzCore.CATransaction
import platform.UIKit.UIView
import kotlin.math.roundToInt

/** Fills a UIKit view with [layer] and reports the layer to the client of [lifecycle]. The views of this module share it. */
@OptIn(ExperimentalForeignApi::class)
internal class LayerHost(val layer: CALayer) {

    val lifecycle = SurfaceLifecycle()

    /** Sizes the layer to the bounds of [view], then reports what changed. */
    fun update(view: UIView) {
        val scale = view.contentScaleFactor
        val (w, h) = view.bounds.useContents { (size.width * scale).roundToInt() to (size.height * scale).roundToInt() }
        // No implicit animation, or the layer slides into place on each rotation.
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer.frame = view.bounds
        layer.contentsScale = scale
        (layer as? CAMetalLayer)?.drawableSize = CGSizeMake(w.toDouble(), h.toDouble())
        CATransaction.commit()
        if (view.window != null) lifecycle.show(layer, SurfaceSize.orNull(w, h, scale.toFloat())) else lifecycle.drop()
    }
}
