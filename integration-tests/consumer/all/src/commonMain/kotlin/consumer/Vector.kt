package consumer

import io.github.yuroyami.kitecanvas.vector.KiteMatrix
import io.github.yuroyami.kitecanvas.vector.KitePath
import io.github.yuroyami.kitecanvas.vector.Paint
import io.github.yuroyami.kitecanvas.vector.RasterSurface

/** kitecanvas-vector: fills a square and reads one pixel back. */
fun vectorFill(): Int {
    val surface = RasterSurface(8, 8)
    val square = KitePath.Builder().apply { rectangle(2.0, 2.0, 4.0, 4.0) }.build()
    surface.fill(square, KiteMatrix.IDENTITY, Paint.Solid(0xFF2060C0.toInt()))
    return surface.toPixelBuffer().argbAt(4, 4)
}
