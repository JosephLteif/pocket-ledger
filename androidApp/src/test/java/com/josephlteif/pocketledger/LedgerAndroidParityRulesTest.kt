package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.CalendarDate
import com.josephlteif.pocketledger.shared.LedgerStoreReducers
import com.josephlteif.pocketledger.shared.TransactionValidationError
import com.josephlteif.pocketledger.shared.ValidationAccountType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LedgerAndroidParityRulesTest {
    @Test
    fun transactionBridgeMapsEntriesAndRejectsInvalidMutations() {
        val account = LedgerAccount("a", "Cash", "USD", 0L)
        val category = LedgerCategoryEntity("c", "Food")
        val previous = LedgerSnapshot(listOf(account), emptyList(), listOf(category))
        val entry = LedgerEntry("e", "a", 500L, true, "Lunch", 1_000L, categoryId = "c")
        val next = previous.copy(entries = listOf(entry))

        assertEquals(ValidationAccountType.CASH, account.toValidationAccount().type)
        assertEquals("c", category.toValidationCategory().id)
        assertEquals(1, next.toValidationLedgerSnapshot().transactions.size)
        assertNull(changedTransactionValidationError(previous, next))
        assertEquals(
            TransactionValidationError.NON_POSITIVE_MOVEMENT,
            changedTransactionValidationError(previous, next.copy(entries = listOf(entry.copy(amountMinor = 0L)))),
        )
    }

    @Test
    fun transactionBridgeRequiresDistinctTransferAccounts() {
        val account = LedgerAccount("a", "Cash", "USD", 0L)
        val previous = LedgerSnapshot(listOf(account), emptyList())
        val entries = listOf(
            LedgerEntry("out", "a", 500L, true, "Transfer", 1_000L, isTransfer = true, transactionId = "tx"),
            LedgerEntry("in", "a", 500L, false, "Transfer", 1_000L, isTransfer = true, transactionId = "tx"),
        )

        assertEquals(TransactionValidationError.SAME_TRANSFER_ACCOUNT, changedTransactionValidationError(previous, previous.copy(entries = entries)))
    }

    @Test
    fun transactionBridgeUsesSavedExchangeRateForCrossCurrencyTransfers() {
        val accounts = listOf(LedgerAccount("usd", "USD", "USD", 0L), LedgerAccount("eur", "EUR", "EUR", 0L))
        val rate = LedgerExchangeRateEntity("USD-EUR", "USD", "EUR", "0.9")
        val previous = LedgerSnapshot(accounts, emptyList(), exchangeRates = listOf(rate))
        val entries = listOf(
            LedgerEntry("out", "usd", 100L, true, "Transfer", 1_000L, isTransfer = true, transactionId = "tx"),
            LedgerEntry("in", "eur", 90L, false, "Transfer", 1_000L, isTransfer = true, transactionId = "tx"),
        )

        assertNull(changedTransactionValidationError(previous, previous.copy(entries = entries)))
    }

    @Test
    fun categoryAndAccountReducersCoverAndroidInputs() {
        val nodes = listOf(
            LedgerCategoryEntity("root", "Food").toCategoryNode(),
            LedgerCategoryEntity("child", "Lunch", "root").toCategoryNode(),
        )
        assertEquals("Lunch", LedgerStoreReducers.normalizeCategoryName(" Lunch "))
        assertFalse(LedgerStoreReducers.validateCategoryParent("root", "child", nodes.associateBy { it.id }))
        assertTrue(LedgerStoreReducers.hasDuplicateCategorySiblingName(null, "root", " lunch ", nodes))
        assertEquals("Cash", LedgerStoreReducers.normalizeAccountName(" Cash "))
        assertTrue(LedgerStoreReducers.validateAccountName("Cash"))
        assertFalse(LedgerStoreReducers.validateAccountName("  "))
        assertFalse(LedgerStoreReducers.validateAccountOpeningBalance("USD", "EUR"))
        assertFalse(LedgerStoreReducers.canArchiveAccount(false, true))
        assertTrue(LedgerStoreReducers.canArchiveAccount(true, true))
    }

    @Test
    fun budgetAndSavingsReducersEnforceAmountsAndCurrencies() {
        assertTrue(LedgerStoreReducers.validateBudgetInput(true, 10_000L, "USD", "USD"))
        assertFalse(LedgerStoreReducers.validateBudgetInput(false, 10_000L, "USD", "USD"))
        assertTrue(LedgerStoreReducers.validateBudgetLimitChange(5_000L, "USD", "USD", true, true, true, false))
        assertFalse(LedgerStoreReducers.validateBudgetLimitChange(5_000L, "USD", "EUR", true, true, true, false))
        assertTrue(LedgerStoreReducers.validateSavingsGoalInput("Trip", 100_000L, "USD", 0L, "USD", null, null))
        assertFalse(LedgerStoreReducers.validateSavingsGoalInput("Trip", 100_000L, "USD", 0L, "EUR", null, null))
    }

    @Test
    fun exchangeRateReducersNormalizeAndMatchPairs() {
        assertEquals("0.92", LedgerStoreReducers.normalizeExchangeRateText(" 0.92 "))
        assertTrue(LedgerStoreReducers.validateExchangeRate("USD", "EUR", "0.92"))
        assertFalse(LedgerStoreReducers.validateExchangeRate("USD", "USD", "1"))
        assertTrue(LedgerStoreReducers.isSameExchangeRatePair("USD", "EUR", "EUR", "USD"))
    }

    @Test
    fun scheduleAndLoanReducersUseSharedOccurrenceAndSettlementRules() {
        val schedule = LedgerScheduleEntity("s", "a", 100L, true, "Rent", "MONTHLY", 2026, 1, 31, monthlyRule = "lastDayOfMonth")
        val occurrence = LocalDate.of(2026, 1, 31).atStartOfDay(ZoneId.systemDefault()).toEpochSecond().toDouble()
        assertTrue(schedule.isOccurrenceDue(occurrence))
        assertFalse(schedule.copy(isEnabled = false).isOccurrenceDue(occurrence))
        assertEquals(CalendarDate(2026, 2, 28), schedule.nextOccurrence())
        assertTrue(LedgerStoreReducers.canRecordLoanPayment(10_000L, 2_000L, 1_000L))
        assertFalse(LedgerStoreReducers.canRecordLoanPayment(10_000L, 9_000L, 2_000L))
        assertTrue(LedgerStoreReducers.canResolveLoans(listOf(10_000L), listOf(2_000L), 1))
        assertFalse(LedgerStoreReducers.canResolveLoans(listOf(10_000L), listOf(10_000L), 1))
    }

    @Test
    fun accountDeleteBridgeRequiresExistenceAndConfirmationForHistory() {
        val account = LedgerAccount("a", "Cash", "USD", 0L)
        val empty = LedgerSnapshot(listOf(account), emptyList())
        val withHistory = empty.copy(entries = listOf(LedgerEntry("e", "a", 100L, true, "Lunch", 1L)))

        assertTrue(empty.canDeleteAccount("a", false))
        assertFalse(empty.canDeleteAccount("missing", true))
        assertFalse(withHistory.canDeleteAccount("a", false))
        assertTrue(withHistory.canDeleteAccount("a", true))
    }

    @Test
    fun capitalizeDateTextCapitalizesMonthNamesAcrossLocales() {
        assertEquals("Décembre 2026", capitalizeDateText("décembre 2026", java.util.Locale.FRENCH))
        assertEquals("31 Décembre 2026", capitalizeDateText("31 décembre 2026", java.util.Locale.FRENCH))
        assertEquals("1 Janv. 2027 at 2:40 pm", capitalizeDateText("1 janv. 2027 at 2:40 pm", java.util.Locale.FRENCH))
        assertEquals("December 2026", capitalizeDateText("december 2026", java.util.Locale.US))
    }

    @Test
    fun onDeviceAiStatusHidesWhenUnavailable() {
        assertTrue(isOnDeviceAiStatusSupported(com.google.mlkit.genai.common.FeatureStatus.AVAILABLE))
        assertTrue(isOnDeviceAiStatusSupported(com.google.mlkit.genai.common.FeatureStatus.DOWNLOADABLE))
        assertFalse(isOnDeviceAiStatusSupported(com.google.mlkit.genai.common.FeatureStatus.UNAVAILABLE))
    }
}
