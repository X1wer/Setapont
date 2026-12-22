package hu.ulpifex.setapont.steps

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import hu.ulpifex.setapont.core.AccelerometerSteps

/**
 * Step counting with the accelerometer, only on phones without a hardware step counter (the user asked for it:
 * "ha nincs lépésérzékelő, akkor számolja ki esetleg más érzékelőkből").
 *
 * The accelerometer has to be read about 25 times a second and the processor has to stay awake for it, which uses
 * noticeably more battery than the step counter. To save battery: if the phone has a "significant motion" sensor,
 * reading stops after 3 minutes without steps and starts again when that sensor reports movement; without it,
 * reading goes on all the time. Runs only inside the foreground service.
 */
class AccelerometerSource(
    context: Context,
    private val recorder: StepRecorder,
    looper: Looper,
    /** The "do not count in a bus or a car" setting, read when counting starts. */
    private val vehicleFilter: () -> Boolean,
) {
    companion object {
        private const val SAMPLING_US = 40_000 // 25 Hz
        private const val IDLE_CHECK_MS = 60_000L
        private const val IDLE_AFTER_MS = 3 * 60_000L
        private const val BOOK_EVERY_MS = 10_000L
        private const val WAKE_LOCK_MS = 10 * 60_000L
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val motion: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    private val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "setapont:accelerometer-steps")
        .apply { setReferenceCounted(false) }

    private val handler = Handler(looper)
    private val steps = AccelerometerSteps()
    private var running = false
    private var active = false
    private var unbooked = 0
    private var lastStepMs = 0L
    private var lastBookMs = 0L

    val available get() = accelerometer != null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val n = steps.add(event.timestamp, event.values[0], event.values[1], event.values[2])
            if (n <= 0) return
            val now = System.currentTimeMillis()
            unbooked += n
            lastStepMs = now
            if (now - lastBookMs >= BOOK_EVERY_MS) book()
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    private val trigger = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent) {
            handler.post { if (running && !active) activate() }
        }
    }

    private val idleCheck = object : Runnable {
        override fun run() {
            // A walk that ended: its last steps are decided now.
            val late = steps.close(SystemClock.elapsedRealtimeNanos())
            if (late > 0) {
                unbooked += late
                lastStepMs = System.currentTimeMillis()
            }
            book()
            if (!running || !active) return
            if (motion != null && System.currentTimeMillis() - lastStepMs > IDLE_AFTER_MS) {
                deactivate()
                sensorManager.requestTriggerSensor(trigger, motion)
            } else {
                wakeLock.acquire(WAKE_LOCK_MS) // renews the time-limited wake lock
                handler.postDelayed(this, IDLE_CHECK_MS)
            }
        }
    }

    fun start() = handler.post {
        if (running || accelerometer == null) return@post
        running = true
        activate()
    }

    fun stop() = handler.post {
        if (!running) return@post
        running = false
        if (motion != null) sensorManager.cancelTriggerSensor(trigger, motion)
        deactivate()
    }

    private fun activate() {
        val sensor = accelerometer ?: return
        active = true
        steps.reset()
        steps.vehicleFilter = vehicleFilter()
        lastStepMs = System.currentTimeMillis()
        wakeLock.acquire(WAKE_LOCK_MS)
        sensorManager.registerListener(listener, sensor, SAMPLING_US, handler)
        handler.postDelayed(idleCheck, IDLE_CHECK_MS)
    }

    private fun deactivate() {
        active = false
        sensorManager.unregisterListener(listener)
        handler.removeCallbacks(idleCheck)
        book()
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun book() {
        if (unbooked <= 0) return
        val n = unbooked
        unbooked = 0
        lastBookMs = System.currentTimeMillis()
        runCatching { recorder.onDetectedSteps(n, lastBookMs) }
    }
}
