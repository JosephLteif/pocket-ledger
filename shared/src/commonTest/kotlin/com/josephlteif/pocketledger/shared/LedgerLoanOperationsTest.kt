package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerLoanOperationsTest {
    private val today = CalendarDate(2026, 6, 15)

    @Test
    fun addContactTrimsNamesAndReturnsAllValidationErrors() {
        val contacts = listOf(LoanOperationContact("c1", "Existing"), LoanOperationContact("c2", "Other"))
        val added = LedgerLoanOperations.addContact(LoanOperationContact("c3", "  New name  "), contacts, emptyList())
        assertEquals("New name", added.contacts.last().name)
        assertEquals(LoanContactMutationCode.INVALID_NAME, LedgerLoanOperations.addContact(LoanOperationContact("c3", " \n "), contacts, emptyList()).error)
        assertEquals(LoanContactMutationCode.DUPLICATE_ID, LedgerLoanOperations.addContact(contacts.first(), contacts, emptyList()).error)
        assertEquals(LoanContactMutationCode.DUPLICATE_NAME, LedgerLoanOperations.addContact(LoanOperationContact("c3", " EXISTING "), contacts, emptyList()).error)
    }

    @Test
    fun updateContactTrimsNameAndRejectsDuplicates() {
        val contacts = listOf(LoanOperationContact("c1", "Existing"), LoanOperationContact("c2", "Other"))
        val updated = LedgerLoanOperations.updateContact(LoanOperationContact("c1", "  New Name\n"), contacts, emptyList())
        assertEquals("New Name", updated.contacts.last().name)
        assertEquals(LoanContactMutationCode.INVALID_NAME, LedgerLoanOperations.updateContact(LoanOperationContact("c1", "  "), contacts, emptyList()).error)
        assertEquals(LoanContactMutationCode.DUPLICATE_NAME, LedgerLoanOperations.updateContact(LoanOperationContact("c1", " other "), contacts, emptyList()).error)
        assertEquals(LoanContactMutationCode.NOT_FOUND, LedgerLoanOperations.updateContact(LoanOperationContact("missing", "Valid"), contacts, emptyList()).error)
    }

    @Test
    fun renameUpdatesLinkedAndLegacyLoansWithoutChangingUnmatchedLoans() {
        val contacts = listOf(LoanOperationContact("c1", "Old Name"))
        val loans = listOf(
            LoanMutationRecord("l1", "Old Name", "c1"),
            LoanMutationRecord("l2", " old name "),
            LoanMutationRecord("l3", "Other", hiddenFromPeople = false),
        )
        val renamed = LedgerLoanOperations.updateContact(LoanOperationContact("c1", "New Name"), contacts, loans)
        assertEquals(listOf("New Name"), renamed.contacts.map { it.name })
        assertEquals(LoanMutationRecord("l1", "New Name", "c1"), renamed.loans[0])
        assertEquals(LoanMutationRecord("l2", "New Name", "c1"), renamed.loans[1])
        assertEquals(loans[2], renamed.loans[2])
    }

    @Test
    fun deleteUnlinksAndHidesMatchingLoansWhilePreservingNames() {
        val contacts = listOf(LoanOperationContact("c1", "Old Name"))
        val loans = listOf(LoanMutationRecord("l1", "Old Name", "c1"), LoanMutationRecord("l2", "old name"))
        val deleted = LedgerLoanOperations.deleteContact("c1", contacts, loans)
        assertTrue(deleted.contacts.isEmpty())
        assertEquals(listOf("Old Name", "old name"), deleted.loans.map { it.counterparty })
        assertTrue(deleted.loans.all { it.contactId == null && it.hiddenFromPeople == true })
        assertEquals(LoanContactMutationCode.NOT_FOUND, LedgerLoanOperations.deleteContact("missing", contacts, loans).error)
    }

    @Test
    fun mergeIntoHistoricalPersonRetargetsBothLoansAndRejectsInvalidTargets() {
        val contacts = listOf(LoanOperationContact("c1", "Old Name"))
        val loans = listOf(LoanMutationRecord("l1", "Old Name", "c1"), LoanMutationRecord("l2", "Alex"))
        val merged = LedgerLoanOperations.mergeContacts("c1", "l2", contacts, loans)
        assertEquals(listOf(LoanOperationContact("l2", "Alex")), merged.contacts)
        assertTrue(merged.loans.all { it.contactId == "l2" && it.counterparty == "Alex" && it.hiddenFromPeople == null })
        assertEquals(LoanContactMutationCode.NOT_FOUND, LedgerLoanOperations.mergeContacts("l2", "l2", merged.contacts, merged.loans).error)
        assertEquals(LoanContactMutationCode.NOT_FOUND, LedgerLoanOperations.mergeContacts("missing", "l2", merged.contacts, merged.loans).error)
        assertEquals(LoanContactMutationCode.NOT_FOUND, LedgerLoanOperations.mergeContacts("c1", "missing", contacts, loans).error)
    }

    @Test
    fun historicalPeopleCanBeRenamedAndDeletedWithoutSavedContacts() {
        val loan = LoanMutationRecord("loan-id", "Alex")
        val renamed = LedgerLoanOperations.updateContact(LoanOperationContact("loan-id", "Sam"), emptyList(), listOf(loan))
        assertEquals(LoanMutationRecord("loan-id", "Sam", "loan-id"), renamed.loans.single())
        val deleted = LedgerLoanOperations.deleteContact("loan-id", emptyList(), listOf(loan))
        assertEquals(LoanMutationRecord("loan-id", "Alex", null, true), deleted.loans.single())
    }

    @Test
    fun loanStatusHandlesSettlementResolutionAndSevenDayDueWindow() {
        assertEquals(LoanStatus.ACTIVE, status())
        assertEquals(LoanStatus.PARTIALLY_SETTLED, status(settled = 100L))
        assertEquals(LoanStatus.DUE_SOON, status(due = CalendarDate(2026, 6, 22)))
        assertEquals(LoanStatus.ACTIVE, status(due = CalendarDate(2026, 6, 23)))
        assertEquals(LoanStatus.OVERDUE, status(due = CalendarDate(2026, 6, 14)))
        assertEquals(LoanStatus.SETTLED, status(settled = 1_000L))
        assertEquals(LoanStatus.RESOLVED, status(resolvedAt = 1L))
    }

    @Test
    fun loanFiltersMatchDirectionStatusAndClosedLoans() {
        val due = CalendarDate(2026, 6, 20)
        assertTrue(matches(LoanFilter.ALL))
        assertTrue(matches(LoanFilter.OPEN, isLent = true, dueDate = due))
        assertTrue(matches(LoanFilter.LENT, isLent = true))
        assertFalse(matches(LoanFilter.BORROWED, isLent = true))
        assertTrue(matches(LoanFilter.BORROWED, isLent = false))
        assertTrue(matches(LoanFilter.DUE_SOON, dueDate = due))
        assertTrue(matches(LoanFilter.OVERDUE, dueDate = CalendarDate(2026, 6, 14)))
        assertTrue(matches(LoanFilter.SETTLED, settled = 1_000L))
        assertTrue(matches(LoanFilter.SETTLED, resolvedAt = 1L))
    }

    @Test
    fun buildLoanPeopleDeduplicatesNamesAndOmitsHiddenLoans() {
        val contacts = listOf(LoanOperationContact("c1", "Sam"))
        val loans = listOf(
            personLoan("l1", "sam", contactId = "c1"),
            personLoan("l2", "Maya"),
            personLoan("l3", "maya"),
            personLoan("l4", "Ghost", hidden = true),
        )
        val people = LedgerLoanOperations.buildLoanPeople(contacts, loans)
        assertEquals(listOf("Maya", "Sam"), people.map { it.name })
        assertFalse(people.first { it.name == "Maya" }.isSavedContact)
        assertTrue(people.first { it.name == "Sam" }.isSavedContact)
        assertNull(people.first { it.name == "Maya" }.contactId)
    }

    @Test
    fun groupLoansByPersonComputesCountsAndSignedCurrencyNets() {
        val contact = LoanOperationContact("c1", "Sam")
        val loans = listOf(
            personLoan("l1", "Sam", contactId = "c1", principal = 1_000, settled = 200, isLent = true),
            personLoan("l2", "Sam", contactId = "c1", principal = 500, isLent = false),
            personLoan("l3", "Sam", contactId = "c1", principal = 400, settled = 400, isLent = true),
        )
        val group = LedgerLoanOperations.groupLoansByPerson(loans, listOf(contact)).single()
        assertEquals("c:c1", group.key)
        assertEquals(2, group.openCount)
        assertEquals(1, group.settledCount)
        assertEquals(300L, group.netByCurrency["USD"])
        assertEquals(listOf("l1", "l2", "l3"), group.loans.map { it.id })
    }

    @Test
    fun savedRateConversionHandlesSameDirectInverseAndMissingRates() {
        val rates = listOf(LoanSavedExchangeRate("USD-LBP", "USD", "LBP", "89500"))
        assertEquals(LoanConversionResult(1_000, null), LedgerLoanOperations.convertWithSavedRates(1_000, "USD", "USD", rates))
        assertEquals(LoanConversionResult(895_000, "USD-LBP"), LedgerLoanOperations.convertWithSavedRates(1_000, "USD", "LBP", rates))
        assertEquals(LoanConversionResult(1_000, "USD-LBP"), LedgerLoanOperations.convertWithSavedRates(895_000, "LBP", "USD", rates))
        assertNull(LedgerLoanOperations.convertWithSavedRates(1_000, "EUR", "LBP", rates))
    }

    @Test
    fun planPersonSettlementOffsetsReciprocalLoansThenAllocatesCashSplitsFifo() {
        val loans = listOf(
            SettlementLoanInput("lent-1", isLent = true, outstandingMinorUnits = 600L, startedAtDayEpochSeconds = 100L),
            SettlementLoanInput("borrowed-1", isLent = false, outstandingMinorUnits = 400L, startedAtDayEpochSeconds = 100L),
            SettlementLoanInput("lent-2", isLent = true, outstandingMinorUnits = 500L, startedAtDayEpochSeconds = 200L),
        )
        val splits = listOf(
            SettlementSplitInput("cash", 300L),
            SettlementSplitInput("bank", 400L),
        )
        val plan = LedgerLoanOperations.planPersonSettlement(loans, splits, settlementDayEpochSeconds = 300L)

        assertNull(plan.error)
        assertEquals(listOf(SettlementOffsetStep("lent-1", "borrowed-1", 400L)), plan.offsets)
        assertEquals(
            listOf(
                SettlementCashStep("lent-1", "cash", isLent = true, minorUnits = 200L),
                SettlementCashStep("lent-2", "cash", isLent = true, minorUnits = 100L),
                SettlementCashStep("lent-2", "bank", isLent = true, minorUnits = 400L),
            ),
            plan.cashPayments,
        )
    }

    @Test
    fun planPersonSettlementRejectsInvalidDatesAndAmounts() {
        val loans = listOf(
            SettlementLoanInput("lent-1", isLent = true, outstandingMinorUnits = 500L, startedAtDayEpochSeconds = 200L),
            SettlementLoanInput("borrowed-1", isLent = false, outstandingMinorUnits = 200L, startedAtDayEpochSeconds = 100L),
        )
        assertEquals(
            SettlementPlanError.OFFSET_BEFORE_LOAN_START,
            LedgerLoanOperations.planPersonSettlement(loans, listOf(SettlementSplitInput("cash", 100L)), 150L).error,
        )
        assertEquals(
            SettlementPlanError.INVALID_SPLIT_AMOUNT,
            LedgerLoanOperations.planPersonSettlement(loans, listOf(SettlementSplitInput("cash", 400L)), 300L).error,
        )
        assertEquals(
            SettlementPlanError.ZERO_NET_BALANCE,
            LedgerLoanOperations.planPersonSettlement(
                listOf(
                    SettlementLoanInput("a", true, 200L, 100L),
                    SettlementLoanInput("b", false, 200L, 100L),
                ),
                listOf(SettlementSplitInput("cash", 100L)),
                300L,
            ).error,
        )
    }

    private fun status(
        settled: Long = 0L,
        due: CalendarDate? = null,
        resolvedAt: Long? = null,
    ) = LedgerLoanOperations.loanStatus(1_000, settled, resolvedAt, due, today)

    private fun matches(
        filter: LoanFilter,
        isLent: Boolean = false,
        settled: Long = 0L,
        dueDate: CalendarDate? = null,
        resolvedAt: Long? = null,
    ) = LedgerLoanOperations.matchesLoanFilter(filter, isLent, 1_000, settled, resolvedAt, dueDate, today)

    private fun personLoan(
        id: String,
        name: String,
        contactId: String? = null,
        principal: Long = 100L,
        settled: Long = 0L,
        isLent: Boolean = true,
        hidden: Boolean = false,
    ) = LoanPersonLoan(id, name, "USD", isLent, principal, settled, contactId, hidden)
}
