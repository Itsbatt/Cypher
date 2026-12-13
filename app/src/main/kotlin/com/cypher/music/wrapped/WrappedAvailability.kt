package com.cypher.music.wrapped

import com.cypher.music.BuildConfig
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Cypher Wrapped goes live like Spotify Wrapped: from the first Wednesday of
 * December until the first Wednesday of January of the following year (both
 * days inclusive). Outside that window the recap is neither offered
 * automatically nor listed in Settings, so the annual story keeps its "event"
 * feel while still covering the New Year holiday.
 */
object WrappedAvailability {

    private val labelDateFormat = DateTimeFormatter.ofPattern("d 'de' MMMM", Locale.forLanguageTag("es-ES"))

    /**
     * Year of the recap that should be shown today, or `null` when the app is
     * outside the end-of-year window. January belongs to the previous year.
     */
    fun activeYear(today: LocalDate = LocalDate.now()): Int? =
        debugForcedYear() ?: windowYear(today)

    private fun windowYear(today: LocalDate): Int? = when {
        today.month == Month.DECEMBER && !today.isBefore(startsOn(today.year)) -> today.year
        today.month == Month.JANUARY && !today.isAfter(endsOn(today.year - 1)) -> today.year - 1
        else -> null
    }

    /**
     * Debug-only escape hatch: a debug build compiled with the `cypherForceWrapped`
     * Gradle property (or CYPHER_FORCE_WRAPPED=true) opens the recap any day of the
     * year so it can be tested. Release builds ignore it completely.
     */
    fun debugForcedYear(): Int? =
        if (BuildConfig.DEBUG && BuildConfig.DEBUG_FORCE_WRAPPED) LocalDate.now().year else null

    /** Human readable window, used by Settings so the dates are never stated twice. */
    fun windowLabel(recapYear: Int = activeYear() ?: LocalDate.now().year): String {
        val start = startsOn(recapYear).format(labelDateFormat)
        val end = endsOn(recapYear).format(labelDateFormat)
        return "Del $start al $end"
    }

    /** Testable variant: resolves "today" from an injected clock. */
    fun activeYear(clock: Clock): Int? = activeYear(LocalDate.now(clock))

    fun isAvailable(today: LocalDate = LocalDate.now()): Boolean =
        activeYear(today) != null

    fun isAvailable(clock: Clock): Boolean = activeYear(clock) != null

    /** First Wednesday of December for [recapYear]. */
    fun startsOn(recapYear: Int): LocalDate =
        LocalDate.of(recapYear, Month.DECEMBER, 1)
            .with(TemporalAdjusters.firstInMonth(DayOfWeek.WEDNESDAY))

    /** First Wednesday of January following [recapYear]. */
    fun endsOn(recapYear: Int): LocalDate =
        LocalDate.of(recapYear + 1, Month.JANUARY, 1)
            .with(TemporalAdjusters.firstInMonth(DayOfWeek.WEDNESDAY))
}
