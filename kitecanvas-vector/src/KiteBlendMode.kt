/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/**
 * How a paint mixes with the pixels under it. The modes and their formulas are those of
 * W3C Compositing and Blending Level 1. [Normal] paints over. The next 11 modes work on each
 * colour channel on its own. [Hue], [Saturation], [Color] and [Luminosity] work on hue,
 * saturation and luminosity. [Plus] is the `lighter` operator of W3C Compositing and Blending
 * Level 1.
 *
 * The enum is closed: no 1.x release adds a mode, so a `when` needs no `else`.
 */
public enum class KiteBlendMode {
    Normal,
    Multiply, Screen, Overlay, Darken, Lighten,
    ColorDodge, ColorBurn, HardLight, SoftLight,
    Difference, Exclusion,
    Hue, Saturation, Color, Luminosity,

    /** Adds the premultiplied colours and the alphas, each up to 1, as light adds up. */
    Plus;

    /** Holds factories that other libraries add, for example a parser of their own mode names. */
    public companion object
}
