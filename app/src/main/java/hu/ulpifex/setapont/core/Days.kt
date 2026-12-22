package hu.ulpifex.setapont.core

import java.util.TimeZone

/**
 * Calendar days as plain numbers: days since 1970-01-01 in the phone's time zone ("epoch day"). The app runs on
 * Android 7.0, where java.time is not available, so the few calendar calculations it needs are done here.
 */
object Days {
    const val MS_PER_DAY = 86_400_000L

    /** The local calendar day of a wall-clock time. */
    fun epochDay(wallMs: Long, tz: TimeZone = TimeZone.getDefault()): Long =
        Math.floorDiv(wallMs + tz.getOffset(wallMs), MS_PER_DAY)

    /** Noon of a local calendar day as wall-clock time (safe for formatting, also on daylight-saving days). */
    fun noonMs(epochDay: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val utcNoon = epochDay * MS_PER_DAY + MS_PER_DAY / 2
        return utcNoon - tz.getOffset(utcNoon)
    }

    data class Date(val year: Int, val month: Int, val day: Int)

    /** Year, month (1–12) and day of month (H. Hinnant's civil-from-days algorithm). */
    fun date(epochDay: Long): Date {
        val z = epochDay + 719_468
        val era = Math.floorDiv(z, 146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return Date(y, m, d)
    }

    /** The inverse of [date]. */
    fun fromDate(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1L else year.toLong()
        val era = Math.floorDiv(y, 400L)
        val yoe = y - era * 400
        val mp = if (month > 2) month - 3 else month + 9
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    /** ISO day of the week: 1 = Monday … 7 = Sunday (1970-01-01 was a Thursday). */
    fun dayOfWeek(epochDay: Long): Int = (Math.floorMod(epochDay + 3, 7L) + 1).toInt()
}
