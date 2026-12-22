/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A render thread that runs its tasks when the test says so. */
internal class ManualRenderThread : RenderThread {
    private class Task(val delayMs: Long, val run: () -> Unit)

    private val tasks = ArrayDeque<Task>()

    /** The delays of the tasks that did not run at once. */
    val delays = mutableListOf<Long>()
    var quit = false
        private set

    override fun post(delayMs: Long, task: () -> Unit) {
        if (quit) return
        if (delayMs > 0) delays += delayMs
        tasks.addLast(Task(delayMs, task))
    }

    override fun runAndWait(task: () -> Unit) {
        if (quit) return
        runAll()
        task()
    }

    override fun quit() {
        quit = true
    }

    fun runAll() {
        while (tasks.isNotEmpty()) tasks.removeFirst().run()
    }

    /** Runs every task that has no delay, and leaves the others. */
    fun runUndelayed() {
        while (true) {
            val next = tasks.indexOfFirst { it.delayMs == 0L }
            if (next < 0) return
            tasks.removeAt(next).run()
        }
    }

    /** Runs the tasks that wait now, and leaves the tasks that they post. */
    fun runOnce() {
        repeat(tasks.size) { tasks.removeFirst().run() }
    }
}

/** A backend that writes its calls to [log]. A step in [failures] throws as many times as its number says. */
internal class RecordingBackend(
    private val log: MutableList<String>,
    val failures: MutableMap<String, Int> = mutableMapOf(),
) : GlBackend {
    override val api = GlApi.OpenGlEs
    override val majorVersion = 3
    override val minorVersion = 0
    override val framebuffer = 7
    override val depthBits = 24
    override val stencilBits = 8

    /** The answers of [canDraw], in order. `true` when it is empty. */
    val busy = ArrayDeque<Boolean>()
    override var rests = false
    override fun rest() { log += "backend rest" }
    var takesFrames = true

    private fun step(name: String) {
        val left = failures[name] ?: 0
        if (left == 0) return
        failures[name] = left - 1
        error("$name failed")
    }

    override fun create(widthPx: Int, heightPx: Int) { step("create"); log += "backend create ${widthPx}x$heightPx" }
    override fun resize(widthPx: Int, heightPx: Int) { step("resize"); log += "backend resize ${widthPx}x$heightPx" }
    override fun makeCurrent() = step("makeCurrent")
    override fun canDraw(): Boolean = !(busy.removeFirstOrNull() ?: false)
    override fun present(): Boolean {
        step("present")
        log += "backend present"
        return takesFrames
    }
    override fun destroy() { log += "backend destroy" }
    override fun abandon() { log += "backend abandon" }
    override fun finish() { log += "backend finish" }
    override fun replaceWindow(window: Any) { step("replaceWindow"); log += "backend window $window" }
}

internal class RecordingGlClient(private val log: MutableList<String>, private val show: Boolean = true) : GlSurfaceClient {
    override fun onContextReady(surface: GlSurface) {
        log += "ready ${surface.widthPx}x${surface.heightPx} fb ${surface.framebuffer} ${surface.api} ${surface.majorVersion}.${surface.minorVersion}"
    }
    override fun onSurfaceResized(surface: GlSurface) { log += "resized ${surface.widthPx}x${surface.heightPx}@${surface.scale}" }
    override fun onDrawFrame(surface: GlSurface): Boolean {
        log += "draw"
        return show
    }
    override fun onContextGone(surface: GlSurface, isCurrent: Boolean) { log += if (isCurrent) "gone" else "gone, not current" }
    override fun onContextFailed(cause: Throwable) { log += "failed: ${cause.message}" }
}

class GlRenderLoopTest {

    @Test
    fun aClientGoesThroughReadyResizeDrawAndGone() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val client = RecordingGlClient(log)
        val loop = GlRenderLoop(client, thread, RecordingBackend(log))

        loop.start(SurfaceSize(100, 50))
        thread.runAll()
        loop.resize(SurfaceSize(200, 80))
        thread.runAll()
        loop.requestFrame()
        thread.runAll()
        loop.stop()

