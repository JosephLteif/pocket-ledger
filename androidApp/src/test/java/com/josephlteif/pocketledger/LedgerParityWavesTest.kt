package com.josephlteif.pocketledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class LedgerParityWavesTest {

    @Test
    fun customDateRangeFiltersInclusively() {
        val acc = LedgerAccount("a1", "Cash", "USD", 0L)
        val jan10 = localDateToEpochMillis(LocalDate.of(2026, 1, 10))
        val jan15 = localDateToEpochMillis(LocalDate.of(2026, 1, 15))
        val jan20 = localDateToEpochMillis(LocalDate.of(2026, 1, 20))
        val entries = listOf(
            LedgerEntry("e1", "a1", 100L, true, "Before", jan10),
            LedgerEntry("e2", "a1", 200L, true, "Inside", jan15),
            LedgerEntry("e3", "a1", 300L, true, "After", jan20),
        )
        val state = TxFilterState(
            period = TxPeriodPreset.CUSTOM,
            customStartMillis = localDateToEpochMillis(LocalDate.of(2026, 1, 12)),
            customEndMillis = localDateToEpochMillis(LocalDate.of(2026, 1, 18)),
        )
        val result = filterLedgerEntries(entries, state, mapOf("a1" to acc), emptyMap())
        assertEquals(listOf("e2"), result.map { it.id })
    }

    @Test
    fun csvExportFormatsSignedAmountsAndEscapesNotes() {
        val acc = LedgerAccount("a1", "Wallet", "USD", 0L)
        val cat = LedgerCategoryEntity("c1", "Food")
        val entry = LedgerEntry("e1", "a1", 1250L, true, "Coffee, \"latte\"", localDateToEpochMillis(LocalDate.of(2026, 3, 5)), categoryId = "c1")
        val csv = exportEntriesAsCsv(LedgerSnapshot(listOf(acc), listOf(entry), listOf(cat)))
        assertTrue(csv.contains("Date,Type,Account,Currency,Amount,Category,Note"))
        assertTrue(csv.contains("Expense,Wallet,USD,-12.50,Food,\"Coffee, \"\"latte\"\"\""))
    }

    @Test
    fun mergeSnapshotsDeduplicatesByIdAndPreservesExisting() {
        val a1 = LedgerAccount("a1", "Cash Local", "USD", 1000L)
        val a1Incoming = LedgerAccount("a1", "Cash Incoming", "USD", 9999L)
        val a2 = LedgerAccount("a2", "Bank", "EUR", 5000L)
        val current = LedgerSnapshot(accounts = listOf(a1), entries = emptyList())
        val incoming = LedgerSnapshot(accounts = listOf(a1Incoming, a2), entries = emptyList())
        val merged = mergeSnapshots(current, incoming)
        assertEquals(2, merged.accounts.size)
        assertEquals("Cash Local", merged.accounts.first { it.id == "a1" }.name)
        assertEquals("Bank", merged.accounts.first { it.id == "a2" }.name)
    }

    @Test
    fun backupMergeRejectsConflictingAccountTypeOrCurrency() {
        val account = LedgerAccount("a1", "Gold", "USD", 0L, type = "physicalAsset")
        val current = LedgerSnapshot(listOf(account), emptyList())
        for (conflict in listOf(account.copy(type = "cash"), account.copy(currency = "EUR"))) {
            val result = runCatching { mergeSnapshots(current, current.copy(accounts = listOf(conflict))) }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun backupMergeKeepsNewestMetalQuoteRegardlessOfImportOrder() {
        val old = LedgerMetalQuoteEntity("gold", "2000", 1L)
        val latest = LedgerMetalQuoteEntity("gold", "2300", 2L)
        val silver = LedgerMetalQuoteEntity("silver", "30", 2L)
        val first = LedgerSnapshot(emptyList(), emptyList(), metalQuotes = listOf(old, silver))
        val second = first.copy(metalQuotes = listOf(latest))
        val expected = setOf(latest, silver)
        assertEquals(expected, mergeSnapshots(first, second).metalQuotes.toSet())
        assertEquals(expected, mergeSnapshots(second, first).metalQuotes.toSet())
    }

    @Test
    fun goldApiPriceParsesAndConvertsToCurrencyPerGram() {
        val parsed = parseGoldApiPrice("""{"price":3110.34768,"currency":"USD"}""")
        assertEquals(BigDecimal("3110.34768"), parsed)

        val usdPerGram = convertUsdPerOzToCurrencyPerGram(parsed!!, "USD", emptyList())
        assertEquals(0, BigDecimal("100").compareTo(usdPerGram))

        val rates = listOf(LedgerExchangeRateEntity("USD-EUR", "USD", "EUR", "0.9"))
        val eurPerGram = convertUsdPerOzToCurrencyPerGram(parsed, "EUR", rates)
        assertEquals(0, BigDecimal("90").compareTo(eurPerGram))

        assertNull(convertUsdPerOzToCurrencyPerGram(parsed, "LBP", rates))
    }

    @Test
    fun reminderHourFormats12HourClock() {
        assertEquals("9:00 AM", formatReminderHour(9))
        assertEquals("12:00 PM", formatReminderHour(12))
        assertEquals("7:00 PM", formatReminderHour(19))
    }

    @Test
    fun expenseSplitRemainderAllowsLoanEqualToPaymentAfterReturnedMoney() {
        // Paid $35, got $25 returned, $10 lent -> $0 personal expense (valid)
        assertEquals(0L, computeExpenseSplitRemainderMinor(3_500L, 2_500L, listOf(1_000L)))
        // Paid $35, got $25 returned, $5 lent -> $5 personal expense
        assertEquals(500L, computeExpenseSplitRemainderMinor(3_500L, 2_500L, listOf(500L)))
        // Paid $35, got $25 returned, $10.01 lent -> invalid
        assertNull(computeExpenseSplitRemainderMinor(3_500L, 2_500L, listOf(1_001L)))
    }
}
