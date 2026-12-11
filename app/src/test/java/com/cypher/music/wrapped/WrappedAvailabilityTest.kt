package com.cypher.music.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WrappedAvailabilityTest {

    @Test
    fun `hidden before the first wednesday of december`() {
        // 2026-12-01 is Tuesday; first Wednesday of December 2026 is 2026-12-02
        assertNull(WrappedAvailability.activeYear(LocalDate.of(2026, 12, 1)))
        assertFalse(WrappedAvailability.isAvailable(LocalDate.of(2026, 12, 1)))
    }

    @Test
    fun `available from the first wednesday of december`() {
        assertEquals(2026, WrappedAvailability.activeYear(LocalDate.of(2026, 12, 2)))
        assertEquals(2026, WrappedAvailability.activeYear(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun `january still shows the previous year until the first wednesday`() {
        // First Wednesday of January 2027 is 2027-01-06
        assertEquals(2026, WrappedAvailability.activeYear(LocalDate.of(2027, 1, 1)))
        assertEquals(2026, WrappedAvailability.activeYear(LocalDate.of(2027, 1, 6)))
    }

    @Test
    fun `hidden after the first wednesday of january`() {
        assertNull(WrappedAvailability.activeYear(LocalDate.of(2027, 1, 7)))
        assertTrue(WrappedAvailability.isAvailable(LocalDate.of(2027, 1, 6)))
    }

    @Test
    fun `window dates round trip across multiple years`() {
        // 2026: Dec 2 (Wed) -> Jan 6, 2027 (Wed)
        val start2026 = WrappedAvailability.startsOn(2026)
        val end2026 = WrappedAvailability.endsOn(2026)
        assertEquals(LocalDate.of(2026, 12, 2), start2026)
        assertEquals(LocalDate.of(2027, 1, 6), end2026)
        assertEquals(2026, WrappedAvailability.activeYear(start2026))
        assertEquals(2026, WrappedAvailability.activeYear(end2026))

        // 2027: Dec 1 (Wed) -> Jan 5, 2028 (Wed)
        assertEquals(LocalDate.of(2027, 12, 1), WrappedAvailability.startsOn(2027))
        assertEquals(LocalDate.of(2028, 1, 5), WrappedAvailability.endsOn(2027))
    }
}
