package hu.ulpifex.setapont.ui

import android.content.Context
import android.text.format.DateFormat
import hu.ulpifex.setapont.core.Days
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Numbers and dates in the app's language (Hungarian: "2 345", "dec. 22.", "hétfő"). */
object Format {
    fun locale(context: Context): Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()

    fun number(context: Context, n: Number): String = NumberFormat.getIntegerInstance(locale(context)).format(n)

    private fun pattern(context: Context, skeleton: String) = DateFormat.getBestDateTimePattern(locale(context), skeleton)

    fun date(context: Context, epochDay: Long): String =
        SimpleDateFormat(pattern(context, "MMMd"), locale(context)).format(Date(Days.noonMs(epochDay)))

    fun weekday(context: Context, epochDay: Long): String =
        SimpleDateFormat("EEEE", locale(context)).format(Date(Days.noonMs(epochDay)))

    fun weekdayShort(context: Context, epochDay: Long): String =
        SimpleDateFormat("EEE", locale(context)).format(Date(Days.noonMs(epochDay))).trimEnd('.')

    fun time(context: Context, wallMs: Long): String =
        SimpleDateFormat(pattern(context, "Hm"), locale(context)).format(Date(wallMs))

    /** Kilometres with one decimal ("1,4 km"). */
    fun km(context: Context, metres: Long): String = String.format(locale(context), "%.1f km", metres / 1000.0)
}
