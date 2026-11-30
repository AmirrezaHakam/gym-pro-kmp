package com.gympro.domain.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JalaliCalendarTest {
    @Test
    fun `epoch zero converts to 1348_10_11 03_30 Tehran time`() {
        val dt = JalaliCalendar.toJalali(0L)
        assertEquals(1348, dt.year)
        assertEquals(10, dt.month)
        assertEquals(11, dt.day)
        assertEquals(3, dt.hour)
        assertEquals(30, dt.minute)
        assertEquals(0, dt.second)
    }

    @Test
    fun `leap year 1403 and non-leap year 1404 boundaries match official calendar`() {
        assertTrue(JalaliCalendar.isJalaliLeapYear(1399))
        assertTrue(JalaliCalendar.isJalaliLeapYear(1403))
        assertFalse(JalaliCalendar.isJalaliLeapYear(1404))
        assertFalse(JalaliCalendar.isJalaliLeapYear(1405))
        assertTrue(JalaliCalendar.isJalaliLeapYear(1408))

        // 1403/12/30 00:00 Tehran == 2025-03-19 20:30:00 UTC
        val esfand30_1403 = JalaliCalendar.toEpochMs(1403, 12, 30, 0, 0, 0)
        // Next day 1404/01/01 00:00 Tehran == +86_400_000 ms
        val farvardin1_1404 = JalaliCalendar.toEpochMs(1404, 1, 1, 0, 0, 0)
        assertEquals(86_400_000L, farvardin1_1404 - esfand30_1403)

        val nextDay = JalaliCalendar.toJalali(esfand30_1403 + 86_400_000L)
        assertEquals(JalaliDate(1404, 1, 1), nextDay.date)

        // 1404 is non-leap: 1404/12/29 + 1 day == 1405/01/01
        val esfand29_1404 = JalaliCalendar.toEpochMs(1404, 12, 29, 0, 0, 0)
        val farvardin1_1405 = JalaliCalendar.toEpochMs(1405, 1, 1, 0, 0, 0)
        assertEquals(86_400_000L, farvardin1_1405 - esfand29_1404)

        // Verify 2025-03-21T00:00:00Z (1742515200000L) -> 1404/01/01 03:30 Tehran
        // 1970-01-01 to 2025-03-21 = 20168 days * 86400s
        val utc2025Mar21 = 20_168L * 86_400_000L
        val j2025Mar21 = JalaliCalendar.toJalali(utc2025Mar21)
        assertEquals(JalaliDate(1404, 1, 1), j2025Mar21.date)
        assertEquals(3, j2025Mar21.hour)
        assertEquals(30, j2025Mar21.minute)
    }

    @Test
    fun `invalid Esfand 30 in non-leap year 1404 throws`() {
        assertFailsWith<IllegalArgumentException> {
            JalaliCalendar.toEpochMs(1404, 12, 30)
        }
    }

    @Test
    fun `month boundaries and Tehran midnight rollover`() {
        // 1404/06/31 + 1 day -> 1404/07/01
        val shahrivar31 = JalaliCalendar.toEpochMs(1404, 6, 31, 23, 59, 59)
        val nextSec = JalaliCalendar.toJalali(shahrivar31 + 1_000L)
        assertEquals(JalaliDate(1404, 7, 1), nextSec.date)
        assertEquals(0, nextSec.hour)
        assertEquals(0, nextSec.minute)
        assertEquals(0, nextSec.second)

        // 1404/07/30 + 1 day -> 1404/08/01 (month 7 has 30 days)
        val mehr30 = JalaliCalendar.toEpochMs(1404, 7, 30, 12, 0, 0)
        val aban1 = JalaliCalendar.toJalali(mehr30 + 86_400_000L)
        assertEquals(JalaliDate(1404, 8, 1), aban1.date)
    }

    @Test
    fun `round trip across 10000 consecutive days`() {
        val startMs = JalaliCalendar.toEpochMs(1380, 1, 1, 10, 15, 30)
        for (d in 0 until 10_000) {
            val ms = startMs + d.toLong() * 86_400_000L
            val j = JalaliCalendar.toJalali(ms)
            val backMs = JalaliCalendar.toEpochMs(j.year, j.month, j.day, j.hour, j.minute, j.second)
            assertEquals(ms, backMs, "Mismatch at day offset $d ($j)")
        }
    }
}
