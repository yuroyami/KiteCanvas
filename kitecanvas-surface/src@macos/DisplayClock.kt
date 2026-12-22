/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import platform.CoreVideo.CVDisplayLinkCreateWithActiveCGDisplays
import platform.CoreVideo.CVDisplayLinkRef
import platform.CoreVideo.CVDisplayLinkRefVar
import platform.CoreVideo.CVDisplayLinkRelease
import platform.CoreVideo.CVDisplayLinkSetOutputCallback
import platform.CoreVideo.CVDisplayLinkStart
import platform.CoreVideo.CVDisplayLinkStop
import platform.CoreVideo.kCVReturnSuccess
import platform.Foundation.NSLock
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

private val count = AtomicLong(0)

/** Counts the refreshes of the display, for every context of the process. It runs while a context shows frames. */
internal object DisplayClock {
    private val lock = NSLock()
    private var link: CVDisplayLinkRef? = null
    private var users = 0

    val ticks: Long get() = count.load()

    /** Starts the clock for one more context. */
    fun use() = locked { if (users++ == 0) start() }

    /** Ends one [use]. */
    fun leave() = locked { if (--users == 0) stop() }

    /** Starts again when the clock still shows [tick], for the displays that are there now. */
    fun restart(tick: Long) = locked {
        if (ticks == tick) {
            stop()
            start()
        }
    }

    private fun start() = memScoped {
        val created = alloc<CVDisplayLinkRefVar>()
        if (CVDisplayLinkCreateWithActiveCGDisplays(created.ptr) != kCVReturnSuccess) return@memScoped
        link = created.value
        CVDisplayLinkSetOutputCallback(link, staticCFunction { _, _, _, _, _, _ ->
            val _ = count.fetchAndAdd(1)
            kCVReturnSuccess
        }, null)
        CVDisplayLinkStart(link)
    }

    private fun stop() {
        val old = link ?: return
        CVDisplayLinkStop(old)
        CVDisplayLinkRelease(old)
        link = null
    }

    private inline fun locked(work: () -> Unit) {
        lock.lock()
        try {
            work()
        } finally {
            lock.unlock()
        }
    }
}
