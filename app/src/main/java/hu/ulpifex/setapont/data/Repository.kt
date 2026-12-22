package hu.ulpifex.setapont.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import hu.ulpifex.setapont.core.CounterReading
import hu.ulpifex.setapont.core.DayRecord
import hu.ulpifex.setapont.core.Days
import hu.ulpifex.setapont.core.StepMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Everything the app stores, in one SQLite database on the phone:
 * - `days`: steps per calendar day, the goal of that day and whether it was reached;
 * - `ledger`: the points book (earned for steps, goal bonus, gift, spent in a game); the balance is its sum;
 * - `kv`: settings and the last step-counter reading.
 *
 * Every change runs in one exclusive transaction under one lock, so a step update, a goal bonus and a purchase
 * from a game can never interleave. Purchases carry the game's request id in a UNIQUE column: the same purchase
 * sent twice is booked once (see [spendLevels]).
 */
class Repository(context: Context, dbName: String = DB_NAME) {
    companion object {
        const val DB_NAME = "setapont.db"
    }

    enum class Kind { STEPS, GOAL_BONUS, GIFT, SPEND_LEVELS }

    data class LedgerEntry(
        val id: Long,
        val timeMs: Long,
        val day: Long,
        val kind: Kind,
        val amount: Int,
        val game: String?,
        val firstLevel: Int?,
        val levels: Int?,
    )

    /**
     * What a step update did; [goalReachedDay] is set when this update reached that day's goal. For a counter
     * reading: [deducted] steps were held back (vehicle filter), [firstReading] if it only set the starting point.
     */
    data class StepResult(
        val steps: Long,
        val points: Int,
        val goalReachedDay: Long?,
        val deducted: Long = 0,
        val firstReading: Boolean = false,
    )

    enum class SpendStatus { OK, ALREADY_DONE, NOT_ENOUGH_POINTS, NOT_FOUND }

    data class SpendOutcome(val status: SpendStatus, val balance: Int, val firstLevel: Int, val levels: Int)

    private val helper = Helper(context.applicationContext, dbName)
    private val lock = Any()
    private val _changes = MutableStateFlow(0L)

    /** Increases after every change; the screens and the notification reload when it does. */
    val changes: StateFlow<Long> = _changes

    // ---- settings ----

    fun settings(): Settings = synchronized(lock) { Settings.fromMap(readKv(helper.readableDatabase)) }

    /** Saves changed settings. A new daily goal also applies to today, and may reach it at once. */
    fun updateSettings(nowMs: Long, change: (Settings) -> Settings): StepResult = write { db ->
        val old = Settings.fromMap(readKv(db))
        val new = change(old)
        for ((k, v) in new.toMap()) putKv(db, k, v)
        if (new.dailyGoal != old.dailyGoal) {
            val today = Days.epochDay(nowMs)
            ensureDay(db, today, new.dailyGoal)
            db.execSQL("UPDATE days SET goal = ? WHERE day = ?", arrayOf<Any>(new.dailyGoal, today))
            StepResult(0, 0, checkGoal(db, today, new, nowMs))
        } else {
            StepResult(0, 0, null)
        }
    }

    // ---- steps ----

    fun counterReading(): CounterReading? = synchronized(lock) { readCounter(helper.readableDatabase) }

    /**
     * Books a new hardware step-counter value: the steps since the previous reading, less at most [deduct] steps
     * held back by the vehicle filter, go to the day of [eventWallMs]. The first reading ever only sets the starting
     * point.
     */
    fun applyCounter(value: Long, bootCount: Int, elapsedMs: Long, eventWallMs: Long, nowMs: Long, deduct: Long = 0): StepResult =
        write { db ->
            val previous = readCounter(db)
            val steps = StepMath.stepsSince(previous, value, bootCount, elapsedMs)
            putKv(db, "counter.value", value.toString())
            putKv(db, "counter.boot", bootCount.toString())
            putKv(db, "counter.elapsed", elapsedMs.toString())
            putKv(db, "counter.wall", eventWallMs.toString())
            val deducted = deduct.coerceIn(0, steps)
            val booked = steps - deducted
            val result = if (booked > 0) addStepsTx(db, Days.epochDay(eventWallMs), booked, nowMs) else StepResult(0, 0, null)
            result.copy(deducted = deducted, firstReading = previous == null)
        }

