/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/** Which areas are inside a path whose contours overlap. */
public enum class FillRule {
    /** An area is inside when the contours around it turn more times one way than the other. */
    NonZero,

    /** An area is inside when an odd number of contours lies around it. */
    EvenOdd,
}
