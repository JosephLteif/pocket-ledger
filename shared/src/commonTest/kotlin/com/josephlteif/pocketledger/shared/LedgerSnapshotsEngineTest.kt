package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerSnapshotsEngineTest {
    private val categories = listOf(
        CategoryNode("food", "Food"),
        CategoryNode("dining", "Dining", parentId = "food"),
        CategoryNode("other", "Other"),
    ).associateBy { it.id }

    @Test
    fun metricsSnapshotFiltersIntervalAndBuildsCategoryAccountAndActivityBreakdowns() {
        val transactions = listOf(
            expense(
                "food-1", 50.0, "food",
                listOf(move("cash", "USD", 700, "food"), move("card", "USD", 300, "dining")),
                listOf(move("card", "USD", 100, "dining")),
            ),
            expense("other-1", 70.0, "other", listOf(move("cash", "USD", 400, "other"))),
            SnapshotTransaction("income-1", "income", 80.0, "food", emptyList(), listOf(move("cash", "USD", 500, "food"))),
            SnapshotTransaction("transfer-1", "transfer", 90.0, null, listOf(move("cash", "USD", 50)), listOf(move("card", "USD", 50))),
            expense("outside", 101.0, "other", listOf(move("cash", "USD", 9_000, "other"))),
        )

        val result = LedgerSnapshotsEngine.computeMetricsSnapshot(
            transactions, listOf(SnapshotAccount("cash", "Cash"), SnapshotAccount("card", "Card")),
            categories, 0.0, 100.0, "USD",
        )

        assertEquals(listOf("food-1", "other-1", "income-1", "transfer-1"), result.filteredTransactionIds)
        assertEquals(500L, result.incomeMinorUnits)
        assertEquals(1_300L, result.expensesMinorUnits)
        assertEquals(mapOf("expense" to 2L, "income" to 1L, "transfer" to 1L), result.activityCounts.associate { it.key to it.count })
        assertEquals(listOf("food", "other"), result.categorySnapshots.map { it.categoryId })
        assertEquals(listOf(900L, 400L), result.categorySnapshots.map { it.amountMinorUnits })
        assertEquals(listOf("cash", "card"), result.accountSnapshots.map { it.accountId })
        assertEquals(listOf(1_100L, 200L), result.accountSnapshots.map { it.amountMinorUnits })
        assertEquals(mapOf("USD" to 1_300L), result.spendingByCurrency.associate { it.currency to it.amountMinorUnits })
    }

    @Test
    fun metricsSnapshotKeepsNativeCurrencyTotalsAndConvertsSelectedCurrencyAmounts() {
        val transaction = expense(
            "lbp", 10.0, null, listOf(move("cash", "LBP", 895_000)),
            rate = ExchangeRateSpec("USD", "LBP", "895"),
        )
        val result = LedgerSnapshotsEngine.computeMetricsSnapshot(
            listOf(transaction), listOf(SnapshotAccount("cash", "Cash")), emptyMap(), 0.0, 20.0, "USD",
        )

        assertEquals(100_000L, result.expensesMinorUnits)
        assertEquals(100_000L, result.accountSnapshots.single().amountMinorUnits)
        assertEquals(895_000L, result.spendingByCurrency.single().amountMinorUnits)
        assertEquals("LBP", result.spendingByCurrency.single().currency)
    }

    @Test
    fun metricsSnapshotCategorySelectionIncludesDescendantsAndFiltersSplitMovements() {
        val transaction = expense(
            "split",
            10.0,
            null,
            listOf(move("cash", "USD", 300, "dining"), move("cash", "USD", 500, "other")),
        )

        val result = LedgerSnapshotsEngine.computeMetricsSnapshot(
            listOf(transaction), listOf(SnapshotAccount("cash", "Cash")), categories,
            0.0, 20.0, "USD", selectedCategoryId = "food",
        )

        assertEquals(300L, result.expensesMinorUnits)
        assertEquals(listOf("food"), result.categorySnapshots.map { it.categoryId })
        assertEquals(300L, result.accountSnapshots.single().amountMinorUnits)
    }

    @Test
    fun scheduledProjectionsAggregateByDateCurrencyAndFindFirstShortfall() {
        val result = LedgerSnapshotsEngine.computeScheduledProjections(
            listOf(
                ScheduledProjectionChange(10.0, "USD", -500L),
                ScheduledProjectionChange(20.0, "USD", -600L),
                ScheduledProjectionChange(20.0, "USD", 50L),
                ScheduledProjectionChange(15.0, "EUR", -1L),
            ),
            listOf(SnapshotCurrencyTotal("USD", 1_000L), SnapshotCurrencyTotal("EUR", 0L)),
        )

        assertEquals(2, result.changesByDateAndCurrency.count { it.currency == "USD" })
        assertEquals(-500L, result.changesByDateAndCurrency.first().amountMinorUnits)
        assertEquals(-1_050L, result.totalsByCurrency.single { it.currency == "USD" }.amountMinorUnits)
        assertEquals(3L, result.totalsByCurrency.single { it.currency == "USD" }.entryCount)
        assertEquals(mapOf("EUR" to 15.0, "USD" to 20.0), result.firstProjectedShortfalls.associate { it.currency to it.dateEpochMillis })
    }

    @Test
    fun attentionCountsCoverTransactionsSchedulesAndBudgetStates() {
        val transactions = listOf(
            expense("uncategorized", 1.0, null, listOf(move("included", "USD", 10))),
            expense("excluded-account", 2.0, null, listOf(move("excluded", "USD", 10, include = false))),
            SnapshotTransaction("cross-transfer", "transfer", 3.0, null, listOf(move("a", "USD", 10)), listOf(move("b", "LBP", 10))),
            SnapshotTransaction("same-transfer", "transfer", 4.0, null, listOf(move("a", "USD", 10)), listOf(move("b", "USD", 10))),
        )
        val schedules = listOf(
            SnapshotScheduleStatus(50.0, false, "monthly", false, false),
            SnapshotScheduleStatus(70.0, true, "daily", false, false),
            SnapshotScheduleStatus(40.0, false, "once", true, false),
            SnapshotScheduleStatus(90.0, false, "weekly", false, true),
            SnapshotScheduleStatus(150.0, true, "monthly", false, false),
        )
        val budgets = listOf(
            LedgerSnapshotsEngine.computeBudgetSummaryMetrics(1_200, 1_000, 30, 30),
            LedgerSnapshotsEngine.computeBudgetSummaryMetrics(850, 1_000, 30, 30),
            LedgerSnapshotsEngine.computeBudgetSummaryMetrics(400, 1_000, 30, 30),
        )

        val result = LedgerSnapshotsEngine.computeAttentionCounts(transactions, schedules, budgets, 100.0, 200.0)

        assertEquals(1L, result.uncategorizedExpenses)
        assertEquals(1L, result.transfersNeedingReview)
        assertEquals(2L, result.overdueSchedules)
        assertEquals(1L, result.pausedOverdueSchedules)
        assertEquals(1L, result.dueSchedules)
        assertEquals(1L, result.overLimitBudgets)
        assertEquals(1L, result.projectedOverLimitBudgets)
        assertEquals(1L, result.nearLimitBudgets)
    }

    @Test
    fun budgetSummaryCalculatesRemainingProjectionProgressAndStatus() {
        val metrics = LedgerSnapshotsEngine.computeBudgetSummaryMetrics(
            spentMinorUnits = 800L,
            allowanceMinorUnits = 1_000L,
            elapsedDay = 10L,
            daysInMonth = 20L,
        )

        assertEquals(200L, metrics.remainingMinorUnits)
        assertEquals(1_600L, metrics.projectedMinorUnits)
        assertEquals(0.8, metrics.ratio)
        assertFalse(metrics.isOverBudget)
        assertTrue(metrics.isProjectedOverBudget)
        assertFalse(metrics.isNearLimit)
        assertEquals(80L, metrics.percentUsed)
        assertEquals(10L, metrics.daysLeft)
        assertEquals("projected-over", metrics.status)
    }

    @Test
    fun subcategoryBreakdownAggregatesDirectChildrenOnly() {
        val tree = listOf(
            CategoryNode("food", "Food"),
            CategoryNode("dining", "Dining", parentId = "food"),
            CategoryNode("coffee", "Coffee", parentId = "dining"),
            CategoryNode("groceries", "Groceries", parentId = "food"),
        ).associateBy { it.id }
        val transactions = listOf(
            expense("t1", 10.0, "coffee", listOf(move("cash", "USD", 400, "coffee"))),
            expense("t2", 20.0, "dining", listOf(move("cash", "USD", 600, "dining"))),
            expense("t3", 30.0, "groceries", listOf(move("cash", "USD", 700, "groceries"))),
            expense("t4", 40.0, "food", listOf(move("cash", "USD", 900, "food"))),
        )

        val breakdown = LedgerSnapshotsEngine.computeSubcategoryBreakdown(
            transactions = transactions,
            parentCategoryId = "food",
            targetCurrency = "USD",
            startEpochMillis = 0.0,
            endEpochMillis = 100.0,
            categoriesById = tree,
        )

        assertEquals(listOf("dining", "groceries"), breakdown.map { it.categoryId })
        assertEquals(listOf(1_000L, 700L), breakdown.map { it.amountMinorUnits })
        assertEquals(listOf(2L, 1L), breakdown.map { it.count })
    }

    @Test
    fun budgetTotalsExcludeSubcategoryBudgetsAndDeduplicateRootSpending() {
        val rows = listOf(
            BudgetTotalRow("food", "Food", "USD", 600L, 1_000L),
            BudgetTotalRow("dining", "Food / Dining", "USD", 250L, 400L),
            BudgetTotalRow("other", "Other", "USD", 300L, 500L),
            BudgetTotalRow("food", "Food", "USD", 600L, 200L),
        )

        val totals = LedgerSnapshotsEngine.computeBudgetTotals(rows, listOf("USD", "EUR"), categories)

        assertEquals(1, totals.size)
        val usd = totals.single()
        assertEquals("USD", usd.currency)
        assertEquals(900L, usd.spentMinorUnits)
        assertEquals(1_700L, usd.allowanceMinorUnits)
        assertTrue(usd.includesSubcategories)
    }

    private fun expense(
        id: String,
        date: Double,
        categoryId: String?,
        outflows: List<AnalyticsMovement>,
        inflows: List<AnalyticsMovement> = emptyList(),
        rate: ExchangeRateSpec? = null,
    ) = SnapshotTransaction(id, "expense", date, categoryId, outflows, inflows, rate)

    private fun move(
        account: String,
        currency: String,
        amount: Long,
        categoryId: String? = null,
        include: Boolean = true,
    ) = AnalyticsMovement(account, currency, amount, include, categoryId)
}
