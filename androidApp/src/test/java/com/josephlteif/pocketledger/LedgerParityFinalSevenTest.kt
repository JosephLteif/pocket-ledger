package com.josephlteif.pocketledger

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LedgerParityFinalSevenTest {
    private val usdWallet = LedgerAccount("acc-usd", "Wallet", "USD", 10000)
    private val eurBank = LedgerAccount("acc-eur", "Euro Bank", "EUR", 5000)
    private val usdBank = LedgerAccount("acc-bank", "Checking", "USD", 20000)

    @Test
    fun editTransferUpdatesBothLegsAndImpliedRate() {
        val txId = "tx-transfer-1"
        val outLeg = LedgerEntry("e-out", usdWallet.id, 1000, true, "Transfer to Euro Bank", 1000L, isTransfer = true, transactionId = txId)
        val inLeg = LedgerEntry("e-in", eurBank.id, 900, false, "Transfer from Wallet", 1000L, isTransfer = true, transactionId = txId)
        val snapshot = LedgerSnapshot(accounts = listOf(usdWallet, eurBank, usdBank), entries = listOf(outLeg, inLeg))

        assertEquals("0.9", impliedTransferRateText(1000, "USD", 900, "EUR"))

        val updated = requireNotNull(
            applyTransferUpdate(snapshot, inLeg, usdBank, eurBank, 2000, 1800, "Rent wire", 2000L),
        )
        assertEquals(2, updated.updatedEntries.size)
        assertEquals(0, updated.deletedEntries.size)
        val nextOut = updated.snapshot.entries.first { it.id == outLeg.id }
        val nextIn = updated.snapshot.entries.first { it.id == inLeg.id }
        assertEquals(usdBank.id, nextOut.accountId)
        assertEquals(2000L, nextOut.amountMinor)
        assertEquals("Rent wire", nextOut.note)
        assertEquals(eurBank.id, nextIn.accountId)
        assertEquals(1800L, nextIn.amountMinor)
        assertEquals(2000L, nextIn.createdAt)
    }

    @Test
    fun editSplitTransactionUpdatesLegsAndPreservesReceipts() {
        val txId = "tx-split-1"
        val leg1 = LedgerEntry("e-1", usdWallet.id, 600, true, "Groceries", 1000L, transactionId = txId)
        val leg2 = LedgerEntry("e-2", usdBank.id, 400, true, "Groceries", 1000L, transactionId = txId)
        val receipt = LedgerReceiptEntity("r-1", leg2.id, "receipt.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        val snapshot = LedgerSnapshot(
            accounts = listOf(usdWallet, usdBank),
            entries = listOf(leg1, leg2),
            receipts = listOf(receipt),
        )

        // Collapse 2-leg split down to 1 leg -> leg2 deleted, receipt reassigned to leg1
        val reduced = requireNotNull(
            applySplitTransactionUpdate(
                snapshot,
                leg1,
                listOf(SplitLegInput(usdWallet, 1100, true, null)),
                "Updated groceries",
                2000L,
            ),
        )
        assertEquals(1, reduced.snapshot.entries.size)
        assertEquals(1100L, reduced.snapshot.entries.single().amountMinor)
        assertEquals(1, reduced.deletedEntries.size)
        assertEquals(leg1.id, reduced.snapshot.receipts.single().entryId)

        // Expand back to 2 legs
        val expanded = requireNotNull(
            applySplitTransactionUpdate(
                reduced.snapshot,
                reduced.snapshot.entries.single(),
                listOf(
                    SplitLegInput(usdWallet, 700, true, null),
                    SplitLegInput(usdBank, 500, true, null),
                ),
                "Split again",
                3000L,
            ),
        )
        assertEquals(2, expanded.snapshot.entries.size)
        assertEquals(1, expanded.insertedEntries.size)
        assertEquals(expanded.snapshot.entries[0].transactionId, expanded.snapshot.entries[1].transactionId)
        assertNotNull(expanded.snapshot.entries[0].transactionId)
    }

    @Test
    fun backupPreservesForeignCurrencyScheduleMetadataOnEdit() {
        val accId = "11111111-1111-4111-8111-111111111111"
        val schedId = "22222222-2222-4222-8222-222222222222"
        val moveId = "33333333-3333-4333-8333-333333333333"
        val archiveData = JSONObject().put(
            "scheduledTransactions",
            JSONArray().put(
                JSONObject()
                    .put("id", schedId)
                    .put("kind", "expense")
                    .put("note", "Streaming")
                    .put("frequency", "monthly")
                    .put("recurrenceDay", 5)
                    .put("nextRunDate", "2028-04-05T09:00:00Z")
                    .put("isEnabled", true)
                    .put("exchangeRate", JSONObject().put("baseCurrency", "EUR").put("quoteCurrency", "USD").put("quoteUnitsPerBaseUnit", 1.1))
                    .put("amountDue", JSONObject().put("currency", "EUR").put("minorUnits", 1000))
                    .put("changeAdjustment", JSONObject().put("currency", "EUR").put("minorUnits", 0))
                    .put("outflows", JSONArray().put(JSONObject().put("id", moveId).put("accountID", accId).put("money", JSONObject().put("currency", "EUR").put("minorUnits", 1000))))
                    .put("inflows", JSONArray()),
            ),
        )
        // User edited the amount from $11.00 (1100) to $22.00 (2200) and updated note
        val snapshot = LedgerSnapshot(
            accounts = listOf(LedgerAccount(accId, "USD Card", "USD", 50000)),
            entries = emptyList(),
            schedules = listOf(
                LedgerScheduleEntity(
                    id = schedId,
                    accountId = accId,
                    amountMinor = 2200,
                    isExpense = true,
                    note = "Streaming family",
                    frequency = "MONTHLY",
                    nextYear = 2028,
                    nextMonth = 4,
                    nextDay = 5,
                    isEnabled = true,
                ),
            ),
            archive = LedgerArchiveEntity(json = archiveData.toString()),
        )

        val exported = JSONObject(exportSnapshotAsV1Json(snapshot))
        val sched = exported.getJSONObject("data").getJSONArray("scheduledTransactions").getJSONObject(0)
        assertTrue(sched.has("exchangeRate"))
        assertTrue(sched.has("amountDue"))
        assertTrue(sched.has("changeAdjustment"))
        assertEquals("EUR", sched.getJSONObject("amountDue").getString("currency"))
        assertEquals(2000L, sched.getJSONObject("amountDue").getLong("minorUnits"))
        val outflowMoney = sched.getJSONArray("outflows").getJSONObject(0).getJSONObject("money")
        assertEquals("EUR", outflowMoney.getString("currency"))
        assertEquals(2000L, outflowMoney.getLong("minorUnits"))
    }

    @Test
    fun billScannerPrefersOverrideThenPrintedTotalThenSelectedItems() {
        // Printed total takes precedence over selected items when no override is set
        assertEquals(
            1250L,
            resolveBillTotalMinor(null, hasPrintedTotal = true, printedTotalMinor = 1250L, selectedItemsTotalMinor = 950L, currency = "USD"),
        )
        // Override takes precedence over printed total
        assertEquals(
            1500L,
            resolveBillTotalMinor("15.00", hasPrintedTotal = true, printedTotalMinor = 1250L, selectedItemsTotalMinor = 950L, currency = "USD"),
        )
        // Without printed total, selected items total is used
        assertEquals(
            950L,
            resolveBillTotalMinor(null, hasPrintedTotal = false, printedTotalMinor = null, selectedItemsTotalMinor = 950L, currency = "USD"),
        )
        // Line item override and quantity edits
        val item = BillLineItem(name = "Coffee", quantity = 3, unitPriceText = "2.50", lineTotalText = "7.50")
        assertEquals(750L, item.totalMinor("USD"))
        assertEquals(900L, item.copy(lineTotalOverrideText = "9.00").totalMinor("USD"))
    }

    @Test
    fun metricsCustomDateRangeBoundsCoverFullInclusiveDays() {
        val zone = ZoneId.of("UTC")
        val start = LocalDate.of(2028, 2, 10)
        val end = LocalDate.of(2028, 2, 20)
        val (fromMs, toMs) = metricsPeriodBounds(MetricsPeriod.CUSTOM, YearMonth.of(2028, 2), 2028, start, end, zone)
        assertEquals(start.atStartOfDay(zone).toInstant().toEpochMilli().toDouble(), fromMs, 0.0)
        assertEquals((end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L).toDouble(), toMs, 0.0)

        // Swapped dates still normalize cleanly
        val (revFrom, revTo) = metricsPeriodBounds(MetricsPeriod.CUSTOM, YearMonth.of(2028, 2), 2028, end, start, zone)
        assertEquals(fromMs, revFrom, 0.0)
        assertEquals(toMs, revTo, 0.0)
    }

    @Test
    fun upcomingCommitmentsQueryIncludesSplitScheduleLegsAndAccounts() {
        val today = LocalDate.of(2028, 3, 10)
        val extraJson = listOf(DraftMovement(eurBank.id, 400, true, null, false)).encodeMovements()
        val splitSchedule = LedgerScheduleEntity(
            id = "sched-split",
            accountId = usdWallet.id,
            amountMinor = 600,
            isExpense = true,
            note = "Shared utilities",
            frequency = "MONTHLY",
            nextYear = 2028,
            nextMonth = 3,
            nextDay = 15,
            isEnabled = true,
            movementsJson = extraJson,
        )
        val snapshot = LedgerSnapshot(accounts = listOf(usdWallet, eurBank), entries = emptyList(), schedules = listOf(splitSchedule))

        val allDue = requireNotNull(snapshot.answerQuery("upcoming commitments", snapshot.balances!!, today))
        assertTrue(allDue.details.contains(formatCurrencyAmount(600, "USD")))
        assertTrue(allDue.details.contains(formatCurrencyAmount(400, "EUR")))
        assertTrue(allDue.details.contains("Wallet"))
        assertTrue(allDue.details.contains("Euro Bank"))

        // Querying specifically by the secondary leg's account still finds the schedule
        val filtered = requireNotNull(snapshot.answerQuery("upcoming schedule for euro bank", snapshot.balances!!, today))
        assertTrue(filtered.details.contains("Shared utilities"))
    }

    @Test
    fun proTierPolicyMatchesIosFreeAndProRules() {
        assertTrue(PocketLedgerTierPolicy.accountTypeRequiresPro("investment"))
        assertTrue(PocketLedgerTierPolicy.accountTypeRequiresPro("physicalAsset"))
        assertFalse(PocketLedgerTierPolicy.accountTypeRequiresPro("cash"))

        assertTrue(PocketLedgerTierPolicy.canCreateAccount("cash", 4, hasPro = false))
        assertFalse(PocketLedgerTierPolicy.canCreateAccount("cash", 5, hasPro = false))
        assertFalse(PocketLedgerTierPolicy.canCreateAccount("investment", 1, hasPro = false))
        assertTrue(PocketLedgerTierPolicy.canCreateAccount("investment", 10, hasPro = true))

        assertTrue(PocketLedgerTierPolicy.canCreateBudget(4, hasPro = false))
        assertFalse(PocketLedgerTierPolicy.canCreateBudget(5, hasPro = false))
        assertFalse(PocketLedgerTierPolicy.canUseRollover(isAlreadyEnabled = false, hasPro = false))
        assertTrue(PocketLedgerTierPolicy.canUseRollover(isAlreadyEnabled = true, hasPro = false))

        assertFalse(PocketLedgerTierPolicy.canActivateSchedule(isEnabled = true, isAlreadyEnabled = false, enabledCount = 10, hasPro = false))
        assertTrue(PocketLedgerTierPolicy.canActivateSchedule(isEnabled = true, isAlreadyEnabled = true, enabledCount = 10, hasPro = false))

        val now = LocalDate.of(2028, 3, 15)
        assertTrue(PocketLedgerTierPolicy.canViewHistoricalPeriod(LocalDate.of(2027, 4, 1), isCalendarYear = false, now = now))
        assertFalse(PocketLedgerTierPolicy.canViewHistoricalPeriod(LocalDate.of(2027, 3, 1), isCalendarYear = false, now = now))
        assertTrue(PocketLedgerTierPolicy.canViewHistoricalPeriod(LocalDate.of(2028, 1, 1), isCalendarYear = true, now = now))
        assertFalse(PocketLedgerTierPolicy.canViewHistoricalPeriod(LocalDate.of(2027, 1, 1), isCalendarYear = true, now = now))
    }
}
