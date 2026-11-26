/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

/** How the alpha channel of a [PixelBuffer] relates to its colour channels. */
public enum class AlphaKind {
    /** The colour channels are not multiplied by alpha. */
    Straight,

    /** Each colour channel is already multiplied by alpha. */
    Premultiplied,

    /** Every pixel is fully opaque. The stored alpha is ignored. */
    Opaque,
}
