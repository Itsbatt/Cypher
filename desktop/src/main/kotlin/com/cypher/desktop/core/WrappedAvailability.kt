package com.cypher.desktop.core

import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Same availability window as Android's `WrappedAvailability`: from the first
 * Wednesday of December until the first Wednesday of January of the following
 * year (both days inclusive).
 */
object WrappedAvailability {

    private val labelDateFormat = DateTimeFormatter.ofPattern("d 'de' MMMM", Locale("es", "ES"))

    fun activeYear(today: LocalDate = LocalDate.now()): Int? = when {
        today.month == Month.DECEMBER && !today.isBefore(startsOn(today.year)) -> today.year
        today.month == Month.JANUARY && !today.isAfter(endsOn(today.year - 1)) -> today.year - 1
        else -> null
    }

    fun activeYear(clock: Clock): Int? = activeYear(LocalDate.now(clock))

    fun isAvailable(today: LocalDate = LocalDate.now()): Boolean =
        activeYear(today) != null

    fun isAvailable(clock: Clock): Boolean = activeYear(clock) != null

    fun windowLabel(recapYear: Int = activeYear() ?: LocalDate.now().year): String {
        val start = startsOn(recapYear).format(labelDateFormat)
        val end = endsOn(recapYear).format(labelDateFormat)
        return "Del $start al $end"
    }

    /** First Wednesday of December for [recapYear]. */
    fun startsOn(recapYear: Int): LocalDate =
        LocalDate.of(recapYear, Month.DECEMBER, 1)
            .with(TemporalAdjusters.firstInMonth(DayOfWeek.WEDNESDAY))

    /** First Wednesday of January following [recapYear]. */
    fun endsOn(recapYear: Int): LocalDate =
        LocalDate.of(recapYear + 1, Month.JANUARY, 1)
            .with(TemporalAdjusters.firstInMonth(DayOfWeek.WEDNESDAY))
}
