package hu.ulpifex.setapont.data

/** All settings, stored in the database's `kv` table next to the points, so rules and points change together. */
data class Settings(
    /** Steps for one point (the user's rule: 1000). */
    val stepsPerPoint: Int = 1000,
    /** New game levels one point opens (the user's rule: 10). */
    val levelsPerPoint: Int = 10,
    /** Daily step goal. */
    val dailyGoal: Int = 3000,
    /** Extra points when the daily goal is reached (the user's rule: 2). */
    val goalBonus: Int = 2,
    val notifyGoal: Boolean = true,
    /** 0 = normal, 1 = larger, 2 = largest text. */
    val textSize: Int = 1,
    val darkTheme: Boolean = false,
    val stepLengthCm: Int = 60,
    /** Count steps with the accelerometer when the phone has no step counter (uses more battery). */
    val accelerometerFallback: Boolean = true,
    /** Count only steps with a regular walking rhythm, so that a bus or a car does not add steps. */
    val vehicleFilter: Boolean = true,
    /** The first-start explanation was shown. */
    val onboarded: Boolean = false,
) {
    companion object {
        val GOAL_RANGE = 500..30_000
        val STEPS_PER_POINT_RANGE = 100..10_000
        val LEVELS_PER_POINT_RANGE = 1..50
        val GOAL_BONUS_RANGE = 0..10
        val STEP_LENGTH_RANGE = 30..100

        fun fromMap(m: Map<String, String>): Settings {
            val d = Settings()
            fun int(k: String, def: Int, range: IntRange) = m[k]?.toIntOrNull()?.coerceIn(range) ?: def
            fun bool(k: String, def: Boolean) = m[k]?.toBooleanStrictOrNull() ?: def
            return Settings(
                stepsPerPoint = int("stepsPerPoint", d.stepsPerPoint, STEPS_PER_POINT_RANGE),
                levelsPerPoint = int("levelsPerPoint", d.levelsPerPoint, LEVELS_PER_POINT_RANGE),
                dailyGoal = int("dailyGoal", d.dailyGoal, GOAL_RANGE),
                goalBonus = int("goalBonus", d.goalBonus, GOAL_BONUS_RANGE),
                notifyGoal = bool("notifyGoal", d.notifyGoal),
                textSize = int("textSize", d.textSize, 0..2),
                darkTheme = bool("darkTheme", d.darkTheme),
                stepLengthCm = int("stepLengthCm", d.stepLengthCm, STEP_LENGTH_RANGE),
                accelerometerFallback = bool("accelerometerFallback", d.accelerometerFallback),
                vehicleFilter = bool("vehicleFilter", d.vehicleFilter),
                onboarded = bool("onboarded", d.onboarded),
            )
        }
    }

    fun toMap(): Map<String, String> = mapOf(
        "stepsPerPoint" to stepsPerPoint.toString(),
        "levelsPerPoint" to levelsPerPoint.toString(),
        "dailyGoal" to dailyGoal.toString(),
        "goalBonus" to goalBonus.toString(),
        "notifyGoal" to notifyGoal.toString(),
        "textSize" to textSize.toString(),
        "darkTheme" to darkTheme.toString(),
        "stepLengthCm" to stepLengthCm.toString(),
        "accelerometerFallback" to accelerometerFallback.toString(),
        "vehicleFilter" to vehicleFilter.toString(),
        "onboarded" to onboarded.toString(),
    )
}
