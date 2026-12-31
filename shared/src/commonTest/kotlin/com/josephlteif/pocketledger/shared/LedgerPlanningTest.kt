package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerPlanningTest {
    @Test fun datedLimitsAndRolloverAcrossNewYear() {
        val edits = mapOf(202612 to 200L, 202702 to 300L)
        val spending = mapOf(202611 to 60L, 202612 to 250L, 202701 to 50L)
        fun month(m: Int, rollover: Boolean = true) =
            LedgerBudgets.monthlyBudget(100, 202611, m, rollover, edits, spending)
        assertNull(month(202610))
        assertEquals(MonthlyBudget(202611, 100, 100, 60), month(202611))
        assertEquals(MonthlyBudget(202612, 200, 240, 250), month(202612))
        assertEquals(MonthlyBudget(202701, 200, 200, 50), month(202701))
        assertEquals(MonthlyBudget(202702, 300, 450, 0), month(202702))
        assertEquals(300L, month(202703, false)?.allowance)
        assertNull(LedgerBudgets.monthlyBudget(Long.MAX_VALUE, 202612, 202701, true, emptyMap(), emptyMap()))
        assertEquals(100L, LedgerBudgets.limitForMonth(100, 202611, edits))
        assertEquals(200L, LedgerBudgets.limitForMonth(100, 202612, edits))
        assertEquals(200L, LedgerBudgets.limitForMonth(100, 202701, edits))
        assertEquals(300L, LedgerBudgets.limitForMonth(100, 202702, edits))
        assertNull(LedgerBudgets.limitForMonth(-1, 202611, edits))
        assertNull(LedgerBudgets.limitForMonth(100, 202613, edits))
    }

    @Test fun partialPaymentsAndSavings() {
        assertEquals(90L, LedgerLoans.settledAfterPayment(100, 40, 50))
        assertNull(LedgerLoans.settledAfterPayment(100, 40, 61))
        assertNull(LedgerLoans.settledAfterPayment(Long.MAX_VALUE, 10, Long.MAX_VALUE))
        assertEquals(0L, LedgerSavings.balanceAfterChange(50, -50))
        assertEquals(60L, LedgerSavings.balanceAfterChange(50, 10))
        assertNull(LedgerSavings.balanceAfterChange(50, -51))
        assertNull(LedgerSavings.balanceAfterChange(Long.MAX_VALUE, 1))
        assertEquals(SavingsGoalProgress(0L, null), LedgerSavings.goalProgress(1_000L, 1_200L, 3))
        assertEquals(SavingsGoalProgress(500L, null), LedgerSavings.goalProgress(1_000L, 500L, null))
        assertEquals(SavingsGoalProgress(500L, 167L), LedgerSavings.goalProgress(1_000L, 500L, 3))
        assertEquals(SavingsGoalProgress(500L, 500L), LedgerSavings.goalProgress(1_000L, 500L, 0))
    }

    @Test fun decimalAssetValuation() {
        assertEquals(152L, LedgerConversion.assetValueMinor("1.5", 101))
        assertNull(LedgerConversion.assetValueMinor("-1.5", 101))
        assertNull(LedgerConversion.assetValueMinor("2", Long.MAX_VALUE))
    }
}
