/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlin.test.Test
import kotlin.test.assertEquals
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
}
