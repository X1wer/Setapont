package hu.ulpifex.setapont.core

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Step candidates from the accelerometer, for phones without a hardware step counter.
 *
 * Walking makes the length of the acceleration vector rise and fall once per step. The detector
 * 1. removes gravity with a slow moving average (about 1.5 s),
 * 2. smooths the rest lightly (about 0.06 s),
 * 3. takes each rise above a threshold as one step candidate (the threshold follows the recent step strength but
 *    never goes below [MIN_THRESHOLD], so slow, gentle walking still counts and resting hands do not).
 *
 * Which candidates are real steps is decided by [WalkFilter] (see [AccelerometerSteps]): only a regular walking
 * rhythm counts, so picking up the phone and the bumps of a bus do not.
 *
 * Pure Kotlin, no Android types, so it is tested on the JVM with synthetic signals.
 */
class StepDetector {
    companion object {
        const val MIN_THRESHOLD = 0.6 // m/s² above the average
        const val MIN_STEP_INTERVAL_S = 0.25
        const val NO_STEP = -1L
        private const val PAUSE_S = 2.0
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

    /** Feeds one accelerometer sample; returns the time of a step candidate it completed, or [NO_STEP]. */
    fun add(nanos: Long, x: Float, y: Float, z: Float): Long {
        val m = sqrt((x * x + y * y + z * z).toDouble())
        if (gravity.isNaN() || lastNanos == Long.MIN_VALUE || nanos <= lastNanos || nanos - lastNanos > 1_000_000_000L) {
            // First sample, or a gap of over a second (the sensor was paused): start the averages again.
            lastNanos = nanos
            gravity = m
            smooth = 0.0
            above = false
            return NO_STEP
        }
        val dt = (nanos - lastNanos) / 1e9
        lastNanos = nanos
        gravity += (m - gravity) * (dt / (GRAVITY_TAU_S + dt))
        smooth += ((m - gravity) - smooth) * (dt / (SMOOTH_TAU_S + dt))

        // After a pause the threshold starts from the minimum again, so gentle walking after strong movement counts.
        if (lastStepNanos != Long.MIN_VALUE && (nanos - lastStepNanos) / 1e9 > PAUSE_S) averagePeak = 0.0
        val threshold = max(MIN_THRESHOLD, averagePeak * 0.45)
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
                return candidate(peakNanos, peak)
            }
        }
        return NO_STEP
    }

    /** Resets the signal state (for example when the sensor is switched off for a while). */
    fun reset() {
        lastNanos = Long.MIN_VALUE
        gravity = Double.NaN
        above = false
    }

    private fun candidate(nanos: Long, height: Double): Long {
        if (lastStepNanos != Long.MIN_VALUE && (nanos - lastStepNanos) / 1e9 < MIN_STEP_INTERVAL_S) {
            return NO_STEP // a second bump of the same step
        }
        lastStepNanos = nanos
        averagePeak = if (averagePeak == 0.0) height else averagePeak * 0.8 + height * 0.2
        return nanos
    }
}

/**
 * Accelerometer step counting: [StepDetector]'s candidates through a [WalkFilter] that does not accept short bouts
 * (a few random movements are not steps). With [vehicleFilter] off only the walking pace is checked, not the rhythm.
 */
class AccelerometerSteps(vehicleFilter: Boolean = true) {
    private val detector = StepDetector()
    private val filter = WalkFilter(acceptShortBouts = false, checkRegularity = vehicleFilter)

    var vehicleFilter: Boolean
        get() = filter.checkRegularity
        set(value) {
            filter.checkRegularity = value
        }

    /** Feeds one sample; returns the steps that became countable with it. */
    fun add(nanos: Long, x: Float, y: Float, z: Float): Int {
        val t = detector.add(nanos, x, y, z)
        return if (t == StepDetector.NO_STEP) 0 else filter.onStep(t).filter { it.accepted }.sumOf { it.count }
    }

    /** Ends a walk that stopped before [nowNanos]; returns steps that became countable. */
    fun close(nowNanos: Long): Int = filter.close(nowNanos).filter { it.accepted }.sumOf { it.count }

    fun reset() {
        detector.reset()
        filter.reset()
    }
}
