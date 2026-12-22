package hu.ulpifex.setapont.core

import kotlin.math.abs
import kotlin.math.pow

/**
 * The colour of today's step number in the notification: from red (nothing yet) through orange and olive to green
 * (goal reached), always dark enough on the light notification background and light enough on the dark one to be
 * read (contrast at least [MIN_CONTRAST], the WCAG level for normal text). Pure Kotlin, tested on the JVM.
 */
object ProgressColors {
    const val MIN_CONTRAST = 4.5
    const val LIGHT_BACKGROUND = 0xFFFFFFFF.toInt()
    const val DARK_BACKGROUND = 0xFF202124.toInt()

    /** ARGB colour for [fraction] of the goal (0 = nothing, 1 or more = reached). */
    fun forFraction(fraction: Float, night: Boolean): Int {
        val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
        val hue = 120f * f // 0 = red, 60 = yellow, 120 = green
        return if (!night) {
            // Light background: full colour, darkened until it is readable.
            var value = 0.9f
            var c = hsv(hue, 1f, value)
            while (contrast(c, LIGHT_BACKGROUND) < MIN_CONTRAST && value > 0.1f) {
                value -= 0.02f
                c = hsv(hue, 1f, value)
            }
            c
        } else {
            // Dark background: bright colour, made paler until it is readable.
            var saturation = 0.85f
            var c = hsv(hue, saturation, 1f)
            while (contrast(c, DARK_BACKGROUND) < MIN_CONTRAST && saturation > 0f) {
                saturation -= 0.05f
                c = hsv(hue, saturation.coerceAtLeast(0f), 1f)
            }
            c
        }
    }

    /** HSV (hue 0–360, saturation and value 0–1) to opaque ARGB. */
    fun hsv(hue: Float, saturation: Float, value: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f / 60f
        val c = value * saturation
        val x = c * (1 - abs(h % 2 - 1))
        val m = value - c
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = ((v + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /** WCAG relative luminance of an ARGB colour. */
    fun luminance(color: Int): Double {
        fun lin(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(color shr 16 and 0xFF) + 0.7152 * lin(color shr 8 and 0xFF) + 0.0722 * lin(color and 0xFF)
    }

    /** WCAG contrast ratio of two colours (1–21). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }
}
