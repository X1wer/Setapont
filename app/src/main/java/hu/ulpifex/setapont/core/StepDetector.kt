package hu.ulpifex.setapont.core

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Step detection from the accelerometer, for phones without a hardware step counter.
 *
 * Walking makes the length of the acceleration vector rise and fall once per step. The detector
 * 1. removes gravity with a slow moving average (about 1.5 s),
 * 2. smooths the rest lightly (about 0.06 s),
 * 3. takes each rise above a threshold as one step candidate (the threshold follows the recent step strength but
 *    never goes below [MIN_THRESHOLD], so slow, gentle walking still counts and resting hands do not),
 * 4. counts candidates only once [CONFIRM_STEPS] of them came in a row, each within [MAX_STEP_INTERVAL_S] of the
 *    previous one, so picking up the phone or a few random movements give no steps. Then all of them count.
 *
 * Pure Kotlin, no Android types, so it is tested on the JVM with synthetic walking signals.
 */
class StepDetector {
    companion object {
        const val MIN_THRESHOLD = 0.6 // m/s² above the average
        const val MIN_STEP_INTERVAL_S = 0.25
        const val MAX_STEP_INTERVAL_S = 2.0
        const val CONFIRM_STEPS = 8
        private const val GRAVITY_TAU_S = 1.5
        private const val SMOOTH_TAU_S = 0.06
    }

    private var lastNanos = Long.MIN_VALUE
    private var gravity = Double.NaN
    private var smooth = 0.0
    private var above = false
    private var peak = 0.0
    private var peakNanos = 0L
    private var averagePeak = 0.0
    private var lastStepNanos = Long.MIN_VALUE
    private var run = 0

    /** Feeds one accelerometer sample; returns the number of steps that became countable with it. */
    fun add(nanos: Long, x: Float, y: Float, z: Float): Int {
        val m = sqrt((x * x + y * y + z * z).toDouble())
        if (gravity.isNaN() || lastNanos == Long.MIN_VALUE || nanos <= lastNanos || nanos - lastNanos > 1_000_000_000L) {
            // First sample, or a gap of over a second (the sensor was paused): start the averages again.
            val gap = lastNanos != Long.MIN_VALUE
            lastNanos = nanos
            gravity = m
            smooth = 0.0
            above = false
            if (gap) run = 0
            return 0
        }
        val dt = (nanos - lastNanos) / 1e9
        lastNanos = nanos
        gravity += (m - gravity) * (dt / (GRAVITY_TAU_S + dt))
        smooth += ((m - gravity) - smooth) * (dt / (SMOOTH_TAU_S + dt))

        // After a pause the threshold starts from the minimum again, so gentle walking after strong movement counts.
        if (lastStepNanos != Long.MIN_VALUE && (nanos - lastStepNanos) / 1e9 > MAX_STEP_INTERVAL_S) averagePeak = 0.0
        val threshold = max(MIN_THRESHOLD, averagePeak * 0.45)
        var counted = 0
        if (!above) {
            if (smooth > threshold) {
                above = true
                peak = smooth
                peakNanos = nanos
            }
        } else {
            if (smooth > peak) {
                peak = smooth
                peakNanos = nanos
            }
            if (smooth < threshold * 0.3) {
                above = false
                counted = candidate(peakNanos, peak)
            }
        }
        return counted
    }

    /** Resets the walking state (for example when the sensor is switched off for a while). */
    fun reset() {
        lastNanos = Long.MIN_VALUE
        gravity = Double.NaN
        run = 0
        above = false
    }

    private fun candidate(nanos: Long, height: Double): Int {
        val interval = if (lastStepNanos == Long.MIN_VALUE) Double.MAX_VALUE else (nanos - lastStepNanos) / 1e9
        if (interval < MIN_STEP_INTERVAL_S) return 0 // a second bump of the same step
        lastStepNanos = nanos
        averagePeak = if (averagePeak == 0.0) height else averagePeak * 0.8 + height * 0.2
        return if (interval > MAX_STEP_INTERVAL_S) {
            run = 1
            if (CONFIRM_STEPS <= 1) 1 else 0
        } else {
            run++
            when {
                run < CONFIRM_STEPS -> 0
                run == CONFIRM_STEPS -> CONFIRM_STEPS
                else -> 1
            }
        }
    }
}
