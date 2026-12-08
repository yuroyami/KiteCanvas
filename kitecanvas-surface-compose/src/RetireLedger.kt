/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

/**
 * Decides when a GPU frame is free again. Not thread-safe: the caller holds one lock around every call.
 *
 * A frame is in use while it is the newest frame, while a draw that recorded it waits for its GPU
 * proof, and while it is the frame of the newest proven draw. A proof for a draw time also proves
 * every older draw, because the UI renderer finishes its frames in order.
 */
internal class RetireLedger<T : Any> {

    private val waiting = ArrayDeque<Pair<Long, T>>()
    private val recorded = LinkedHashSet<T>()
    private var shown: T? = null

    /** The newest published frame, or null. */
    var newest: T? = null
        private set

    /** Makes [frame] the newest frame. Returns the old newest frame when no draw ever recorded it. */
    fun publish(frame: T): List<T> {
        val old = newest
        newest = frame
        return if (old != null && old !in recorded) listOf(old) else emptyList()
    }

    /** A draw at [drawTime] recorded the newest frame. Returns that frame, or null when there is none. */
    fun recordNewest(drawTime: Long): T? {
        val frame = newest ?: return null
        waiting.addLast(drawTime to frame)
        recorded += frame
        return frame
    }

    /** The GPU finished the draw at [drawTime]. Returns the frames that no draw can use any more. */
    fun proven(drawTime: Long): List<T> {
        var any = false
        while (waiting.isNotEmpty() && waiting.first().first <= drawTime) {
            shown = waiting.removeFirst().second
            any = true
        }
        if (!any) return emptyList()
        val free = recorded.filter { frame ->
            frame !== shown && frame !== newest && waiting.none { it.second === frame }
        }
        recorded -= free.toSet()
        return free
    }

    /** Forgets every frame and returns all of them. Use it only after the last draw is gone. */
    fun releaseAll(): List<T> {
        val all = LinkedHashSet<T>(recorded)
        newest?.let { all += it }
        recorded.clear()
        waiting.clear()
        shown = null
        newest = null
        return all.toList()
    }
}
