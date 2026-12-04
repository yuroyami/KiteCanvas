package consumer.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern

/** PixelBuffer and PixelLayout come from kitecanvas-pixels, which this module reaches only through the testkit. */
fun pattern(): PixelBuffer = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight)
