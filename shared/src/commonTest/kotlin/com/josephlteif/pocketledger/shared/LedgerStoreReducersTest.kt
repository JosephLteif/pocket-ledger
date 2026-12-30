package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerStoreReducersTest {
    @Test
    fun validatesCategoryParentsAgainstMissingSelfAndAncestorCycles() {
        val nodes = mapOf(
            "root" to category("root"),
            "child" to category("child", parent = "root"),
        )
        assertTrue(LedgerStoreReducers.validateCategoryParent("new", "root", nodes))
        assertTrue(LedgerStoreReducers.validateCategoryParent("child", null, nodes))
        assertFalse(LedgerStoreReducers.validateCategoryParent("root", "missing", nodes))
        assertFalse(LedgerStoreReducers.validateCategoryParent("root", "root", nodes))
        assertFalse(LedgerStoreReducers.validateCategoryParent("root", "child", nodes))
    }

    @Test
    fun normalizesCategoryNamesAndRejectsOnlyDuplicateSiblings() {
        val categories = listOf(category("food", " Food "), category("travel", "Travel", "other"))
        assertEquals("Food", LedgerStoreReducers.normalizeCategoryName("  Food\n"))
        assertTrue(LedgerStoreReducers.hasDuplicateCategorySiblingName("new", null, "food", categories))
        assertFalse(LedgerStoreReducers.hasDuplicateCategorySiblingName("food", null, "FOOD", categories))
        assertFalse(LedgerStoreReducers.hasDuplicateCategorySiblingName("new", "root", "Food", categories))
    }

    @Test
    fun validatesAccountNamesOpeningBalancesAndArchiveRules() {
        assertEquals("Cash", LedgerStoreReducers.normalizeAccountName(" Cash "))
        assertTrue(LedgerStoreReducers.validateAccountName("Cash"))
        assertFalse(LedgerStoreReducers.validateAccountName(" \n"))
        assertTrue(LedgerStoreReducers.validateAccountOpeningBalance("USD", "USD"))
        assertFalse(LedgerStoreReducers.validateAccountOpeningBalance("USD", "EUR"))
        assertTrue(LedgerStoreReducers.canArchiveAccount(true, true))
        assertFalse(LedgerStoreReducers.canArchiveAccount(false, true))
        assertTrue(LedgerStoreReducers.canArchiveAccount(false, false))
    }

    @Test
    fun accountDeletionUsesReferenceCountsAndRequiresCascadeConfirmation() {
        assertTrue(LedgerStoreReducers.canDeleteAccount(true, 0, 0, 0, false))
        assertFalse(LedgerStoreReducers.canDeleteAccount(false, 0, 0, 0, true))
        assertFalse(LedgerStoreReducers.canDeleteAccount(true, 1, 0, 0, false))
        assertTrue(LedgerStoreReducers.canDeleteAccount(true, 1, 2, 1, true))
        assertFalse(LedgerStoreReducers.canDeleteAccount(true, -1, 0, 0, true))
    }

    @Test
    fun validatesBudgetInputAndLimitChangeBoundaries() {
        assertTrue(LedgerStoreReducers.validateBudgetInput(true, 1, "USD", "USD"))
        assertFalse(LedgerStoreReducers.validateBudgetInput(false, 1, "USD", "USD"))
        assertFalse(LedgerStoreReducers.validateBudgetInput(true, 0, "USD", "USD"))
        assertFalse(LedgerStoreReducers.validateBudgetInput(true, 1, "USD", "EUR"))
        assertTrue(LedgerStoreReducers.validateBudgetLimitChange(1, "USD", "USD", true, true, true, false))
        assertFalse(LedgerStoreReducers.validateBudgetLimitChange(1, "USD", "USD", false, true, true, false))
        assertFalse(LedgerStoreReducers.validateBudgetLimitChange(1, "USD", "USD", true, false, true, false))
        assertFalse(LedgerStoreReducers.validateBudgetLimitChange(0, "USD", "USD", true, true, true, false))
        assertFalse(LedgerStoreReducers.validateBudgetLimitChange(1, "USD", "EUR", true, true, true, false))
        assertFalse(LedgerStoreReducers.validateBudgetLimitChange(1, "USD", "USD", true, true, false, false))
        assertFalse(LedgerStoreReducers.validateBudgetLimitChange(1, "USD", "USD", true, true, true, true))
    }

    @Test
    fun savingsValidationDelegatesChangedBalancesToLedgerSavings() {
        assertTrue(savingsInput(saved = 1_500, previous = 1_000))
        assertTrue(savingsInput(saved = 500, previous = 1_000))
        assertTrue(savingsInput(saved = 0, previous = 100))
        assertTrue(savingsInput(saved = 250, previous = 200, previousCurrency = "EUR"))
        assertFalse(savingsInput(name = " "))
        assertFalse(savingsInput(target = 0))
        assertFalse(savingsInput(saved = -1, previous = null))
        assertFalse(savingsInput(targetCurrency = "EUR"))
        assertTrue(savingsInput(saved = 0, previous = null))
    }

    @Test
    fun validatesExchangeRateAndSymmetricPairReplacement() {
        assertEquals("1.25", LedgerStoreReducers.normalizeExchangeRateText(" 1.25 "))
        assertTrue(LedgerStoreReducers.validateExchangeRate("USD", "EUR", " 1.25 "))
        assertFalse(LedgerStoreReducers.validateExchangeRate("USD", "USD", "1"))
        assertFalse(LedgerStoreReducers.validateExchangeRate("USD", "EUR", "0"))
        assertFalse(LedgerStoreReducers.validateExchangeRate("USD", "EUR", "-1"))
        assertFalse(LedgerStoreReducers.validateExchangeRate("USD", "EUR", "bad"))
        assertTrue(LedgerStoreReducers.isSameExchangeRatePair("USD", "EUR", "EUR", "USD"))
        assertFalse(LedgerStoreReducers.isSameExchangeRatePair("USD", "EUR", "USD", "LBP"))
    }

    @Test
    fun resolvesTransactionDefaultsInPriorityOrder() {
        val accounts = listOf(
            TransactionDefaultAccount("archived", "EUR", true),
            TransactionDefaultAccount("cash", "USD", false),
            TransactionDefaultAccount("travel", "EUR", false),
        )
        assertEquals("archived", LedgerStoreReducers.defaultAccountId("archived", null, null, "USD", accounts))
        assertEquals("travel", LedgerStoreReducers.defaultAccountId(null, "travel", "cash", "USD", accounts))
        assertEquals("travel", LedgerStoreReducers.defaultAccountId(null, null, "travel", "EUR", accounts))
        assertEquals("cash", LedgerStoreReducers.defaultAccountId(null, null, "archived", "USD", accounts))
        assertEquals("EUR", LedgerStoreReducers.defaultCurrency("travel", "USD", accounts))
        assertEquals("LBP", LedgerStoreReducers.defaultCurrency("missing", "LBP", accounts))
        assertNull(LedgerStoreReducers.defaultAccountId(null, null, null, null, emptyList()))
    }

    @Test
    fun resolvesCategoryDefaultsInPriorityOrder() {
        val categories = listOf(category("root"), category("child", parent = "root"), category("archived", archived = true))
        assertEquals("source", LedgerStoreReducers.defaultCategoryId(true, "source", true, "scheduled", null, categories))
        assertEquals("scheduled", LedgerStoreReducers.defaultCategoryId(false, null, true, "scheduled", null, categories))
        assertNull(LedgerStoreReducers.defaultCategoryId(true, null, true, "scheduled", null, categories))
        assertEquals("child", LedgerStoreReducers.defaultCategoryId(false, null, false, null, "child", categories))
        assertEquals("child", LedgerStoreReducers.defaultCategoryId(false, null, false, null, "archived", categories))
        assertNull(LedgerStoreReducers.defaultCategoryId(false, null, false, null, null, emptyList()))
    }

    @Test
    fun validatesScheduleDueAndAdvanceRules() {
        assertTrue(LedgerStoreReducers.isScheduleOccurrenceDue(true, 10.0, 10.0))
        assertFalse(LedgerStoreReducers.isScheduleOccurrenceDue(false, 0.0, 10.0))
        assertFalse(LedgerStoreReducers.isScheduleOccurrenceDue(true, 11.0, 10.0))
        assertNull(LedgerStoreReducers.nextScheduleOccurrence(CalendarDate(2024, 1, 31), RecurrenceFrequency.ONCE, 31, MonthlyRecurrenceRule.DAY_OF_MONTH))
        assertEquals(CalendarDate(2024, 2, 29), LedgerStoreReducers.nextScheduleOccurrence(CalendarDate(2024, 1, 31), RecurrenceFrequency.MONTHLY, 31, MonthlyRecurrenceRule.DAY_OF_MONTH))
        assertEquals(CalendarDate(2024, 3, 31), LedgerStoreReducers.nextScheduleOccurrence(CalendarDate(2024, 2, 1), RecurrenceFrequency.MONTHLY, 1, MonthlyRecurrenceRule.LAST_DAY_OF_MONTH))
        assertNull(LedgerStoreReducers.nextScheduleOccurrence(CalendarDate(2024, 2, 30), RecurrenceFrequency.DAILY, 30, MonthlyRecurrenceRule.DAY_OF_MONTH))
    }

    @Test
    fun validatesLoanPaymentAndResolveGuards() {
        assertTrue(LedgerStoreReducers.canRecordLoanPayment(1_000, 200, 800))
        assertFalse(LedgerStoreReducers.canRecordLoanPayment(1_000, 200, 801))
        assertFalse(LedgerStoreReducers.canRecordLoanPayment(1_000, 200, 0))
        assertTrue(LedgerStoreReducers.canResolveLoans(listOf(1_000), listOf(200), 1))
        assertFalse(LedgerStoreReducers.canResolveLoans(listOf(1_000), listOf(1_000), 1))
        assertFalse(LedgerStoreReducers.canResolveLoans(listOf(-1_000), listOf(0), 1))
        assertFalse(LedgerStoreReducers.canResolveLoans(listOf(1_000), emptyList(), 1))
    }

    private fun category(id: String, name: String = id, parent: String? = null, archived: Boolean = false) =
        CategoryNode(id = id, name = name, parentId = parent, isArchived = archived)

    private fun savingsInput(
        name: String = "Travel",
        target: Long = 10_000,
        saved: Long = 500,
        targetCurrency: String = "USD",
        savedCurrency: String = "USD",
        previous: Long? = 100,
        previousCurrency: String = savedCurrency,
    ) = LedgerStoreReducers.validateSavingsGoalInput(
        name, target, targetCurrency, saved, savedCurrency, previous, previousCurrency
    )
}
