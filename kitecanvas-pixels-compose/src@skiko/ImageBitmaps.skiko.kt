/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:kotlin.jvm.JvmName("ImageBitmaps")

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.skia.toPixelBuffer
import io.github.yuroyami.kitecanvas.pixels.skia.toSkiaBitmap

public actual fun PixelBuffer.toImageBitmap(): ImageBitmap = toSkiaBitmap().asComposeImageBitmap()

public actual fun ImageBitmap.toPixelBuffer(): PixelBuffer = platformBitmap { asSkiaBitmap() }.toPixelBuffer()
