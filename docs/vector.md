# Paths and strokes

Module: `kitecanvas-vector`.

`RasterSurface` fills and strokes paths into pixels, in plain Kotlin. It needs no platform canvas, so it also runs on a
server, in a test and on every other of its 21 targets. The same drawing gives the same pixels on each of them. Only `sin` and
`cos` can differ in the last bit, so an arc or a round cap can differ by one level of one channel.

```kotlin
val surface = RasterSurface(width = 48, height = 48)
val dot = KitePath.Builder().apply { arc(24.0, 24.0, 20.0, 0.0, 360.0); close() }.build()
surface.fill(dot, Paint.Solid(KiteColor.argb(0xFF2060C0.toInt())))
surface.stroke(dot, Paint.Solid(KiteColor(1.0, 1.0, 1.0)), StrokeStyle(width = 2.0))
val image = surface.asPixelBuffer().toImageBitmap() // with kitecanvas-pixels-compose
```

`x` runs to the right and `y` runs down. One unit is one pixel, unless a call takes a `transform`.

## Paths

`KitePath.Builder` makes a path from moves, lines, curves, arcs and rectangles. A finished `KitePath` never changes, and two
paths with the same segments are equal.

- `path.transformed(matrix)` gives the path under a `KiteMatrix`.
- `builder.addPath(path, matrix)` joins a path to another one.
- `path.strokeOutline(style)` gives the outline of a stroke as a path.
- `a.concat(b)` applies `b` first. So `KiteMatrix.translation(10.0, 0.0).concat(KiteMatrix.scaling(2.0, 2.0))` scales and then moves.

## Paints

| Paint | What it gives |
|---|---|
| `Paint.Solid(color)` | One `KiteColor` |
| `Paint.LinearGradient(x0, y0, x1, y1, colors)` | Colours along a line |
| `Paint.RadialGradient(x0, y0, r0, x1, y1, r1, colors)` | Colours from one circle to another |

The colours of a gradient are a `GradientColors`: `Stops` blends between stops, and `Table` holds even steps with no blend.
A `Spread` for each end says how the gradient continues past it.

`fill` and `stroke` also take an `alpha`, which multiplies any paint, and a `KiteBlendMode`. The modes are the 16 of PDF and
`Plus`, which adds colours.

## Strokes

`StrokeStyle` holds the width, the caps, the joins and the dashes, in units of the path. `style.copy(width = 3.0)` changes one value.

A thin line can fade away when a drawing gets smaller. `StrokeFloor(zeroWidthPx = 1.0, minWidthPx = 0.2)` keeps it visible. Its two
sizes are pixels of the surface.

## Clips and layers

```kotlin
surface.pushClip(dot)
surface.pushLayer(alpha = 0.5)
surface.fill(first, red)
surface.fill(second, blue)
surface.popLayer() // both shapes land at half alpha, as one picture
surface.popClip()
```

- `popClip` and `popLayer` throw `IllegalStateException` when nothing is open.
- `mark()` remembers the open clips and layers, and `restore(mark)` closes everything that came after it.
- `popLayer(mask)` multiplies the layer by an `AlphaMask`.
- `capture(box) { }` draws into a buffer of its own, and nothing reaches the surface.
- `paintBounds()` is the `PixelRect` where a paint can show now. Use it to skip work.

## Pixels in and out

| Call | What it does |
|---|---|
| `RasterSurface(target)` | Draws into your premultiplied `ArgbInt` buffer, or into a part of it |
| `asPixelBuffer()` | Shares the premultiplied pixels of the surface |
| `toPixelBuffer(alphaKind)` | Copies them, with straight alpha by default |
| `drawPixels(pixels, left, top)` | Draws a buffer pixel for pixel, through the clip |
| `drawPixels(pixels, transform)` | Draws a buffer under a matrix, with smooth or nearest sampling |
| `writePixels(pixels, left, top)` | Replaces pixels and ignores the clip |

## Triangles with depth

`DepthScene` holds triangles, lines and points that hide each other by depth. It is for simple 3D with no GPU, such as a surface plot.

```kotlin
val scene = DepthScene()
// x, y and depth of each vertex, a colour for each vertex, and three indices for each triangle.
scene.addTriangles(points, colors, indices)
scene.addLine(4.0, 60.0, 0.2, 90.0, 12.0, 0.7, width = 1.5, color = 0xFF000000.toInt(), bias = 0.001)
surface.drawScene(scene)
```

- Your code projects 3D points to `x` and `y` in pixels and a depth. A smaller depth is nearer.
- Each pixel has 16 samples, so edges and crossing lines are smooth. The triangles of a mesh show no seam.
- Triangles with an alpha under 255 draw after the opaque ones. Add them from back to front.
- `bias` lifts a line or a point off the surface that it lies on.
- The memory for the depths is one row of the surface, whatever its height.

## Limits

- A side of a surface is at most 65,536 pixels. A new surface has at most 40,000,000 pixels unless you pass `maxPixels`.
- Pixels are 8-bit sRGB, and colours blend in sRGB, as PDF, SVG and browsers do.
- Use one surface on one thread at a time.
- There is no text. Give the outlines of the glyphs to `fill`.
