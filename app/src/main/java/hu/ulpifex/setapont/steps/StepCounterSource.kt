package hu.ulpifex.setapont.steps

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener2
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import hu.ulpifex.setapont.Permissions
import hu.ulpifex.setapont.core.CounterFilterBook
import hu.ulpifex.setapont.core.Days
import hu.ulpifex.setapont.core.WalkFilter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The phone's hardware step counter (Sensor.TYPE_STEP_COUNTER). The sensor hub counts the steps itself, also when
 * the app is not running and the phone sleeps, so the app only has to read the total now and then:
 * - [startBackground]: from the foreground service, with batching (the sensor delivers at most every few minutes,
 *   the main processor can keep sleeping in between);
 * - [startLive]: while a screen of the app is visible, every step at once;
 * - [readNow]: a one-off fresh reading (when a game asks for the balance).
 *
 * A burst of batched events is booked as one update (or one per calendar day, so the steps before midnight stay on
 * the old day).
 *
 * Vehicle filter: the hardware counter also counts the bumps of a bus. Next to the counter the step detector
 * (Sensor.TYPE_STEP_DETECTOR) reports the time of every step; [WalkFilter] judges their rhythm. Every counted step
 * is then either booked by the counter and taken back later if it turns out not to be walking, or held back while
 * undecided and added later if it turns out to be walking. If the detector is missing or loses events, those steps
 * simply count as before.
 */
