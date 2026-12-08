/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Component
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The JNI library of KiteCanvas, from the `kitecanvas-surface-natives-<platform>` artifact.
 *
 * The library loads on the first call to [load]. Code that never asks for a native handle loads no
 * native code. The functions return the codes of `native/jawt.c`.
 */
internal object NativeBridge {

    /** The platform of this JVM, as in the artifact names, for example `macos-arm64`. Null on another system. */
    val platform: String? by lazy {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val system = when {
            os.startsWith("mac") -> "macos"
            os.startsWith("windows") -> "windows"
            os.startsWith("linux") -> "linux"
            else -> return@lazy null
        }
        val cpu = when (System.getProperty("os.arch").orEmpty().lowercase()) {
            "aarch64", "arm64" -> "arm64"
            "amd64", "x86_64" -> "x64"
            else -> return@lazy null
        }
        "$system-$cpu"
    }

    private val loaded: Result<Unit> by lazy { runCatching { loadNow() } }

    /** Loads the library and finds the AWT native interface. Throws [IllegalStateException] with the reason. */
    fun load() {
        loaded.getOrThrow()
    }

    private fun loadNow() {
        val platform = platform
            ?: error("KiteCanvas has no native library for ${System.getProperty("os.name")} on ${System.getProperty("os.arch")}.")
        val fileName = when {
            platform.startsWith("macos") -> "libkitecanvas.dylib"
            platform.startsWith("windows") -> "kitecanvas.dll"
            else -> "libkitecanvas.so"
        }
        val resource = "io/github/yuroyami/kitecanvas/natives/$platform/$fileName"
        val stream = NativeBridge::class.java.classLoader.getResourceAsStream(resource)
            ?: error(
                "The native library of KiteCanvas for $platform is missing. " +
                    "Add io.github.yuroyami:kitecanvas-surface-natives-$platform to the runtime dependencies.",
            )
        val folder = Files.createTempDirectory("kitecanvas-natives").toFile().apply { deleteOnExit() }
        val file = File(folder, fileName).apply { deleteOnExit() }
        stream.use { Files.copy(it, file.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        System.load(file.absolutePath)

        // The JDK's libjawt also loads libawt. Java loads it, so the native side finds the same copy.
        System.loadLibrary("jawt")
        val jawt = File(System.getProperty("java.home"), if (platform.startsWith("windows")) "bin/jawt.dll" else "lib/${System.mapLibraryName("jawt")}")
        check(jawt.isFile) { "This JDK has no AWT native interface at $jawt." }
        val result = loadJawt(jawt.absolutePath)
        check(result == OK) { "KiteCanvas could not find JAWT_GetAWT in $jawt (${message(result)})." }
    }

    /** Throws [IllegalStateException] for a code below zero. */
    fun check(code: Long, what: String): Long {
        if (code < 0) error("$what failed: ${message(code.toInt())}.")
        return code
    }

    fun message(code: Int): String = when (code) {
        NO_JAWT_LIBRARY -> "the JDK's libjawt does not load"
        NO_GET_AWT -> "libjawt has no JAWT_GetAWT"
        GET_AWT_FAILED -> "JAWT_GetAWT failed. A headless JVM and the Wayland toolkit have no AWT native interface"
        NO_DRAWING_SURFACE -> "the component has no drawing surface. It must be a heavyweight component that is displayable"
        LOCK_FAILED -> "the drawing surface did not lock"
        NO_SURFACE_INFO -> "the drawing surface gave no platform information"
        NOT_LOADED -> "the AWT native interface is not loaded"
        NO_OBJC -> "the Objective-C runtime is not there"
        NO_GL -> "this system has no OpenGL context for an AWT canvas. Linux needs libGL with GLX, and Windows has none"
        GL_FAILED -> "the OpenGL context could not be created or made current"
        else -> "code $code"
    }

    const val OK = 0
    const val NO_JAWT_LIBRARY = -1
    const val NO_GET_AWT = -2
    const val GET_AWT_FAILED = -3
    const val NO_DRAWING_SURFACE = -4
    const val LOCK_FAILED = -5
    const val NO_SURFACE_INFO = -6
    const val NOT_LOADED = -7
    const val NO_OBJC = -8
    const val NO_GL = -9
    const val GL_FAILED = -10

    @JvmStatic external fun loadJawt(path: String): Int

    /** Returns 1. Shows that the library is loaded. */
    @JvmStatic external fun ping(): Int

    /** Field [index] of the platform info: on Windows 0 is the HWND, on X11 0 is the window and 1 the display. */
    @JvmStatic external fun windowHandle(component: Component, index: Int): Long

    /** Shows the CALayer at [layer] over [component] on macOS. 0 removes it. */
    @JvmStatic external fun setLayer(component: Component, layer: Long): Int

    /** Fills [component] with [rgb] through its native window. For tests and samples. */
    @JvmStatic external fun fillForTest(component: Component, rgb: Int): Int

    /** Creates a GL context: on Linux for the X11 [handle] of AWT's [display], on macOS for the frame layer [handle]. */
    @JvmStatic external fun glCreate(handle: Long, display: Long, width: Int, height: Int): Long

    /** 0: the framebuffer, 1: the major version, 2: the minor version. */
    @JvmStatic external fun glInfo(gl: Long, what: Int): Int

    @JvmStatic external fun glMakeCurrent(gl: Long): Int

    @JvmStatic external fun glResize(gl: Long, width: Int, height: Int): Int

    @JvmStatic external fun glPresent(gl: Long): Int

    @JvmStatic external fun glDestroy(gl: Long)

    /** A layer for AWT on macOS that holds a flipped frame layer. Returns its address, or a code below zero. */
    @JvmStatic external fun layerCreate(): Long

    /** The frame layer in a container of [layerCreate]. */
    @JvmStatic external fun layerFrame(container: Long): Long

    @JvmStatic external fun layerRelease(container: Long)

    /** Clears a rectangle in GL coordinates in the context that is current on this thread. For tests and samples. */
    @JvmStatic external fun glClearForTest(x: Int, y: Int, width: Int, height: Int, rgb: Int): Int
}
