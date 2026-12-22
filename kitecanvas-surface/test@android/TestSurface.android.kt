/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import android.view.Surface

// The constructors of the platform classes throw outside of Robolectric, and the common tests need only an object.
internal actual fun testSurface(): PlatformSurface {
    val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
    return unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Surface::class.java) as Surface
}
