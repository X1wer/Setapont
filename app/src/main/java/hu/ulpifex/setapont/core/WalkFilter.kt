package hu.ulpifex.setapont.core

import kotlin.math.ceil

/**
 * Tells walking from vehicle shaking ("a buszon utazva is számolt lépéseket") by the rhythm of the detected steps.
 *
 * Walking is regular: the time between two steps is about the same (0.3–1.8 s, also for slow, careful walking). The
 * bumps of a bus or a car come at random times. The filter looks at the steps in bouts (a pause of over
 * [GAP_NS] starts a new bout) through a window of the last [WINDOW] steps: a window is walking when at least
 * [MIN_REGULAR_SHARE] of its intervals are within [LOW_FACTOR]–[HIGH_FACTOR] times their median and the median is a
 * walking pace. After [CONFIRM_WINDOWS] walking windows in a row all undecided steps are accepted, and from then on
 * every step whose window is walking. A step that leaves the window undecided is rejected. So a walk shows up after
 * its first steps, and then step by step; random bumps do not. (Tuned with simulations: steady walking and walking
 * with ±30 % uneven steps or an occasional missed step are counted 97–100 %; bumps at random times 4–14 %.)
 *
 * At the end of a bout the undecided steps are rejected, except after a walking window, or in a short bout (at most
 * [WINDOW] steps) when
 * [acceptShortBouts] is set: the hardware step counter already ignores single movements, so its short bouts are real
 * steps around the house; the accelerometer's are not.
 *
 * With [checkRegularity] off only the walking pace is checked (the earlier behaviour: [WINDOW] steps in a row).
 * Pure Kotlin, tested on the JVM.
 */
class WalkFilter(private val acceptShortBouts: Boolean, var checkRegularity: Boolean = true) {
    companion object {
        const val WINDOW = 8
        const val GAP_NS = 2_500_000_000L
        const val MIN_INTERVAL_S = 0.28
        const val MAX_INTERVAL_S = 1.8
        /** Intervals shorter than this are a burst handed over at once by the sensor hub, not real step times. */
        const val BURST_S = 0.15
        const val MIN_REGULAR_SHARE = 6.0 / 7.0
        const val LOW_FACTOR = 0.75
        const val HIGH_FACTOR = 1.33
        const val CONFIRM_WINDOWS = 2
    }

    /** [count] consecutive steps, oldest first, were [accepted] as walking or rejected. */
    data class Outcome(val accepted: Boolean, val count: Int)

    private val window = ArrayDeque<Long>()
    private var boutSteps = 0
    private var lastNs = Long.MIN_VALUE
    private var streak = 0

    /** Steps seen but not decided yet (at most [WINDOW] - 1 outside a walking window). */
    var undecided = 0
        private set

    /** Feeds one detected step (its time in nanoseconds); returns what got decided, oldest first. */
    fun onStep(ns: Long): List<Outcome> {
        val out = ArrayList<Outcome>(2)
        if (lastNs != Long.MIN_VALUE && ns - lastNs > GAP_NS) closeBout()?.let { out += it }
        lastNs = maxOf(ns, if (lastNs == Long.MIN_VALUE) ns else lastNs)
        window.addLast(lastNs)
        if (window.size > WINDOW) window.removeFirst()
        boutSteps++
        undecided++
        if (window.size == WINDOW) {
            streak = if (isWalking(window)) streak + 1 else 0
            if (streak >= CONFIRM_WINDOWS) {
                out += Outcome(true, undecided)
                undecided = 0
            } else if (streak == 0 && undecided > WINDOW - 1) {
                // Not walking: the steps that left the window can no longer be part of a walking window.
                val drop = undecided - (WINDOW - 1)
                out += Outcome(false, drop)
                undecided -= drop
            }
        }
        return out
    }

    /** Ends the current bout if no step came for [GAP_NS] by [nowNs]. */
    fun close(nowNs: Long): List<Outcome> =
        if (lastNs != Long.MIN_VALUE && nowNs - lastNs > GAP_NS) listOfNotNull(closeBout()) else emptyList()

    /** Forgets the current bout without deciding (the undecided steps are dropped). */
    fun reset() {
        window.clear()
        boutSteps = 0
        undecided = 0
        lastNs = Long.MIN_VALUE
        streak = 0
    }

    private fun closeBout(): Outcome? {
        val result = when {
            undecided == 0 -> null
            acceptShortBouts && boutSteps <= WINDOW -> Outcome(true, undecided)
            streak >= 1 -> Outcome(true, undecided) // ended in a walking window, just before the confirmation
            else -> Outcome(false, undecided)
        }
        reset()
        return result
    }

    private fun isWalking(times: Collection<Long>): Boolean {
        val intervals = times.zipWithNext { a, b -> (b - a) / 1e9 }.filter { it >= BURST_S }
        if (intervals.size < 4) return true // handed over in a burst: the times cannot be judged
        val sorted = intervals.sorted()
        val median = sorted[sorted.size / 2]
        if (median !in MIN_INTERVAL_S..MAX_INTERVAL_S) return false
        if (!checkRegularity) return true
        val regular = intervals.count { it in LOW_FACTOR * median..HIGH_FACTOR * median }
        return regular >= ceil(intervals.size * MIN_REGULAR_SHARE - 1e-9)
    }
}
