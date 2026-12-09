/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlin.test.Test
import kotlin.test.assertEquals

/** A render thread that runs its tasks when the test says so. */
internal class ManualRenderThread : RenderThread {
    private val tasks = ArrayDeque<() -> Unit>()
    var quit = false
        private set

    override fun post(task: () -> Unit) {
        tasks.addLast(task)
    }

    override fun runAndWait(task: () -> Unit) {
        runAll()
        task()
    }

    override fun quit() {
        quit = true
    }

    fun runAll() {
        while (tasks.isNotEmpty()) tasks.removeFirst()()
    }
}

internal class RecordingBackend(private val log: MutableList<String>) : GlBackend {
    override val api = GlApi.OpenGlEs
    override val majorVersion = 3
    override val minorVersion = 0
    override val framebuffer = 7
    override fun create(widthPx: Int, heightPx: Int) { log += "backend create ${widthPx}x$heightPx" }
    override fun resize(widthPx: Int, heightPx: Int) { log += "backend resize ${widthPx}x$heightPx" }
    override fun makeCurrent() = Unit
    override fun present() { log += "backend present" }
    override fun destroy() { log += "backend destroy" }
    override fun finish() { log += "backend finish" }
    override fun replaceWindow(window: Any) { log += "backend window $window" }
}

internal class RecordingGlClient(private val log: MutableList<String>, private val show: Boolean = true) : GlSurfaceClient {
    var surface: GlSurface? = null
    override fun onContextReady(surface: GlSurface) {
        this.surface = surface
        log += "ready ${surface.widthPx}x${surface.heightPx} fb ${surface.framebuffer} ${surface.api} ${surface.majorVersion}.${surface.minorVersion}"
    }
    override fun onSurfaceResized(surface: GlSurface) { log += "resized ${surface.widthPx}x${surface.heightPx}" }
    override fun onDrawFrame(surface: GlSurface): Boolean {
        log += "draw"
        return show
    }
    override fun onContextLost() { log += "lost" }
}

class GlRenderLoopTest {

    @Test
    fun aClientGoesThroughReadyResizeDrawAndLost() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val client = RecordingGlClient(log)
        val loop = GlRenderLoop(client, thread, RecordingBackend(log))

        loop.start(100, 50)
        thread.runAll()
        loop.resize(200, 80)
        thread.runAll()
        loop.requestFrame()
        thread.runAll()
        loop.stop()

        assertEquals(
            listOf(
                "backend create 100x50", "ready 100x50 fb 7 OpenGlEs 3.0",
                "backend resize 200x80", "resized 200x80",
                "draw", "backend present",
                "lost", "backend destroy",
            ),
            log,
        )
        assertEquals(true, thread.quit)
    }

    @Test
    fun manyRequestsBeforeTheDrawGiveOneDraw() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log, show = false), thread, RecordingBackend(log))
        loop.start(10, 10)
        thread.runAll()
        log.clear()
        repeat(5) { loop.requestFrame() }
        thread.runAll()
        assertEquals(listOf("draw"), log)
    }

    @Test
    fun aRequestDuringADrawGivesOneMoreDraw() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        lateinit var loop: GlRenderLoop
        var draws = 0
        val client = object : GlSurfaceClient by RecordingGlClient(log) {
            override fun onDrawFrame(surface: GlSurface): Boolean {
                draws++
                if (draws == 1) repeat(3) { surface.requestFrame() }
                return false
            }
        }
        loop = GlRenderLoop(client, thread, RecordingBackend(log))
        loop.start(10, 10)
        thread.runAll()
        loop.requestFrame()
        thread.runAll()
        assertEquals(2, draws)
    }

    @Test
    fun noDrawAndNoResizeBeforeReadyOrAfterStop() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))
        loop.resize(5, 5)
        loop.requestFrame()
        thread.runAll()
        loop.stop()
        loop.requestFrame()
        thread.runAll()
        assertEquals(emptyList(), log)
    }

    @Test
    fun aResizeToTheSameSizeIsNotReported() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))
        loop.start(10, 10)
        loop.resize(10, 10)
        thread.runAll()
        assertEquals(listOf("backend create 10x10", "ready 10x10 fb 7 OpenGlEs 3.0"), log)
    }

    @Test
    fun aPauseStopsDrawsAndResumeAppliesTheNewestSize() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))
        loop.start(100, 50)
        thread.runAll()
        log.clear()

        loop.pause()
        loop.requestFrame()
        loop.resize(300, 90)
        loop.resize(400, 90)
        thread.runAll()
        assertEquals(listOf("backend finish"), log)

        loop.resume()
        thread.runAll()
        loop.stop()
        assertEquals(
            listOf(
                "backend finish",
                "backend resize 400x90", "resized 400x90",
                "draw", "backend present",
                "lost", "backend destroy",
            ),
            log,
        )
    }

    @Test
    fun aReplacedWindowKeepsTheContextAndResizesTheClient() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))

        loop.start(100, 50)
        thread.runAll()
        loop.replaceWindow("next", 300, 120) { log += "old free" }
        thread.runAll()

        assertEquals(
            listOf(
                "backend create 100x50", "ready 100x50 fb 7 OpenGlEs 3.0",
                "backend window next", "old free", "resized 300x120",
                "draw", "backend present",
            ),
            log,
        )
        assertEquals(300, loop.widthPx)
    }

    @Test
    fun aWindowReplacedBeforeTheContextExistsDoesNothing() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))

        loop.replaceWindow("next", 300, 120) { log += "old free" }
        thread.runAll()

        assertEquals(listOf("old free"), log)
    }
}
