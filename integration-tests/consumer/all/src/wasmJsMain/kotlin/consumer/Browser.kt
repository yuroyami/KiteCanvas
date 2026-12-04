@file:OptIn(ExperimentalKiteCanvasApi::class)

package consumer

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.browser.toImageData
import io.github.yuroyami.kitecanvas.pixels.browser.toPixelBuffer
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import org.w3c.dom.ImageData

/** kitecanvas-pixels-browser. The ImageData type comes from kotlinx-browser, which the module exports. */
fun browserRoundTrip(): Int {
    val image: ImageData = TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Straight).toImageData()
    return image.toPixelBuffer().width
}
