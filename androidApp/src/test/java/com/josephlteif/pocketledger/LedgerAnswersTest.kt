package com.josephlteif.pocketledger

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class LedgerAnswersTest {
    private val today = LocalDate.of(2028, 3, 10)
    private val ledger = LedgerSnapshot(
        accounts = listOf(LedgerAccount("a", "Wallet", "USD", 20000), LedgerAccount("b", "Bank", "EUR", 6000)),
        categories = listOf(LedgerCategoryEntity("c", "Food"), LedgerCategoryEntity("d", "Coffee", "c")),
        entries = listOf(
            LedgerEntry("old", "a", 125, true, "Latte", localDateToEpochMillis(today.minusMonths(1)), categoryId = "d"),
            LedgerEntry("new", "a", 500, true, "Sandwich", localDateToEpochMillis(today), categoryId = "c"),
            LedgerEntry("other", "b", 800, true, "Bus", localDateToEpochMillis(today)),
        ),
        budgets = listOf(LedgerBudgetEntity("b", "c", "USD", 2000)),
    )
    private fun ask(query: String) = requireNotNull(ledger.answerQuery(query, ledger.balances!!, today))

    @Test fun spendingScopesToPeriodAccountAndDescendants() {
        val result = ask("food spending in wallet last month")
        assertTrue(result.details.contains(formatCurrencyAmount(125, "USD")))
        assertFalse(result.details.contains(formatCurrencyAmount(500, "USD")))
        assertFalse(result.details.contains(formatCurrencyAmount(800, "EUR")))
    }

    @Test fun historyAndBalanceUseSelectedAccount() {
        val rows = ask("wallet history today").details
        assertTrue(rows.contains("Sandwich"))
        assertFalse(rows.contains("Latte") || rows.contains("Bus"))
        assertEquals(formatCurrencyAmount(19375, "USD"), ask("wallet balance").details)
    }

    @Test fun budgetsUseEffectiveAllowanceAndActualSpending() {
        val result = ask("budget summary")
        assertTrue(result.budget)
        assertTrue(result.details.contains(formatCurrencyAmount(1500, "USD")))
        assertNull(ledger.answerQuery("coffee", ledger.balances!!, today))
    }
}
