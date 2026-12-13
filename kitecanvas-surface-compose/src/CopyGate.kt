/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

/**
 * Paces the frames that a GpuImage copies to CPU memory below API 31. Not thread-safe: the caller
 * holds one lock around every call.
 *
 * The image thread copies a new image only after a draw took the last copied frame. The other
 * images stay in the reader, so the client draws no faster than Compose shows the frames.
 */
internal class CopyGate<T : Any> {

    /** What the image thread does with the images that wait in a reader. */
    enum class Action {
        /** Copy the newest image. */
        Copy,
        /** Leave the images in the reader until a draw takes the copied frame. */
        Leave,
        /** Close the images unread, so the producer of that reader never waits. */
        Drop,
    }

    private var copied: T? = null
    private var spare: T? = null
    private var closed = false

    /** The action for the images of a reader. [current] is `false` for a reader that a resize replaced. */
    fun onImages(current: Boolean): Action = when {
        closed || !current -> Action.Drop
        copied != null -> Action.Leave
        else -> Action.Copy
    }

    /** The frame that a draw gave back, for the next copy to reuse, or null. */
    fun takeSpare(): T? = spare.also { spare = null }

    /** The image thread copied [frame]. Returns `false` after [close], and the frame is then not kept. */
    fun publish(frame: T): Boolean {
        if (closed) return false
        copied = frame
        return true
    }

    /**
     * A draw takes the copied frame. Returns null when no frame came since the last take. After a
     * frame, the image thread must look at the reader again: the images that came meanwhile wait there.
     */
    fun take(): T? = copied.also { copied = null }

    /** The draw is done with [frame], so the next copy can reuse it. */
    fun giveBack(frame: T) {
        if (!closed && spare == null) spare = frame
    }

    /** Forgets every frame. From now on [onImages] drops all images. */
    fun close() {
        closed = true
        copied = null
        spare = null
    }
}
