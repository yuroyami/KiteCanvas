/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.vector

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * [width] by [height] pixels that paths fill and stroke into, in plain Kotlin. Device space is
 * the pixels: x runs right, y runs down, and (0, 0) is the top left corner of the top left pixel.
 * Edges are anti-aliased with 16 sub-rows per pixel. The same input gives the same pixels on every
 * target, except where trigonometry runs.
 *
 * The surface keeps premultiplied 8-bit pixels. Layers and clips nest:
 *
 * - [pushClip] makes the clip smaller, and [popClip] restores the clip from before it. A clip
 *   inside a clip multiplies the coverage of the two.
 * - [pushLayer] opens a layer that the paints after it go into, and [popLayer] composites it.
 *   [popLayer] also drops the clips that were pushed inside the layer.
 *
 * The constructor throws [IllegalArgumentException] for a side above 65,536 pixels or for more
 * than [maxPixels] pixels in all.
 *
 * ```kotlin
 * val surface = RasterSurface(48, 48)
 * val dot = KitePath.Builder().apply { arc(24.0, 24.0, 20.0, 0.0, 360.0); close() }.build()
 * surface.fill(dot, KiteMatrix.IDENTITY, Paint.Solid(0xFF2060C0.toInt()))
 * val pixels: PixelBuffer = surface.toPixelBuffer()
 * ```
 */
