package com.openjump.app.ui

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Formateo de timestamps y métricas para la UI.
 */
object Formatting {

    private val dateTimeFormatCache = ThreadLocal.withInitial { HashMap<Locale, DateFormat>() }

    /** Timestamp µs -> "00:01.762500" (min:seg.microsegundos). */
    fun usToClock(us: Long): String {
        val totalMicros = us.coerceAtLeast(0L)
        val minutes = totalMicros / 60_000_000L
        val seconds = ((totalMicros % 60_000_000L) / 1_000_000L).toInt()
        val micros = (totalMicros % 1_000_000L).toInt()
        val sb = StringBuilder(12)
        appendZeroPadded(sb, minutes, 2)
        sb.append(':')
        appendZeroPadded(sb, seconds.toLong(), 2)
        sb.append('.')
        appendZeroPadded(sb, micros.toLong(), 6)
        return sb.toString()
    }

    /** Timestamp µs -> "00:01.762" (min:seg.milliseconds), readable in results. */
    fun usToClockMs(us: Long): String {
        val totalMs = us.coerceAtLeast(0L) / 1_000L
        val minutes = totalMs / 60_000L
        val seconds = ((totalMs % 60_000L) / 1_000L).toInt()
        val millis = (totalMs % 1_000L).toInt()
        val sb = StringBuilder(9)
        appendZeroPadded(sb, minutes, 2)
        sb.append(':')
        appendZeroPadded(sb, seconds.toLong(), 2)
        sb.append('.')
        appendZeroPadded(sb, millis.toLong(), 3)
        return sb.toString()
    }

    private fun appendZeroPadded(sb: StringBuilder, value: Long, width: Int) {
        val start = sb.length
        sb.append(value)
        val missing = width - (sb.length - start)
        if (missing > 0) {
            for (i in 0 until missing) sb.insert(start, '0')
        }
    }

    /** Segundos -> "1.204167 s". */
    fun secondsToText(seconds: Double): String =
        String.format(Locale.getDefault(), "%.6f s", seconds)

    /** Fecha/hora adaptada al locale indicado o, por compatibilidad, al locale del proceso. */
    fun dateTimeToText(epochMillis: Long, locale: Locale = Locale.getDefault()): String {
        val fmt = dateTimeFormatCache.get()!!.getOrPut(locale) {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale)
        }
        return fmt.format(Date(epochMillis))
    }
}
