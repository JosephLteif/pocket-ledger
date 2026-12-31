package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerSnapshotsEngine
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerPresentationBridgeTest {
    @Test
    fun categoryBridgeUsesSharedOrderingAndBreadcrumbs() {
        val categories = listOf(
            LedgerCategoryEntity("z", "Travel"),
            LedgerCategoryEntity("grandchild", "Coffee", "child"),
            LedgerCategoryEntity("child", "Cafe", "food"),
            LedgerCategoryEntity("food", "Food"),
        )
        val sections = categoryPickerSectionsForAndroid(categories)
        assertEquals(listOf("Food", "Travel"), sections.map { it.title })
        assertEquals(listOf("food", "child", "grandchild"), sections.first().entries.map { it.categoryId })
        val nodes = categories.associate { it.id to CategoryNode(it.id, it.name, it.parentId) }
        assertEquals("Food › Cafe", categoryBreadcrumbForAndroid("grandchild", nodes))
    }

    @Test
    fun transactionBridgeUsesSharedFiltersAndPeriodBounds() {
        val cash = LedgerAccount("cash", "Wallet", "USD", 0)
        val categories = mapOf("food" to CategoryNode("food", "Food"), "cafe" to CategoryNode("cafe", "Cafe", "food"))
        val coffee = LedgerEntry("coffee", cash.id, 500, true, "Morning coffee", 1L, categoryId = "cafe")
        val dinner = LedgerEntry("dinner", cash.id, 2400, true, "Dinner", 2L, categoryId = "food")
        val filtered = filterEntriesWithPresentation(
            listOf(coffee, dinner),
            TxFilterState(query = "coffee", type = TxTypeFilter.EXPENSE, period = TxPeriodPreset.ALL_TIME, categoryId = "cafe"),
            mapOf(cash.id to cash), categories,
        )
        assertEquals(listOf(coffee), filtered)
        assertFalse(filterEntriesWithPresentation(
            listOf(coffee), TxFilterState(period = TxPeriodPreset.ALL_TIME, needsReceiptOnly = true),
            mapOf(cash.id to cash), categories, setOf(coffee.id),
        ).any { it.id == coffee.id })
    }

    @Test
    fun attentionBridgeCountsUncategorizedTransfersSchedulesAndBudgetPace() {
        val now = LocalDate.of(2026, 12, 31)
        val nowMillis = now.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli().toDouble()
        val usd = LedgerAccount("usd", "Cash", "USD", 0)
        val eur = LedgerAccount("eur", "Euro", "EUR", 0)
        val counts = dashboardAttentionCountsForAndroid(
            attentionEntries(usd, eur), listOf(usd, eur), attentionSchedules(usd, now), attentionBudgets(),
            nowMillis, nowMillis + 30.0 * 24 * 60 * 60 * 1000,
        )
        assertEquals(1L, counts.uncategorizedExpenses)
        assertEquals(1L, counts.transfersNeedingReview)
        assertEquals(2L, counts.overdueSchedules)
        assertEquals(1L, counts.pausedOverdueSchedules)
        assertEquals(1L, counts.dueSchedules)
        assertEquals(2L, counts.overLimitBudgets)
        assertEquals(2L, counts.projectedOverLimitBudgets)
        assertEquals(1L, counts.nearLimitBudgets)
    }

    @Test
    fun scheduledProjectionBridgeProjectsThirtyDaysAndFindsFirstShortfall() {
        val today = LocalDate.of(2026, 12, 1)
        val cash = LedgerAccount("cash", "Wallet", "USD", 0)
        val schedule = schedule("weekly", cash.id, today.plusDays(1), enabled = true).copy(
            frequency = "WEEKLY", amountMinor = 600, isExpense = true,
        )
        val projection = scheduledProjectionForAndroid(listOf(schedule), mapOf(cash.id to cash), mapOf(cash.id to 1_000L), today)
        assertEquals(-3_000L, projection.totalsByCurrency.single().amountMinorUnits)
        assertEquals(5L, projection.totalsByCurrency.single().entryCount)
        assertEquals(today.plusDays(8).toEpochMillis(), projection.firstProjectedShortfalls.single().dateEpochMillis, 0.0)
    }

    @Test
    fun budgetBridgeUsesSharedPaceAndStatusMetrics() {
        val item = BudgetUiItem("food", "Food", "USD", 10_000, 7_000, "food", 10_000, false)
        val metrics = budgetSummaryMetricsForAndroid(item, YearMonth.of(2026, 12), LocalDate.of(2026, 12, 20))
        assertEquals(3_000L, metrics.remainingMinorUnits)
        assertEquals(70L, metrics.percentUsed)
        assertEquals(10_850L, metrics.projectedMinorUnits)
        assertEquals(11L, metrics.daysLeft)
        assertFalse(metrics.isOverBudget)
        assertTrue(metrics.isProjectedOverBudget)
        assertEquals("projected-over", metrics.status)
    }

    private fun schedule(id: String, accountId: String, date: LocalDate, enabled: Boolean) = LedgerScheduleEntity(
        id = id,
        accountId = accountId,
        amountMinor = 100,
        isExpense = true,
        note = "",
        frequency = "DAILY",
        nextYear = date.year,
        nextMonth = date.monthValue,
        nextDay = date.dayOfMonth,
        isEnabled = enabled,
    )

    private fun attentionEntries(usd: LedgerAccount, eur: LedgerAccount) = listOf(
        LedgerEntry("uncategorized", usd.id, 100, true, "", 1L),
        LedgerEntry("transfer-out", usd.id, 100, true, "", 2L, isTransfer = true, transactionId = "transfer"),
        LedgerEntry("transfer-in", eur.id, 90, false, "", 2L, isTransfer = true, transactionId = "transfer"),
    )

    private fun attentionSchedules(usd: LedgerAccount, today: LocalDate) = listOf(
        schedule("overdue", usd.id, today.minusDays(1), true),
        schedule("paused", usd.id, today.minusDays(2), false),
        schedule("due", usd.id, today.plusDays(5), true),
    )

    private fun attentionBudgets() = listOf(
        LedgerSnapshotsEngine.computeBudgetSummaryMetrics(120, 100, 20, 30),
        LedgerSnapshotsEngine.computeBudgetSummaryMetrics(50, 100, 10, 30),
        LedgerSnapshotsEngine.computeBudgetSummaryMetrics(90, 100, 28, 30),
    )

    private fun LocalDate.toEpochMillis() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli().toDouble()
}