public class RasterSurface(
    /** The width in pixels. */
    public val width: Int,
    /** The height in pixels. */
    public val height: Int,
    maxPixels: Long = DEFAULT_MAX_PIXELS,
) {

    init {
        // Each side is bounded too: the scan keeps rows as wide as the surface, even when the other side is 0.
        require(
            width in 0..MAX_SIDE && height in 0..MAX_SIDE &&
                width.toLong() * height <= min(maxPixels, Int.MAX_VALUE.toLong()),
        ) {
            "a raster surface of $width by $height pixels is too large"
        }
    }

    /**
     * Pixels being drawn, premultiplied ARGB, with the clip depth they started at. A layer covers
     * its own device box, [w] by [h] pixels from ([left], [top]), not the whole surface.
     */
    private class Layer(val pixels: IntArray, val clipBase: Int, val left: Int, val top: Int, val w: Int, val h: Int) {
        /** The layer alpha and blend mode, which [popLayer] composites with. */
        var alpha = 1.0
        var blendMode = KiteBlendMode.Normal

        /** Whether the layer started from the pixels under it, so [popLayer] mixes it in instead of compositing it. */
        var fromBackdrop = false

        /** Whether [capture] opened the layer, so [popLayer] leaves it open. */
        var isCapture = false

        /**
         * The pixels a knockout layer started from, or null for a layer whose paints composite
         * over each other: each paint of a knockout layer replaces, inside its shape, what the
         * earlier paints left over these (ISO 32000-1, 11.4.6).
         */
        var knockoutBase: IntArray? = null

        /**
         * How much of each pixel the paints of this layer cover, or null when nothing asks for it.
         * A layer inside a knockout layer keeps it, because it knocks out by its shape and not by
         * its opacity.
         */
        var shape: FloatArray? = null

        val right: Int get() = left + w
        val bottom: Int get() = top + h
        fun index(x: Int, y: Int): Int = (y - top) * w + (x - left)
        fun at(x: Int, y: Int): Int = if (x < left || x >= right || y < top || y >= bottom) 0 else pixels[index(x, y)]

        /**
         * The alpha of the paints of this layer alone, without the pixels it started from, or null
         * when nothing asks for it. A layer that is not isolated and has a blend mode needs it to
         * take those pixels out again (ISO 32000-1, 11.4.8).
         */
        var paintAlpha: FloatArray? = null

        /** Counts a paint that covers [k] of pixel [i] with alpha [a] in the planes of the layer. */
        fun count(i: Int, k: Double, a: Double) {
            shape?.let { s ->
                val old = s[i].toDouble()
                s[i] = (old + k - old * k).toFloat()
            }
            paintAlpha?.let { s ->
                val old = s[i].toDouble()
                s[i] = (if (knockoutBase == null) old + a * k - old * a * k else old + (a - old) * k).toFloat()
            }
        }

        /** Counts a layer that covers [shape] of pixel [i] and adds [a] of alpha to it. */
        fun countBoth(i: Int, shape: Double, a: Double) {
            this.shape?.let { s -> val old = s[i].toDouble(); s[i] = (old + shape - old * shape).toFloat() }
            paintAlpha?.let { s -> val old = s[i].toDouble(); s[i] = (old + a - old * a).toFloat() }
        }

        /** Sets pixel [i], which started as [start], to [p] as it is. One that keeps its start counts as not painted. */
        fun set(i: Int, p: Int, start: Int) {
            pixels[i] = p
            shape?.set(i, if (p == start) 0f else 1f)
            paintAlpha?.set(i, if (p == start) 0f else {
                val a0 = start ushr 24
                if (a0 == 255) 1f else (((p ushr 24) - a0) / (255.0 - a0)).coerceIn(0.0, 1.0).toFloat()
            })
        }
    }

    /**
     * One clip: the coverage of each pixel, combined with the clips under it in the same layer,
     * kept over the box of the clip path only, [stride] pixels wide from ([originLeft], [originTop]).
     * [left], [top], [right] and [bottom] bound the pixels it lets through.
     */
    private class Clip(
        val mask: FloatArray, val originLeft: Int, val originTop: Int, val stride: Int,
        val left: Int, val top: Int, val right: Int, val bottom: Int,
    ) {
        fun at(x: Int, y: Int): Float =
            if (x < left || x >= right || y < top || y >= bottom) 0f else mask[(y - originTop) * stride + (x - originLeft)]
    }

    private val layers = ArrayList<Layer>().apply { add(Layer(IntArray(width * height), 0, 0, 0, width, height)) }
    private val clips = ArrayList<Clip>()
    private val scan = RasterScan(width, height)
    private val blend = RasterBlend()

    /** The colour of the pixel being painted, premultiplied red, green, blue and alpha. */
    private val color = DoubleArray(4)

    private val target: Layer get() = layers.last()

    /** The clip that drawing into the current layer goes through, or null for none. */
    private val clip: Clip? get() = if (clips.size > target.clipBase) clips.last() else null

    /** Fills [path] under [transform] with [paint], by the nonzero rule or by the even-odd rule when [evenOdd]. */
    public fun fill(
        path: KitePath, transform: KiteMatrix, paint: Paint, evenOdd: Boolean = false, blendMode: KiteBlendMode = KiteBlendMode.Normal,
    ) {
        scan.add(path, transform)
        paint(evenOdd, sourceOf(paint, transform), blendMode)
    }

    /**
     * Strokes [path] under [transform] with [paint] in [style]. The pen comes from [strokePen], so
     * a transform that skews or scales the axes differently draws an elliptical pen.
     */
    public fun stroke(
        path: KitePath, transform: KiteMatrix, paint: Paint, style: StrokeStyle, blendMode: KiteBlendMode = KiteBlendMode.Normal,
    ) {
        val pen = strokePen(transform, style.width, style.zeroWidthPx, style.minWidthPx)
        val scale = pen.dashScale
        val penStyle = StrokeStyle(
            pen.width, style.cap, style.join, style.miterLimit,
            style.dashes?.let { d -> DoubleArray(d.size) { d[it] * scale } }, style.dashPhase * scale,
        )
        val strokeMatrix = pen.strokeMatrix
        if (strokeMatrix == null) {
            val box = paintBounds()
            scan.add(path.transformed(pen.pathMatrix).strokeOutline(penStyle, tolerance = 0.05, DashLimits(box, pxPerUnit = 1.0)), KiteMatrix.IDENTITY)
        } else {
            // The largest stretch, not the area scale, so a curve stays within 0.05 pixels along every axis.
            val stretch = strokeMatrix.largestStretch()
            val box = strokeMatrix.invert()?.let { paintBounds().under(it) } ?: Bounds(0.0, 0.0, 0.0, 0.0)
            scan.add(path.strokeOutline(penStyle, tolerance = 0.05 / stretch, DashLimits(box, stretch)), strokeMatrix)
        }
        paint(false, sourceOf(paint, transform), blendMode)
    }

    /** Makes the clip smaller: from now on paints land only inside [path] under [transform]. */
    public fun pushClip(path: KitePath, transform: KiteMatrix, evenOdd: Boolean = false) {
        val under = clip
        // The mask covers the clip path's device box, cut to the clip under it, not the surface.
        // The bounds leave out points that are not finite. A contour that has one draws nothing.
        val device = path.bounds(transform)?.let { boxOf(it.minX, it.minY, it.maxX, it.maxY) } ?: intArrayOf(0, 0, 0, 0)
        val box = intersect(device, under?.let { intArrayOf(it.left, it.top, it.right, it.bottom) } ?: intArrayOf(0, 0, width, height))
        val stride = box[2] - box[0]
        val mask = FloatArray(stride * (box[3] - box[1]))
        var left = width; var top = height; var right = 0; var bottom = 0
        scan.add(path, transform)
        scan.fill(evenOdd, box[0], box[1], box[2], box[3]) { y, from, to, coverage ->
            for (x in from..to) {
                // The float rounds once, at the store, on every target.
                val c = (coverage[x] * (under?.at(x, y)?.toDouble() ?: 1.0)).toFloat()
                if (c <= 0f) continue
                mask[(y - box[1]) * stride + (x - box[0])] = c
                left = min(left, x); right = max(right, x + 1); top = min(top, y); bottom = max(bottom, y + 1)
            }
        }
        clips.add(if (left < right) Clip(mask, box[0], box[1], stride, left, top, right, bottom) else Clip(FloatArray(0), 0, 0, 0, 0, 0, 0, 0))
    }

    /** Restores the clip from before the last [pushClip] of the current layer. Does nothing when the layer has none. */
    public fun popClip() {
        if (clips.size > target.clipBase) clips.removeAt(clips.size - 1)
    }

    /**
     * Opens a layer. The paints until the matching [popLayer] go into it, and [popLayer]
     * composites it with [alpha] and [blendMode].
     *
     * - [bounds] is the device box of the layer, or null for the whole surface. The layer is cut
     *   to the box where it can composite, so a small layer costs its own area. An infinite side
     *   sets no limit there, and a box with a NaN side is empty.
     * - An [isolated] layer starts clear. A layer that is not isolated starts from the pixels
     *   under it, so its paints blend with them. [popLayer] takes those pixels out again, so they
     *   count once (ISO 32000-1, 11.4.8).
     * - In a [knockout] layer each paint replaces the earlier paints of the layer inside its shape
     *   (ISO 32000-1, 11.4.6). A layer inside it does the same with the shape of its paints, and
     *   when it is not isolated it starts from the pixels that the knockout layer started from.
     */
    public fun pushLayer(
        alpha: Double = 1.0,
        blendMode: KiteBlendMode = KiteBlendMode.Normal,
        bounds: Bounds? = null,
        isolated: Boolean = true,
        knockout: Boolean = false,
    ) {
        val wanted = bounds?.let { boxOf(it.minX, it.minY, it.maxX, it.maxY) } ?: intArrayOf(0, 0, width, height)
        val box = intersect(wanted, paintBox())
        val layer = Layer(IntArray((box[2] - box[0]) * (box[3] - box[1])), clips.size, box[0], box[1], box[2] - box[0], box[3] - box[1])
        layer.alpha = unit(alpha)
        layer.blendMode = blendMode
        layer.fromBackdrop = !isolated
        if (layer.fromBackdrop) {
            val under = target
            val from = under.knockoutBase ?: under.pixels
            // The layer's box is inside the box of the layer under it.
            for (y in layer.top until layer.bottom) from.copyInto(layer.pixels, (y - layer.top) * layer.w, under.index(layer.left, y), under.index(layer.left, y) + layer.w)
        }
        if (knockout) layer.knockoutBase = layer.pixels.copyOf()
        if (target.knockoutBase != null || target.shape != null) layer.shape = FloatArray(layer.pixels.size)
        if (!isolated && (blendMode != KiteBlendMode.Normal || target.paintAlpha != null)) layer.paintAlpha = FloatArray(layer.pixels.size)
        layers.add(layer)
    }

    /**
     * Closes the last layer that [pushLayer] opened, drops the clips pushed inside it, and
     * composites it onto the layer under it, multiplied by [mask] when there is one. Does nothing
     * when no layer is open, or when the last one is the buffer of a [capture].
     */
    public fun popLayer(mask: AlphaMask? = null) {
        if (layers.size < 2 || target.isCapture) return
        val layer = layers.removeAt(layers.size - 1)
        while (clips.size > layer.clipBase) clips.removeAt(clips.size - 1)
        // A layer that is not isolated already holds the pixels under it, so compositing it over them would
        // count them twice. In Normal, mixing gives the same result as taking them out, with less rounding.
        if (layer.fromBackdrop && layer.blendMode == KiteBlendMode.Normal) mixIn(layer, mask, layer.alpha)
        else composite(layer, mask, layer.alpha, layer.blendMode)
    }

    /**
     * Draws [pixels] where [transform] maps the unit square. Row 0 of the buffer is at y = 1 of the
     * unit square, as in PDF image space, so [KiteMatrix.forPixels] draws a buffer upright at its
     * own size. [smooth] samples bilinearly; otherwise each device pixel takes the nearest pixel.
     * A premultiplied `ArgbInt` buffer is read as it is, with no copy.
     */
    public fun drawPixels(
        pixels: PixelBuffer, transform: KiteMatrix, alpha: Double = 1.0, smooth: Boolean = true, blendMode: KiteBlendMode = KiteBlendMode.Normal,
    ) {
        val inverse = transform.invert() ?: return
        if (pixels.width == 0 || pixels.height == 0) return
        val src = premultipliedInts(pixels)
        val source = ImageSource(src.ints, src.offset, src.rowStride, src.width, src.height, inverse, smooth, unit(alpha))
        scan.add(UNIT_SQUARE, transform)
        paint(false, source, blendMode)
    }

    /**
     * The pixels of the current layer in a box of the surface, premultiplied, as a new buffer.
     * Pixels outside the layer are clear. Throws [IllegalArgumentException] when the box is not
     * inside the surface.
     */
    public fun snapshot(left: Int = 0, top: Int = 0, width: Int = this.width, height: Int = this.height): PixelBuffer {
        require(width >= 0 && height >= 0 && left >= 0 && top >= 0 && left.toLong() + width <= this.width && top.toLong() + height <= this.height) {
            "a $width by $height box at ($left, $top) is outside a ${this.width} by ${this.height} surface"
        }
        val layer = target
        val out = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) out[y * width + x] = layer.at(left + x, top + y)
        return PixelBuffer.ofInts(out, width, height, AlphaKind.Premultiplied)
    }

    /**
     * The box of device pixels that a paint can reach now: the box of the current layer, cut by
     * the box of the current clip. The sides are whole pixels. When nothing can show, the box is
     * empty, with its four sides at 0.
     */
    public fun paintBounds(): Bounds {
        val box = paintBox()
        return Bounds(box[0].toDouble(), box[1].toDouble(), box[2].toDouble(), box[3].toDouble())
    }

    /**
     * Writes [pixels] into the current layer with their top left corner at ([left], [top]), pixel
     * for pixel, as the HTML canvas `putImageData` does. No transform, clip, alpha or blend mode
     * applies: each pixel of the buffer replaces the pixel under it. The part outside the layer
     * is dropped.
     */
    public fun writePixels(pixels: PixelBuffer, left: Int, top: Int) {
        val layer = target
        // Longs, so a position near Int.MAX_VALUE cannot wrap around into the layer.
        val x0 = max(layer.left.toLong(), left.toLong())
        val y0 = max(layer.top.toLong(), top.toLong())
        val x1 = min(layer.right.toLong(), left.toLong() + pixels.width)
        val y1 = min(layer.bottom.toLong(), top.toLong() + pixels.height)
        if (x0 >= x1 || y0 >= y1) return
        val src = premultipliedInts(pixels)
        for (y in y0.toInt() until y1.toInt()) for (x in x0.toInt() until x1.toInt()) {
            layer.set(layer.index(x, y), src.ints[src.offset + (y - top) * src.rowStride + (x - left)], startOf(layer, x, y))
        }
    }

    /**
     * Runs [content] with every paint going into a new buffer over a box of the surface, [width]
     * by [height] pixels from ([left], [top]), and returns that buffer, premultiplied. Nothing
     * reaches the layer under it.
     *
     * - The buffer starts as a copy of [initial], or clear when it is null.
     * - The clips from before the call do not apply inside it. The content can clip, open layers
     *   and draw pixels as usual, and a capture inside a capture works.
     * - Layers that the content leaves open close as [popLayer] closes them, before the buffer returns.
     * - When [content] throws, the capture and the layers it opened are dropped, and the exception
     *   goes on. The surface stays usable.
     *
     * Throws [IllegalArgumentException] when the box is not inside the surface, or when [initial]
     * has another size.
     */
    public fun capture(left: Int, top: Int, width: Int, height: Int, initial: PixelBuffer? = null, content: () -> Unit): PixelBuffer {
        require(width >= 0 && height >= 0 && left >= 0 && top >= 0 && left.toLong() + width <= this.width && top.toLong() + height <= this.height) {
            "a $width by $height box at ($left, $top) is outside a ${this.width} by ${this.height} surface"
        }
        require(initial == null || initial.width == width && initial.height == height) {
            "the initial buffer is ${initial?.width} by ${initial?.height}, not $width by $height"
        }
        val pixels = IntArray(width * height)
        if (initial != null) {
            val src = premultipliedInts(initial)
            for (y in 0 until height) src.ints.copyInto(pixels, y * width, src.offset + y * src.rowStride, src.offset + y * src.rowStride + width)
        }
        val base = layers.size
        val capture = Layer(pixels, clips.size, left, top, width, height)
        capture.isCapture = true
        layers.add(capture)
        try {
            content()
        } catch (t: Throwable) {
            while (layers.size > base) layers.removeAt(layers.size - 1)
            while (clips.size > capture.clipBase) clips.removeAt(clips.size - 1)
            throw t
        }
        while (layers.size > base + 1) popLayer()
        layers.removeAt(layers.size - 1)
        while (clips.size > capture.clipBase) clips.removeAt(clips.size - 1)
        return PixelBuffer.ofInts(pixels, width, height, AlphaKind.Premultiplied)
    }

    /**
     * The pixels of the surface with straight alpha, as a new buffer. It reads the first layer, so
     * open layers are not in it. [snapshot] reads the current layer.
     */
    public fun toPixelBuffer(): PixelBuffer {
        val src = layers.first().pixels
        return PixelBuffer.ofInts(IntArray(src.size) { RasterBlend.unpremultiply(src[it]) }, width, height, AlphaKind.Straight)
    }

    /**
     * Sets every pixel of the current layer to one colour, with channels from 0 to 1 and straight
     * alpha. No clip applies. With no open layer, that is every pixel of the surface.
     */
    public fun clear(red: Double = 0.0, green: Double = 0.0, blue: Double = 0.0, alpha: Double = 0.0) {
        val a = unit(alpha)
        val p = RasterBlend.pack(unit(red) * a, unit(green) * a, unit(blue) * a, a)
        val layer = target
        if (layer.shape == null && layer.paintAlpha == null) return layer.pixels.fill(p)
        for (y in layer.top until layer.bottom) for (x in layer.left until layer.right) layer.set(layer.index(x, y), p, startOf(layer, x, y))
    }

    /** Sets every pixel of the current layer to the straight colour [argb], read as 0xAARRGGBB. */
    public fun clear(argb: Int) {
        clear((argb ushr 16 and 255) / 255.0, (argb ushr 8 and 255) / 255.0, (argb and 255) / 255.0, (argb ushr 24) / 255.0)
    }

    /** The pixel that [layer], the current layer or the one just closed, started from at ([x], [y]). */
    private fun startOf(layer: Layer, x: Int, y: Int): Int {
        if (!layer.fromBackdrop) return 0
        // The layer under it does not change while [layer] is open.
        val under = if (layer === target) layers[layers.size - 2] else target
        return (under.knockoutBase ?: under.pixels)[under.index(x, y)]
    }

    /** [pixels] as premultiplied `ArgbInt`: the buffer itself when it already is, else a copy. */
    private fun premultipliedInts(pixels: PixelBuffer): PixelBuffer =
        if (pixels.layout == PixelLayout.ArgbInt && pixels.alphaKind == AlphaKind.Premultiplied) pixels
        else pixels.converted(PixelLayout.ArgbInt, AlphaKind.Premultiplied)

    /** [l], [t], [r] and [b] rounded out to whole pixels inside the surface. An infinite side goes to the edge of the surface; a NaN side gives an empty box. */
    private fun boxOf(l: Double, t: Double, r: Double, b: Double): IntArray {
        if (!(l <= r && t <= b)) return intArrayOf(0, 0, 0, 0)
        return intArrayOf(
            floor(l).coerceIn(0.0, width.toDouble()).toInt(), floor(t).coerceIn(0.0, height.toDouble()).toInt(),
            ceil(r).coerceIn(0.0, width.toDouble()).toInt(), ceil(b).coerceIn(0.0, height.toDouble()).toInt(),
        )
    }

    /** The intersection of two boxes of left, top, right and bottom, empty as 0, 0, 0, 0. */
    private fun intersect(a: IntArray, b: IntArray): IntArray {
        val l = max(a[0], b[0]); val t = max(a[1], b[1]); val r = min(a[2], b[2]); val bt = min(a[3], b[3])
        return if (l >= r || t >= bt) intArrayOf(0, 0, 0, 0) else intArrayOf(l, t, r, bt)
    }

    /** Where paints into the current layer can land: the layer's box, cut to its clip. */
    private fun paintBox(): IntArray {
        val layer = target
        val c = clip
        val box = intArrayOf(layer.left, layer.top, layer.right, layer.bottom)
        return if (c == null) box else intersect(box, intArrayOf(c.left, c.top, c.right, c.bottom))
    }

    /**
     * Lays the premultiplied paint ([r], [g], [b], [a]) in [mode] at [i] of [layer] with coverage
     * [k]: over what is there, or in a knockout layer over the layer's initial pixels, mixed in
     * by the coverage, so a paint replaces the earlier paints of its layer inside its shape.
     */
    private fun lay(layer: Layer, i: Int, r: Double, g: Double, b: Double, a: Double, k: Double, mode: KiteBlendMode) {
        val dst = layer.pixels
        val base = layer.knockoutBase
        layer.count(i, k, a)
        if (base == null) {
            dst[i] = blend.over(dst[i], r * k, g * k, b * k, a * k, mode)
            return
        }
        val full = blend.over(base[i], r, g, b, a, mode)
        dst[i] = if (k >= 1.0) full else mix(dst[i], full, k)
    }

    /**
     * Mixes [content], a layer that started from the pixels under it, into the current layer by
     * [alpha], [mask] and the clip: the pixels under it where they give 0, the content where they give 1.
     */
    private fun mixIn(content: Layer, mask: AlphaMask?, alpha: Double) {
        val c = clip
        val layer = target
        val dst = layer.pixels
        val base = layer.knockoutBase
        val box = intersect(paintBox(), intArrayOf(content.left, content.top, content.right, content.bottom))
        for (y in box[1] until box[3]) for (x in box[0] until box[2]) {
            val inClip = c?.at(x, y)?.toDouble() ?: 1.0
            val opacity = alpha * (mask?.at(x, y) ?: 1.0)
            val i = layer.index(x, y)
            val j = content.index(x, y)
            val shape = content.shape?.get(j)?.toDouble() ?: 0.0
            val paintAlpha = content.paintAlpha?.get(j)?.toDouble() ?: 0.0
            if (base != null) {
                if (shape > 0.0 && inClip > 0.0) {
                    dst[i] = knock(dst[i], base[i], content.pixels[j], shape, opacity, inClip)
                    layer.count(i, shape * inClip, min(1.0, paintAlpha * opacity / shape))
                }
                continue
            }
            val k = opacity * inClip
            if (k <= 0.0) continue
            dst[i] = mix(dst[i], content.pixels[j], k)
            layer.countBoth(i, shape * inClip, paintAlpha * k)
        }
    }

    /**
     * Draws the paints of the layer [src], multiplied by [alpha] and [mask], onto the current layer
     * through its clip. A layer that is not isolated first loses the pixels it started from.
     */
    private fun composite(src: Layer, mask: AlphaMask?, alpha: Double, mode: KiteBlendMode) {
        val c = clip
        val layer = target
        val box = intersect(paintBox(), intArrayOf(src.left, src.top, src.right, src.bottom))
        val shapes = src.shape
        val paintAlpha = src.paintAlpha
        for (y in box[1] until box[3]) {
            for (x in box[0] until box[2]) {
                val j = src.index(x, y)
                val p = src.pixels[j]
                if (p == 0 && shapes == null) continue
                val inClip = c?.at(x, y)?.toDouble() ?: 1.0
                // In a knockout layer, alpha and mask change the colour. Only the shape and the clip replace what is there.
                val shape = shapes?.get(j)?.toDouble() ?: 1.0
                val opacity = alpha * (mask?.at(x, y) ?: 1.0)
                val k = if (shapes == null) opacity * inClip else shape * inClip
                if (k <= 0.0) continue
                if (paintAlpha == null) {
                    for (ch in 0..3) color[ch] = (p ushr SHIFTS[ch] and 255) / 255.0
                } else {
                    val a = paintAlpha[j].toDouble()
                    if (a <= 0.0 && shapes == null) continue
                    withoutStart(p, startOf(src, x, y), a, color)
                }
                if (shapes != null) for (ch in 0..3) color[ch] = min(1.0, color[ch] * opacity / shape)
                lay(layer, layer.index(x, y), color[0], color[1], color[2], color[3], k, mode)
            }
        }
    }

    /** Fills the edges added to the scan with [source], through the clip. A null source drops the edges. */
    private fun paint(evenOdd: Boolean, source: Source?, mode: KiteBlendMode) {
        if (source == null) {
            scan.fill(evenOdd, 0, 0, 0, 0) { _, _, _, _ -> }
            return
        }
        val c = clip
        val layer = target
        val box = paintBox()
        scan.fill(evenOdd, box[0], box[1], box[2], box[3]) { y, from, to, coverage ->
            for (x in from..to) {
                val k = coverage[x] * (c?.at(x, y)?.toDouble() ?: 1.0)
                if (k <= 0.0) continue
                if (!source.at(x + 0.5, y + 0.5, color)) continue
                lay(layer, layer.index(x, y), color[0], color[1], color[2], color[3], k, mode)
            }
        }
    }

    /** What a paint lays down at a device point: premultiplied red, green, blue and alpha, or nothing. */
    private interface Source {
        fun at(x: Double, y: Double, out: DoubleArray): Boolean
    }

    /** The source of [paint] under [transform], or null for one that paints nothing. */
    private fun sourceOf(paint: Paint, transform: KiteMatrix): Source? = when (paint) {
        is Paint.Solid -> {
            val a = unit(paint.alpha)
            val r = unit(paint.red) * a
            val g = unit(paint.green) * a
            val b = unit(paint.blue) * a
            object : Source {
                override fun at(x: Double, y: Double, out: DoubleArray): Boolean {
                    out[0] = r; out[1] = g; out[2] = b; out[3] = a
                    return true
                }
            }
        }
        is Paint.LinearGradient -> {
            val inverse = transform.concat(paint.transform).invert()
            val colors = paint.colors
            if (inverse == null || colors == null) null else {
                val dx = paint.x1 - paint.x0
                val dy = paint.y1 - paint.y0
                val len2 = dx * dx + dy * dy
                object : Source {
                    override fun at(x: Double, y: Double, out: DoubleArray): Boolean {
                        val u = inverse.transformX(x, y)
                        val v = inverse.transformY(x, y)
                        val t = spreadT(if (len2 == 0.0) 0.0 else ((u - paint.x0) * dx + (v - paint.y0) * dy) / len2, paint.spreadStart, paint.spreadEnd)
                        if (t.isNaN()) return false
                        colors.put(t, out)
                        return true
                    }
                }
            }
        }
        is Paint.RadialGradient -> {
            val inverse = transform.concat(paint.transform).invert()
            val colors = paint.colors
            if (inverse == null || colors == null) null else {
                object : Source {
                    override fun at(x: Double, y: Double, out: DoubleArray): Boolean {
                        val raw = radialT(
                            paint.x0, paint.y0, paint.r0, paint.x1, paint.y1, paint.r1,
                            inverse.transformX(x, y), inverse.transformY(x, y), paint.spreadStart, paint.spreadEnd,
                        )
                        val t = spreadT(raw, paint.spreadStart, paint.spreadEnd)
                        if (t.isNaN()) return false
                        colors.put(t, out)
                        return true
                    }
                }
            }
        }
    }

    /**
     * Pixels [w] by [h], premultiplied ARGB from [offset] with [stride] ints per row, mapped by
     * [inverse] from device space to the unit square, row 0 at y = 1.
     */
    private class ImageSource(
        private val pixels: IntArray, private val offset: Int, private val stride: Int, private val w: Int, private val h: Int,
        private val inverse: KiteMatrix, private val smooth: Boolean, private val alpha: Double,
    ) : Source {
        override fun at(x: Double, y: Double, out: DoubleArray): Boolean {
            val u = inverse.transformX(x, y) * w
            val v = (1 - inverse.transformY(x, y)) * h
            val p = if (smooth) bilinear(u - 0.5, v - 0.5) else px(u.toInt(), v.toInt())
            val k = alpha / 255.0
            out[0] = (p ushr 16 and 255) * k
            out[1] = (p ushr 8 and 255) * k
            out[2] = (p and 255) * k
            out[3] = (p ushr 24) * k
            return true
        }

        private fun bilinear(u: Double, v: Double): Int {
            val x0 = floor(u).toInt()
            val y0 = floor(v).toInt()
            val fx = u - x0
            val fy = v - y0
            val a = px(x0, y0); val b = px(x0 + 1, y0); val c = px(x0, y0 + 1); val d = px(x0 + 1, y0 + 1)
            var out = 0
            var shift = 24
            while (shift >= 0) {
                val top = (a ushr shift and 255) * (1 - fx) + (b ushr shift and 255) * fx
                val bottom = (c ushr shift and 255) * (1 - fx) + (d ushr shift and 255) * fx
                out = out or (((top * (1 - fy) + bottom * fy) + 0.5).toInt().coerceIn(0, 255) shl shift)
                shift -= 8
            }
            return out
        }

        private fun px(x: Int, y: Int): Int = pixels[offset + y.coerceIn(0, h - 1) * stride + x.coerceIn(0, w - 1)]
    }

    /** The size limits of a surface. */
    public companion object {
        /** The most pixels a surface has unless the constructor sets another limit: 40,000,000. */
        public const val DEFAULT_MAX_PIXELS: Long = 40_000_000

        /** The longest side of a surface, 65,536 pixels, about the most that a browser canvas allows. */
        private const val MAX_SIDE = 1 shl 16

        private val UNIT_SQUARE = KitePath.Builder().apply { rectangle(0.0, 0.0, 1.0, 1.0) }.build()

        /** Where red, green, blue and alpha sit in a pixel. */
        private val SHIFTS = intArrayOf(16, 8, 0, 24)

        /**
         * The premultiplied paints of a pixel [p] of a layer that started from [start], where the
         * paints alone have alpha [a]: C = Cn + (Cn - C0) * (a0 / a - a0), of ISO 32000-1, 11.4.8.
         */
        private fun withoutStart(p: Int, start: Int, a: Double, out: DoubleArray) {
            val an = (p ushr 24) / 255.0
            val a0 = (start ushr 24) / 255.0
            for (ch in 0..2) {
                val cn = if (an == 0.0) 0.0 else (p ushr SHIFTS[ch] and 255) / 255.0 / an
                val c0 = if (a0 == 0.0) 0.0 else (start ushr SHIFTS[ch] and 255) / 255.0 / a0
                out[ch] = (cn * a + (cn - c0) * a0 * (1 - a)).coerceIn(0.0, a)
            }
            out[3] = a
        }

        /**
         * A pixel [dst] of a knockout layer after a layer that is not isolated: the layer started
         * from [base], ended as [content], and covers [shape] of the pixel. Inside the shape it
         * replaces [dst] by [base] moved toward the content by [opacity].
         */
        private fun knock(dst: Int, base: Int, content: Int, shape: Double, opacity: Double, clip: Double): Int {
            var out = 0
            var shift = 24
            while (shift >= 0) {
                val d = dst ushr shift and 0xFF
                val b = base ushr shift and 0xFF
                // The content is the base moved by the shape already, so the shape is not applied to it again.
                val to = shape * (b - d) + opacity * ((content ushr shift and 0xFF) - b)
                out = out or ((d + clip * to + 0.5).toInt().coerceIn(0, 255) shl shift)
                shift -= 8
            }
            return out
        }

        /** [from] towards [to] by [t], channel by channel, both premultiplied ARGB. */
        private fun mix(from: Int, to: Int, t: Double): Int {
            var out = 0
            var shift = 24
            while (shift >= 0) {
                val a = from ushr shift and 0xFF
                val b = to ushr shift and 0xFF
                out = out or ((a + (b - a) * t + 0.5).toInt().coerceIn(0, 255) shl shift)
                shift -= 8
            }
            return out
        }

        /**
         * The largest factor by which the matrix stretches a length: the largest singular value
         * of its linear part, in the closed form for a 2 by 2 matrix, which cannot overflow.
         */
        private fun KiteMatrix.largestStretch(): Double = (exactHypot(a + d, c - b) + exactHypot(a - d, c + b)) / 2

        private fun KitePath.transformed(m: KiteMatrix): KitePath {
            val b = KitePath.Builder()
            // A path with no first move starts at its own origin, which is not the origin of the device.
            if (segments.isNotEmpty() && segments[0] !is KitePath.Segment.MoveTo) b.moveTo(m.e, m.f)
            for (s in segments) when (s) {
                is KitePath.Segment.MoveTo -> b.moveTo(m.transformX(s.x, s.y), m.transformY(s.x, s.y))
                is KitePath.Segment.LineTo -> b.lineTo(m.transformX(s.x, s.y), m.transformY(s.x, s.y))
                is KitePath.Segment.QuadTo -> b.quadTo(m.transformX(s.x1, s.y1), m.transformY(s.x1, s.y1), m.transformX(s.x2, s.y2), m.transformY(s.x2, s.y2))
                is KitePath.Segment.CurveTo -> b.curveTo(
                    m.transformX(s.x1, s.y1), m.transformY(s.x1, s.y1), m.transformX(s.x2, s.y2), m.transformY(s.x2, s.y2),
                    m.transformX(s.x3, s.y3), m.transformY(s.x3, s.y3),
                )
                KitePath.Segment.Close -> b.close()
            }
            return b.build()
        }
    }
}
