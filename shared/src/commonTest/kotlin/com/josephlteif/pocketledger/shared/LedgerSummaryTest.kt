package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerSummaryTest {
    @Test
    fun summarizesCurrencySeparatedCashFlowExcludingTransfersAndExcludedAccounts() {
        val movements = listOf(
            CashFlowMovement("USD", 2_500L, isOutflow = false),
            CashFlowMovement("USD", 1_235L, isOutflow = true),
            CashFlowMovement("USD", 1_500L, isOutflow = true, isTransfer = true),
            CashFlowMovement("USD", 1_500L, isOutflow = false, isTransfer = true),
            CashFlowMovement("USD", 9_999L, isOutflow = true, includeInTotals = false),
            CashFlowMovement("EUR", 8_050L, isOutflow = false),
            CashFlowMovement("EUR", 1_050L, isOutflow = true),
            CashFlowMovement("LBP", 1_500_000L, isOutflow = true),
        )

        val summary = LedgerSummary.cashFlowByCurrency(movements)
        assertEquals(
            linkedMapOf<String, CurrencyCashFlow?>(
                "USD" to CurrencyCashFlow("USD", 2_500L, 1_235L, 1_265L),
                "EUR" to CurrencyCashFlow("EUR", 8_050L, 1_050L, 7_000L),
                "LBP" to CurrencyCashFlow("LBP", 0L, 1_500_000L, -1_500_000L),
            ),
            summary,
        )
    }

    @Test
    fun isolatesOverflowPerCurrency() {
        val summary = LedgerSummary.cashFlowByCurrency(
            listOf(
                CashFlowMovement("USD", Long.MAX_VALUE, isOutflow = false),
                CashFlowMovement("USD", 1L, isOutflow = false),
                CashFlowMovement("EUR", 500L, isOutflow = false),
            ),
        )
        assertNull(summary["USD"])
        assertEquals(CurrencyCashFlow("EUR", 500L, 0L, 500L), summary["EUR"])
    }
}
