package hu.ulpifex.setapont.steps

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import hu.ulpifex.setapont.Graph
import hu.ulpifex.setapont.Permissions
import hu.ulpifex.setapont.core.Days
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * The step counting foreground service (type "health"), with a quiet permanent notification.
 *
 * Why a service: since Android 9 an app in the background gets no sensor events at all, not even from the step
 * counter. The hardware counter keeps counting without the app, but then the steps would only be read when the app
 * is opened: no goal notification, the steps of several days would land on one day, and the steps before a restart
 * would be lost. The service itself does almost nothing: it lets the sensor batch the steps for up to 5 minutes, and
 * an inexact alarm asks for them every 15 minutes, so the processor can sleep in between.
 */
class StepService : Service() {
    companion object {
        /** Starts the service if the user allowed step counting. Returns false if Android refused it. */
        fun start(context: Context): Boolean {
            val graph = Graph.of(context)
            if (!graph.repository.settings().onboarded || !Permissions.activity(context)) return false
            if (!graph.stepCounter.available && !(graph.accelerometer.available && graph.repository.settings().accelerometerFallback)) {
                return false
            }
            return runCatching {
                ContextCompat.startForegroundService(context, Intent(context, StepService::class.java))
                true
            }.getOrDefault(false) // e.g. ForegroundServiceStartNotAllowedException when started from the background
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StepService::class.java))
        }

        @Volatile
        var running = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var graph: Graph
    private var useAccelerometer = false

    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> graph.stepCounter.requestFlush()
                Intent.ACTION_SHUTDOWN -> graph.stepCounter.requestFlush()
                else -> refreshNotification() // date, time or time zone changed: "today" is another day
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        graph = Graph.of(this)
        if (!enterForeground()) {
            stopSelf()
            return
        }
        running = true
        useAccelerometer = !graph.stepCounter.available
        if (useAccelerometer) graph.accelerometer.start() else graph.stepCounter.startBackground()
        ContextCompat.registerReceiver(
            this, events,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SHUTDOWN)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scheduleAlarm(this)
        @OptIn(FlowPreview::class)
        scope.launch { graph.repository.changes.debounce(1_000).collectLatest { refreshNotification() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) return START_NOT_STICKY
        return START_STICKY
    }

    /** Before Android 12 the number's colour is chosen for the current light/dark mode: redraw when it changes. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshNotification()
    }

    override fun onDestroy() {
        if (running) {
            running = false
            runCatching { unregisterReceiver(events) }
            if (useAccelerometer) graph.accelerometer.stop() else graph.stepCounter.stopBackground()
            cancelAlarm(this)
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun notification() = graph.repository.let { repo ->
        val settings = repo.settings()
        val today = repo.day(Days.epochDay(System.currentTimeMillis()))
        graph.notifications.service(today?.steps ?: 0, today?.goal ?: settings.dailyGoal, repo.balance())
    }

    private fun enterForeground(): Boolean = runCatching {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0
        ServiceCompat.startForeground(this, Notifications.ID_SERVICE, notification(), type)
        true
    }.getOrDefault(false)

    private fun refreshNotification() {
        if (running) graph.notifications.updateService(notification())
    }

    private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, FlushAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun scheduleAlarm(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            alarmIntent(context),
        )
    }

    private fun cancelAlarm(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context))
    }
}

/** Every 15 minutes (inexact): asks the step counter for its batched steps, so a reached goal is noticed soon. */
class FlushAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!StepService.running) return
        val pending = goAsync()
        Graph.of(context).stepCounter.requestFlush { pending.finish() }
    }
}

/** After a restart or an app update the service starts again by itself. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> StepService.start(context)
        }
    }
}
