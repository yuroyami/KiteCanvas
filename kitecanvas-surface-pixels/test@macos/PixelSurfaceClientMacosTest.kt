/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceNSView
import io.github.yuroyami.kitecanvas.surface.LayerKind
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.QuartzCore.CALayer
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/** The client on a `KiteSurfaceNSView` in an offscreen window. */
@OptIn(ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
class PixelSurfaceClientMacosTest {

    private fun offscreenWindow(): NSWindow {
        NSApplication.sharedApplication
        return NSWindow(
            contentRect = CGRectMake(-10_000.0, -10_000.0, 200.0, 120.0),
            styleMask = NSWindowStyleMaskBorderless,
            backing = NSBackingStoreBuffered,
            defer = false,
        ).also { it.releasedWhenClosed = false }
    }

    private fun spin(seconds: Double) {
        NSRunLoop.currentRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(seconds))
    }

    @Test
    fun aWriteFromAnotherThreadShowsAfterTheMainRunLoopTurns() {
        val window = offscreenWindow()
        val view = KiteSurfaceNSView(LayerKind.Plain)
        val client = PixelSurfaceClient()
        view.client = client
        window.contentView = view
        window.setContentSize(platform.CoreGraphics.CGSizeMake(FramePattern.WIDTH.toDouble(), FramePattern.HEIGHT.toDouble()))
        val worker = Worker.start()
        worker.execute(TransferMode.SAFE, { client }, ::writeOnce).result
        spin(0.2)
        val pixels = readLayer(view.layer!!, FramePattern.WIDTH, FramePattern.HEIGHT)
        val bad = FramePattern.mismatches(FramePattern.WIDTH, FramePattern.HEIGHT, tolerance = 3) { x, y -> pixels[y * FramePattern.WIDTH + x] }
        worker.requestTermination().result
        window.close()
        client.close()
        assertEquals(emptyList(), bad)
    }

    @Test
    fun writesWhileTheViewComesAndGoesTwentyTimesDoNotFail() {
        val window = offscreenWindow()
        val holder = NSView()
        window.contentView = holder
        val view = KiteSurfaceNSView(LayerKind.Plain)
        view.setFrame(CGRectMake(0.0, 0.0, 200.0, 120.0))
        val client = PixelSurfaceClient(FrameScale.Fill)
        view.client = client
        val stop = AtomicInt(0)
        val writes = AtomicInt(0)
        val worker = Worker.start()
        val done = worker.execute(TransferMode.SAFE, { Triple(client, stop, writes) }, ::writeUntilStopped)
        repeat(20) {
            holder.addSubview(view)
            spin(0.02)
            view.removeFromSuperview()
            spin(0.02)
        }
        stop.store(1)
        val failure = done.result
        worker.requestTermination().result
        spin(0.1)
        window.close()
        client.close()
        assertEquals(null, failure)
        assertTrue(writes.load() > 0)
    }

    // Each write used to put its own image on the main queue.
    @Test
    fun writesDuringABusyMainThreadKeepFewFrames() {
        val screen = LayerScreen(FrameScale.Fit)
        val host = CALayer()
        screen.store.ready(host)
        val worker = Worker.start()
        val pixels = FramePattern.create()
        worker.execute(TransferMode.SAFE, { screen to pixels }) { (screen, pixels) -> repeat(120) { screen.store.write(pixels) } }.result
        val held = screen.images.arrays
        spin(0.1)
        worker.requestTermination().result
        screen.store.close()
        assertTrue(held <= 3, "$held frames in memory")
    }

    @Test
    fun timeForOneFullHdWrite() {
        val window = offscreenWindow()
        val view = KiteSurfaceNSView(LayerKind.Plain)
        val client = PixelSurfaceClient()
        view.client = client
        window.contentView = view
        val pixels = PixelBuffer.ofInts(IntArray(1920 * 1080) { -0x1000000 or it }, 1920, 1080, AlphaKind.Opaque)
        repeat(10) { client.write(pixels) }
        val runs = 60
        val mark = TimeSource.Monotonic.markNow()
        repeat(runs) { client.write(pixels) }
        val ms = mark.elapsedNow().inWholeMicroseconds / 1000.0 / runs
        window.close()
        client.close()
        println("PixelSurfaceClient macOS: $ms ms for each 1920x1080 write on the main thread")
    }
}

// Runs on a worker thread. Returns the failure, or null.
@OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
private fun writeUntilStopped(job: Triple<PixelSurfaceClient, AtomicInt, AtomicInt>): String? {
    val (client, stop, writes) = job
    val pixels = FramePattern.create()
    return runCatching {
        while (stop.load() == 0) {
            client.write(pixels)
            writes.incrementAndFetch()
        }
    }.exceptionOrNull()?.toString()
}

private fun writeOnce(client: PixelSurfaceClient) {
    client.write(FramePattern.create())
}
