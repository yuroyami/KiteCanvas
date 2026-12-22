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
 * - [mark] and [restore] go back to an earlier state in one step.
 *
 * ```kotlin
 * val surface = RasterSurface(48, 48)
 * val dot = KitePath.Builder().apply { arc(24.0, 24.0, 20.0, 0.0, 360.0); close() }.build()
 * surface.fill(dot, Paint.Solid(KiteColor.argb(0xFF2060C0.toInt())))
 * val pixels: PixelBuffer = surface.toPixelBuffer()
 * ```
 *
 * Use one surface on one thread at a time.
 */
public class RasterSurface private constructor(
    private val buffer: PixelBuffer,
    @Suppress("UNUSED_PARAMETER") checked: Unit,
) {

    /**
     * A surface that draws into [target], over the pixels that are there. The buffer shows each paint at once, except a paint inside
     * a layer, which shows when the layer closes. The buffer can be a part of a larger one, for example a [PixelBuffer.subBuffer].
     *
     * Throws [IllegalArgumentException] when [target] is not a premultiplied `ArgbInt` buffer, or has a side above 65,536 pixels.
     */
    public constructor(target: PixelBuffer) : this(target.also(::requireTarget), Unit)

    /**
     * A clear surface of [width] by [height] pixels.
     *
     * Throws [IllegalArgumentException] for a side above 65,536 pixels or for more than [maxPixels] pixels in all.
     */
    public constructor(width: Int, height: Int, maxPixels: Long = DEFAULT_MAX_PIXELS) : this(newBuffer(width, height, maxPixels), Unit)

    /** The width in pixels. */
    public val width: Int get() = buffer.width

    /** The height in pixels. */
    public val height: Int get() = buffer.height

    /** The box of all the pixels. */
    public val bounds: PixelRect = PixelRect(0, 0, buffer.width, buffer.height)

    /**
     * Pixels being drawn, premultiplied ARGB, with the clip depth they started at. A layer covers
     * [box] on the surface, not the whole surface. Its pixels start at [offset], with [stride] pixels from row to row.
     */
    private class Layer(val pixels: IntArray, val clipBase: Int, val box: PixelRect, val offset: Int = 0, val stride: Int = box.width) {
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

        fun index(x: Int, y: Int): Int = offset + (y - box.top) * stride + (x - box.left)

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

    private val layers = ArrayList<Layer>().apply { add(Layer(buffer.ints, 0, bounds, buffer.offset, buffer.rowStride)) }
    private val clips = ArrayList<RasterClip>()
    private val scan = RasterScan(width)
    private val stroker = Stroker()
    private val painter = Painter()
    private val blend = RasterBlend()

    /** The colour of the layer pixel being composited, premultiplied red, green, blue and alpha. */
    private val color = DoubleArray(4)

    private val target: Layer get() = layers.last()

    /** The clip that drawing into the current layer goes through, or null for none. */
    private val clip: RasterClip? get() = if (clips.size > target.clipBase) clips.last() else null

    /**
     * Fills the inside of [path], as [rule] says, with [paint]. [transform] maps the path and the paint to pixels. The paint is
     * multiplied by [alpha] and mixes with the pixels under it in [blendMode].
     */
    public fun fill(
        path: KitePath, paint: Paint, transform: KiteMatrix = KiteMatrix.IDENTITY, rule: FillRule = FillRule.NonZero,
        alpha: Double = 1.0, blendMode: KiteBlendMode = KiteBlendMode.Normal,
    ) {
        startScan(transform)
        scan.add(path)
        // Most of the paths of a drawing larger than the surface end here.
        if (scan.finish()) paint(rule, sourceOf(paint, transform, unit(alpha)), blendMode)
    }

    /**
     * Strokes [path] in [style] with [paint]. [transform] maps the path, the pen and the paint to pixels. The pen comes from
     * [strokePen], so a transform that skews or scales the axes differently draws an elliptical pen, and [floor] keeps a thin
     * pen visible. The paint is multiplied by [alpha] and mixes with the pixels under it in [blendMode].
     */
    public fun stroke(
        path: KitePath, paint: Paint, style: StrokeStyle, transform: KiteMatrix = KiteMatrix.IDENTITY, floor: StrokeFloor = StrokeFloor.NONE,
        alpha: Double = 1.0, blendMode: KiteBlendMode = KiteBlendMode.Normal,
    ) {
        val pen = strokePen(transform, style.width, floor)
        val scale = pen.dashScale
        val penStyle = style.copy(
            width = pen.width, dashes = style.pattern?.let { d -> DoubleArray(d.size) { d[it] * scale } }, dashPhase = style.dashPhase * scale,
        )
        val strokeMatrix = pen.strokeMatrix ?: KiteMatrix.IDENTITY
        // The largest stretch, not the area scale, so a curve stays within the tolerance along every axis.
        val stretch = if (pen.strokeMatrix == null) 1.0 else strokeMatrix.largestStretch()
        val box = paintBounds().toBounds()
        val visible = if (pen.strokeMatrix == null) box else strokeMatrix.invert()?.let { box.under(it) }
        startScan(strokeMatrix)
        stroker.stroke(path, pen.pathMatrix, penStyle, RasterScan.TOLERANCE / stretch, StrokeLimits(visible ?: Bounds(0.0, 0.0, 0.0, 0.0), stretch), scan)
        if (scan.finish()) paint(FillRule.NonZero, sourceOf(paint, transform, unit(alpha)), blendMode)
    }

    /** Starts a drawing over the pixels that a paint can reach. */
    private fun startScan(transform: KiteMatrix) {
        scan.start(paintBounds(), transform)
    }

    /** Makes the clip smaller: from now on paints land only inside [path] under [transform], as [rule] says. */
    public fun pushClip(path: KitePath, transform: KiteMatrix = KiteMatrix.IDENTITY, rule: FillRule = FillRule.NonZero) {
        val under = clip
        // The clip covers the path's device box, cut to the clip under it, not the surface.
        // The bounds leave out points that are not finite. A contour that has one draws nothing.
        val box = (path.bounds(transform)?.let(::pixelsOf) ?: PixelRect.EMPTY).intersect(under?.box ?: bounds)
        scan.start(box, transform)
        scan.add(path)
        val builder = RasterClipBuilder(under, box)
        scan.fill(rule, builder)
        clips.add(builder.build())
    }

    /**
     * Restores the clip from before the last [pushClip]. Throws [IllegalStateException] when no clip was pushed since the last
     * layer opened.
     */
    public fun popClip() {
        check(clips.size > target.clipBase) { "popClip has no clip to drop in the current layer" }
        clips.removeAt(clips.size - 1)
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
        val box = if (bounds == null) paintBounds() else pixelsOf(bounds).intersect(paintBounds())
        val layer = Layer(IntArray(box.width * box.height), clips.size, box)
        layer.alpha = unit(alpha)
        layer.blendMode = blendMode
        layer.fromBackdrop = !isolated
        if (layer.fromBackdrop) {
            val under = target
            val from = under.knockoutBase ?: under.pixels
            // The layer's box is inside the box of the layer under it.
            for (y in box.top until box.bottom) {
                val start = under.index(box.left, y)
                from.copyInto(layer.pixels, layer.index(box.left, y), start, start + box.width)
            }
        }
        if (knockout) layer.knockoutBase = layer.pixels.copyOf()
        if (target.knockoutBase != null || target.shape != null) layer.shape = FloatArray(layer.pixels.size)
        if (!isolated && (blendMode != KiteBlendMode.Normal || target.paintAlpha != null)) layer.paintAlpha = FloatArray(layer.pixels.size)
        layers.add(layer)
    }

    /**
     * Closes the last layer that [pushLayer] opened, drops the clips pushed inside it, and
     * composites it onto the layer under it, multiplied by [mask] when there is one. Throws
     * [IllegalStateException] when no layer is open, or when the last one is the buffer of a [capture].
     */
    public fun popLayer(mask: AlphaMask? = null) {
        check(layers.size > 1 && !target.isCapture) { "popLayer has no layer to close" }
        val layer = layers.removeAt(layers.size - 1)
        while (clips.size > layer.clipBase) clips.removeAt(clips.size - 1)
        // A layer that is not isolated already holds the pixels under it, so compositing it over them would
        // count them twice. In Normal, mixing gives the same result as taking them out, with less rounding.
        if (layer.fromBackdrop && layer.blendMode == KiteBlendMode.Normal) mixIn(layer, mask, layer.alpha)
        else composite(layer, mask, layer.alpha, layer.blendMode)
    }

    /**
     * Remembers which clips and layers are open now. [restore] goes back to it. Two marks are equal when the same clips and layers
     * are open, so a mark can also tell whether a cached drawing still fits.
     */
    public fun mark(): SurfaceMark = SurfaceMark(target, layers.size, if (clips.isEmpty()) null else clips.last(), clips.size)

    /**
     * Goes back to the clips and layers of [mark]: closes each later layer as [popLayer] does, and drops each later clip.
     * Throws [IllegalStateException], and changes nothing, when a clip or a layer of the mark is closed already, or when the
     * mark is from before the current [capture].
     */
    public fun restore(mark: SurfaceMark) {
        val open = layers.size >= mark.layerCount && layers[mark.layerCount - 1] === mark.layer &&
            clips.size >= mark.clipCount && (mark.clipCount == 0 || clips[mark.clipCount - 1] === mark.clip)
        check(open) { "a clip or a layer of the mark is closed already" }
        check((mark.layerCount until layers.size).none { layers[it].isCapture }) { "the mark is from before the current capture" }
        while (layers.size > mark.layerCount) popLayer()
        while (clips.size > mark.clipCount) clips.removeAt(clips.size - 1)
    }

    /**
     * Draws [pixels], where [transform] maps the pixels of the buffer to pixels of the surface: (0, 0) is the top left corner of the
     * buffer, and one unit is one of its pixels. [smooth] samples bilinearly; otherwise each pixel of the surface takes the nearest
     * pixel of the buffer. The buffer is multiplied by [alpha] and mixes with the pixels under it in [blendMode].
     *
     * A premultiplied `ArgbInt` buffer is read as it is, with no copy. For the unit square of a PDF image, see
     * [KiteMatrix.forUnitSquare].
     */
    public fun drawPixels(
        pixels: PixelBuffer, transform: KiteMatrix, alpha: Double = 1.0, blendMode: KiteBlendMode = KiteBlendMode.Normal, smooth: Boolean = true,
    ) {
        val inverse = transform.invert() ?: return
        if (pixels.width == 0 || pixels.height == 0) return
        val w = pixels.width.toDouble()
        val h = pixels.height.toDouble()
        startScan(transform)
        scan.moveTo(0.0, 0.0); scan.lineTo(w, 0.0); scan.lineTo(w, h); scan.lineTo(0.0, h); scan.close()
        if (scan.finish()) paint(FillRule.NonZero, ImageSource(premultipliedInts(pixels), inverse, smooth, unit(alpha)), blendMode)
    }

    /**
     * Draws [pixels] pixel for pixel, with their top left corner at ([left], [top]), through the clip. The buffer is multiplied by
     * [alpha] and by [mask], when there is one, and mixes with the pixels under it in [blendMode].
     * Do not pass a buffer that shares its pixels with this surface.
     * [writePixels] replaces the pixels instead.
     */
    public fun drawPixels(
        pixels: PixelBuffer, left: Int, top: Int, alpha: Double = 1.0, blendMode: KiteBlendMode = KiteBlendMode.Normal, mask: AlphaMask? = null,
    ) {
        val box = placed(pixels, left, top).intersect(paintBounds())
        if (box.isEmpty()) return
        val src = premultipliedInts(pixels)
        // Only the part inside the surface, so the corners of the box cannot overflow.
        val start = src.offset + (box.top - top) * src.rowStride + (box.left - left)
        composite(Layer(src.ints, clips.size, box, start, src.rowStride), mask, unit(alpha), blendMode)
    }

    /**
     * Draws the triangles, lines and points of [scene], where the nearest one hides the others. The whole drawing is multiplied by [alpha]
     * and mixes with the pixels under it in [blendMode], through the clip. Paths and pixels that are drawn later go on top of it.
     */
    public fun drawScene(scene: DepthScene, alpha: Double = 1.0, blendMode: KiteBlendMode = KiteBlendMode.Normal) {
        val opacity = unit(alpha)
        val layer = target
        val clip = clip
        val inClips = clip?.values
        DepthScan(scene, paintBounds()).draw { y, from, to, left, covered, sums ->
            val at = if (inClips == null) 0 else clip.index(from, y)
            if (at < 0) return@draw
            for (x in from until to) {
                val n = covered[x - left]
                if (n == 0) continue
                val inClip = if (inClips == null) 1.0 else inClips[at + x - from].toDouble()
                if (inClip <= 0.0) continue
                val i = 4 * (x - left)
                val part = opacity / n
                lay(layer, layer.index(x, y), sums[i] * part, sums[i + 1] * part, sums[i + 2] * part, sums[i + 3] * part, inClip * n / DepthScan.SAMPLES, blendMode)
            }
        }
    }

    /** The box of [pixels] at ([left], [top]), cut to the surface. Longs, so a position near [Int.MAX_VALUE] cannot wrap around. */
    private fun placed(pixels: PixelBuffer, left: Int, top: Int): PixelRect {
        fun side(v: Long, end: Int) = v.coerceIn(0L, end.toLong()).toInt()
        return PixelRect(
            side(left.toLong(), width), side(top.toLong(), height), side(left.toLong() + pixels.width, width), side(top.toLong() + pixels.height, height),
        )
    }

    /**
     * The pixels of the current layer in [box], premultiplied, as a new buffer. Pixels outside the layer are clear. Throws
     * [IllegalArgumentException] when the box is not inside the surface.
     */
    public fun snapshot(box: PixelRect = bounds): PixelBuffer {
        requireInside(box)
        val out = IntArray(box.width * box.height)
        val layer = target
        val part = box.intersect(layer.box)
        for (y in part.top until part.bottom) {
            val start = layer.index(part.left, y)
            layer.pixels.copyInto(out, (y - box.top) * box.width + part.left - box.left, start, start + part.width)
        }
        return PixelBuffer.ofInts(out, box.width, box.height, AlphaKind.Premultiplied)
    }

    private fun requireInside(box: PixelRect) {
        require(box.left >= 0 && box.top >= 0 && box.right <= width && box.bottom <= height) { "$box is outside a $width by $height surface" }
    }

    /**
     * The pixels that a paint can reach now: the box of the current layer, cut by the box of the current clip. The box is
     * [PixelRect.EMPTY] when nothing can show.
     */
    public fun paintBounds(): PixelRect = clip?.box?.intersect(target.box) ?: target.box

    /**
     * Writes [pixels] into the current layer with their top left corner at ([left], [top]), pixel
     * for pixel, as the HTML canvas `putImageData` does. No transform, clip, alpha or blend mode
     * applies: each pixel of the buffer replaces the pixel under it. The part outside the layer
     * is dropped.
     */
    public fun writePixels(pixels: PixelBuffer, left: Int, top: Int) {
        val layer = target
        val box = placed(pixels, left, top).intersect(layer.box)
        if (box.isEmpty()) return
        val src = premultipliedInts(pixels)
        for (y in box.top until box.bottom) for (x in box.left until box.right) {
            layer.set(layer.index(x, y), src.ints[src.offset + (y - top) * src.rowStride + (x - left)], startOf(layer, x, y))
        }
    }

    /**
     * Runs [content] with every paint going into a new buffer over [box], and returns that buffer, premultiplied. Nothing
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
    public fun capture(box: PixelRect, initial: PixelBuffer? = null, content: () -> Unit): PixelBuffer {
        requireInside(box)
        val width = box.width
        val height = box.height
        require(initial == null || initial.width == width && initial.height == height) {
            "the initial buffer is ${initial?.width} by ${initial?.height}, not $width by $height"
        }
        val pixels = IntArray(width * height)
        if (initial != null) {
            val src = premultipliedInts(initial)
            for (y in 0 until height) src.ints.copyInto(pixels, y * width, src.offset + y * src.rowStride, src.offset + y * src.rowStride + width)
        }
        val base = layers.size
        val capture = Layer(pixels, clips.size, box)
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
     * The pixels of the surface in [alphaKind], as a new `ArgbInt` buffer. It reads the first layer, so open layers are not in it.
     * [snapshot] reads the current layer. [AlphaKind.Opaque] keeps the straight colours and drops the alpha.
     */
    public fun toPixelBuffer(alphaKind: AlphaKind = AlphaKind.Straight): PixelBuffer = buffer.converted(PixelLayout.ArgbInt, alphaKind)

    /**
     * The pixels of the surface, premultiplied, with no copy: later paints show in the buffer. It is the first layer, so open layers are
     * not in it.
     */
    public fun asPixelBuffer(): PixelBuffer = buffer

    /** Sets every pixel of the current layer to [color]. No clip applies. With no open layer, that is every pixel of the surface. */
    public fun clear(color: KiteColor = KiteColor.TRANSPARENT) {
        val a = unit(color.alpha)
        val p = RasterBlend.pack(unit(color.red) * a, unit(color.green) * a, unit(color.blue) * a, a)
        val layer = target
        val box = layer.box
        val counted = layer.shape != null || layer.paintAlpha != null
        for (y in box.top until box.bottom) {
            if (counted) for (x in box.left until box.right) layer.set(layer.index(x, y), p, startOf(layer, x, y))
            else layer.index(box.left, y).let { layer.pixels.fill(p, it, it + box.width) }
        }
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

    /** [box] rounded out to whole pixels inside the surface. An infinite side goes to the edge of the surface; a NaN side gives an empty box. */
    private fun pixelsOf(box: Bounds): PixelRect {
        if (!(box.minX <= box.maxX && box.minY <= box.maxY)) return PixelRect.EMPTY
        return PixelRect(
            floor(box.minX).coerceIn(0.0, width.toDouble()).toInt(), floor(box.minY).coerceIn(0.0, height.toDouble()).toInt(),
            ceil(box.maxX).coerceIn(0.0, width.toDouble()).toInt(), ceil(box.maxY).coerceIn(0.0, height.toDouble()).toInt(),
        )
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
        val inClips = c?.values
        val layer = target
        val dst = layer.pixels
        val base = layer.knockoutBase
        val box = paintBounds().intersect(content.box)
        for (y in box.top until box.bottom) {
            val at = if (inClips == null) 0 else c.index(box.left, y)
            if (at < 0) continue
            for (x in box.left until box.right) {
                val inClip = if (inClips == null) 1.0 else inClips[at + x - box.left].toDouble()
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
    }

    /**
     * Draws the paints of the layer [src], multiplied by [alpha] and [mask], onto the current layer
     * through its clip. A layer that is not isolated first loses the pixels it started from.
     */
    private fun composite(src: Layer, mask: AlphaMask?, alpha: Double, mode: KiteBlendMode) {
        val c = clip
        val layer = target
        val box = paintBounds().intersect(src.box)
        val shapes = src.shape
        val paintAlpha = src.paintAlpha
        val inClips = c?.values
        for (y in box.top until box.bottom) {
            val at = if (inClips == null) 0 else c.index(box.left, y)
            if (at < 0) continue
            for (x in box.left until box.right) {
                val j = src.index(x, y)
                val p = src.pixels[j]
                if (p == 0 && shapes == null) continue
                val inClip = if (inClips == null) 1.0 else inClips[at + x - box.left].toDouble()
                // In a knockout layer, alpha and mask change the colour. Only the shape and the clip replace what is there.
                val shape = shapes?.get(j)?.toDouble() ?: 1.0
                val opacity = alpha * (mask?.at(x, y) ?: 1.0)
                val k = if (shapes == null) opacity * inClip else shape * inClip
                if (k <= 0.0) continue
                if (paintAlpha == null) {
                    for (ch in 0..3) color[ch] = RasterBlend.UNIT[p ushr SHIFTS[ch] and 255]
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

    /** Fills the drawing in the scan with [source], through the clip. A null source paints nothing. */
    private fun paint(rule: FillRule, source: RasterSource?, mode: KiteBlendMode) {
        if (source == null) return
        painter.start(source, mode)
        scan.fill(rule, painter)
        painter.forget()
    }

    /** Lays a source on the pixels that the scan covers. One object serves every paint. */
    private inner class Painter : CoverageSink {
        private var source: RasterSource = NOTHING
        private var mode = KiteBlendMode.Normal
        private var layer = layers.first()
        private var clip: RasterClip? = null

        /** Whether a paint only changes the pixels of the layer, and nothing else keeps count of it. */
        private var plain = true
        private val colors = DoubleArray(4 * CHUNK)

        fun start(source: RasterSource, mode: KiteBlendMode) {
            this.source = source
            this.mode = mode
            layer = target
            clip = this@RasterSurface.clip
            plain = layer.knockoutBase == null && layer.shape == null && layer.paintAlpha == null
        }

        /** Drops the layer and the image of the last paint, which can be large. */
        fun forget() {
            source = NOTHING
            layer = layers.first()
            clip = null
        }

        override fun run(y: Int, from: Int, to: Int, coverage: Double) {
            val values = clip?.values
            val c = if (values == null) 0 else clip!!.index(from, y)
            if (c < 0) return
            val solid = source
            if (plain && solid is SolidSource) return solidRun(solid, layer.index(from, y), to - from, coverage, values, c)
            var x = from
            while (x < to) {
                val n = min(CHUNK, to - x)
                source.row(x, y, n, colors)
                val i = layer.index(x, y)
                for (at in 0 until n) {
                    val k = if (values == null) coverage else coverage * values[c + x - from + at].toDouble()
                    val a = colors[4 * at + 3]
                    if (k <= 0.0 || a.isNaN()) continue
                    lay(layer, i + at, colors[4 * at], colors[4 * at + 1], colors[4 * at + 2], a, k, mode)
                }
                x += n
            }
        }

        /** Lays one colour on [n] pixels from [i]. A pixel that repeats the one before it takes its result. */
        private fun solidRun(s: SolidSource, i: Int, n: Int, coverage: Double, values: FloatArray?, c: Int) {
            val dst = layer.pixels
            val opaque = s.a == 1.0 && mode == KiteBlendMode.Normal
            val full = if (opaque) RasterBlend.pack(s.r, s.g, s.b, 1.0) else 0
            if (values == null && opaque && coverage == 1.0) return dst.fill(full, i, i + n)
            var lastK = 0.0
            var lastDst = 0
            var last = 0
            for (at in 0 until n) {
                val k = if (values == null) coverage else coverage * values[c + at].toDouble()
                if (k <= 0.0) continue
                if (opaque && k == 1.0) { dst[i + at] = full; continue }
                val d = dst[i + at]
                if (d != lastDst || k != lastK) {
                    last = blend.over(d, s.r * k, s.g * k, s.b * k, s.a * k, mode)
                    lastDst = d
                    lastK = k
                }
                dst[i + at] = last
            }
        }
    }

    /** The source of [paint] under [transform], times [alpha], or null for one that paints nothing. */
    private fun sourceOf(paint: Paint, transform: KiteMatrix, alpha: Double): RasterSource? = when (paint) {
        is Paint.Solid -> paint.color.let { c ->
            val a = unit(c.alpha) * alpha
            SolidSource(unit(c.red) * a, unit(c.green) * a, unit(c.blue) * a, a)
        }
        is Paint.LinearGradient -> gradientOf(paint.transform, paint.colors, transform) { inverse, colors -> LinearSource(paint, inverse, colors, alpha) }
        is Paint.RadialGradient -> gradientOf(paint.transform, paint.colors, transform) { inverse, colors -> RadialSource(paint, inverse, colors, alpha) }
    }

    private inline fun gradientOf(own: KiteMatrix, colors: GradientColors, transform: KiteMatrix, make: (KiteMatrix, PreparedColors) -> RasterSource): RasterSource? {
        val inverse = transform.concat(own).invert()
        val prepared = colors.prepared
        return if (inverse == null || prepared == null) null else make(inverse, prepared)
    }

    /** The size limits of a surface. */
    public companion object {
        /** The most pixels a surface has unless the constructor sets another limit: 40,000,000. */
        public const val DEFAULT_MAX_PIXELS: Long = 40_000_000

        /** The longest side of a surface, 65,536 pixels, about the most that a browser canvas allows. */
        private const val MAX_SIDE = 1 shl 16

        private val NOTHING = SolidSource(0.0, 0.0, 0.0, 0.0)

        /** A paint makes the colours of this many pixels at a time. */
        private const val CHUNK = 64

        private fun fits(width: Int, height: Int, maxPixels: Long): Boolean =
            // Each side is bounded too: the scan keeps rows as wide as the surface, even when the other side is 0.
            width in 0..MAX_SIDE && height in 0..MAX_SIDE && width.toLong() * height <= min(maxPixels, Int.MAX_VALUE.toLong())

        private fun newBuffer(width: Int, height: Int, maxPixels: Long): PixelBuffer {
            require(fits(width, height, maxPixels)) { "a raster surface of $width by $height pixels is too large" }
            return PixelBuffer.allocate(width, height, PixelLayout.ArgbInt, AlphaKind.Premultiplied)
        }

        private fun requireTarget(target: PixelBuffer) {
            require(target.layout == PixelLayout.ArgbInt && target.alphaKind == AlphaKind.Premultiplied) {
                "a raster surface draws into premultiplied ArgbInt pixels, not ${target.alphaKind} ${target.layout}"
            }
            require(fits(target.width, target.height, Long.MAX_VALUE)) { "a raster surface of ${target.width} by ${target.height} pixels is too large" }
        }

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
    }
}
