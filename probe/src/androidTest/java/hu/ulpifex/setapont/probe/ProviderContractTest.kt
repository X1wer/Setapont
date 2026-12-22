package hu.ulpifex.setapont.probe

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import hu.ulpifex.setapont.client.SetapontClient
import hu.ulpifex.setapont.client.SetapontClient.Result
import hu.ulpifex.setapont.client.SetapontLevelGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The points interface from another app, as a game sees it: needs the DEBUG build of Sétappont installed (it trusts
 * this probe app and has the adb step simulation). Run:
 *
 *     adb shell am instrument -w hu.ulpifex.setapont.probe.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class ProviderContractTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = SetapontClient(context)

    private fun shell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return FileInputStream(pfd.fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }.also { pfd.close() }
    }

    private fun gift(points: Int) {
        val out = shell("am broadcast -a hu.ulpifex.setapont.debug.GIFT -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei points $points")
        assertTrue(out, out.contains("balance="))
    }

    private fun addSteps(steps: Int) {
        val out = shell("am broadcast -a hu.ulpifex.setapont.debug.ADD_STEPS -n hu.ulpifex.setapont/.debug.DebugStepsReceiver --ei steps $steps")
        assertTrue(out, out.contains("balance="))
    }

    private fun balance() = client.status()!!.balance

    private fun waitUntilSetapontAnswers(timeoutMs: Long = 30_000) {
        val end = System.currentTimeMillis() + timeoutMs
        while (client.status() == null && System.currentTimeMillis() < end) Thread.sleep(500)
    }

    private fun waitUntilSetapontStopped(timeoutMs: Long = 10_000) {
        val end = System.currentTimeMillis() + timeoutMs
        while (shell("pidof hu.ulpifex.setapont").isNotBlank() && System.currentTimeMillis() < end) Thread.sleep(200)
    }

    /** Spends everything, so a test starts from 0 points. */
    private fun drain() {
        repeat(10_000) {
            if (client.spendForLevels(UUID.randomUUID().toString(), 1).result != Result.OK) return
        }
    }

    @Before
    fun available() {
        assertTrue("Sétappont (debug build) must be installed", client.isAvailable())
    }

    @Test
    fun otherAppsGetNothing() {
        // The shell is not on the list: no balance, nothing booked.
        val out = shell("content call --uri content://hu.ulpifex.setapont.points --method status")
        assertTrue(out, out.contains("result=NOT_ALLOWED"))
        assertFalse(out, out.contains("balance"))
        val spend = shell("content call --uri content://hu.ulpifex.setapont.points --method spendLevels --extra requestId:s:shellshell1 --extra firstLevel:i:5")
        assertTrue(spend, spend.contains("result=NOT_ALLOWED"))
    }

    @Test
    fun statusTellsTheRules() {
        val s = client.status()
        assertNotNull(s)
        assertEquals(10, s!!.levelsPerPoint)
        assertEquals(1000, s.stepsPerPoint)
        assertTrue(s.stepsToNextPoint in 1..1000)
    }

    @Test
    fun simulatedStepsBecomePoints() {
        val before = client.status()!!
        addSteps(2000)
        val after = client.status()!!
        // 2000 steps = 2 points (+2 more if this also reached today's goal).
        assertTrue("${before.balance} -> ${after.balance}", after.balance - before.balance in 2..4)
        assertEquals(before.stepsToNextPoint, after.stepsToNextPoint)
    }

    @Test
    fun spendingIsBookedOnce() {
        drain()
        gift(3)
        assertEquals(3, balance())
        val id = UUID.randomUUID().toString()
        val first = client.spendForLevels(id, 41)
        assertEquals(Result.OK, first.result)
        assertEquals(2, first.balance)
        assertEquals(41, first.firstLevel)
        assertEquals(10, first.levels)
        assertEquals(50, first.lastLevel)
        // The same purchase again (e.g. after a crash): not taken twice, same levels.
        val again = client.spendForLevels(id, 41)
        assertEquals(Result.ALREADY_DONE, again.result)
        assertEquals(2, again.balance)
        assertEquals(41, again.firstLevel)
        assertEquals(10, again.levels)
        assertEquals(Result.ALREADY_DONE, client.lookup(id).result)
        assertEquals(Result.NOT_FOUND, client.lookup(UUID.randomUUID().toString()).result)
        assertEquals(2, balance())
    }

    @Test
    fun notEnoughPointsTakesNothing() {
        drain()
        assertEquals(0, balance())
        val r = client.spendForLevels(UUID.randomUUID().toString(), 11)
        assertEquals(Result.NOT_ENOUGH_POINTS, r.result)
        assertEquals(0, r.balance)
        assertEquals(0, r.levels)
    }

    @Test
    fun badRequests() {
        assertEquals(Result.BAD_REQUEST, client.spendForLevels("short", 5).result)
        assertEquals(Result.BAD_REQUEST, client.spendForLevels("bad id with spaces", 5).result)
        assertEquals(Result.BAD_REQUEST, client.spendForLevels(UUID.randomUUID().toString(), 0).result)
        assertEquals(Result.BAD_REQUEST, client.lookup("x").result)
    }

    @Test
    fun parallelPurchasesNeverOverspend() {
        drain()
        gift(5)
        val ok = AtomicInteger()
        val notEnough = AtomicInteger()
        val start = CountDownLatch(1)
        val threads = (1..20).map {
            Thread {
                start.await()
                when (client.spendForLevels(UUID.randomUUID().toString(), 100).result) {
                    Result.OK -> ok.incrementAndGet()
                    Result.NOT_ENOUGH_POINTS -> notEnough.incrementAndGet()
                    else -> Unit
                }
            }.apply { start() }
        }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(5, ok.get())
        assertEquals(15, notEnough.get())
        assertEquals(0, balance())

        // The same request id from many threads at once: booked exactly once.
        gift(1)
        val id = UUID.randomUUID().toString()
        val results = java.util.Collections.synchronizedList(mutableListOf<Result>())
        val go = CountDownLatch(1)
        val same = (1..10).map { Thread { go.await(); results.add(client.spendForLevels(id, 200).result) }.apply { start() } }
        go.countDown()
        same.forEach { it.join() }
        assertEquals(1, results.count { it == Result.OK })
        assertEquals(9, results.count { it == Result.ALREADY_DONE })
        assertEquals(0, balance())
    }

    @Test
    fun gameSurvivesWhenSetapontDiesDuringACall() {
        // Sétappont's process is running; stop it (SIGSTOP), so the next call waits inside it.
        assertNotNull(client.status())
        val pid = shell("pidof hu.ulpifex.setapont").trim()
        assertTrue("pid: '$pid'", pid.matches(Regex("\\d+")))
        shell("run-as hu.ulpifex.setapont kill -s STOP $pid")
        val id = UUID.randomUUID().toString()
        val result = AtomicReference<Result>()
        val caller = Thread { result.set(client.spendForLevels(id, 300).result) }.apply { start() }
        Thread.sleep(1_500)
        assertTrue("the call should be waiting for the stopped process", caller.isAlive)
        // Sétappont dies in the middle of the call. With a stable provider connection Android would now kill this
        // process too ("depends on provider … in dying proc"); with the client's unstable one it survives.
        shell("run-as hu.ulpifex.setapont kill -s KILL $pid")
        caller.join(10_000)
        assertFalse(caller.isAlive)
        assertEquals(Result.UNAVAILABLE, result.get())
        // Sétappont starts again on the next call, and the interrupted purchase was never booked.
        assertEquals(Result.NOT_FOUND, client.lookup(id).result)
        assertNotNull(client.status())
    }

    @Test
    fun bookedPurchaseIsKeptWhileSetapontIsMissing() {
        val prefs = context.getSharedPreferences("test_gate3", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val gate = SetapontLevelGate(context, client, prefsName = "test_gate3")
        gate.adoptOpenLevelsOnce(70)
        drain()
        gift(1)
        // Sétappont booked the purchase, then the game died before opening the levels.
        val booked = UUID.randomUUID().toString()
        assertEquals(Result.OK, client.spendForLevels(booked, 71).result)
        prefs.edit().putString("pendingId", booked).commit()
        // At the next start Sétappont is not there for a while (for example it is being updated).
        shell("pm disable-user --user 0 hu.ulpifex.setapont")
        try {
            assertEquals(Result.NOT_INSTALLED, gate.recoverPending()!!.result)
            assertTrue("the booked purchase must not be forgotten", gate.hasPendingPurchase)
            assertEquals(70, gate.unlockedUpTo)
            // No new purchase starts while the old one is unsettled.
            assertEquals(Result.NOT_INSTALLED, gate.buyLevels().result)
            assertEquals(booked, prefs.getString("pendingId", null))
        } finally {
            // A quick disable + enable can leave Sétappont's process not restarted on API 37: ActivityManager
            // throws away a process start ("start not valid … seq mismatch") and then waits for the provider until
            // it times out ("Timeout waiting for provider", every 20 s, until the app is started another way). A
            // platform race, not an app bug. So: wait until the old process is gone, re-enable, let the package
            // change settle, then start the process with the debug receiver and wait until the provider answers.
            waitUntilSetapontStopped()
            shell("pm enable --user 0 hu.ulpifex.setapont")
            Thread.sleep(1_500)
            gift(0)
            waitUntilSetapontAnswers()
        }
        // Sétappont is back: the levels of the booked purchase open, no new point is taken.
        assertEquals(Result.ALREADY_DONE, gate.recoverPending()!!.result)
        assertFalse(gate.hasPendingPurchase)
        assertEquals(80, gate.unlockedUpTo)
        assertEquals(0, balance())
    }

    @Test
    fun levelGateFollowsTheRules() {
        context.getSharedPreferences("test_gate", Context.MODE_PRIVATE).edit().clear().commit()
        val gate = SetapontLevelGate(context, client, prefsName = "test_gate")
        assertEquals(1, gate.unlockedUpTo)
        gate.adoptOpenLevelsOnce(40) // the levels already reached stay open
        gate.adoptOpenLevelsOnce(12) // only the first call counts...
        gate.adoptOpenLevelsOnce(45) // ...so a later call cannot open levels for free
        assertEquals(40, gate.unlockedUpTo)
        assertTrue(gate.isOpen(40))
        assertFalse(gate.isOpen(41))
        // Two free new levels a day.
        assertEquals(2, gate.freeLeftToday())
        assertTrue(gate.openFreeLevel())
        assertTrue(gate.openFreeLevel())
        assertFalse(gate.openFreeLevel())
        assertEquals(0, gate.freeLeftToday())
        assertEquals(42, gate.unlockedUpTo)
        // Then 1 point = the next 10 levels.
        drain()
        assertEquals(Result.NOT_ENOUGH_POINTS, gate.buyLevels().result)
        assertEquals(42, gate.unlockedUpTo)
        gift(1)
        val r = gate.buyLevels()
        assertEquals(Result.OK, r.result)
        assertEquals(43, r.firstLevel)
        assertEquals(52, gate.unlockedUpTo)
        assertEquals(0, balance())
        assertEquals(null, gate.recoverPending())
    }

    @Test
    fun interruptedPurchaseIsSettledLater() {
        val prefs = context.getSharedPreferences("test_gate2", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val gate = SetapontLevelGate(context, client, prefsName = "test_gate2")
        gate.adoptOpenLevelsOnce(52)
        drain()
        gift(1)
        // The game saved the id and Sétappont booked it, then the game died before opening the levels.
        val booked = UUID.randomUUID().toString()
        assertEquals(Result.OK, client.spendForLevels(booked, 53).result)
        prefs.edit().putString("pendingId", booked).commit()
        assertEquals(Result.ALREADY_DONE, gate.recoverPending()!!.result)
        assertEquals(62, gate.unlockedUpTo)
        assertEquals(null, gate.recoverPending())
        // The game saved the id but died before calling: nothing was booked, nothing opens, the id is forgotten.
        prefs.edit().putString("pendingId", UUID.randomUUID().toString()).commit()
        assertEquals(Result.NOT_FOUND, gate.recoverPending()!!.result)
        assertEquals(62, gate.unlockedUpTo)
        assertEquals(null, gate.recoverPending())
        assertEquals(0, balance())
    }
}
