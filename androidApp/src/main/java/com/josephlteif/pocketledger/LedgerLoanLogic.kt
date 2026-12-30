package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.CalendarDate as SharedCalendarDate
import com.josephlteif.pocketledger.shared.LedgerLoanOperations
import com.josephlteif.pocketledger.shared.LoanFilter as SharedLoanFilter
import com.josephlteif.pocketledger.shared.LoanOperationContact
import com.josephlteif.pocketledger.shared.LoanPersonLoan
import com.josephlteif.pocketledger.shared.LoanSavedExchangeRate
import com.josephlteif.pocketledger.shared.LoanStatus as SharedLoanStatus
import java.time.LocalDate
import kotlin.math.max

enum class LoanStatus(val label: String) {
    ACTIVE("Active"),
    PARTIALLY_SETTLED("Partially settled"),
    DUE_SOON("Due soon"),
    OVERDUE("Overdue"),
    SETTLED("Settled"),
    RESOLVED("Resolved without payment"),
}

enum class LoanFilter(val label: String) {
    ALL("All"),
    OPEN("Open"),
    LENT("Lent"),
    BORROWED("Borrowed"),
    DUE_SOON("Due soon"),
    OVERDUE("Overdue"),
    SETTLED("Settled"),
}

data class LoanPersonEntry(
    val key: String,
    val contactId: String?,
    val name: String,
    val isSavedContact: Boolean,
)

data class LoanPersonGroup(
    val key: String,
    val contactId: String?,
    val name: String,
    val loans: List<LedgerLoanEntity>,
    val openCount: Int,
    val settledCount: Int,
    val netByCurrency: Map<String, Long>,
)

data class LoanSaveRequest(
    val existingId: String? = null,
    val personName: String,
    val contactId: String?,
    val currency: String,
    val isLent: Boolean,
    val principalMinor: Long,
    val fundingMode: String,
    val fundingAccountId: String?,
    val startedAt: Long,
    val dueDate: Long?,
    val note: String?,
)

data class LoanActions(
    val onOpenAddLoan: () -> Unit,
    val onEditLoan: (LedgerLoanEntity) -> Unit,
    val onAddPerson: (String) -> Unit,
    val onRenamePerson: (LoanPersonEntry, String) -> Unit,
    val onMergePerson: (LoanPersonEntry, LoanPersonEntry) -> Unit,
    val onDeletePerson: (LoanPersonEntry) -> Unit,
    val onRecordPayment: (LedgerLoanEntity, Long, Long, String, Long) -> Unit,
    val onRemovePayment: (LedgerLoanEntity, LedgerLoanPaymentEntity) -> Unit,
    val onSettlePerson: (LoanPersonGroup, String, String, Long) -> Unit,
    val onUndoSettlement: (String) -> Unit,
    val onResolveLoan: (LedgerLoanEntity) -> Unit,
    val onResolvePersonAll: (LoanPersonGroup, String) -> Unit,
    val onDeleteLoan: (LedgerLoanEntity) -> Unit,
)

fun LedgerLoanEntity.outstandingMinor(): Long =
    if (resolvedAt != null) 0L else max(0L, principalMinor - settledMinor)

fun LedgerLoanEntity.isClosed(): Boolean = resolvedAt != null || outstandingMinor() == 0L

fun LedgerLoanEntity.loanStatus(today: LocalDate = LocalDate.now()): LoanStatus =
    LedgerLoanOperations.loanStatus(
        principalMinor,
        settledMinor,
        resolvedAt,
        dueDate?.let { sharedLoanDate(epochMillisToLocalDate(it)) },
        sharedLoanDate(today),
    ).toAndroidLoanStatus()

fun LedgerLoanEntity.matchesFilter(filter: LoanFilter, today: LocalDate = LocalDate.now()): Boolean =
    LedgerLoanOperations.matchesLoanFilter(
        filter.toSharedLoanFilter(),
        isLent,
        principalMinor,
        settledMinor,
        resolvedAt,
        dueDate?.let { sharedLoanDate(epochMillisToLocalDate(it)) },
        sharedLoanDate(today),
    )

