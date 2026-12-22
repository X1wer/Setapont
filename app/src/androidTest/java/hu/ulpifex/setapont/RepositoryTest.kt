package hu.ulpifex.setapont

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import hu.ulpifex.setapont.core.Days
import hu.ulpifex.setapont.data.Repository
import hu.ulpifex.setapont.data.Repository.Kind
import hu.ulpifex.setapont.data.Repository.SpendStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The database on a real Android (own test database, the app's data is not touched). */
@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "repository-test.db"
    private lateinit var repo: Repository
    private val noon = Days.noonMs(Days.fromDate(2026, 12, 22))
    private val today = Days.fromDate(2026, 12, 22)

    @Before
    fun setUp() {
        context.deleteDatabase(name)
        repo = Repository(context, name)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(name)
    }

    @Test
    fun stepsBecomePointsAndTheGoalPaysOnce() {
        var r = repo.addSteps(2_500, noon, noon)
        assertEquals(2, r.points)
        assertNull(r.goalReachedDay)
        assertEquals(500, repo.carriedSteps())
        r = repo.addSteps(700, noon + 60_000, noon + 60_000) // 3 200: goal 3 000 reached
        assertEquals(1, r.points)
        assertEquals(today, r.goalReachedDay)
        assertEquals(3 + 2, repo.balance())
        r = repo.addSteps(5_000, noon + 120_000, noon + 120_000)
        assertNull(r.goalReachedDay) // the bonus is only once a day
        assertEquals(3_200 + 5_000, repo.day(today)!!.steps)
        assertEquals(8 + 2, repo.balance())
        // One history row for the day's steps, one for the bonus.
        val h = repo.history()
        assertEquals(listOf(Kind.STEPS, Kind.GOAL_BONUS), h.map { it.kind })
        assertEquals(8, h[0].amount)
    }

    @Test
    fun counterReadingsAcrossARestart() {
        val boot = 5
        // The first reading only sets the start: the 40 000 steps before the app are not counted.
        repo.applyCounter(40_000, boot, 3_600_000, noon, noon)
        assertEquals(0, repo.day(today)?.steps ?: 0)
        repo.applyCounter(41_200, boot, 3_700_000, noon + 100_000, noon + 100_000)
        assertEquals(1_200, repo.day(today)!!.steps)
        // Restart: boot count + 1, the counter starts from 0.
        repo.applyCounter(300, boot + 1, 60_000, noon + 200_000, noon + 200_000)
        assertEquals(1_500, repo.day(today)!!.steps)
        // Steps that belong to yesterday (a late batch) go to yesterday.
        repo.applyCounter(500, boot + 1, 70_000, noon - Days.MS_PER_DAY, noon + 300_000)
        assertEquals(200, repo.day(today - 1)!!.steps)
        assertEquals(1, repo.balance())
    }

    @Test
    fun spendingIsAtomicAndIdempotent() {
        repo.gift(2, noon)
        val a = repo.spendLevels("hu.ulpifex.mahjong", "request-0001", 41, noon)
        assertEquals(SpendStatus.OK, a.status)
        assertEquals(1, a.balance)
        assertEquals(10, a.levels)
        assertEquals(SpendStatus.ALREADY_DONE, repo.spendLevels("hu.ulpifex.mahjong", "request-0001", 41, noon).status)
        // Another game may use the same id: it is a different purchase.
        assertEquals(SpendStatus.OK, repo.spendLevels("hu.ulpifex.nagyanyacsavar", "request-0001", 7, noon).status)
        assertEquals(SpendStatus.NOT_ENOUGH_POINTS, repo.spendLevels("hu.ulpifex.mahjong", "request-0002", 51, noon).status)
        assertEquals(0, repo.balance())
        assertEquals(SpendStatus.ALREADY_DONE, repo.lookupSpend("hu.ulpifex.nagyanyacsavar", "request-0001").status)
        assertEquals(SpendStatus.NOT_FOUND, repo.lookupSpend("hu.ulpifex.mahjong", "request-0002").status)
    }

    @Test
    fun parallelSpendsNeverGoNegative() {
        repo.gift(7, noon)
        val threads = (1..30).map { i -> Thread { repo.spendLevels("hu.ulpifex.mahjong", "parallel-%04d".format(i), i, noon) } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(0, repo.balance())
        assertEquals(7, repo.history().count { it.kind == Kind.SPEND_LEVELS })
    }

    @Test
    fun newGoalAppliesToToday() {
        repo.addSteps(2_600, System.currentTimeMillis(), System.currentTimeMillis())
        val r = repo.updateSettings(System.currentTimeMillis()) { it.copy(dailyGoal = 2_500) }
        assertEquals(Days.epochDay(System.currentTimeMillis()), r.goalReachedDay)
        assertEquals(2 + 2, repo.balance())
        assertEquals(2_500, repo.settings().dailyGoal)
    }
}
