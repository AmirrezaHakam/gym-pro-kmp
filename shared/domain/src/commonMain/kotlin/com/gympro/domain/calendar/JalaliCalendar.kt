package com.gympro.domain.calendar

import kotlinx.serialization.Serializable

@Serializable
data class JalaliDate(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    fun formatIsoLike(): String {
        val y = year.toString().padStart(4, '0')
        val m = month.toString().padStart(2, '0')
        val d = day.toString().padStart(2, '0')
        return "$y/$m/$d"
    }
}

@Serializable
data class JalaliDateTime(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
    val second: Int,
) {
    val date: JalaliDate get() = JalaliDate(year, month, day)

    fun formatDateTime(): String {
        val d = date.formatIsoLike()
        val hh = hour.toString().padStart(2, '0')
        val mm = minute.toString().padStart(2, '0')
        return "$d $hh:$mm"
    }
}

/**
 * Pure-Kotlin Shamsi (Jalali) calendar converter for Asia/Tehran (UTC+03:30, no DST).
 * Uses zero java.*, javax.*, or android.* dependencies.
 */
object JalaliCalendar {
    const val TEHRAN_OFFSET_MINUTES: Int = 210
    private const val MS_PER_MINUTE: Long = 60_000L
    private const val MS_PER_DAY: Long = 86_400_000L

    // 1349-01-01 SH == 1970-03-21 CE == Unix epoch day 79
    private const val JALALI_1349_EPOCH_DAY: Long = 79L
    private const val JALALI_BASE_YEAR: Int = 1349

    private val leapRemainders33 = intArrayOf(1, 5, 9, 13, 17, 22, 26, 30)

    fun isJalaliLeapYear(year: Int): Boolean {
        val mod = ((year % 33) + 33) % 33
        return mod in leapRemainders33
    }

    fun daysInJalaliMonth(year: Int, month: Int): Int {
        require(month in 1..12) { "Invalid Jalali month: $month" }
        return when {
            month <= 6 -> 31
            month <= 11 -> 30
            isJalaliLeapYear(year) -> 30
            else -> 29
        }
    }

    fun daysInJalaliYear(year: Int): Int = if (isJalaliLeapYear(year)) 366 else 365

    fun toJalali(
        epochMs: Long,
        timeZoneOffsetMinutes: Int = TEHRAN_OFFSET_MINUTES,
    ): JalaliDateTime {
        val localMs = epochMs + timeZoneOffsetMinutes.toLong() * MS_PER_MINUTE
        val epochDay = floorDiv(localMs, MS_PER_DAY)
        val msOfDay = localMs - epochDay * MS_PER_DAY

        val totalSeconds = (msOfDay / 1_000L).toInt()
        val hour = totalSeconds / 3600
        val minute = (totalSeconds % 3600) / 60
        val second = totalSeconds % 60

        val jDate = epochDayToJalali(epochDay)
        return JalaliDateTime(
            year = jDate.year,
            month = jDate.month,
            day = jDate.day,
            hour = hour,
            minute = minute,
            second = second,
        )
    }

    fun toEpochMs(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 0,
        minute: Int = 0,
        second: Int = 0,
        timeZoneOffsetMinutes: Int = TEHRAN_OFFSET_MINUTES,
    ): Long {
        val maxDay = daysInJalaliMonth(year, month)
        require(day in 1..maxDay) { "Invalid Jalali day $day for $year/$month (max $maxDay)" }
        require(hour in 0..23) { "Invalid hour: $hour" }
        require(minute in 0..59) { "Invalid minute: $minute" }
        require(second in 0..59) { "Invalid second: $second" }

        val epochDay = jalaliToEpochDay(year, month, day)
        val localMs = epochDay * MS_PER_DAY +
            hour * 3_600_000L +
            minute * 60_000L +
            second * 1_000L
        return localMs - timeZoneOffsetMinutes.toLong() * MS_PER_MINUTE
    }

    /**
     * Converts Jalali date to Unix epoch day (1970-01-01 == 0) using 33-year Birashk cycle
     * anchored at 1349-01-01 == 79, valid across modern centuries (1244..1472+ SH).
     */
    fun jalaliToEpochDay(year: Int, month: Int, day: Int): Long {
        val maxDay = daysInJalaliMonth(year, month)
        require(day in 1..maxDay) { "Invalid Jalali date: $year/$month/$day" }

        var days = JALALI_1349_EPOCH_DAY
        if (year >= JALALI_BASE_YEAR) {
            // Fast 33-year cycle jump (each 33-year cycle has 8 leap years = 12053 days)
            val diffYears = year - JALALI_BASE_YEAR
            val cycles = diffYears / 33
            val remYears = diffYears % 33
            days += cycles.toLong() * 12_053L
            for (i in 0 until remYears) {
                days += daysInJalaliYear(JALALI_BASE_YEAR + i)
            }
        } else {
            val diffYears = JALALI_BASE_YEAR - year
            val cycles = diffYears / 33
            val remYears = diffYears % 33
            days -= cycles.toLong() * 12_053L
            for (i in 1..remYears) {
                days -= daysInJalaliYear(JALALI_BASE_YEAR - i)
            }
        }

        for (m in 1 until month) {
            days += daysInJalaliMonth(year, m)
        }
        days += (day - 1).toLong()
        return days
    }

    fun epochDayToJalali(epochDay: Long): JalaliDate {
        var rem = epochDay - JALALI_1349_EPOCH_DAY
        var year = JALALI_BASE_YEAR

        if (rem >= 0L) {
            val cycles = rem / 12_053L
            year += (cycles * 33L).toInt()
            rem -= cycles * 12_053L
            while (true) {
                val yDays = daysInJalaliYear(year)
                if (rem < yDays) break
                rem -= yDays
                year++
            }
        } else {
            val cycles = (-rem) / 12_053L
            year -= (cycles * 33L).toInt()
            rem += cycles * 12_053L
            while (rem < 0L) {
                year--
                rem += daysInJalaliYear(year)
            }
        }

        var dayOfYear = rem.toInt() + 1
        var month = 1
        while (month <= 12) {
            val mDays = daysInJalaliMonth(year, month)
            if (dayOfYear <= mDays) break
            dayOfYear -= mDays
            month++
        }

        return JalaliDate(year = year, month = month, day = dayOfYear)
    }

    private fun floorDiv(a: Long, b: Long): Long {
        var q = a / b
        if ((a xor b) < 0L && q * b != a) {
            q--
        }
        return q
    }
}
