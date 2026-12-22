/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JavaRenderThreadTest {

    @Test
    fun runAndWaitOnAnInterruptedThreadWaitsAndKeepsTheInterrupt() {
        val thread = JavaRenderThread("JavaRenderThreadTest")
        var ran = 0
        var interruptKept = false
        var failure: Throwable? = null
        val caller = Thread {
            Thread.currentThread().interrupt()
            try {
                thread.runAndWait {
                    Thread.sleep(200)
                    ran++
                }
            } catch (t: Throwable) {
                failure = t
            }
            interruptKept = Thread.interrupted()
        }
        caller.start()
        caller.join(10_000)
        thread.quit()
        assertEquals(null, failure, "runAndWait failed")
        assertEquals(1, ran, "runAndWait returned before its task ran")
        assertTrue(interruptKept, "runAndWait cleared the interrupt of its caller")
    }

    @Test
    fun aCallAfterQuitReturnsAtOnce() {
        val thread = JavaRenderThread("JavaRenderThreadTest")
        thread.runAndWait {}
        thread.quit()
        thread.quit()
        var ran = false
        val caller = Thread {
            thread.runAndWait { ran = true }
            thread.post { ran = true }
        }
        caller.start()
        caller.join(10_000)
        assertFalse(caller.isAlive, "runAndWait after quit did not return")
        thread.join()
        assertFalse(ran)
    }

    @Test
    fun twoStopsOfOneLoopOnTwoThreadsBothReturn() {
        repeat(200) {
            val loop = GlRenderLoop(RecordingGlClient(mutableListOf()), JavaRenderThread("JavaRenderThreadTest"), RecordingBackend(mutableListOf()))
            loop.start(SurfaceSize(4, 4))
            val callers = List(2) { Thread(loop::stop).also { it.start() } }
            callers.forEach { it.join(10_000) }
            assertTrue(callers.none { it.isAlive }, "a stop did not return")
        }
    }

    @Test
    fun aSlowTaskPrintsItsStackOnceAndTheWaitGoesOn() {
        val thread = JavaRenderThread("SlowThread", slowAfterMs = 50)
        val printed = ByteArrayOutputStream()
        val before = System.err
        var ran = false
        System.setErr(PrintStream(printed, true))
        try {
            thread.runAndWait {
                Thread.sleep(400)
                ran = true
            }
        } finally {
            System.setErr(before)
            thread.quit()
        }
        assertTrue(ran, "the wait ended early")
        val lines = printed.toString()
        assertEquals(1, Regex("has waited 50 ms for SlowThread").findAll(lines).count(), lines)
        assertTrue("aSlowTaskPrintsItsStackOnceAndTheWaitGoesOn" in lines, "no stack of the task in: $lines")
    }
}
