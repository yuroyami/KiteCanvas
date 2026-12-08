/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtensionContext

/**
 * Lets one test class with real windows run at a time, across the test JVMs of all modules.
 * A window of another module over the test window spoils screen readbacks and clicks.
 * The surface modules each hold a copy of this file.
 */
class ScreenLock : BeforeAllCallback, AfterAllCallback {
    private var file: RandomAccessFile? = null
    private var lock: FileLock? = null

    override fun beforeAll(context: ExtensionContext) {
        val lockFile = File(System.getProperty("java.io.tmpdir"), "kitecanvas-screen-tests.lock")
        file = RandomAccessFile(lockFile, "rw").also { lock = it.channel.lock() }
    }

    override fun afterAll(context: ExtensionContext) {
        // A closed window fades out on macOS. The next class waits until it is gone.
        Thread.sleep(700)
        lock?.release()
        file?.close()
    }
}
