package com.josephlteif.pocketledger.shared

data class CalendarDate(
    val year: Int,
    val month: Int,
    val day: Int,
)

enum class RecurrenceFrequency {
    ONCE,
    DAILY,
    WEEKLY,
    MONTHLY,
    YEARLY,
}

enum class MonthlyRecurrenceRule {
    DAY_OF_MONTH,
    LAST_DAY_OF_MONTH,
}

object LedgerSchedules {
    /** Returns the number of days in a Gregorian calendar month (1-indexed 1..12). */
    fun daysInMonth(year: Int, month: Int): Int {
        require(month in 1..12) { "Month must be in 1..12, got $month" }
        return when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> error("Unreachable month: $month")
        }
    }

    /**
     * Computes the next scheduled calendar date after [after] matching Swift
     * ScheduleFrequency.nextDate semantics. Returns null for ONCE or invalid/out-of-range dates.
     */
    fun nextDate(
        after: CalendarDate,
        frequency: RecurrenceFrequency,
        monthlyDay: Int? = null,
        monthlyRule: MonthlyRecurrenceRule = MonthlyRecurrenceRule.DAY_OF_MONTH,
    ): CalendarDate? {
        if (!isValidDate(after)) return null
        return when (frequency) {
            RecurrenceFrequency.ONCE -> null
            RecurrenceFrequency.DAILY -> addDays(after, 1)
            RecurrenceFrequency.WEEKLY -> addDays(after, 7)
            RecurrenceFrequency.MONTHLY -> nextMonthlyDate(after, monthlyDay, monthlyRule)
            RecurrenceFrequency.YEARLY -> nextYearlyDate(after)
        }
    }

    private fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    private fun isValidDate(date: CalendarDate): Boolean =
        date.month in 1..12 && date.day in 1..daysInMonth(date.year, date.month)

    private fun addDays(date: CalendarDate, days: Int): CalendarDate? {
        var year = date.year
        var month = date.month
        var day = date.day + days
        while (true) {
            val maxDay = daysInMonth(year, month)
            if (day <= maxDay) return CalendarDate(year, month, day)
            day -= maxDay
            if (month == 12) {
                if (year == Int.MAX_VALUE) return null
                year += 1
                month = 1
            } else {
                month += 1
            }
        }
    }

    private fun nextMonthlyDate(
        after: CalendarDate,
        monthlyDay: Int?,
        monthlyRule: MonthlyRecurrenceRule,
    ): CalendarDate? {
        val nextYear = if (after.month == 12) {
            if (after.year == Int.MAX_VALUE) return null
            after.year + 1
        } else {
            after.year
        }
        val nextMonth = if (after.month == 12) 1 else after.month + 1
        val maxDay = daysInMonth(nextYear, nextMonth)
        val targetDay = when (monthlyRule) {
            MonthlyRecurrenceRule.DAY_OF_MONTH -> (monthlyDay ?: after.day).coerceIn(1, maxDay)
            MonthlyRecurrenceRule.LAST_DAY_OF_MONTH -> maxDay
        }
        return CalendarDate(nextYear, nextMonth, targetDay)
    }

    private fun nextYearlyDate(after: CalendarDate): CalendarDate? {
        if (after.year == Int.MAX_VALUE) return null
        val nextYear = after.year + 1
        val maxDay = daysInMonth(nextYear, after.month)
        return CalendarDate(nextYear, after.month, after.day.coerceIn(1, maxDay))
    }
}
