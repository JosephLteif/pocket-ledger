package com.josephlteif.pocketledger

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class LedgerBackupTest {
    private fun id() = UUID.randomUUID().toString()
    private val account = LedgerAccount(id(), "Cash", "USD", 10000)
    private val category = LedgerCategoryEntity(id(), "Food")
    private val entry = LedgerEntry(id(), account.id, 300, true, "Lunch", 1736500000250, categoryId = category.id)
    private val receipt = LedgerReceiptEntity(id(), entry.id, "lunch.jpg", "image/jpeg", byteArrayOf(1, 2, -1))
    private val budget = LedgerBudgetEntity(id(), category.id, "USD", 1200, true, 202501)
    private val snapshot = LedgerSnapshot(
        accounts = listOf(account),
        entries = listOf(entry),
        categories = listOf(category),
        receipts = listOf(receipt),
        budgets = listOf(budget),
        budgetLimits = listOf(LedgerBudgetLimitEntity(budget.id, 202502, 1300)),
        loans = listOf(LedgerLoanEntity(id(), "A", "USD", true, 1000, 200, startedAt = 1736500000000L)),
        savingsGoals = listOf(LedgerSavingsGoalEntity(id(), "Trip", "USD", 5000, 250, targetDate = 1767225600000L)),
        exchangeRates = listOf(LedgerExchangeRateEntity("USD-EUR", "USD", "EUR", "0.933")),
        templates = listOf(LedgerTemplateEntity(id(), "Lunch", account.id, 300, true, "Café", categoryId = category.id)),
        schedules = listOf(LedgerScheduleEntity(id(), account.id, 300, true, "Lunch", "MONTHLY", 2026, 1, 31, true, category.id, 31, "dayOfMonth")),
        loanContacts = listOf(LedgerLoanContactEntity(id(), "A")),
    )

    @Test fun preservesScheduleRunTimeAndReminderAfterEditingImportedBackup() {
        val timed = snapshot.schedules.single().copy(minuteOfDay = 781, reminderTiming = "oneHourBefore")
        val imported = requireNotNull(parseV1BackupJson(exportSnapshotAsV1Json(snapshot.copy(schedules = listOf(timed)))))
        assertEquals(timed, imported.schedules.single())
        val edited = timed.copy(minuteOfDay = 997, reminderTiming = null)
        val restored = requireNotNull(parseV1BackupJson(exportSnapshotAsV1Json(imported.copy(schedules = listOf(edited)))))
        assertEquals(edited, restored.schedules.single())
    }

    @Test fun transferScheduleAndSplitTemplateRoundTripAndPostAllLegs() {
        val second = LedgerAccount(id(), "Bank", "USD", 0)
        val transfer = DraftMovement(second.id, 300, false, null, true)
        val split = DraftMovement(second.id, 150, true, category.id, false)
        val source = snapshot.copy(
            accounts = listOf(account, second),
            schedules = listOf(snapshot.schedules.single().copy(categoryId = null, movementsJson = listOf(transfer).encodeMovements())),
            templates = listOf(snapshot.templates.single().copy(movementsJson = listOf(split).encodeMovements())),
        )
        val restored = requireNotNull(parseV1BackupJson(exportSnapshotAsV1Json(source)))
        assertEquals(listOf(transfer), restored.schedules.single().movementsJson.extraMovements())
        assertEquals(listOf(split), restored.templates.single().movementsJson.extraMovements())
        val record = restored.schedules.single().recordOccurrence(1736500000250)
        assertEquals(2, record.entries.size)
        assertTrue(record.entries.all { it.isTransfer && it.transactionId == record.entry.transactionId })
        assertEquals(listOf(true, false), record.entries.map { it.isExpense })
        assertEquals(listOf(account.id, second.id), record.entries.map { it.accountId })
        assertEquals(2, record.entries.map { it.id }.distinct().size)
        assertEquals(restored.schedules, parseV1BackupJson(exportSnapshotAsV1Json(restored))?.schedules)
    }

    @Test fun archiveCanExceedIndividualReceiptLimit() {
        val json = JSONObject(exportSnapshotAsV1Json(snapshot))
        json.getJSONObject("data").put("extraMetadata", "x".repeat(MAX_RECEIPT_BYTES))
        val restored = requireNotNull(parseV1BackupJson(json.toString()))
        assertTrue(requireNotNull(restored.archive).json.length > MAX_RECEIPT_BYTES)
    }

    @Test fun restoresAllTablesAndReceiptBytes() {
        val json = exportSnapshotAsV1Json(snapshot)
        val restored = requireNotNull(parseV1BackupJson(json))
        assertEquals(snapshot.balances, restored.balances)
        assertEquals(snapshot.accounts, restored.accounts)
        assertEquals(snapshot.categories, restored.categories)
        assertEquals(entry.copy(transactionId = entry.id), restored.entries.single())
        assertEquals(snapshot.budgets, restored.budgets)
        assertEquals(snapshot.budgetLimits, restored.budgetLimits)
        assertEquals(snapshot.loans, restored.loans)
        assertEquals(snapshot.savingsGoals, restored.savingsGoals)
        assertEquals(snapshot.exchangeRates, restored.exchangeRates)
        assertEquals(snapshot.templates, restored.templates)
        assertEquals(snapshot.schedules, restored.schedules)
        assertEquals(snapshot.loanContacts, restored.loanContacts)
        assertEquals(receipt.id, restored.receipts.single().id)
        assertArrayEquals(receipt.bytes, restored.receipts.single().bytes)
        assertFalse(restored.isEmptyForImport())
        File("build/interop/android-bundle.json").apply {
            requireNotNull(parentFile).mkdirs()
            writeText(json)
        }
    }

    @Test fun readsSwiftCodecBundleAndPreservesLinkedTransactions() {
        val json = requireNotNull(javaClass.getResourceAsStream("/ios-bundle.json")).bufferedReader().use { it.readText() }
        val ledger = requireNotNull(parseV1BackupJson(json))
        assertEquals(6750L, ledger.balances?.get(ledger.accounts.single().id))
        assertEquals("MONTHLY", ledger.schedules.single().frequency)
        assertTrue(ledger.budgets.single().rollover)
        assertEquals("Sam", ledger.loans.single().personName)
        assertEquals(ledger.loans.single().id, ledger.entries.single { it.isTransfer }.loanId)
        assertTrue(ledger.receipts.single().id.endsWith("003"))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), ledger.receipts.single().bytes)
        val exported = exportSnapshotAsV1Json(ledger)
        val restored = requireNotNull(parseV1BackupJson(exported))
        assertEquals(ledger.entries, restored.entries)
        assertEquals(ledger.loans, restored.loans)
        assertEquals(ledger.balances, restored.balances)
    }

    @Test fun reexportsEditsToImportedSchedulesBudgetsTemplatesAndPayments() {
        val imported = requireNotNull(parseV1BackupJson(exportSnapshotAsV1Json(snapshot)))
        val loan = imported.loans.single()
        val payment = LedgerEntry(id(), account.id, 100, false, "Payment", 1750000000000L,
            isTransfer = true, loanId = loan.id)
        val edited = imported.copy(
            schedules = listOf(imported.schedules.single().copy(amountMinor = 575, isExpense = false, nextDay = 19)),
            templates = listOf(imported.templates.single().copy(amountMinor = 825, isExpense = false)),
            budgetLimits = listOf(imported.budgetLimits.single().copy(limitMinor = 6500)),
            loans = listOf(loan.copy(settledMinor = loan.settledMinor + payment.amountMinor)),
            entries = listOf(payment) + imported.entries,
        )
        val restored = requireNotNull(parseV1BackupJson(exportSnapshotAsV1Json(edited)))
        assertEquals(edited.schedules, restored.schedules)
        assertEquals(edited.templates, restored.templates)
        assertEquals(edited.budgetLimits, restored.budgetLimits)
        assertEquals(edited.loans, restored.loans)
        assertEquals(edited.balances, restored.balances)
        assertEquals(payment.copy(transactionId = payment.id), restored.entries.first())
    }

    @Test fun archivedBudgetsDoNotBecomeActiveInSwiftAndOrphanHistorySurvives() {
        val archived = snapshot.copy(
            budgets = listOf(budget.copy(endMonth = 202503)),
            budgetHistory = listOf(
                LedgerBudgetMonthEntity(budget.id, 202502, "Food", "USD", 1200, 1400, 1300),
                LedgerBudgetMonthEntity(id(), 202401, "Old", "USD", 240, 370, null),
            ),
        )
        val json = exportSnapshotAsV1Json(archived)
        assertEquals(0, JSONObject(json).getJSONObject("data").getJSONArray("budgets").length())
        val restored = requireNotNull(parseV1BackupJson(json))
        assertEquals(archived.budgets, restored.budgets)
        assertEquals(archived.budgetHistory, restored.budgetHistory)
    }

    @Test fun keepsTransferLegsAndReceiptOwnerTogetherAcrossExports() {
        val other = account.copy(id = id(), name = "Bank")
        val debit = entry.copy(isTransfer = true, transactionId = id(), categoryId = null)
        val credit = debit.copy(id = id(), accountId = other.id, isExpense = false, note = "From cash")
        val ledger = LedgerSnapshot(listOf(account, other), listOf(debit, credit),
            receipts = listOf(receipt.copy(entryId = credit.id)))
        val restored = requireNotNull(parseV1BackupJson(exportSnapshotAsV1Json(ledger)))
        assertEquals(ledger.entries, restored.entries)
        assertEquals(credit.id, restored.receipts.single().entryId)
        assertEquals(ledger.balances, restored.balances)
        val broken = ledger.copy(entries = listOf(debit, credit.copy(amountMinor = 1)))
        assertNull(parseV1BackupJson(exportSnapshotAsV1Json(broken)))
    }

    @Test fun readsIosMovementAndPreservesUnrepresentedHistory() {
        val transactionId = id()
        val json = """
          {"format":"pocket-ledger-backup","version":1,"exportedAt":"2026-01-01T00:00:00Z",
           "data":{"accounts":[{"id":"${account.id}","name":"Cash","currency":"USD",
           "type":"cash","openingBalance":{"currency":"USD","minorUnits":10000}}],
           "categories":[],"transactions":[{"id":"$transactionId","kind":"expense",
           "date":"2026-01-01T12:00:00Z","note":"Lunch","inflows":[],"outflows":[
           {"id":"${entry.id}","accountID":"${account.id}","money":{"currency":"USD","minorUnits":300}}]}],
           "attentionState":{"test":"preserved"}}}
        """.trimIndent()
        val restored = requireNotNull(parseV1BackupJson(json))
        assertEquals(9700L, restored.balances?.get(account.id))
        val data = JSONObject(exportSnapshotAsV1Json(restored)).getJSONObject("data")
        assertEquals(transactionId, data.getJSONArray("transactions").getJSONObject(0).getString("id"))
        assertEquals("preserved", data.getJSONObject("attentionState").getString("test"))
    }

    @Test fun rejectsIncompleteDuplicateOrOrphanedData() {
        val json = exportSnapshotAsV1Json(snapshot)
        val root = JSONObject(json)
        val attachments = root.getJSONArray("attachments")
        assertNull(parseV1BackupJson(root.put("attachments", JSONArray()).toString()))
        assertNull(parseV1BackupJson(root.put("attachments", attachments.put(attachments.get(0))).toString()))
        assertNull(parseV1BackupJson(json.replace("\"accountID\":\"${account.id}\"", "\"accountID\":\"${id()}\"")))
        assertNull(parseV1BackupJson(json.replace("\"version\":1", "\"version\":2")))
        assertNull(parseV1BackupJson(json.replace("\"minorUnits\":300", "\"minorUnits\":300.5")))
    }
}
