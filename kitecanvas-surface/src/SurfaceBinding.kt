/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * Keeps one session attached to one owner while a surface exists, in the order that a native
 * surface needs.
 *
 * A session is the object that draws into the surface, for example a video renderer.
 * The owner is the object that feeds the session, for example a player.
 * The binding creates a session when it has an owner and a ready surface, and it attaches the
 * session to the owner. It follows four rules:
 *
 * 1. When the surface goes, the binding closes the session and detaches it before [surfaceGone]
 *    returns. Call [surfaceGone] from the platform callback, so the session stops drawing before
 *    the platform destroys the surface.
 * 2. When the owner changes, the binding closes and detaches the old session before it creates
 *    the session for the new owner.
 * 3. A repeated callback does nothing: a second [surfaceReady] for the same surface, a second
 *    [surfaceGone], or [setOwner] with the current owner.
 * 4. A callback about a surface that is not the current one does nothing. Pass the surface to
 *    [surfaceReady] and [surfaceGone] when a late callback about an old surface can arrive.
 *
 * The class is not thread-safe. Make every call on the main thread of the platform.
 *
 * @param createSession makes a new session. Return `null` when no session can be made now.
 *   Call [configurationChanged] when that changes.
 * @param attach connects a new session to the owner.
 * @param detach disconnects a session from the owner. The binding calls it after [close].
 * @param close stops the session. After it returns, the session draws nothing more.
 * @param sessionNeedsSurface `true` when a session can exist only while a surface is ready.
 *   With `false`, a session lives without a surface, and a surface loss keeps it.
 * @param refusesAttach returns `true` for a failure of [attach] that means the owner refuses
 *   any session, for example because the owner is closed. The binding then closes the session
 *   and stays empty without throwing. Other failures of [attach] are thrown.
 */
public class SurfaceBinding<Owner : Any, Session : Any>(
    private val createSession: () -> Session?,
    private val attach: (Owner, Session) -> Unit,
    private val detach: (Owner, Session) -> Unit,
    private val close: (Session) -> Unit,
    private val sessionNeedsSurface: Boolean = true,
    private val refusesAttach: (Throwable) -> Boolean = { false },
) {
    private var owner: Owner? = null
    private var surface: Any? = null
    private var session: Session? = null

    /** The session that is attached now, or `null` when there is none. */
    public val activeSession: Session?
        get() = session

    /**
     * Sets the owner. A different owner closes and detaches the current session first.
     * `null` removes the owner.
     */
    public fun setOwner(next: Owner?) {
        if (next === owner) return
        dropSession()
        owner = next
        buildIfReady()
    }

    /** Reports that the only surface of the host is ready. Same as `surfaceReady(Unit)`. */
    public fun surfaceReady() {
        surfaceReady(Unit)
    }

    /**
     * Reports that [surface] is ready. When another surface was ready, the binding drops the
     * session of the old surface and builds one for [surface]. A session that does not need a
     * surface stays.
     */
    public fun surfaceReady(surface: Any) {
        val current = this.surface
        if (current === surface) return
        if (current != null && sessionNeedsSurface) dropSession()
        this.surface = surface
        buildIfReady()
    }

    /** Reports that the only surface of the host is about to go. Same as `surfaceGone(Unit)`. */
    public fun surfaceGone() {
        surfaceGone(Unit)
    }

    /**
     * Reports that [surface] is about to go. The binding closes and detaches the session before
     * this function returns. When [surface] is not the current surface, nothing happens.
     */
    public fun surfaceGone(surface: Any) {
        if (this.surface !== surface) return
        this.surface = null
        if (sessionNeedsSurface) dropSession()
    }

    /** Replaces the session, for example after the settings that [createSession] reads changed. */
    public fun configurationChanged() {
        dropSession()
        buildIfReady()
    }

    private fun buildIfReady() {
        if (session != null) return
        val owner = owner ?: return
        if (sessionNeedsSurface && surface == null) return
        val built = createSession() ?: return
        session = built
        try {
            attach(owner, built)
        } catch (e: Throwable) {
            session = null
            try {
                close(built)
            } catch (closeFailure: Throwable) {
                e.addSuppressed(closeFailure)
            }
            if (refusesAttach(e)) return
            throw e
        }
    }

    // Close first, so the session stops drawing before the owner lets go of it.
    private fun dropSession() {
        val dropped = session ?: return
        val owner = owner
        session = null
        var failure: Throwable? = null
        try {
            close(dropped)
        } catch (e: Throwable) {
            failure = e
        }
        if (owner != null) {
            try {
                detach(owner, dropped)
            } catch (e: Throwable) {
                val first = failure
                if (first == null) failure = e else first.addSuppressed(e)
            }
        }
        failure?.let { throw it }
    }
}
