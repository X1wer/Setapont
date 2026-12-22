package hu.ulpifex.setapont.steps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import hu.ulpifex.setapont.MainActivity
import hu.ulpifex.setapont.Permissions
import hu.ulpifex.setapont.R
import hu.ulpifex.setapont.core.ProgressColors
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

    /**
     * The permanent notification of the step counting service. Its own layout shows today's steps as a big number
     * also when the notification is collapsed (the standard template shows only the progress bar then), coloured
     * from red to green as the goal gets closer ([ProgressColors]), with the goal and a progress bar.
     */
    fun service(todaySteps: Int, goal: Int, balance: Int): Notification {
        val steps = Format.number(context, todaySteps)
        val goalText = Format.number(context, goal)
        return NotificationCompat.Builder(context, CHANNEL_STEPS)
            .setSmallIcon(R.drawable.ic_stat_steps)
            // Title and text are still set: TalkBack, the lock screen and older launchers use them.
            .setContentTitle(context.getString(R.string.notif_title_steps, steps, goalText))
            .setContentText(context.getString(R.string.notif_points, Format.number(context, balance)))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(stepViews(R.layout.notif_steps_small, todaySteps, goal, balance))
            .setCustomBigContentView(stepViews(R.layout.notif_steps_big, todaySteps, goal, balance))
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

    private fun stepViews(layout: Int, todaySteps: Int, goal: Int, balance: Int): RemoteViews {
        val fraction = if (goal <= 0) 1f else todaySteps.toFloat() / goal
        val light = ProgressColors.forFraction(fraction, night = false)
        val dark = ProgressColors.forFraction(fraction, night = true)
        val rv = RemoteViews(context.packageName, layout)
        rv.setTextViewText(R.id.notif_steps, Format.number(context, todaySteps))
        rv.setTextViewText(R.id.notif_goal, context.getString(R.string.notif_of_goal, Format.number(context, goal)))
        rv.setProgressBar(R.id.notif_bar, 1000, (fraction.coerceIn(0f, 1f) * 1000).toInt(), false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // The notification shade decides light or dark when it draws: give both colours.
            rv.setColorInt(R.id.notif_steps, "setTextColor", light, dark)
            rv.setColorStateList(R.id.notif_bar, "setProgressTintList", ColorStateList.valueOf(light), ColorStateList.valueOf(dark))
        } else {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            rv.setTextColor(R.id.notif_steps, if (night) dark else light)
        }
        if (layout == R.layout.notif_steps_big) {
            val left = goal - todaySteps
            rv.setTextViewText(
                R.id.notif_left,
                if (left <= 0) context.getString(R.string.notif_done) else context.getString(R.string.notif_left, Format.number(context, left)),
            )
            rv.setTextViewText(R.id.notif_points, context.getString(R.string.notif_points, Format.number(context, balance)))
        }
        return rv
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
