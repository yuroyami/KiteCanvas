/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:JvmName("ImageBitmaps")

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.toAndroidBitmap
import io.github.yuroyami.kitecanvas.pixels.toPixelBuffer

public actual fun PixelBuffer.toImageBitmap(): ImageBitmap = toAndroidBitmap().asImageBitmap()

public actual fun ImageBitmap.toPixelBuffer(): PixelBuffer = platformBitmap { asAndroidBitmap() }.toPixelBuffer()
