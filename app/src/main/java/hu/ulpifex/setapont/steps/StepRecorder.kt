package hu.ulpifex.setapont.steps

import android.os.SystemClock
import android.provider.Settings as SystemSettings
import hu.ulpifex.setapont.core.Days
import hu.ulpifex.setapont.core.StepMath
import hu.ulpifex.setapont.core.Stats
import hu.ulpifex.setapont.data.Repository

/**
 * The one way steps get into the app: hardware counter readings, accelerometer steps and (debug builds only) the
 * simulation all come here, are booked by the repository, and a reached goal shows its notification here.
 */
class StepRecorder(private val repository: Repository, private val notifications: Notifications) {
    private var bootCount: Int? = null

    /**
     * A new value of the hardware step counter; [eventNanos] is the sensor event's time stamp; at most [deduct]
     * steps are held back (vehicle filter). Returns what was booked.
     */
    @Synchronized
    fun onCounter(value: Long, eventNanos: Long, deduct: Long, bootCountProvider: () -> Int): Repository.StepResult {
        val now = System.currentTimeMillis()
        val previous = repository.counterReading()
        val wall = StepMath.eventWallMs(eventNanos, now, SystemClock.elapsedRealtimeNanos(), previous?.wallMs)
        val boot = bootCount ?: bootCountProvider().also { bootCount = it }
        val result = repository.applyCounter(value, boot, SystemClock.elapsedRealtime(), wall, now, deduct)
        after(result, now)
        return result
    }

    /** Steps counted by the accelerometer (phones without a step counter). */
    @Synchronized
    fun onDetectedSteps(steps: Int, wallMs: Long) {
        val now = System.currentTimeMillis()
        after(repository.addSteps(steps.toLong(), minOf(wallMs, now), now), now)
    }

    /** Debug builds only: steps added by hand, optionally to an earlier day. */
    @Synchronized
    fun simulate(steps: Int, daysAgo: Int = 0) {
        val now = System.currentTimeMillis()
        after(repository.addSteps(steps.toLong(), now - daysAgo * Days.MS_PER_DAY, now), now)
    }

    /** Called after the daily goal was changed in the settings (the new goal may already be reached). */
    fun afterGoalChange(result: Repository.StepResult) = after(result, System.currentTimeMillis())

    private fun after(result: Repository.StepResult, now: Long) {
        val day = result.goalReachedDay ?: return
        val today = Days.epochDay(now)
        val settings = repository.settings()
        if (day != today || !settings.notifyGoal) return
        val record = repository.day(day) ?: return
        val streak = Stats.currentStreak(repository.allDays(), today)
        notifications.goalReached(record.steps, record.goal, settings.goalBonus, streak)
    }

    companion object {
        fun systemBootCount(resolver: android.content.ContentResolver): Int =
            SystemSettings.Global.getInt(resolver, SystemSettings.Global.BOOT_COUNT, -1)
    }
}
