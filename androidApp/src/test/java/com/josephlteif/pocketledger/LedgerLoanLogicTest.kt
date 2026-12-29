package com.josephlteif.pocketledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class LedgerLoanLogicTest {
    private val today = LocalDate.of(2026, 6, 15)

    @Test
    fun loanStatusDistinguishesActivePartialDueSoonOverdueSettledAndResolved() {
        val active = LedgerLoanEntity("1", "Alex", "USD", true, 1000, 0)
        assertEquals(LoanStatus.ACTIVE, active.loanStatus(today))

        val partial = active.copy(settledMinor = 400)
        assertEquals(LoanStatus.PARTIALLY_SETTLED, partial.loanStatus(today))

        val dueSoon = active.copy(dueDate = localDateToEpochMillis(today.plusDays(5)))
        assertEquals(LoanStatus.DUE_SOON, dueSoon.loanStatus(today))

        val overdue = active.copy(dueDate = localDateToEpochMillis(today.minusDays(1)))
        assertEquals(LoanStatus.OVERDUE, overdue.loanStatus(today))

        val settled = active.copy(settledMinor = 1000)
        assertEquals(LoanStatus.SETTLED, settled.loanStatus(today))
        assertTrue(settled.isClosed())

        val resolved = active.copy(settledMinor = 0, resolvedAt = localDateToEpochMillis(today))
        assertEquals(LoanStatus.RESOLVED, resolved.loanStatus(today))
        assertEquals(0L, resolved.outstandingMinor())
        assertTrue(resolved.isClosed())
    }

    @Test
    fun buildLoanPeopleMergesContactsAndNonHiddenHistoricalNames() {
        val contacts = listOf(LedgerLoanContactEntity("c1", "Sam"))
        val loans = listOf(
            LedgerLoanEntity("l1", "sam", "USD", true, 500, 0, contactId = "c1"),
            LedgerLoanEntity("l2", "Maya", "USD", false, 300, 0, hiddenFromPeople = false),
            LedgerLoanEntity("l3", "Ghost", "USD", false, 200, 0, hiddenFromPeople = true),
        )
        val people = buildLoanPeople(contacts, loans)
        assertEquals(listOf("Maya", "Sam"), people.map { it.name })
        assertFalse(people.first { it.name == "Maya" }.isSavedContact)
        assertTrue(people.first { it.name == "Sam" }.isSavedContact)
    }

    @Test
    fun groupLoansByPersonComputesNetBalancesAndOpenSettledCounts() {
        val contact = LedgerLoanContactEntity("c1", "Sam")
        val loans = listOf(
            LedgerLoanEntity("l1", "Sam", "USD", true, 1000, 200, contactId = "c1"),
            LedgerLoanEntity("l2", "Sam", "USD", false, 500, 0, contactId = "c1"),
            LedgerLoanEntity("l3", "Sam", "USD", true, 400, 400, contactId = "c1"),
        )
        val groups = groupLoansByPerson(loans, listOf(contact))
        assertEquals(1, groups.size)
        val sam = groups.single()
        assertEquals(2, sam.openCount)
        assertEquals(1, sam.settledCount)
        assertEquals(300L, sam.netByCurrency["USD"])
    }

    @Test
    fun convertWithSavedRatesHandlesSameDirectAndInverseCurrencies() {
        val rates = listOf(LedgerExchangeRateEntity("USD-LBP", "USD", "LBP", "89500"))
        assertEquals(1000L, convertWithSavedRates(1000L, "USD", "USD", rates)?.first)
        assertEquals(895_000L, convertWithSavedRates(1000L, "USD", "LBP", rates)?.first)
        assertEquals(1000L, convertWithSavedRates(895_000L, "LBP", "USD", rates)?.first)
        assertNull(convertWithSavedRates(1000L, "EUR", "LBP", rates))
    }

    @Test
    fun backupRoundTripPreservesNonCashLoanMetadataAndPayments() {
        val account = LedgerAccount(UUID.randomUUID().toString(), "Cash", "USD", 10_000)
        val contactId = UUID.randomUUID().toString()
        val loanId = UUID.randomUUID().toString()
        val txId = UUID.randomUUID().toString()
        val payId = UUID.randomUUID().toString()
        val settlementId = UUID.randomUUID().toString()
        val due = localDateToEpochMillis(LocalDate.of(2026, 7, 1))
        val started = localDateToEpochMillis(LocalDate.of(2026, 6, 1))
        val loan = LedgerLoanEntity(
            id = loanId,
            personName = "Maya",
            currency = "USD",
            isLent = false,
            principalMinor = 5000,
            settledMinor = 1500,
            contactId = contactId,
            note = "Dinner paid for me",
            startedAt = started,
            dueDate = due,
            fundingMode = "expensePaidForBorrower",
            fundingTransactionId = txId,
        )
        val payment = LedgerLoanPaymentEntity(payId, loanId, started, 1500, null, settlementId)
        val snapshot = LedgerSnapshot(
            accounts = listOf(account),
            entries = emptyList(),
            loans = listOf(loan),
            loanPayments = listOf(payment),
            loanContacts = listOf(LedgerLoanContactEntity(contactId, "Maya")),
        )
        val json = exportSnapshotAsV1Json(snapshot)
        val restored = parseV1BackupJson(json)
        assertNotNull(restored)
        val restoredLoan = restored!!.loans.single()
        assertEquals(contactId, restoredLoan.contactId)
        assertEquals("Dinner paid for me", restoredLoan.note)
        assertEquals(due, restoredLoan.dueDate)
        assertEquals("expensePaidForBorrower", restoredLoan.fundingMode)
        assertEquals(1500L, restoredLoan.settledMinor)
        assertEquals(1, restored.loanPayments.size)
        assertEquals(settlementId, restored.loanPayments.single().settlementId)
    }
}
