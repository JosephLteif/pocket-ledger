package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class LedgerAnalyticsEngineTest {
    private val categories = listOf(
        CategoryNode("food", "Food"),
        CategoryNode("dining", "Dining", parentId = "food"),
        CategoryNode("hidden", "Hidden", parentId = "food", includeInTotals = false),
        CategoryNode(LedgerCategories.BALANCE_ADJUSTMENT_ID, "Balance adjustment", includeInTotals = false),
    ).associateBy { it.id }

    @Test
    fun movementTotalFiltersAccountsAndConvertsCurrencies() {
        val movements = listOf(
            AnalyticsMovement("cash", "USD", 1_000L),
            AnalyticsMovement("hidden", "USD", 500L, includeInTotals = false),
            AnalyticsMovement("lbp", "LBP", 895_000L),
            AnalyticsMovement("eur", "EUR", 500L),
        )
        assertEquals(2_000L, LedgerAnalyticsEngine.movementTotal(movements, "USD", ExchangeRateSpec("USD", "LBP", "89500")))
    }

    @Test
    fun expenseAmountsKeepSplitsAndSubtractRefundsByCategory() {
        val transaction = AnalyticsTransaction(
            isExpense = true, dateEpochMillis = 10.0, categoryId = "food",
            outflows = listOf(AnalyticsMovement("a", "USD", 1_000L), AnalyticsMovement("b", "USD", 500L, categoryId = "dining")),
            inflows = listOf(AnalyticsMovement("a", "USD", 200L), AnalyticsMovement("a", "USD", 100L, categoryId = "dining")),
        )
        assertEquals(
            mapOf<String?, Long>("food" to 800L, "dining" to 400L),
            LedgerAnalyticsEngine.expenseAmountsByCategory(transaction, "USD", categories).associate { it.categoryId to it.minorUnits },
        )
    }

    @Test
    fun expenseAmountsSkipExcludedAccountsCategoriesAndInvalidConversions() {
        val transaction = AnalyticsTransaction(
            isExpense = true, dateEpochMillis = 10.0, categoryId = "food",
            outflows = listOf(
                AnalyticsMovement("a", "USD", 100L),
                AnalyticsMovement("b", "USD", 200L, includeInTotals = false),
                AnalyticsMovement("c", "USD", 300L, categoryId = "hidden"),
                AnalyticsMovement("d", "EUR", 400L),
            ),
            inflows = emptyList(),
        )
        assertEquals(listOf(CategoryExpenseAmount("food", 100L)), LedgerAnalyticsEngine.expenseAmountsByCategory(transaction, "USD", categories))
    }

    @Test
    fun expenseAmountsConvertOutflowsAndRefundsToTargetCurrency() {
        val transaction = AnalyticsTransaction(
            isExpense = true, dateEpochMillis = 10.0, categoryId = "food",
            outflows = listOf(AnalyticsMovement("a", "LBP", 895_000L)),
            inflows = listOf(AnalyticsMovement("a", "LBP", 89_500L)),
            exchangeRate = ExchangeRateSpec("USD", "LBP", "89500"),
        )
        assertEquals(
            listOf(CategoryExpenseAmount("food", 900L)),
            LedgerAnalyticsEngine.expenseAmountsByCategory(transaction, "USD", categories),
        )
    }

    @Test
    fun refundUsesFirstOutflowCategoryWhenTransactionHasNoCategory() {
        val transaction = AnalyticsTransaction(
            isExpense = true, dateEpochMillis = 10.0, categoryId = null,
            outflows = emptyList(), inflows = listOf(AnalyticsMovement("a", "USD", 100L)),
            refundCategoryId = "dining",
        )
        assertEquals(
            listOf(CategoryExpenseAmount("dining", -100L)),
            LedgerAnalyticsEngine.expenseAmountsByCategory(transaction, "USD", categories),
        )
    }

    @Test
    fun expenseAmountsRetainUncategorizedNet() {
        val transaction = AnalyticsTransaction(
            isExpense = true, dateEpochMillis = 10.0, categoryId = null,
            outflows = listOf(AnalyticsMovement("a", "USD", 400L)),
            inflows = listOf(AnalyticsMovement("a", "USD", 100L)),
        )
        assertEquals(
            listOf(CategoryExpenseAmount(null, 300L)),
            LedgerAnalyticsEngine.expenseAmountsByCategory(transaction, "USD", categories),
        )
    }

    @Test
    fun adjustmentOverrideOnlyChangesTheAdjustmentCategory() {
        val transaction = AnalyticsTransaction(
            isExpense = true, dateEpochMillis = 0.0, categoryId = LedgerCategories.BALANCE_ADJUSTMENT_ID,
            outflows = listOf(AnalyticsMovement("a", "USD", 700L)), inflows = emptyList(),
        )
        assertEquals(emptyList<CategoryExpenseAmount>(), LedgerAnalyticsEngine.expenseAmountsByCategory(transaction, "USD", categories))
        assertEquals(700L, LedgerAnalyticsEngine.netExpenseAmount(transaction, "USD", categories, true))
    }

    @Test
    fun netExpenseIsZeroForNonExpensesAndClampsNetRefunds() {
        val refund = AnalyticsTransaction(true, 0.0, "food", emptyList(), listOf(AnalyticsMovement("a", "USD", 500L)))
        val income = refund.copy(isExpense = false)
        assertEquals(0L, LedgerAnalyticsEngine.netExpenseAmount(refund, "USD", categories))
        assertEquals(0L, LedgerAnalyticsEngine.netExpenseAmount(income, "USD", categories))
    }

    @Test
    fun loanAccountBalanceFiltersCurrencyLoanTypeAndInclusion() {
        val accounts = listOf(
            AnalyticsAccount("loan", "USD", true, true, false, 1_000L),
            AnalyticsAccount("excluded", "USD", true, false, false, 2_000L),
            AnalyticsAccount("cash", "USD", false, true, false, 3_000L),
            AnalyticsAccount("eur", "EUR", true, true, false, 4_000L),
            AnalyticsAccount("fallback", "USD", true, true, false, 500L),
            AnalyticsAccount("archived", "USD", true, true, true, 700L),
        )
        assertEquals(1_750L, LedgerAnalyticsEngine.loanAccountBalance(accounts, mapOf("loan" to 1_250L), "USD"))
    }

    @Test
    fun categorySpentForRangeRollsUpDescendantsAndHonorsInclusiveBounds() {
        val transactions = listOf(
            AnalyticsTransaction(true, 100.0, "food", listOf(AnalyticsMovement("a", "USD", 1_000L)), emptyList()),
            AnalyticsTransaction(true, 150.0, "dining", listOf(AnalyticsMovement("a", "USD", 500L)), emptyList()),
            AnalyticsTransaction(true, 200.0, "dining", emptyList(), listOf(AnalyticsMovement("a", "USD", 200L))),
            AnalyticsTransaction(true, 201.0, "food", listOf(AnalyticsMovement("a", "USD", 9_000L)), emptyList()),
            AnalyticsTransaction(false, 150.0, "food", listOf(AnalyticsMovement("a", "USD", 8_000L)), emptyList()),
        )
        assertEquals(1_300L, LedgerAnalyticsEngine.categorySpentForRange(transactions, "food", "USD", categories, startEpochMillis = 100.0, endEpochMillis = 200.0))
    }
}
