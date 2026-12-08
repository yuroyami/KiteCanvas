/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.buildplugins.natives

import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.io.IOException
import java.nio.file.Path

/** A platform of the JNI library: its zig target, its file name and the extra libraries it links. */
private class NativePlatform(val zigTarget: String, val fileName: String, val libraries: List<String> = emptyList())

// glibc 2.17 keeps the Linux libraries loadable on old distributions.
private val PLATFORMS = mapOf(
    "macos-arm64" to NativePlatform("aarch64-macos.11.0", "libkitecanvas.dylib"),
    "macos-x64" to NativePlatform("x86_64-macos.11.0", "libkitecanvas.dylib"),
    "linux-x64" to NativePlatform("x86_64-linux-gnu.2.17", "libkitecanvas.so"),
    "linux-arm64" to NativePlatform("aarch64-linux-gnu.2.17", "libkitecanvas.so"),
    "windows-x64" to NativePlatform("x86_64-windows-gnu", "kitecanvas.dll", listOf("gdi32", "user32")),
    "windows-arm64" to NativePlatform("aarch64-windows-gnu", "kitecanvas.dll", listOf("gdi32", "user32")),
)

/** The folder in the jar. NativeLibrary.kt in kitecanvas-surface reads the same path. */
private const val RESOURCE_ROOT = "io/github/yuroyami/kitecanvas/natives"

/** Compiles every `.c` file in [sources] into the JNI library of [platform], under [resourcesDir]. */
@TaskAction
fun linkNatives(platform: String, zig: String, @Input sources: Path, @Output resourcesDir: Path) {
    val target = PLATFORMS[platform]
        ?: error("Unknown native platform '$platform'. Use one of ${PLATFORMS.keys.joinToString()}.")
    val resources = resourcesDir.toFile().apply { deleteRecursively(); mkdirs() }
    val folder = resources.resolve("$RESOURCE_ROOT/$platform").apply { mkdirs() }
    val library = folder.resolve(target.fileName)
    val files = sources.toFile().listFiles { file -> file.extension == "c" }.orEmpty().sortedBy { it.name }
    check(files.isNotEmpty()) { "No C file in $sources." }
    val command = listOf(zig, "cc", "-target", target.zigTarget, "-shared", "-Os", "-fPIC", "-s", "-Wall", "-Wextra", "-Werror") +
        files.map { it.path } + target.libraries.map { "-l$it" } + listOf("-o", library.path)
    val process = try {
        ProcessBuilder(command).directory(folder).redirectErrorStream(true).start()
    } catch (e: IOException) {
        throw IllegalStateException("Could not start '$zig'. Install zig 0.17 or later from https://ziglang.org/download/.", e)
    }
    val output = process.inputStream.bufferedReader().readText()
    check(process.waitFor() == 0) { "The $platform JNI library failed to build:\n${command.joinToString(" ")}\n$output" }
    // zig writes an import library and debug files next to a DLL. Only the library ships.
    folder.listFiles().orEmpty().filter { it.name != target.fileName }.forEach { it.delete() }
    println("[KiteCanvas] $platform: built ${library.name}, ${library.length() / 1024} KiB")
}
