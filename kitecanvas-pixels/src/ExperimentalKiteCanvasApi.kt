/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

/**
 * Marks an API of KiteCanvas that can change in any release, with no notice in the API difference.
 *
 * A caller opts in with `@OptIn(ExperimentalKiteCanvasApi::class)` on the call site, or with the compiler option
 * `-opt-in=io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi` for a whole module.
 */
@RequiresOptIn(
    message = "This KiteCanvas API is experimental. It can change in any release.",
    level = RequiresOptIn.Level.WARNING,
)
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.CONSTRUCTOR,
    AnnotationTarget.TYPEALIAS,
)
@MustBeDocumented
public annotation class ExperimentalKiteCanvasApi
