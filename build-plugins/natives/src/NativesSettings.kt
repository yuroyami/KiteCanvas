/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.buildplugins.natives

import org.jetbrains.amper.plugins.Configurable

@Configurable
interface NativesSettings {
    /** The system and CPU of the library, for example `macos-arm64` or `windows-x64`. */
    val platform: String

    /** The zig command. zig 0.17 or later compiles and links the library for every platform from any host. */
    val zig: String get() = "zig"
}
