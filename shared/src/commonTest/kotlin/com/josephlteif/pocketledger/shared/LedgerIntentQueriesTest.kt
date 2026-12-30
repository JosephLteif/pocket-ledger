package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerIntentQueriesTest {
    @Test
    fun spendingSummaryCountsIncludedExpensesAndRanksByAmount() {
        val transactions = listOf(
            expense("food", movement("food", 100), inflows = listOf(movement("food", 20))),
            expense("travel", movement("travel", 300)),
            expense("food", movement("food", 900, included = false)),
            AnalyticsTransaction(false, 0.0, "food", listOf(movement("food", 500)), emptyList()),
        )

        val summary = LedgerIntentQueries.spendingSummary(transactions, listOf("USD"), categories(), topN = 1)

        assertEquals(2, summary.expenseCount)
        assertEquals(380L, summary.currencyTotals.single().minorUnits)
        assertEquals("travel", summary.topCategories.single().categoryId)
        assertEquals(300L, summary.topCategories.single().minorUnits)
    }

    @Test
    fun spendingSummaryIncludesDescendantsAndHonorsTopLimitPerCurrency() {
        val transactions = listOf(
            expense("food", movement("groceries", 120)),
            expense("travel", movement("travel", 80)),
            expense("food", movement("food", 50)),
        )

        val summary = LedgerIntentQueries.spendingSummary(
            transactions, listOf("USD"), categories(), selectedCategoryId = "food", topN = 2,
        )

        assertEquals(2, summary.expenseCount)
        assertEquals(170L, summary.currencyTotals.single().minorUnits)
        assertEquals(listOf("groceries", "food"), summary.topCategories.map { it.categoryId })
    }

    @Test
    fun accountBalanceSummarySeparatesCurrencyAndExcludesUnavailableAccounts() {
        val accounts = listOf(
            AvailableBalanceAccount("USD", 1_000),
            AvailableBalanceAccount("USD", 250),
            AvailableBalanceAccount("USD", 700, isLoan = true),
            AvailableBalanceAccount("EUR", 500, includeInTotals = false),
            AvailableBalanceAccount("USD", 900, isArchived = true),
        )

        val totals = LedgerIntentQueries.accountBalanceSummary(accounts)

        assertEquals(listOf("USD"), totals.map { it.currency })
        assertEquals(1_250L, totals.single().minorUnits)
    }

    @Test
    fun budgetStatusReportsRemainingPercentAndOverspending() {
        val withinBudget = LedgerIntentQueries.budgetStatus(100, 75)!!
        val overBudget = LedgerIntentQueries.budgetStatus(100, 130)!!
        val noAllowance = LedgerIntentQueries.budgetStatus(0, 5)!!

        assertEquals(25L, withinBudget.remainingMinorUnits)
        assertEquals(75.0, withinBudget.percentUsed)
        assertFalse(withinBudget.isOverBudget)
        assertEquals(-30L, overBudget.remainingMinorUnits)
        assertEquals(130.0, overBudget.percentUsed)
        assertTrue(overBudget.isOverBudget)
        assertEquals(100.0, noAllowance.percentUsed)
        assertTrue(noAllowance.isOverBudget)
        assertNull(LedgerIntentQueries.budgetStatus(-1, 0))
    }

    @Test
    fun loanSummarySeparatesDirectionsAndCountsOnlyOpenLoans() {
        val loans = listOf(
            loan("lent", "USD", LoanDirection.LENT, 1_000, 200, overdue = true),
            loan("settled", "USD", LoanDirection.LENT, 500, 500, overdue = true),
            loan("borrowed-eur", "EUR", LoanDirection.BORROWED, 800, 300),
            loan("borrowed-usd", "USD", LoanDirection.BORROWED, 1_000, 0, overdue = true),
        )

        val summary = LedgerIntentQueries.loanSummary(loans)

        assertEquals(3, summary.openCount)
        assertEquals(2, summary.overdueCount)
        assertEquals(800L, summary.lentByCurrency.single().minorUnits)
        assertEquals(mapOf("EUR" to 500L, "USD" to 1_000L), summary.borrowedByCurrency.associate { it.currency to it.minorUnits })
    }

    @Test
    fun searchRanksExactFieldMatchesBeforePrefixesAndRequiresEveryToken() {
        val candidates = listOf(
            IntentSearchCandidate("prefix", "account", listOf("Coffee Shop")),
            IntentSearchCandidate("exact", "category", listOf("Coffee", "Popular")),
            IntentSearchCandidate("split", "loan", listOf("Coffee Transaction", "Shop")),
            IntentSearchCandidate("miss", "transaction", listOf("Tea")),
        )

        val ranked = LedgerIntentQueries.rankSearchResults("coffee", candidates, limit = 10)
        val multiToken = LedgerIntentQueries.rankSearchResults("coffee shop", candidates, limit = 10)

        assertEquals(listOf("exact", "prefix", "split"), ranked.map { it.id })
        assertEquals(listOf("prefix", "split"), multiToken.map { it.id })
        assertEquals("account", ranked[1].entityType)
        assertTrue(ranked[0].relevanceScore > ranked[1].relevanceScore)
        assertEquals(1, LedgerIntentQueries.rankSearchResults("coffee", candidates, limit = 1).size)
    }

    private fun categories() = mapOf(
        "food" to CategoryNode("food", "Food"),
        "groceries" to CategoryNode("groceries", "Groceries", parentId = "food"),
        "travel" to CategoryNode("travel", "Travel"),
    )

    private fun movement(categoryId: String, amount: Long, included: Boolean = true) =
        AnalyticsMovement("cash", "USD", amount, included, categoryId)

    private fun expense(
        categoryId: String,
        outflow: AnalyticsMovement,
        inflows: List<AnalyticsMovement> = emptyList(),
    ) = AnalyticsTransaction(true, 0.0, categoryId, listOf(outflow), inflows)

    private fun loan(
        id: String,
        currency: String,
        direction: LoanDirection,
        principal: Long,
        settled: Long,
        overdue: Boolean = false,
    ) = IntentLoanEntry(id, currency, direction, principal, settled, overdue)
}
