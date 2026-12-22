package hu.ulpifex.setapont

import hu.ulpifex.setapont.core.AchievementKind
import hu.ulpifex.setapont.core.CounterReading
import hu.ulpifex.setapont.core.DayRecord
import hu.ulpifex.setapont.core.ProgressColors
import hu.ulpifex.setapont.core.Days
import hu.ulpifex.setapont.core.StepDetector
import hu.ulpifex.setapont.core.StepMath
import hu.ulpifex.setapont.core.Stats
import hu.ulpifex.setapont.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Random
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class DaysTest {
    private val budapest = TimeZone.getTimeZone("Europe/Budapest")

    @Test
    fun dateRoundTripOverManyYears() {
        for (day in -800_000L..800_000L step 97) {
            val d = Days.date(day)
            assertEquals(day, Days.fromDate(d.year, d.month, d.day))
        }
        assertEquals(Days.Date(1970, 1, 1), Days.date(0))
        assertEquals(Days.Date(2026, 12, 22), Days.date(Days.fromDate(2026, 12, 22)))
        assertEquals(Days.Date(2028, 2, 29), Days.date(Days.fromDate(2028, 2, 29)))
    }

    @Test
    fun dayOfWeek() {
        assertEquals(4, Days.dayOfWeek(0)) // 1970-01-01: Thursday
        assertEquals(2, Days.dayOfWeek(Days.fromDate(2026, 12, 22))) // Tuesday
        assertEquals(7, Days.dayOfWeek(Days.fromDate(2026, 12, 27))) // Sunday
    }

    @Test
    fun localMidnightInBudapest() {
        val cal = Calendar.getInstance(budapest).apply { clear(); set(2026, Calendar.DECEMBER, 22, 23, 59, 59) }
        val beforeMidnight = cal.timeInMillis
        val day = Days.epochDay(beforeMidnight, budapest)
        assertEquals(Days.fromDate(2026, 12, 22), day)
        assertEquals(day + 1, Days.epochDay(beforeMidnight + 2_000, budapest))
        // Summer time: 2026-07-01 00:30 local is still July 1st (UTC is June 30th 22:30).
        val summer = Calendar.getInstance(budapest).apply { clear(); set(2026, Calendar.JULY, 1, 0, 30) }.timeInMillis
        assertEquals(Days.fromDate(2026, 7, 1), Days.epochDay(summer, budapest))
        assertEquals(Days.fromDate(2026, 7, 1), Days.epochDay(Days.noonMs(Days.fromDate(2026, 7, 1), budapest), budapest))
    }
}

class StepMathTest {
    private fun reading(value: Long, boot: Int = 7, elapsed: Long = 1_000_000) = CounterReading(value, boot, elapsed, 0)

    @Test
    fun firstReadingOnlySetsTheStart() {
        assertEquals(0, StepMath.stepsSince(null, 12_345, 7, 5_000))
    }

    @Test
    fun normalIncrease() {
        assertEquals(250, StepMath.stepsSince(reading(1_000), 1_250, 7, 2_000_000))
        assertEquals(0, StepMath.stepsSince(reading(1_000), 1_000, 7, 2_000_000))
    }

    @Test
    fun restartIsRecognised() {
        // Boot count changed: the counter started from 0, all of its value is new.
        assertEquals(300, StepMath.stepsSince(reading(5_000, boot = 7), 300, 8, 60_000))
        // ... even if the new value is already higher than the old one.
        assertEquals(6_000, StepMath.stepsSince(reading(5_000, boot = 7), 6_000, 8, 60_000))
        // No boot count on this phone: the uptime went back.
        assertEquals(6_000, StepMath.stepsSince(reading(5_000, boot = -1, elapsed = 9_000_000), 6_000, -1, 60_000))
        // No boot count and the uptime is longer: the counter went back.
        assertEquals(40, StepMath.stepsSince(reading(5_000, boot = -1, elapsed = 1_000), 40, -1, 9_000_000))
    }

    @Test
    fun implausibleJumpIsIgnored() {
        assertEquals(0, StepMath.stepsSince(reading(1_000), 1_000 + StepMath.MAX_STEPS_PER_READING + 1, 7, 2_000_000))
        assertEquals(0, StepMath.stepsSince(reading(1_000), -5, 7, 2_000_000))
    }

    @Test
    fun eventTimes() {
        val now = 1_800_000_000_000L
        val nowNanos = 500_000_000_000_000L // about 5.8 days since the phone was switched on
        // An event 4 minutes old (batched).
        assertEquals(now - 240_000, StepMath.eventWallMs(nowNanos - 240_000_000_000, now, nowNanos, null))
        // Never before the previous reading, never in the future.
        assertEquals(now - 60_000, StepMath.eventWallMs(nowNanos - 240_000_000_000, now, nowNanos, now - 60_000))
        assertEquals(now, StepMath.eventWallMs(nowNanos + 5_000_000_000, now, nowNanos, null))
        // A time stamp on another clock (days off) is replaced by now.
        assertEquals(now, StepMath.eventWallMs(1_000, now, nowNanos, null))
        // The clock was set back after the previous reading.
        assertEquals(now, StepMath.eventWallMs(nowNanos, now, nowNanos, now + 3_600_000))
    }

