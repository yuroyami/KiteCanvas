/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.io.path.walk
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Where the JNI library goes on the disk. */
class NativeBridgeUnpackTest {

    private val cache = createTempDirectory("kitecanvas-unpack-test")
    private val library = byteArrayOf(1, 2, 3)

    @AfterTest
    fun cleanUp() {
        cache.toFile().deleteRecursively()
    }

    private fun files(): List<Path> = cache.walk().toList()

    @Test
    fun twoStartsShareOneFile() {
        val first = NativeBridge.unpack(library, "lib.so", cache)
        val second = NativeBridge.unpack(library, "lib.so", cache)
        assertEquals(first, second)
        assertContentEquals(library, first.readBytes())
        assertEquals(listOf(first), files())
    }

    @Test
    fun anotherLibraryGetsAnotherFolder() {
        val first = NativeBridge.unpack(library, "lib.so", cache)
        val second = NativeBridge.unpack(byteArrayOf(4), "lib.so", cache)
        assertNotEquals(first.parent, second.parent)
        assertContentEquals(library, first.readBytes())
    }

    @Test
    fun aDamagedFileIsWrittenAgain() {
        val first = NativeBridge.unpack(library, "lib.so", cache)
        first.writeBytes(byteArrayOf(9))
        assertContentEquals(library, NativeBridge.unpack(library, "lib.so", cache).readBytes())
    }

    @Test
    fun aCacheThatCannotBeWrittenFallsBackToTheTempFolder() {
        val notAFolder = cache.resolve("file").also { it.writeBytes(byteArrayOf(0)) }
        val file = NativeBridge.unpack(library, "lib.so", notAFolder)
        assertContentEquals(library, file.readBytes())
        file.parent.toFile().deleteRecursively()
    }
}
