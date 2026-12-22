/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Immutable

/** There is nothing to choose on native macOS, so [Default] is the only value. */
@Immutable
public actual class SurfaceOptions private constructor() {
    public actual companion object {
        /** The only value. */
        public actual val Default: SurfaceOptions = SurfaceOptions()
    }
}
