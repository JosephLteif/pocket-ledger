package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.CategoryNode
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerFinanceTest {
    private val cash = LedgerAccount("cash", "Bank", "USD", 5000)
    private val asset = LedgerAccount("asset", "Gold", "USD", 0, type = "physicalAsset", metalUnit = "gram")

    @Test fun purchaseThenPartialSaleAndFinalSale() {
        var ledger = LedgerSnapshot(listOf(asset, cash), emptyList())
        fun trade(sell: Boolean, quantity: String, amount: Long) {
            val trade = requireNotNull(ledger.assetTrade(AssetTradeRequest(asset.id, cash.id, sell, quantity, amount)))
            val legs = trade.entries.filter { it.isTransfer }
            assertEquals(2, legs.size)
            assertEquals(legs.first().transactionId, legs.last().transactionId)
            assertEquals(legs.first().amountMinor, legs.last().amountMinor)
            assertTrue(trade.entries.all { it.assetTradeId == legs.first().transactionId })
            ledger = ledger.copy(accounts = listOf(trade.account, cash), entries = trade.entries.asReversed() + ledger.entries)
        }
        trade(false, "2.5", 1000)
        assertEquals(mapOf(asset.id to 1000L, cash.id to 4000L), ledger.balances)
        trade(true, "0.50", 260)
        assertEquals("2", ledger.accounts.first().metalQuantity)
        assertEquals(mapOf(asset.id to 800L, cash.id to 4260L), ledger.balances)
        assertNull(ledger.assetTrade(AssetTradeRequest(asset.id, cash.id, true, "3", 1)))
        trade(true, "2", 760)
        assertNull(ledger.accounts.first().metalQuantity)
        assertEquals(mapOf(asset.id to 0L, cash.id to 5020L), ledger.balances)
    }

    @Test fun budgetScopeUsesMonthCategoryAndCurrency() {
        val eur = cash.copy(id = "eur", currency = "EUR")
        fun expense(id: String, date: String, account: LedgerAccount, amount: Long) = LedgerEntry(
            id, account.id, amount, true, "", LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            categoryId = "child",
        )
        val categories = mapOf("p" to CategoryNode("p", "Food"), "child" to CategoryNode("child", "Cafe", "p"))
        val ledger = LedgerSnapshot(
            accounts = listOf(cash, eur),
            entries = listOf(
                expense("1", "2026-12-31", cash, 45), expense("2", "2027-01-01", cash, 60),
                expense("3", "2027-01-02", eur, 20), expense("4", "2027-01-03", cash, 200).copy(isTransfer = true),
            ),
            budgets = listOf(LedgerBudgetEntity("b", "p", "USD", 100, true, 202612, 202702)),
            budgetLimits = listOf(LedgerBudgetLimitEntity("b", 202701, 120)),
        )
        fun monthly(month: Int) = ledger.monthlyBudgets(month, ledger.accounts.associateBy { it.id }, categories)
        assertTrue(monthly(202611).isEmpty())
        assertEquals(100L, monthly(202612).single().limitMinor)
        assertEquals(175L, monthly(202701).single().limitMinor)
        assertEquals(60L, monthly(202701).single().spentMinor)
        assertTrue(monthly(202702).isEmpty())
        val beforeEdit = ledger.copy(categories = listOf(
            LedgerCategoryEntity("p", "Food"), LedgerCategoryEntity("child", "Cafe", "p"),
        ))
        val frozen = beforeEdit.completedBudgetMonths(java.time.YearMonth.of(2027, 2))
        val edited = beforeEdit.copy(budgetHistory = frozen, entries = emptyList(), budgets = emptyList())
        assertEquals(2, frozen.size)
        val january = edited.monthlyBudgets(202701, emptyMap(), emptyMap()).single()
        assertEquals(120L, january.monthlyLimit)
        assertEquals(175L, january.limitMinor)
        assertEquals(60L, january.spentMinor)
        assertEquals("Food", january.categoryName)
        assertTrue(edited.completedBudgetMonths(java.time.YearMonth.of(2027, 3)).isEmpty())
    }
}
