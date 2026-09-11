package dev.wilson.pacewatch

/** Explicit opt-in device measurement; not a correctness or battery-life claim. */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class Diagnostic