        assertEquals(
            listOf(
                "backend create 100x50", "ready 100x50 fb 7 OpenGlEs 3.0",
                "backend resize 200x80", "resized 200x80@${1f}",
                "draw", "backend present",
                "gone", "backend destroy",
            ),
            log,
        )
        assertEquals(true, thread.quit)
    }

    @Test
    fun aBackendRestsWhenNoFrameFollows() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log).apply { rests = true })
        loop.start(SurfaceSize(10, 10))
        thread.runAll()
        log.clear()
        loop.requestFrame()
        thread.runUndelayed()
        loop.requestFrame()
        thread.runUndelayed()
        // Two frames came since the check was planned, so the first check only plans another one.
        thread.runOnce()
        assertEquals(listOf("draw", "backend present", "draw", "backend present"), log)
        thread.runOnce()
        assertEquals("backend rest", log.last())
    }

    @Test
    fun manyRequestsBeforeTheDrawGiveOneDraw() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log, show = false), thread, RecordingBackend(log))
        loop.start(SurfaceSize(10, 10))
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
        loop.start(SurfaceSize(10, 10))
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
        loop.resize(SurfaceSize(5, 5))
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
        loop.start(SurfaceSize(10, 10))
        loop.resize(SurfaceSize(10, 10))
        thread.runAll()
        assertEquals(listOf("backend create 10x10", "ready 10x10 fb 7 OpenGlEs 3.0"), log)
    }

    @Test
    fun aPauseStopsDrawsAndResumeAppliesTheNewestSize() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))
        loop.start(SurfaceSize(100, 50))
        thread.runAll()
        log.clear()

        loop.pause()
        loop.requestFrame()
        loop.resize(SurfaceSize(300, 90))
        loop.resize(SurfaceSize(400, 90))
        thread.runAll()
        assertEquals(listOf("backend finish"), log)

        loop.resume()
        thread.runAll()
        loop.stop()
        assertEquals(
            listOf(
                "backend finish",
                "backend resize 400x90", "resized 400x90@${1f}",
                "draw", "backend present",
                "gone", "backend destroy",
            ),
            log,
        )
    }

    @Test
    fun aReplacedWindowKeepsTheContextAndResizesTheClient() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))

        loop.start(SurfaceSize(100, 50))
        thread.runAll()
        loop.replaceWindow("next", SurfaceSize(300, 120)) { log += "old free" }
        thread.runAll()

        assertEquals(
            listOf(
                "backend create 100x50", "ready 100x50 fb 7 OpenGlEs 3.0",
                "backend window next", "old free", "resized 300x120@${1f}",
                "draw", "backend present",
            ),
            log,
        )
        assertEquals(300, loop.widthPx)
    }

    @Test
    fun aWindowReplacedBeforeTheContextExistsGoesToTheBackendOnly() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val loop = GlRenderLoop(RecordingGlClient(log), thread, RecordingBackend(log))

        loop.replaceWindow("next", SurfaceSize(300, 120)) { log += "old free" }
        thread.runAll()

        assertEquals(listOf("backend window next", "old free"), log)
    }

    private class Run(val show: Boolean = true) {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val backend = RecordingBackend(log)
        val loop = GlRenderLoop(RecordingGlClient(log, show), thread, backend)

        fun start(paused: Boolean = false) {
            loop.start(SurfaceSize(10, 10), paused)
            thread.runAll()
        }

        fun draw() {
            loop.requestFrame()
            thread.runAll()
        }

        fun takeLog(): List<String> = log.toList().also { log.clear() }
    }

    private val ready = listOf("backend create 10x10", "ready 10x10 fb 7 OpenGlEs 3.0")

    @Test
    fun aContextThatCannotStartGivesOneFailureAndNothingElse() {
        val run = Run()
        run.backend.failures["create"] = 1
        run.start()
        run.draw()
        run.loop.resize(SurfaceSize(20, 20))
        run.loop.stop()
        assertEquals(listOf("failed: create failed"), run.log)
        assertEquals(true, run.thread.quit)
    }

    @Test
    fun aContextThatIsLostInAPresentStartsAgainAndDraws() {
        val run = Run()
        run.start()
        run.takeLog()
        run.backend.failures["present"] = 1
        run.draw()
        assertEquals(
            listOf("draw", "gone, not current", "backend destroy", "failed: present failed") + ready + listOf("draw", "backend present"),
            run.takeLog(),
        )
        run.loop.stop()
        assertEquals(listOf("gone", "backend destroy"), run.log)
    }

    @Test
    fun aContextThatIsLostAgainAndAgainStopsTheRestarts() {
        val run = Run()
        run.start()
        run.takeLog()
        run.backend.failures["present"] = 100
        run.draw()
        run.draw()
        val lost = listOf("draw", "gone, not current", "backend destroy", "failed: present failed")
        assertEquals(lost + ready + lost, run.takeLog())
        run.loop.stop()
        assertEquals(emptyList(), run.log)
    }

    @Test
    fun aLossThatComesAfterAFrameGetsANewRestart() {
        val run = Run()
        run.start()
        repeat(5) {
            run.backend.failures["makeCurrent"] = 1
            run.draw()
        }
        assertEquals(6, run.log.count { it.startsWith("ready") })
    }

    @Test
    fun aStopWithALostContextSaysThatItIsNotCurrent() {
        val run = Run()
        run.start()
        run.takeLog()
        run.backend.failures["makeCurrent"] = 1
        run.loop.stop()
        assertEquals(listOf("gone, not current", "backend destroy"), run.log)
    }

    @Test
    fun aClientThatThrowsInGoneStillLosesTheContextAndTheThread() {
        val log = mutableListOf<String>()
        val thread = ManualRenderThread()
        val client = object : GlSurfaceClient by RecordingGlClient(log) {
            override fun onContextGone(surface: GlSurface, isCurrent: Boolean) = error("client failed")
        }
        val loop = GlRenderLoop(client, thread, RecordingBackend(log))
        loop.start(SurfaceSize(10, 10))
        thread.runAll()
        assertEquals("client failed", assertFailsWith<IllegalStateException> { loop.stop() }.message)
        assertEquals("backend destroy", log.last())
        assertEquals(true, thread.quit)
    }

    @Test
    fun aSecondStopDoesNothing() {
        val run = Run()
        run.start()
        run.loop.stop()
        run.takeLog()
        run.loop.stop()
        assertEquals(emptyList(), run.log)
    }

    @Test
    fun aLoopThatStartsPausedMakesItsContextOnResume() {
        val run = Run()
        run.start(paused = true)
        run.loop.resize(SurfaceSize(20, 20))
        run.draw()
        assertEquals(emptyList(), run.takeLog())
        run.loop.resume()
        run.thread.runAll()
        assertEquals(listOf("backend create 20x20", "ready 20x20 fb 7 OpenGlEs 3.0", "draw", "backend present"), run.log)
    }

    @Test
    fun aLoopThatStopsWhilePausedMakesNoGlCall() {
        val run = Run()
        run.start()
        run.loop.pause()
        run.takeLog()
        run.loop.stop()
        assertEquals(listOf("gone, not current", "backend abandon"), run.log)
    }

    @Test
    fun aPausedLoopWithNoContextStopsWithNoCall() {
        val run = Run()
        run.start(paused = true)
        run.loop.stop()
        assertEquals(emptyList(), run.log)
    }

    @Test
    fun aDrawWaitsWhileTheDisplayHoldsEveryBuffer() {
        val run = Run()
        run.start()
        run.takeLog()
        run.backend.busy += listOf(true, true, false)
        run.loop.requestFrame()
        run.thread.runOnce()
        run.loop.requestFrame()
        run.thread.runOnce()
        assertEquals(emptyList(), run.log)
        run.thread.runAll()
        assertEquals(listOf("draw", "backend present"), run.log)
        assertEquals(2, run.thread.delays.size)
    }

    @Test
    fun aSurfaceThatTakesNoFramesGetsADrawAfterItsSizeChanges() {
        val run = Run()
        run.start()
        run.backend.takesFrames = false
        run.draw()
        run.takeLog()
        run.draw()
        assertEquals(emptyList(), run.takeLog())
        run.backend.takesFrames = true
        run.loop.resize(SurfaceSize(20, 20))
        run.draw()
        assertEquals(listOf("backend resize 20x20", "resized 20x20@${1f}", "draw", "backend present"), run.log)
    }

    @Test
    fun aNewScaleResizesTheClientAndKeepsTheBuffers() {
        val run = Run()
        run.start()
        run.takeLog()
        run.loop.resize(SurfaceSize(10, 10, 2f))
        run.thread.runAll()
        assertEquals(listOf("resized 10x10@${2f}"), run.log)
        assertEquals(2f, run.loop.scale)
    }
}
