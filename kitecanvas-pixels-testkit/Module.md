# Module kitecanvas-pixels-testkit

Test helpers for a library that writes its own hand-off between a KiteCanvas pixel buffer and an image type.

Add it as a test dependency only.

# Package io.github.yuroyami.kitecanvas.pixels.testkit

Start here:

- [TestPattern][io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern]: a 7 by 5 image that shows a flip, a channel swap or lost alpha.
- [assertSamePixels][io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels]: compares two buffers and names the first pixel that differs.
- [checkerboard][io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard] and [sourceOver][io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver]: a backdrop and a reference blend for draw tests.