    @Test
    fun conversionCarriesTheRest() {
        val a = StepMath.convert(0, 2_500, 1000)
        assertEquals(StepMath.Conversion(2, 500), a)
        val b = StepMath.convert(a.remainder, 600, 1000)
        assertEquals(StepMath.Conversion(1, 100), b)
        assertEquals(900, StepMath.stepsToNextPoint(b.remainder, 1000))
        assertEquals(1000, StepMath.stepsToNextPoint(0, 1000))
        assertEquals(StepMath.Conversion(0, 999), StepMath.convert(0, 999, 1000))
    }

    @Test
    fun settingsAreClampedAndRoundTrip() {
        val s = Settings(dailyGoal = 4500, stepsPerPoint = 800, notifyGoal = false, darkTheme = true)
        assertEquals(s, Settings.fromMap(s.toMap()))
        assertEquals(Settings(), Settings.fromMap(emptyMap()))
        val wild = Settings.fromMap(mapOf("dailyGoal" to "5", "stepsPerPoint" to "999999", "levelsPerPoint" to "x"))
        assertEquals(Settings.GOAL_RANGE.first, wild.dailyGoal)
        assertEquals(Settings.STEPS_PER_POINT_RANGE.last, wild.stepsPerPoint)
        assertEquals(10, wild.levelsPerPoint)
        // The user's rules are the defaults.
        assertEquals(1000, Settings().stepsPerPoint)
        assertEquals(10, Settings().levelsPerPoint)
        assertEquals(2, Settings().goalBonus)
    }
}

class StepDetectorTest {
    /** Feeds [seconds] of a walking-like signal at [hz] samples a second; returns the counted steps. */
    private fun walk(
        detector: StepDetector,
        seconds: Double,
        stepsPerSecond: Double,
        amplitude: Double,
        noise: Double,
        hz: Double = 25.0,
        seed: Long = 1,
        startNanos: Long = 0,
    ): Int {
        val r = Random(seed)
        var counted = 0
        val n = (seconds * hz).toInt()
        for (i in 0 until n) {
            val t = i / hz
            // Heel strike: a sharper peak once per step, like the real signal.
            val phase = 2 * PI * stepsPerSecond * t
            val wave = amplitude * (sin(phase) + 0.35 * sin(2 * phase))
            val z = 9.81 + wave + r.nextGaussian() * noise
            val x = r.nextGaussian() * noise
            val y = r.nextGaussian() * noise
            counted += detector.add(startNanos + (t * 1e9).toLong(), x.toFloat(), y.toFloat(), z.toFloat())
        }
        return counted
    }

    @Test
    fun normalWalk() {
        val steps = walk(StepDetector(), 60.0, 1.8, 2.5, 0.25)
        assertTrue("counted $steps of 108", abs(steps - 108) <= 6)
    }

    @Test
    fun slowGentleWalk() {
        // An elderly person's slow walk: one step a second, weak movement.
        val steps = walk(StepDetector(), 60.0, 1.0, 1.1, 0.15)
        assertTrue("counted $steps of 60", abs(steps - 60) <= 5)
    }

    @Test
    fun fastWalkAt50Hz() {
        val steps = walk(StepDetector(), 30.0, 2.4, 3.0, 0.3, hz = 50.0)
        assertTrue("counted $steps of 72", abs(steps - 72) <= 5)
    }

    @Test
    fun restingPhoneGivesNoSteps() {
        assertEquals(0, walk(StepDetector(), 120.0, 1.5, 0.0, 0.2))
    }

    @Test
    fun aFewBumpsGiveNoSteps() {
        val d = StepDetector()
        var counted = 0
        // Five separate bumps (phone picked up, put down) with long pauses between them.
        for (bump in 0 until 5) {
            for (i in 0 until 100) {
                val t = bump * 5.0 + i / 25.0
                val z = if (i in 10..14) 9.81 + 6.0 else 9.81
                counted += d.add((t * 1e9).toLong(), 0f, 0f, z.toFloat())
            }
        }
        assertEquals(0, counted)
    }

    @Test
    fun shortBurstsUnderTheConfirmationGiveNothing() {
        val d = StepDetector()
        // Five steps, a pause, five steps: never eight in a row.
        var counted = walk(d, 2.8, 1.8, 2.5, 0.1, seed = 3)
        counted += walk(d, 4.0, 1.8, 0.0, 0.1, seed = 4, startNanos = 2_800_000_000)
        counted += walk(d, 2.8, 1.8, 2.5, 0.1, seed = 5, startNanos = 6_800_000_000)
        assertEquals(0, counted)
    }

