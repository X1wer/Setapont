package hu.ulpifex.setapont.steps

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener2
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import hu.ulpifex.setapont.Permissions
import hu.ulpifex.setapont.core.Days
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
 */
class StepCounterSource(private val context: Context, private val recorder: StepRecorder, looper: Looper) {
    companion object {
        private const val BATCH_LATENCY_US = 5 * 60 * 1_000_000
        private const val COALESCE_MS = 300L
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    /** Prefer the wake-up variant: it may wake the phone briefly to hand over the batched steps. */
    val sensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER, true) ?: sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    val available get() = sensor != null

    private val handler = Handler(looper)
    private var pendingValue = -1L
    private var pendingNanos = 0L
    private var pendingDay = Long.MIN_VALUE
    private var flushPosted = false
    private val flushPending = Runnable { flushPosted = false; bookPending() }

    private inner class Listener : SensorEventListener2 {
        @Volatile
        var latch: CountDownLatch? = null

        override fun onSensorChanged(event: SensorEvent) {
            val value = event.values.firstOrNull()?.toLong() ?: return
            // A new calendar day: book the earlier steps first, on their own day.
            val day = Days.epochDay(System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000)
            if (pendingValue >= 0 && day != pendingDay) bookPending()
            pendingValue = value
            pendingNanos = event.timestamp
            pendingDay = day
            if (!flushPosted) {
                flushPosted = true
                handler.postDelayed(flushPending, COALESCE_MS)
            }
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
    private var liveOn = false

    private fun bookPending() {
        if (pendingValue < 0) return
        val value = pendingValue
        val nanos = pendingNanos
        pendingValue = -1
        runCatching { recorder.onCounter(value, nanos) { StepRecorder.systemBootCount(context.contentResolver) } }
    }

    private fun canUse() = sensor != null && Permissions.activity(context)

    fun startBackground(): Boolean {
        val s = sensor ?: return false
        if (backgroundOn || !canUse()) return backgroundOn
        backgroundOn = sensorManager.registerListener(background, s, SensorManager.SENSOR_DELAY_NORMAL, BATCH_LATENCY_US, handler)
        return backgroundOn
    }

    fun stopBackground() {
        if (!backgroundOn) return
        sensorManager.flush(background)
        sensorManager.unregisterListener(background)
        backgroundOn = false
        handler.post { bookPending() }
    }

    fun startLive() {
        val s = sensor ?: return
        if (liveOn || !canUse()) return
        liveOn = sensorManager.registerListener(live, s, SensorManager.SENSOR_DELAY_UI, 0, handler)
        if (liveOn) sensorManager.flush(live)
    }

    fun stopLive() {
        if (!liveOn) return
        sensorManager.unregisterListener(live)
        liveOn = false
        handler.post { bookPending() }
    }

    /** Asks the sensor to hand over its batched steps now (from the periodic alarm or when the screen turns on). */
    fun requestFlush(done: (() -> Unit)? = null) {
        if (!backgroundOn) {
            done?.invoke()
            return
        }
        val latch = CountDownLatch(1)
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
            done.await(500, TimeUnit.MILLISECONDS)
        }
    }
}
