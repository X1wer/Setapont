package hu.ulpifex.setapont.core

/**
 * The last stored reading of the phone's hardware step counter. The counter (Sensor.TYPE_STEP_COUNTER) counts every
 * step since the phone was switched on and starts again from 0 after a restart.
 *
 * @param value the counter value
 * @param bootCount Settings.Global.BOOT_COUNT at the time of the reading (-1 if the phone does not provide it)
 * @param elapsedMs SystemClock.elapsedRealtime() at the time of the reading (time since the phone was switched on)
 * @param wallMs the wall-clock time the steps of this reading belong to
 */
data class CounterReading(val value: Long, val bootCount: Int, val elapsedMs: Long, val wallMs: Long)

object StepMath {
    /** More than this between two readings is treated as a sensor fault, not as steps. */
    const val MAX_STEPS_PER_READING = 200_000L

    /** True if the phone was restarted between the two readings (the counter started again from 0). */
    fun restarted(previous: CounterReading, value: Long, bootCount: Int, elapsedMs: Long): Boolean =
        (bootCount >= 0 && previous.bootCount >= 0 && bootCount != previous.bootCount) ||
            elapsedMs < previous.elapsedMs ||
            value < previous.value

    /**
     * The steps taken since the previous reading. The very first reading only sets the starting point: the steps
     * counted before the app was installed are not the user's steps in the app.
     */
    fun stepsSince(previous: CounterReading?, value: Long, bootCount: Int, elapsedMs: Long): Long {
        if (previous == null || value < 0) return 0
        val steps = if (restarted(previous, value, bootCount, elapsedMs)) value else value - previous.value
        return if (steps in 0..MAX_STEPS_PER_READING) steps else 0
    }

    /**
     * The wall-clock time of a sensor event. Sensor events carry their time as SystemClock.elapsedRealtimeNanos();
     * batched events can be minutes old when they arrive. The result never goes back before the previous reading
     * and never into the future; an implausible time stamp (some phones use another clock) is replaced by "now".
     */
    fun eventWallMs(eventNanos: Long, nowWallMs: Long, nowElapsedNanos: Long, previousWallMs: Long?): Long {
        val ageMs = (nowElapsedNanos - eventNanos) / 1_000_000
        var t = if (ageMs < 0 || ageMs > 3 * Days.MS_PER_DAY) nowWallMs else nowWallMs - ageMs
        if (previousWallMs != null) t = maxOf(t, minOf(previousWallMs, nowWallMs))
        return minOf(t, nowWallMs)
    }

    data class Conversion(val points: Int, val remainder: Long)

    /** Turns steps into whole points; the steps left over are carried to the next point. */
    fun convert(carriedSteps: Long, newSteps: Long, stepsPerPoint: Int): Conversion {
        require(stepsPerPoint > 0)
        val total = maxOf(0L, carriedSteps) + maxOf(0L, newSteps)
        return Conversion((total / stepsPerPoint).toInt(), total % stepsPerPoint)
    }

    /** Steps still needed for the next point. */
    fun stepsToNextPoint(carriedSteps: Long, stepsPerPoint: Int): Int =
        (stepsPerPoint - Math.floorMod(carriedSteps, stepsPerPoint.toLong())).toInt()
}