fun LedgerAccount.isCashOrBank(): Boolean = !isArchived && (type == "cash" || type == "bankAccount")

fun convertWithSavedRates(
    minorUnits: Long,
    fromCurrency: String,
    toCurrency: String,
    rates: List<LedgerExchangeRateEntity>,
): Pair<Long, LedgerExchangeRateEntity?>? {
    val converted = LedgerLoanOperations.convertWithSavedRates(
        minorUnits,
        fromCurrency,
        toCurrency,
        rates.map { LoanSavedExchangeRate(it.id, it.baseCurrency, it.quoteCurrency, it.rateText) },
    ) ?: return null
    return converted.minorUnits to rates.firstOrNull { it.id == converted.rateId }
}

fun buildLoanPeople(
    contacts: List<LedgerLoanContactEntity>,
    loans: List<LedgerLoanEntity>,
): List<LoanPersonEntry> {
    return LedgerLoanOperations.buildLoanPeople(
        contacts.map { LoanOperationContact(it.id, it.name) },
        loans.map { it.toSharedLoan() },
    ).map { LoanPersonEntry(it.key, it.contactId, it.name, it.isSavedContact) }
}

fun groupLoansByPerson(
    loans: List<LedgerLoanEntity>,
    contacts: List<LedgerLoanContactEntity>,
): List<LoanPersonGroup> {
    val loanById = loans.associateBy { it.id }
    return LedgerLoanOperations.groupLoansByPerson(
        loans.map { it.toSharedLoan() },
        contacts.map { LoanOperationContact(it.id, it.name) },
    ).map { group ->
        LoanPersonGroup(
            key = group.key,
            contactId = group.contactId,
            name = group.name,
            loans = group.loans.mapNotNull { loanById[it.id] },
            openCount = group.openCount,
            settledCount = group.settledCount,
            netByCurrency = group.netByCurrency,
        )
    }
}

private fun LoanFilter.toSharedLoanFilter(): SharedLoanFilter = when (this) {
    LoanFilter.ALL -> SharedLoanFilter.ALL
    LoanFilter.OPEN -> SharedLoanFilter.OPEN
    LoanFilter.LENT -> SharedLoanFilter.LENT
    LoanFilter.BORROWED -> SharedLoanFilter.BORROWED
    LoanFilter.DUE_SOON -> SharedLoanFilter.DUE_SOON
    LoanFilter.OVERDUE -> SharedLoanFilter.OVERDUE
    LoanFilter.SETTLED -> SharedLoanFilter.SETTLED
}

private fun SharedLoanStatus.toAndroidLoanStatus(): LoanStatus = when (this) {
    SharedLoanStatus.ACTIVE -> LoanStatus.ACTIVE
    SharedLoanStatus.PARTIALLY_SETTLED -> LoanStatus.PARTIALLY_SETTLED
    SharedLoanStatus.DUE_SOON -> LoanStatus.DUE_SOON
    SharedLoanStatus.OVERDUE -> LoanStatus.OVERDUE
    SharedLoanStatus.SETTLED -> LoanStatus.SETTLED
    SharedLoanStatus.RESOLVED -> LoanStatus.RESOLVED
}

private fun sharedLoanDate(date: LocalDate) = SharedCalendarDate(date.year, date.monthValue, date.dayOfMonth)

private fun LedgerLoanEntity.toSharedLoan() = LoanPersonLoan(
    id = id,
    personName = personName,
    currency = currency,
    isLent = isLent,
    principalMinor = principalMinor,
    settledMinor = settledMinor,
    contactId = contactId,
    hiddenFromPeople = hiddenFromPeople,
    dueDateEpochMillis = dueDate,
    startedAtEpochMillis = startedAt,
    resolvedAtEpochMillis = resolvedAt,
)
