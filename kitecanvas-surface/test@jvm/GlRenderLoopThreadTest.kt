/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The render loop on a real Java render thread. */
class GlRenderLoopThreadTest {

    @Test
    fun requestsFromAnotherThreadDrawOnTheRenderThread() {
        val renderThread = JavaRenderThread("GlRenderLoopThreadTest")
        val threads = Collections.synchronizedSet(mutableSetOf<Thread>())
        val events = AtomicInteger()
        val lastDrawStart = AtomicInteger(-1)
        val ready = CountDownLatch(1)
        val client = object : GlSurfaceClient {
            override fun onContextReady(surface: GlSurface) {
                threads += Thread.currentThread()
                ready.countDown()
            }
            override fun onSurfaceResized(surface: GlSurface) = Unit
            override fun onDrawFrame(surface: GlSurface): Boolean {
                threads += Thread.currentThread()
                lastDrawStart.set(events.incrementAndGet())
                return true
            }
            override fun onContextGone(surface: GlSurface, isCurrent: Boolean) {
                threads += Thread.currentThread()
            }
        }
        val loop = GlRenderLoop(client, renderThread, RecordingBackend(Collections.synchronizedList(mutableListOf())))
        loop.start(SurfaceSize(64, 64))
        assertTrue(ready.await(5, TimeUnit.SECONDS))

        var lastRequest = 0
        thread {
            repeat(1000) {
                lastRequest = events.incrementAndGet()
                loop.requestFrame()
            }
        }.join()
        // Every task posted before this one has run when it runs.
        renderThread.runAndWait {}
        renderThread.runAndWait {}
        loop.stop()
        renderThread.join()

        assertEquals(1, threads.size, "every call came on one thread")
        assertTrue(threads.single().name == "GlRenderLoopThreadTest")
        assertTrue(lastDrawStart.get() > lastRequest, "a draw started after the last request")
    }
}
