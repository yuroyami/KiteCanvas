# Module kitecanvas-vector

Fills and strokes paths into pixels, in plain Kotlin, the same on every target.

A [RasterSurface][io.github.yuroyami.kitecanvas.vector.RasterSurface] draws paths, strokes, gradients, images and triangles into 8-bit sRGB pixels. It needs no platform
canvas. The module depends on `kitecanvas-pixels` and kotlin-stdlib only.

# Package io.github.yuroyami.kitecanvas.vector

Start here:

- [RasterSurface][io.github.yuroyami.kitecanvas.vector.RasterSurface]: the surface. `fill`, `stroke`, `drawPixels`, `pushClip` and `pushLayer` draw into it.
- [KitePath][io.github.yuroyami.kitecanvas.vector.KitePath] and `KitePath.Builder`: a path from moves, lines, curves, arcs and rectangles.
- [Paint][io.github.yuroyami.kitecanvas.vector.Paint] and [GradientColors][io.github.yuroyami.kitecanvas.vector.GradientColors]: one colour or a gradient.
- [StrokeStyle][io.github.yuroyami.kitecanvas.vector.StrokeStyle]: the width, the caps, the joins and the dashes of a stroke.
- [KiteMatrix][io.github.yuroyami.kitecanvas.vector.KiteMatrix]: moves, scales and turns a path or an image.
- [DepthScene][io.github.yuroyami.kitecanvas.vector.DepthScene]: triangles, lines and points that hide each other by depth.
