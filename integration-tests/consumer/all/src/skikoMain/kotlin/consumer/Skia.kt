package consumer

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.skia.toPixelBuffer
import io.github.yuroyami.kitecanvas.pixels.skia.toSkiaBitmap
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern

/** kitecanvas-pixels-skia. */
fun skiaRoundTrip(): Int = TestPattern.create(PixelLayout.BgraBytes, AlphaKind.Opaque).toSkiaBitmap().toPixelBuffer().height