    /** Adds steps counted another way (accelerometer, or the debug simulation) to the day of [wallMs]. */
    fun addSteps(steps: Long, wallMs: Long, nowMs: Long): StepResult =
        if (steps <= 0) StepResult(0, 0, null) else write { db -> addStepsTx(db, Days.epochDay(wallMs), steps, nowMs) }

    fun day(day: Long): DayRecord? = synchronized(lock) {
        helper.readableDatabase.rawQuery("SELECT day, steps, goal, reached FROM days WHERE day = ?", arrayOf(day.toString()))
            .use { c -> if (c.moveToFirst()) DayRecord(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3) != 0) else null }
    }

    fun allDays(): List<DayRecord> = synchronized(lock) {
        helper.readableDatabase.rawQuery("SELECT day, steps, goal, reached FROM days ORDER BY day", null).use { c ->
            buildList { while (c.moveToNext()) add(DayRecord(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3) != 0)) }
        }
    }

    /** Steps already counted towards the next point. */
    fun carriedSteps(): Long = synchronized(lock) { readKv(helper.readableDatabase)["carry"]?.toLongOrNull() ?: 0L }

    // ---- points ----

    fun balance(): Int = synchronized(lock) { balance(helper.readableDatabase) }

    /**
     * A game spends one point for [Settings.levelsPerPoint] new levels from [firstLevel]. Atomic and idempotent:
     * the same [requestId] from the same [game] is booked only once; a repeated call answers ALREADY_DONE with the
     * levels of the first booking and takes nothing more.
     */
    fun spendLevels(game: String, requestId: String, firstLevel: Int, nowMs: Long): SpendOutcome = write { db ->
        val ref = spendRef(game, requestId)
        val existing = findSpend(db, ref)
        if (existing != null) return@write existing.copy(balance = balance(db))
        val balance = balance(db)
        if (balance < 1) return@write SpendOutcome(SpendStatus.NOT_ENOUGH_POINTS, balance, firstLevel, 0)
        val levels = Settings.fromMap(readKv(db)).levelsPerPoint
        db.insertOrThrow("ledger", null, ContentValues().apply {
            put("time", nowMs)
            put("day", Days.epochDay(nowMs))
            put("kind", Kind.SPEND_LEVELS.name)
            put("amount", -1)
            put("game", game)
            put("first_level", firstLevel)
            put("levels", levels)
            put("ref", ref)
        })
        SpendOutcome(SpendStatus.OK, balance - 1, firstLevel, levels)
    }

    /** Whether a purchase with this [requestId] was booked (ALREADY_DONE) or not (NOT_FOUND). Changes nothing. */
    fun lookupSpend(game: String, requestId: String): SpendOutcome = synchronized(lock) {
        val db = helper.readableDatabase
        findSpend(db, spendRef(game, requestId))?.copy(balance = balance(db))
            ?: SpendOutcome(SpendStatus.NOT_FOUND, balance(db), 0, 0)
    }

    /** A gift of points, given by hand in the settings (for example when walking is not possible for a while). */
    fun gift(points: Int, nowMs: Long) {
        if (points <= 0) return
        write { db ->
            db.insertOrThrow("ledger", null, ContentValues().apply {
                put("time", nowMs)
                put("day", Days.epochDay(nowMs))
                put("kind", Kind.GIFT.name)
                put("amount", points)
            })
        }
    }

    fun history(limit: Int = 300): List<LedgerEntry> = synchronized(lock) {
        helper.readableDatabase.rawQuery(
            "SELECT id, time, day, kind, amount, game, first_level, levels FROM ledger " +
                "WHERE amount != 0 ORDER BY time DESC, id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val kind = runCatching { Kind.valueOf(c.getString(3)) }.getOrNull() ?: continue
                    add(
                        LedgerEntry(
                            c.getLong(0), c.getLong(1), c.getLong(2), kind, c.getInt(4),
                            if (c.isNull(5)) null else c.getString(5),
                            if (c.isNull(6)) null else c.getInt(6),
                            if (c.isNull(7)) null else c.getInt(7),
                        )
                    )
                }
            }
        }
    }

    // ---- internals ----

    private fun <T> write(block: (SQLiteDatabase) -> T): T {
        val result = synchronized(lock) {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                val r = block(db)
                db.setTransactionSuccessful()
                r
            } finally {
                db.endTransaction()
            }
        }
        _changes.update { it + 1 }
        return result
    }

    private fun addStepsTx(db: SQLiteDatabase, day: Long, steps: Long, nowMs: Long): StepResult {
        val settings = Settings.fromMap(readKv(db))
        ensureDay(db, day, settings.dailyGoal)
        db.execSQL("UPDATE days SET steps = MIN(steps + ?, 2000000000) WHERE day = ?", arrayOf<Any>(steps, day))
        val carry = readKv(db)["carry"]?.toLongOrNull() ?: 0L
        val conversion = StepMath.convert(carry, steps, settings.stepsPerPoint)
        putKv(db, "carry", conversion.remainder.toString())
        if (conversion.points > 0) {
            val ref = "steps:$day"
            db.execSQL(
                "INSERT OR IGNORE INTO ledger (time, day, kind, amount, ref) VALUES (?, ?, ?, 0, ?)",
                arrayOf<Any>(nowMs, day, Kind.STEPS.name, ref),
            )
            db.execSQL("UPDATE ledger SET amount = amount + ?, time = ? WHERE ref = ?", arrayOf<Any>(conversion.points, nowMs, ref))
        }
        return StepResult(steps, conversion.points, checkGoal(db, day, settings, nowMs))
    }

    /** Marks the goal of [day] reached when its steps got there, and books the bonus once. */
    private fun checkGoal(db: SQLiteDatabase, day: Long, settings: Settings, nowMs: Long): Long? {
        val reachedNow = db.rawQuery("SELECT steps, goal, reached FROM days WHERE day = ?", arrayOf(day.toString())).use { c ->
            c.moveToFirst() && c.getInt(2) == 0 && c.getInt(0) >= c.getInt(1)
        }
        if (!reachedNow) return null
        db.execSQL("UPDATE days SET reached = 1 WHERE day = ?", arrayOf<Any>(day))
        if (settings.goalBonus > 0) {
            db.execSQL(
                "INSERT OR IGNORE INTO ledger (time, day, kind, amount, ref) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any>(nowMs, day, Kind.GOAL_BONUS.name, settings.goalBonus, "goal:$day"),
            )
        }
        return day
    }

    private fun ensureDay(db: SQLiteDatabase, day: Long, goal: Int) {
        db.execSQL("INSERT OR IGNORE INTO days (day, steps, goal, reached) VALUES (?, 0, ?, 0)", arrayOf<Any>(day, goal))
    }

    private fun balance(db: SQLiteDatabase): Int =
        db.rawQuery("SELECT COALESCE(SUM(amount), 0) FROM ledger", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    private fun spendRef(game: String, requestId: String) = "spend:$game:$requestId"

    private fun findSpend(db: SQLiteDatabase, ref: String): SpendOutcome? =
        db.rawQuery("SELECT first_level, levels FROM ledger WHERE ref = ?", arrayOf(ref)).use { c ->
            if (c.moveToFirst()) SpendOutcome(SpendStatus.ALREADY_DONE, 0, c.getInt(0), c.getInt(1)) else null
        }

    private fun readCounter(db: SQLiteDatabase): CounterReading? {
        val kv = readKv(db)
        val value = kv["counter.value"]?.toLongOrNull() ?: return null
        return CounterReading(
            value,
            kv["counter.boot"]?.toIntOrNull() ?: -1,
            kv["counter.elapsed"]?.toLongOrNull() ?: 0L,
            kv["counter.wall"]?.toLongOrNull() ?: 0L,
        )
    }

    private fun readKv(db: SQLiteDatabase): Map<String, String> =
        db.rawQuery("SELECT k, v FROM kv", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }

    private fun putKv(db: SQLiteDatabase, k: String, v: String) {
        db.execSQL("INSERT OR REPLACE INTO kv (k, v) VALUES (?, ?)", arrayOf<Any>(k, v))
    }

    private class Helper(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) {
        init {
            setWriteAheadLoggingEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE days (day INTEGER PRIMARY KEY, steps INTEGER NOT NULL, goal INTEGER NOT NULL, reached INTEGER NOT NULL)")
            db.execSQL(
                "CREATE TABLE ledger (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, day INTEGER NOT NULL, " +
                    "kind TEXT NOT NULL, amount INTEGER NOT NULL, game TEXT, first_level INTEGER, levels INTEGER, ref TEXT UNIQUE)"
            )
            db.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
