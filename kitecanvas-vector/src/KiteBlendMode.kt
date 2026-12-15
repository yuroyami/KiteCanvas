/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

/**
 * How a paint mixes with the pixels under it. The modes and their formulas are those of
 * W3C Compositing and Blending Level 1. [Normal] paints over. The next 11 modes work on each
 * colour channel on its own. [Hue], [Saturation], [Color] and [Luminosity] work on hue,
 * saturation and luminosity.
 */
public enum class KiteBlendMode {
    Normal,
    Multiply, Screen, Overlay, Darken, Lighten,
    ColorDodge, ColorBurn, HardLight, SoftLight,
    Difference, Exclusion,
    Hue, Saturation, Color, Luminosity;

    /** Holds factories that other libraries add, for example a parser of their own mode names. */
    public companion object
}
