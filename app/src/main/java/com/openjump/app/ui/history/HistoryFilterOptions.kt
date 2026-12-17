package com.openjump.app.ui.history

import com.openjump.app.R
import com.openjump.app.data.mobility.MobilityRegion
import com.openjump.app.encoder.EncoderExercise
import com.openjump.app.protocol.ProtocolCatalog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class HistoryPeriod(val title: Int) {
    TODAY(R.string.history_today),
    WEEK(R.string.history_seven_days),
    MONTH_ROLLING(R.string.history_thirty_days),
    THIS_MONTH(R.string.history_this_month),
    YEAR(R.string.history_year);

    fun firstDay(today: LocalDate): LocalDate = when (this) {
        TODAY -> today
        WEEK -> today.minusDays(6)
        MONTH_ROLLING -> today.minusDays(29)
        THIS_MONTH -> today.withDayOfMonth(1)
        YEAR -> today.withDayOfYear(1)
    }
}

internal fun historyPeriod(from: LocalDate?, to: LocalDate?, today: LocalDate): HistoryPeriod? =
    if (to == today) HistoryPeriod.entries.firstOrNull { it.firstDay(today) == from } else null

internal fun startOfDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long =
    date.atStartOfDay(zone).toInstant().toEpochMilli()

internal fun endOfDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long =
    startOfDay(date.plusDays(1), zone) - 1

internal fun epochDate(value: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(value).atZone(zone).toLocalDate()

internal fun seriesAllowedForFamily(series: String, family: HistoryFamily): Boolean =
    series.isBlank() || when (family) {
        HistoryFamily.ALL -> true
        HistoryFamily.JUMP -> ProtocolCatalog.available.any { it.id.storageKey == series }
        HistoryFamily.ENCODER -> EncoderExercise.entries.any { it.name == series }
        HistoryFamily.ANGLE -> series == FREE_VIDEO || mobilityHistoryTest(series) != null
    }

internal fun HistoryFilters.withSeries(key: String) =
    copy(
        protocolOrExercise = key, metricMin = null, metricMax = null,
        region = region?.takeIf { key.isBlank() || mobilityHistoryTest(key)?.region == it },
        method = method.takeUnless { key == FREE_VIDEO && it == HistoryMethod.MANUAL },
    )

internal fun HistoryFilters.withRegion(next: MobilityRegion?): HistoryFilters {
    val compatible = next == null || mobilityHistoryTest(protocolOrExercise)?.region == next
    return (if (compatible) this else withSeries("")).copy(region = next)
}

internal const val FREE_VIDEO = "mobility:free"
enum class HistoryMethod { MANUAL, VIDEO }

internal fun HistoryFilters.withFamily(next: HistoryFamily): HistoryFilters {
    val updated = if (next == HistoryFamily.ANGLE) copy(family = next)
        else copy(family = next, region = null, method = null)
    return if (seriesAllowedForFamily(protocolOrExercise, next)) updated else updated.withSeries("")
}
