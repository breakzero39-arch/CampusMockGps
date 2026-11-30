package com.campusmock.core

/**
 * Stride length used to turn real step-detector events into route distance.
 * 0.7 m is a common adult walking stride, not a survey value.
 */
// ponytail: fixed 0.7 m calibration knob; expose per-site stride if testers need it.
const val STEP_LENGTH_M = 0.7

/**
 * Average speed for [steps] steps spread over [dtSeconds].
 * 0 steps (or a non-positive interval) returns 0, so RoutePlayer.advance leaves the
 * position untouched — a standing tester does not drift along the route.
 */
fun stepSpeedMps(steps: Int, dtSeconds: Double): Double =
    if (steps <= 0 || dtSeconds <= 0.0) 0.0 else steps * STEP_LENGTH_M / dtSeconds

/** Speed for a walking cadence, so the UI can offer 步/分 instead of km/h. */
fun speedKmhForCadence(stepsPerMin: Double): Double = stepsPerMin * STEP_LENGTH_M * 0.06

/** Inverse of [speedKmhForCadence]. */
fun cadenceForSpeedKmh(kmh: Double): Double =
    if (kmh <= 0.0) 0.0 else kmh / (STEP_LENGTH_M * 0.06)
