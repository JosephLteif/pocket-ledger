package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LedgerLoansSchedulesTest {
    @Test
    fun outstandingHandlesPartialFullAndOverSettlement() {
        assertEquals(10_000L, LedgerLoans.outstandingMinorUnits(10_000L, 0L))
        assertEquals(3_500L, LedgerLoans.outstandingMinorUnits(10_000L, 6_500L))
        assertEquals(0L, LedgerLoans.outstandingMinorUnits(10_000L, 10_000L))
        assertEquals(0L, LedgerLoans.outstandingMinorUnits(10_000L, 12_500L))
        assertEquals(0L, LedgerLoans.outstandingMinorUnits(0L, 0L))
        assertEquals(Long.MAX_VALUE, LedgerLoans.outstandingMinorUnits(Long.MAX_VALUE, 0L))
        assertEquals(0L, LedgerLoans.outstandingMinorUnits(Long.MAX_VALUE, Long.MAX_VALUE))
    }

    @Test
    fun outstandingRejectsNegativeInputs() {
        assertNull(LedgerLoans.outstandingMinorUnits(-1L, 0L))
        assertNull(LedgerLoans.outstandingMinorUnits(1_000L, -1L))
        assertNull(LedgerLoans.outstandingMinorUnits(Long.MIN_VALUE, 0L))
    }

    @Test
    fun totalsByCurrencySeparatesDirectionAndPreservesOrder() {
        val loans = listOf(
            LoanRecord("1", "EUR", LoanDirection.LENT, 5_000L, 1_500L),
            LoanRecord("2", "USD", LoanDirection.BORROWED, 20_000L, 5_000L),
            LoanRecord("3", "USD", LoanDirection.LENT, 12_000L, 12_000L),
            LoanRecord("4", "EUR", LoanDirection.LENT, 4_000L, 1_000L),
            LoanRecord("5", "LBP", LoanDirection.BORROWED, 9_000_000L, 2_000_000L),
            LoanRecord("6", "USD", LoanDirection.BORROWED, 3_000L, 4_000L),
        )

        val lentTotals = LedgerLoans.totalsByCurrency(loans, LoanDirection.LENT)
        assertEquals(listOf("EUR", "USD"), lentTotals.keys.toList())
        assertEquals(6_500L, lentTotals["EUR"])
        assertEquals(0L, lentTotals["USD"])

        val borrowedTotals = LedgerLoans.totalsByCurrency(loans, LoanDirection.BORROWED)
        assertEquals(listOf("USD", "LBP"), borrowedTotals.keys.toList())
        assertEquals(15_000L, borrowedTotals["USD"])
        assertEquals(7_000_000L, borrowedTotals["LBP"])
    }

    @Test
    fun totalsByCurrencyPropagatesOverflowAndInvalidRecordsPerCurrency() {
        val loans = listOf(
            LoanRecord("1", "USD", LoanDirection.LENT, Long.MAX_VALUE, 0L),
            LoanRecord("2", "USD", LoanDirection.LENT, 1L, 0L),
            LoanRecord("3", "EUR", LoanDirection.LENT, 2_500L, 500L),
            LoanRecord("4", "LBP", LoanDirection.LENT, -100L, 0L),
        )

        val totals = LedgerLoans.totalsByCurrency(loans, LoanDirection.LENT)
        assertEquals(listOf("USD", "EUR", "LBP"), totals.keys.toList())
        assertNull(totals["USD"])
        assertEquals(2_000L, totals["EUR"])
        assertNull(totals["LBP"])
    }

    @Test
    fun daysInMonthFollowsGregorianLeapYearRules() {
        assertEquals(29, LedgerSchedules.daysInMonth(2024, 2))
        assertEquals(28, LedgerSchedules.daysInMonth(2025, 2))
        assertEquals(28, LedgerSchedules.daysInMonth(1900, 2))
        assertEquals(29, LedgerSchedules.daysInMonth(2000, 2))
        assertEquals(30, LedgerSchedules.daysInMonth(2025, 4))
        assertEquals(31, LedgerSchedules.daysInMonth(2025, 12))
        assertFailsWith<IllegalArgumentException> { LedgerSchedules.daysInMonth(2025, 0) }
        assertFailsWith<IllegalArgumentException> { LedgerSchedules.daysInMonth(2025, 13) }
    }

    @Test
    fun nextDateHandlesOnceAndDailyAcrossBoundaries() {
        assertNull(LedgerSchedules.nextDate(CalendarDate(2025, 1, 15), RecurrenceFrequency.ONCE))
        assertEquals(
            CalendarDate(2024, 2, 29),
            LedgerSchedules.nextDate(CalendarDate(2024, 2, 28), RecurrenceFrequency.DAILY),
        )
        assertEquals(
            CalendarDate(2024, 3, 1),
            LedgerSchedules.nextDate(CalendarDate(2024, 2, 29), RecurrenceFrequency.DAILY),
        )
        assertEquals(
            CalendarDate(2025, 3, 1),
            LedgerSchedules.nextDate(CalendarDate(2025, 2, 28), RecurrenceFrequency.DAILY),
        )
        assertEquals(
            CalendarDate(2026, 1, 1),
            LedgerSchedules.nextDate(CalendarDate(2025, 12, 31), RecurrenceFrequency.DAILY),
        )
    }

    @Test
    fun nextDateHandlesWeeklyAcrossMonthAndYearBoundaries() {
        assertEquals(
            CalendarDate(2024, 3, 3),
            LedgerSchedules.nextDate(CalendarDate(2024, 2, 25), RecurrenceFrequency.WEEKLY),
        )
        assertEquals(
            CalendarDate(2025, 3, 4),
            LedgerSchedules.nextDate(CalendarDate(2025, 2, 25), RecurrenceFrequency.WEEKLY),
        )
        assertEquals(
            CalendarDate(2026, 1, 4),
            LedgerSchedules.nextDate(CalendarDate(2025, 12, 28), RecurrenceFrequency.WEEKLY),
        )
    }

    @Test
    fun nextDateHandlesMonthlyDayClampingAndRecurrenceDay() {
        assertEquals(
            CalendarDate(2025, 2, 28),
            LedgerSchedules.nextDate(CalendarDate(2025, 1, 31), RecurrenceFrequency.MONTHLY),
        )
        assertEquals(
            CalendarDate(2024, 2, 29),
            LedgerSchedules.nextDate(CalendarDate(2024, 1, 31), RecurrenceFrequency.MONTHLY),
        )
        assertEquals(
            CalendarDate(2025, 3, 31),
            LedgerSchedules.nextDate(
                after = CalendarDate(2025, 2, 28),
                frequency = RecurrenceFrequency.MONTHLY,
                monthlyDay = 31,
            ),
        )
        assertEquals(
            CalendarDate(2025, 2, 1),
            LedgerSchedules.nextDate(
                after = CalendarDate(2025, 1, 15),
                frequency = RecurrenceFrequency.MONTHLY,
                monthlyDay = 0,
            ),
        )
    }

    @Test
    fun nextDateHandlesMonthlyLastDayRuleAndYearRollover() {
        assertEquals(
            CalendarDate(2025, 2, 28),
            LedgerSchedules.nextDate(
                after = CalendarDate(2025, 1, 15),
                frequency = RecurrenceFrequency.MONTHLY,
                monthlyRule = MonthlyRecurrenceRule.LAST_DAY_OF_MONTH,
            ),
        )
        assertEquals(
            CalendarDate(2024, 2, 29),
            LedgerSchedules.nextDate(
                after = CalendarDate(2024, 1, 10),
                frequency = RecurrenceFrequency.MONTHLY,
                monthlyDay = 10,
                monthlyRule = MonthlyRecurrenceRule.LAST_DAY_OF_MONTH,
            ),
        )
        assertEquals(
            CalendarDate(2026, 1, 31),
            LedgerSchedules.nextDate(CalendarDate(2025, 12, 31), RecurrenceFrequency.MONTHLY),
        )
    }

    @Test
    fun nextDateHandlesYearlyRolloverAndInvalidInputDates() {
        assertEquals(
            CalendarDate(2025, 2, 28),
            LedgerSchedules.nextDate(CalendarDate(2024, 2, 29), RecurrenceFrequency.YEARLY),
        )
        assertEquals(
            CalendarDate(2026, 7, 4),
            LedgerSchedules.nextDate(CalendarDate(2025, 7, 4), RecurrenceFrequency.YEARLY),
        )
        assertNull(LedgerSchedules.nextDate(CalendarDate(2025, 2, 29), RecurrenceFrequency.DAILY))
        assertNull(LedgerSchedules.nextDate(CalendarDate(2025, 13, 1), RecurrenceFrequency.MONTHLY))
        assertNull(LedgerSchedules.nextDate(CalendarDate(2025, 4, 31), RecurrenceFrequency.YEARLY))
    }

    @Test
    fun expenseSplitRemainderHandlesMultiPrincipalAndConvertedRefunds() {
        val rate = ExchangeRateSpec("USD", "LBP", "89500")
        assertEquals(
            2_000L,
            LedgerLoans.expenseSplitRemainder(
                paymentCurrency = "USD",
                paymentMinorUnits = 10_000L,
                principalCurrency = "USD",
                principalMinorUnits = listOf(3_000L, 4_000L),
                refunds = listOf(ExpenseSplitRefund("LBP", 895_000L)),
                exchangeRate = rate,
            ),
        )
        assertEquals(
            0L,
            LedgerLoans.expenseSplitRemainder("USD", 5_000L, "USD", listOf(5_000L), emptyList()),
        )
        assertNull(LedgerLoans.expenseSplitRemainder("USD", 5_000L, "EUR", listOf(1_000L), emptyList()))
        assertNull(LedgerLoans.expenseSplitRemainder("USD", 5_000L, "USD", emptyList(), emptyList()))
        assertNull(LedgerLoans.expenseSplitRemainder("USD", 5_000L, "USD", listOf(6_000L), emptyList()))
        assertNull(
            LedgerLoans.expenseSplitRemainder(
                "USD", 5_000L, "USD", listOf(4_000L), listOf(ExpenseSplitRefund("USD", 1_500L)),
            ),
        )
    }
}
