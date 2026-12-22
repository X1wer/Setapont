package hu.ulpifex.setapont.core

/** One calendar day: its steps, the daily goal that applied that day, and whether the goal was reached. */
data class DayRecord(val day: Long, val steps: Int, val goal: Int, val reached: Boolean)

/** Kinds of achievements ("elért célok"); [target] is the number the achievement needs. */
enum class AchievementKind(val target: Int) {
    FIRST_GOAL(1),
    GOALS_10(10),
    GOALS_50(50),
    GOALS_100(100),
    STREAK_3(3),
    STREAK_7(7),
    STREAK_14(14),
    STREAK_30(30),
    DAY_5000(5_000),
    DAY_10000(10_000),
    TOTAL_10K(10_000),
    TOTAL_50K(50_000),
    TOTAL_100K(100_000),
    TOTAL_250K(250_000),
    TOTAL_500K(500_000),
    TOTAL_1M(1_000_000),
}

/** An achievement with the day it was reached (null: not yet) and the progress towards it. */
data class Achievement(val kind: AchievementKind, val reachedDay: Long?, val progress: Long) {
    val reached get() = reachedDay != null
}

data class Summary(val total: Long, val average: Int, val best: DayRecord?, val goalDays: Int)

object Stats {
    /**
     * The current streak: the days in a row on which the goal was reached, ending today. If today's goal is not
     * reached yet, the streak ending yesterday still counts (the day is not over).
     */
    fun currentStreak(days: Collection<DayRecord>, today: Long): Int {
        val reached = days.filter { it.reached }.map { it.day }.toHashSet()
        var day = if (today in reached) today else today - 1
        var n = 0
        while (day in reached) {
            n++
            day--
        }
        return n
    }

    /** The longest streak so far. */
    fun bestStreak(days: Collection<DayRecord>): Int {
        var best = 0
        var run = 0
        var previous = Long.MIN_VALUE
        for (d in days.filter { it.reached }.map { it.day }.distinct().sorted()) {
            run = if (previous != Long.MIN_VALUE && d == previous + 1) run + 1 else 1
            previous = d
            best = maxOf(best, run)
        }
        return best
    }

    /** All achievements, in [AchievementKind] order, with the day each was first reached. */
    fun achievements(days: Collection<DayRecord>): List<Achievement> {
        val sorted = days.sortedBy { it.day }
        val reachedOn = HashMap<AchievementKind, Long>()
        var goals = 0L
        var total = 0L
        var bestDay = 0L
        var run = 0L
        var bestRun = 0L
        var previousGoalDay = Long.MIN_VALUE
        fun mark(kind: AchievementKind, value: Long, day: Long) {
            if (value >= kind.target && kind !in reachedOn) reachedOn[kind] = day
        }
        for (d in sorted) {
            total += d.steps
            bestDay = maxOf(bestDay, d.steps.toLong())
            if (d.reached) {
                goals++
                run = if (previousGoalDay != Long.MIN_VALUE && d.day == previousGoalDay + 1) run + 1 else 1
                previousGoalDay = d.day
                bestRun = maxOf(bestRun, run)
            }
            for (kind in AchievementKind.entries) mark(kind, measure(kind, goals, bestRun, bestDay, total), d.day)
        }
        return AchievementKind.entries.map { kind ->
            val progress = measure(kind, goals, bestRun, bestDay, total)
            Achievement(kind, reachedOn[kind], minOf(progress, kind.target.toLong()))
        }
    }

    private fun measure(kind: AchievementKind, goals: Long, bestRun: Long, bestDay: Long, total: Long): Long =
        when (kind) {
            AchievementKind.FIRST_GOAL, AchievementKind.GOALS_10, AchievementKind.GOALS_50,
            AchievementKind.GOALS_100 -> goals
            AchievementKind.STREAK_3, AchievementKind.STREAK_7, AchievementKind.STREAK_14,
            AchievementKind.STREAK_30 -> bestRun
            AchievementKind.DAY_5000, AchievementKind.DAY_10000 -> bestDay
            AchievementKind.TOTAL_10K, AchievementKind.TOTAL_50K, AchievementKind.TOTAL_100K,
            AchievementKind.TOTAL_250K, AchievementKind.TOTAL_500K, AchievementKind.TOTAL_1M -> total
        }

    /** The last [count] days up to [today], with 0 steps for the days without a record. */
    fun lastDays(days: Collection<DayRecord>, today: Long, count: Int, goal: Int): List<DayRecord> {
        val byDay = days.associateBy { it.day }
        return (today - count + 1..today).map { byDay[it] ?: DayRecord(it, 0, goal, false) }
    }

    fun summary(days: List<DayRecord>): Summary {
        val total = days.sumOf { it.steps.toLong() }
        val average = if (days.isEmpty()) 0 else (total / days.size).toInt()
        val best = days.filter { it.steps > 0 }.maxByOrNull { it.steps }
        return Summary(total, average, best, days.count { it.reached })
    }

    /** Walking distance in metres for [steps] steps of [stepLengthCm] centimetres. */
    fun distanceMetres(steps: Long, stepLengthCm: Int): Long = steps * stepLengthCm / 100
}