    @Test
    fun gentleWalkAfterStrongMovementStillCounts() {
        val d = StepDetector()
        walk(d, 20.0, 2.0, 6.0, 0.2)
        val gentle = walk(d, 60.0, 1.0, 1.1, 0.15, startNanos = 25_000_000_000)
        assertTrue("counted $gentle of 60", abs(gentle - 60) <= 6)
    }
}

class StatsTest {
    private fun day(d: Long, steps: Int, goal: Int = 3000) = DayRecord(d, steps, goal, steps >= goal)

    @Test
    fun streaks() {
        val today = 20_000L
        val days = listOf(day(today - 5, 3500), day(today - 3, 3100), day(today - 2, 4000), day(today - 1, 3000), day(today, 1200))
        // Today not reached yet: the streak up to yesterday counts.
        assertEquals(3, Stats.currentStreak(days, today))
        assertEquals(4, Stats.currentStreak(days + day(today, 3000), today))
        assertEquals(0, Stats.currentStreak(days, today + 2))
        assertEquals(3, Stats.bestStreak(days))
        assertEquals(0, Stats.bestStreak(emptyList()))
    }

    @Test
    fun achievementsAreDatedWhenFirstReached() {
        val start = 20_000L
        val days = (0 until 8).map { day(start + it, if (it == 2) 1000 else 5200) }
        val a = Stats.achievements(days).associateBy { it.kind }
        assertEquals(start, a.getValue(AchievementKind.FIRST_GOAL).reachedDay)
        assertEquals(start, a.getValue(AchievementKind.DAY_5000).reachedDay)
        assertNull(a.getValue(AchievementKind.DAY_10000).reachedDay)
        // Goals on days 0,1 then 3..7: the 3-day streak is complete on day 5.
        assertEquals(start + 5, a.getValue(AchievementKind.STREAK_3).reachedDay)
        assertNull(a.getValue(AchievementKind.STREAK_7).reachedDay)
        assertEquals(5L, a.getValue(AchievementKind.STREAK_7).progress)
        // 7 × 5200 + 1000 = 37 400 steps: 10 000 reached on day 1 (10 400), 50 000 not yet.
        assertEquals(start + 1, a.getValue(AchievementKind.TOTAL_10K).reachedDay)
        assertFalse(a.getValue(AchievementKind.TOTAL_50K).reached)
        assertEquals(37_400L, a.getValue(AchievementKind.TOTAL_50K).progress)
        assertEquals(7L, a.getValue(AchievementKind.GOALS_10).progress)
    }

    @Test
    fun lastDaysFillsGapsAndSummarises() {
        val today = 20_000L
        val days = Stats.lastDays(listOf(day(today - 2, 4000), day(today, 2000)), today, 7, 3000)
        assertEquals(7, days.size)
        assertEquals(today - 6, days.first().day)
        assertEquals(listOf(0, 0, 0, 0, 4000, 0, 2000), days.map { it.steps })
        val s = Stats.summary(days)
        assertEquals(6000L, s.total)
        assertEquals(857, s.average)
        assertEquals(today - 2, s.best?.day)
        assertEquals(1, s.goalDays)
        assertEquals(1800L, Stats.distanceMetres(3000, 60))
    }
}

class ProgressColorsTest {
    private fun r(c: Int) = c shr 16 and 0xFF
    private fun g(c: Int) = c shr 8 and 0xFF

    @Test
    fun alwaysReadableOnBothBackgrounds() {
        for (i in 0..100) {
            val f = i / 100f
            val light = ProgressColors.forFraction(f, night = false)
            val dark = ProgressColors.forFraction(f, night = true)
            assertTrue("light $f", ProgressColors.contrast(light, ProgressColors.LIGHT_BACKGROUND) >= ProgressColors.MIN_CONTRAST)
            assertTrue("dark $f", ProgressColors.contrast(dark, ProgressColors.DARK_BACKGROUND) >= ProgressColors.MIN_CONTRAST)
        }
    }

    @Test
    fun goesFromRedToGreen() {
        for (night in listOf(false, true)) {
            val none = ProgressColors.forFraction(0f, night)
            val half = ProgressColors.forFraction(0.5f, night)
            val done = ProgressColors.forFraction(1f, night)
            assertTrue("red at 0 ($night)", r(none) > g(none) + 60)
            assertTrue("yellowish at 1/2 ($night)", abs(r(half) - g(half)) < 40)
            assertTrue("green at 1 ($night)", g(done) > r(done) + 60)
            // Over the goal and invalid input stay in range.
            assertEquals(done, ProgressColors.forFraction(1.7f, night))
            assertEquals(none, ProgressColors.forFraction(Float.NaN, night))
        }
    }

    @Test
    fun hsvAndContrastBasics() {
        assertEquals(0xFFFF0000.toInt(), ProgressColors.hsv(0f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), ProgressColors.hsv(120f, 1f, 1f))
        assertEquals(0xFFFFFFFF.toInt(), ProgressColors.hsv(77f, 0f, 1f))
        assertEquals(21.0, ProgressColors.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }
}
