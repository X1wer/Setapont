package hu.ulpifex.setapont.steps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import hu.ulpifex.setapont.MainActivity
import hu.ulpifex.setapont.Permissions
import hu.ulpifex.setapont.R
import hu.ulpifex.setapont.ui.Format

/** The two notifications: the quiet, permanent one of the step counting service, and the "goal reached" one. */
class Notifications(private val context: Context) {
    companion object {
        const val CHANNEL_STEPS = "steps"
        const val CHANNEL_GOAL = "goal"
        const val ID_SERVICE = 1
        const val ID_GOAL = 2
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_STEPS, context.getString(R.string.channel_steps), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.channel_steps_desc)
                    setShowBadge(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_GOAL, context.getString(R.string.channel_goal), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.channel_goal_desc)
                }
            )
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The permanent notification of the step counting service: today's steps and the points. */
    fun service(todaySteps: Int, goal: Int, balance: Int): Notification {
        val text = context.getString(R.string.notif_service_text, Format.number(context, todaySteps), Format.number(context, balance))
        return NotificationCompat.Builder(context, CHANNEL_STEPS)
            .setSmallIcon(R.drawable.ic_stat_steps)
            .setContentTitle(context.getString(R.string.notif_service_title))
            .setContentText(text)
            .setProgress(goal.coerceAtLeast(1), todaySteps.coerceIn(0, goal.coerceAtLeast(1)), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .build()
    }

    @SuppressLint("MissingPermission") // checked with Permissions.notifications
    fun updateService(notification: Notification) {
        if (!Permissions.notifications(context)) return
        NotificationManagerCompat.from(context).notify(ID_SERVICE, notification)
    }

    /** "Ügyes vagy!" – the daily goal was reached; [bonus] points were added. */
    @SuppressLint("MissingPermission") // checked with Permissions.notifications
    fun goalReached(steps: Int, goal: Int, bonus: Int, streak: Int) {
        if (!Permissions.notifications(context)) return
        val lines = buildList {
            add(context.getString(R.string.notif_goal_text, Format.number(context, goal)))
            if (bonus > 0) add(context.resources.getQuantityString(R.plurals.notif_goal_bonus, bonus, bonus))
            if (streak >= 2) add(context.resources.getQuantityString(R.plurals.notif_goal_streak, streak, streak))
        }
        val text = lines.joinToString(" ")
        val n = NotificationCompat.Builder(context, CHANNEL_GOAL)
            .setSmallIcon(R.drawable.ic_stat_steps)
            .setContentTitle(context.getString(R.string.notif_goal_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openApp())
            .build()
        NotificationManagerCompat.from(context).notify(ID_GOAL, n)
    }
}
