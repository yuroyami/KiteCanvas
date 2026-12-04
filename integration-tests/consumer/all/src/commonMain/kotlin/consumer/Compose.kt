package consumer

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.compose.toImageBitmap
import io.github.yuroyami.kitecanvas.pixels.compose.toPixelBuffer
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern

/** kitecanvas-pixels, kitecanvas-pixels-testkit and kitecanvas-pixels-compose. */
fun composeRoundTrip(): Int {
    val pattern = TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Straight).converted(PixelLayout.ArgbInt, AlphaKind.Premultiplied)
    return pattern.toImageBitmap().toPixelBuffer().width
}
