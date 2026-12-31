package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.CategoryNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerMetricsEngineBridgeTest {
    private val cash = LedgerAccount("cash", "Cash", "USD", 0L)
    private val euro = LedgerAccount("euro", "Euro account", "EUR", 0L)
    private val food = CategoryNode("food", "Food")

    @Test
    fun snapshotAdapterUsesSharedMetricsByCurrency() {
        val entries = sampleEntries()
        val snapshots = computeLedgerMetricsSnapshots(entries, listOf(cash, euro), mapOf(food.id to food), 1_000.0, 2_000.0, false)
        val usd = requireNotNull(snapshots.byCurrency["USD"])
        val eur = requireNotNull(snapshots.byCurrency["EUR"])

        assertEquals(4, ledgerMetricsSnapshotTransactions(entries, listOf(cash, euro)).size)
        assertEquals(1_200L, usd.incomeMinorUnits)
        assertEquals(900L, usd.expensesMinorUnits)
        assertEquals(300L, eur.expensesMinorUnits)
        assertEquals(900L, usd.categorySnapshots.single().amountMinorUnits)
        assertEquals(900L, usd.accountSnapshots.single().amountMinorUnits)
        assertEquals(900L, usd.spendingByCurrency.single().amountMinorUnits)
        assertEquals(2L, snapshots.activity.activityCounts.single { it.key == "expense" }.count)
        assertEquals(1L, snapshots.activity.activityCounts.single { it.key == "transfer" }.count)
    }

    @Test
    fun pdfReportBuilderUsesSnapshotCurrencySummariesAndBreakdowns() {
        val snapshots = computeLedgerMetricsSnapshots(sampleEntries(), listOf(cash, euro), mapOf(food.id to food), 1_000.0, 2_000.0, false)
        val report = buildLedgerMetricsPdfReport("January 2026", "ALL", snapshots.byCurrency, emptyList())

        assertEquals("January 2026", report.periodLabel)
        assertEquals(2, report.summaries.size)
        assertEquals(1_200L, report.summaries.single { it.currency == "USD" }.incomeMinorUnits)
        assertEquals(900L, report.summaries.single { it.currency == "USD" }.expensesMinorUnits)
        assertTrue(report.topCategories.any { it.currency == "USD" && it.title == "Food" && it.amountMinorUnits == 900L })
        assertTrue(report.accounts.any { it.currency == "USD" && it.title == "Cash" && it.amountMinorUnits == 900L })
    }

    private fun sampleEntries() = listOf(
        LedgerEntry("meal-a", cash.id, 700L, true, "Lunch", 1_000L, categoryId = food.id, transactionId = "meal"),
        LedgerEntry("meal-b", cash.id, 200L, true, "Coffee", 1_000L, categoryId = food.id, transactionId = "meal"),
        LedgerEntry("salary", cash.id, 1_200L, false, "Salary", 1_100L, categoryId = food.id, transactionId = "salary"),
        LedgerEntry("euro-expense", euro.id, 300L, true, "Meal", 1_200L, categoryId = food.id),
        LedgerEntry("transfer-out", cash.id, 500L, true, "Transfer", 1_300L, isTransfer = true, transactionId = "transfer"),
        LedgerEntry("transfer-in", euro.id, 400L, false, "Transfer", 1_300L, isTransfer = true, transactionId = "transfer"),
    )
}