class StepCounterSource(
    private val context: Context,
    private val recorder: StepRecorder,
    looper: Looper,
    /** The "do not count in a bus or a car" setting. */
    private val vehicleFilter: () -> Boolean,
) {
    companion object {
        private const val BATCH_LATENCY_US = 5 * 60 * 1_000_000
        /** Long enough for the counter's and the detector's batched events of one hand-over to arrive together. */
        private const val COALESCE_MS = 1_000L
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    /** Prefer the wake-up variant: it may wake the phone briefly to hand over the batched steps. */
    val sensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER, true) ?: sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    /** The non-wake-up step detector is enough: its events are handed over together with the counter's. */
    private val detector: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR, false) ?: sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

    val available get() = sensor != null

    private val handler = Handler(looper)
    private var pendingValue = -1L
    private var pendingNanos = 0L
    private var pendingDay = Long.MIN_VALUE
    private var flushPosted = false
    private val flushPending = Runnable { flushPosted = false; bookPending() }

    // Vehicle filter state, only touched on the sensor thread.
    private val filter = WalkFilter(acceptShortBouts = true)
    private val book = CounterFilterBook()

    private fun schedule() {
        if (!flushPosted) {
            flushPosted = true
            handler.postDelayed(flushPending, COALESCE_MS)
        }
    }

    private inner class Listener : SensorEventListener2 {
        @Volatile
        var latch: CountDownLatch? = null

        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
                onDetectedStep(event.timestamp)
                return
            }
            val value = event.values.firstOrNull()?.toLong() ?: return
            // A new calendar day: book the earlier steps first, on their own day.
            val day = Days.epochDay(System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000)
            if (pendingValue >= 0 && day != pendingDay) bookPending()
            pendingValue = value
            pendingNanos = event.timestamp
            pendingDay = day
            schedule()
        }

        override fun onFlushCompleted(sensor: Sensor) {
            bookPending()
            latch?.countDown()
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    private val background = Listener()
    private val live = Listener()
    private var backgroundOn = false
    private var backgroundDetectorOn = false
    private var liveOn = false

    private fun onDetectedStep(nanos: Long) {
        apply(filter.onStep(nanos))
        schedule()
    }

    private fun apply(outcomes: List<WalkFilter.Outcome>) {
        if (outcomes.isNotEmpty()) book.onOutcomes(outcomes, Days.epochDay(System.currentTimeMillis()))
    }

    private fun bookPending() {
        val filterOn = backgroundDetectorOn && vehicleFilter()
        if (filterOn) {
            apply(filter.close(SystemClock.elapsedRealtimeNanos()))
        } else {
            filter.reset()
            book.reset()
        }
        if (pendingValue >= 0) {
            val value = pendingValue
            val nanos = pendingNanos
            pendingValue = -1
            val deduct = if (filterOn) book.deduction(filter.undecided) else 0
            val result = runCatching {
                recorder.onCounter(value, nanos, deduct.toLong()) { StepRecorder.systemBootCount(context.contentResolver) }
            }.getOrNull()
            if (result != null && filterOn) book.afterBooking(result.deducted.toInt(), result.firstReading, filter.undecided)
        }
        val later = book.takeAcceptedLater()
        if (later > 0) runCatching { recorder.onDetectedSteps(later, System.currentTimeMillis()) }
    }

    private fun canUse() = sensor != null && Permissions.activity(context)

    fun startBackground(): Boolean {
        val s = sensor ?: return false
        if (backgroundOn || !canUse()) return backgroundOn
        backgroundOn = sensorManager.registerListener(background, s, SensorManager.SENSOR_DELAY_NORMAL, BATCH_LATENCY_US, handler)
        val d = detector
        if (backgroundOn && d != null) {
            backgroundDetectorOn = sensorManager.registerListener(background, d, SensorManager.SENSOR_DELAY_NORMAL, BATCH_LATENCY_US, handler)
        }
        return backgroundOn
    }

    fun stopBackground() {
        if (!backgroundOn) return
        sensorManager.flush(background)
        sensorManager.unregisterListener(background)
        backgroundOn = false
        backgroundDetectorOn = false
        handler.post { bookPending() }
    }

    fun startLive() {
        val s = sensor ?: return
        if (liveOn || !canUse()) return
        liveOn = sensorManager.registerListener(live, s, SensorManager.SENSOR_DELAY_UI, 0, handler)
        if (liveOn) sensorManager.flush(live)
        // With the service running its detector listener already sees every step; the live one only makes it prompt.
        val d = detector
        if (liveOn && d != null && backgroundDetectorOn) {
            sensorManager.unregisterListener(background, d)
            sensorManager.registerListener(background, d, SensorManager.SENSOR_DELAY_UI, 0, handler)
        }
    }

    fun stopLive() {
        if (!liveOn) return
        sensorManager.unregisterListener(live)
        liveOn = false
        val d = detector
        if (d != null && backgroundDetectorOn) {
            sensorManager.unregisterListener(background, d)
            sensorManager.registerListener(background, d, SensorManager.SENSOR_DELAY_NORMAL, BATCH_LATENCY_US, handler)
        }
        handler.post { bookPending() }
    }

    /** Asks the sensors to hand over their batched steps now (from the periodic alarm or when the screen turns on). */
    fun requestFlush(done: (() -> Unit)? = null) {
        if (!backgroundOn) {
            done?.invoke()
            return
        }
        // One flush covers every sensor of the listener: one onFlushCompleted per sensor.
        val latch = CountDownLatch(if (backgroundDetectorOn) 2 else 1)
        background.latch = latch
        sensorManager.flush(background)
        if (done != null) Thread {
            latch.await(5, TimeUnit.SECONDS)
            done()
        }.start()
    }

    /**
     * A fresh reading, waiting at most [timeoutMs]. Must not be called on the sensor thread. Works only while the
     * app may read sensors (a visible screen, the foreground service, or a visible game calling the provider).
     */
    fun readNow(timeoutMs: Long): Boolean {
        val s = sensor ?: return false
        if (!canUse()) return false
        val listener = Listener()
        val latch = CountDownLatch(1)
        listener.latch = latch
        if (!sensorManager.registerListener(listener, s, SensorManager.SENSOR_DELAY_FASTEST, 0, handler)) return false
        try {
            sensorManager.flush(listener)
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            sensorManager.unregisterListener(listener)
            val done = CountDownLatch(1)
            handler.post { bookPending(); done.countDown() }
            done.await(1_500, TimeUnit.MILLISECONDS)
        }
    }
}
