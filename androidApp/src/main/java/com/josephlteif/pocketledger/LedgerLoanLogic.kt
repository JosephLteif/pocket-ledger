package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerConversion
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

fun LedgerLoanEntity.loanStatus(today: LocalDate = LocalDate.now()): LoanStatus {
    if (resolvedAt != null) return LoanStatus.RESOLVED
    val outstanding = outstandingMinor()
    if (outstanding == 0L) return LoanStatus.SETTLED
    val due = dueDate?.let { epochMillisToLocalDate(it) }
    if (due != null) {
        if (due.isBefore(today)) return LoanStatus.OVERDUE
        if (!due.isAfter(today.plusDays(7))) return LoanStatus.DUE_SOON
    }
    return if (settledMinor > 0L) LoanStatus.PARTIALLY_SETTLED else LoanStatus.ACTIVE
}

fun LedgerLoanEntity.matchesFilter(filter: LoanFilter, today: LocalDate = LocalDate.now()): Boolean = when (filter) {
    LoanFilter.ALL -> true
    LoanFilter.OPEN -> !isClosed()
    LoanFilter.LENT -> isLent
    LoanFilter.BORROWED -> !isLent
    LoanFilter.DUE_SOON -> loanStatus(today) == LoanStatus.DUE_SOON
    LoanFilter.OVERDUE -> loanStatus(today) == LoanStatus.OVERDUE
    LoanFilter.SETTLED -> isClosed()
}

fun LedgerAccount.isCashOrBank(): Boolean = !isArchived && (type == "cash" || type == "bankAccount")

fun convertWithSavedRates(
    minorUnits: Long,
    fromCurrency: String,
    toCurrency: String,
    rates: List<LedgerExchangeRateEntity>,
): Pair<Long, LedgerExchangeRateEntity?>? {
    if (fromCurrency == toCurrency) return minorUnits to null
    val match = rates.firstOrNull {
        (it.baseCurrency == fromCurrency && it.quoteCurrency == toCurrency) ||
            (it.baseCurrency == toCurrency && it.quoteCurrency == fromCurrency)
    } ?: return null
    val spec = ExchangeRateSpec(match.baseCurrency, match.quoteCurrency, match.rateText)
    val converted = LedgerConversion.convertMinorUnits(minorUnits, fromCurrency, toCurrency, spec) ?: return null
    return converted to match
}

fun buildLoanPeople(
    contacts: List<LedgerLoanContactEntity>,
    loans: List<LedgerLoanEntity>,
): List<LoanPersonEntry> {
    val result = linkedMapOf<String, LoanPersonEntry>()
    contacts.sortedBy { it.name.lowercase() }.forEach { contact ->
        val normalized = contact.name.trim().lowercase()
        if (normalized.isNotEmpty() && normalized !in result) {
            result[normalized] = LoanPersonEntry(
                key = "c:${contact.id}",
                contactId = contact.id,
                name = contact.name.trim(),
                isSavedContact = true,
            )
        }
    }
    loans.filter { !it.hiddenFromPeople }.forEach { loan ->
        val trimmed = loan.personName.trim()
        val normalized = trimmed.lowercase()
        if (trimmed.isNotEmpty() && normalized !in result) {
            result[normalized] = LoanPersonEntry(
                key = "n:$normalized",
                contactId = null,
                name = trimmed,
                isSavedContact = false,
            )
        }
    }
    return result.values.sortedBy { it.name.lowercase() }
}

fun groupLoansByPerson(
    loans: List<LedgerLoanEntity>,
    contacts: List<LedgerLoanContactEntity>,
): List<LoanPersonGroup> {
    val contactById = contacts.associateBy { it.id }
    val grouped = loans.groupBy { loan ->
        val contact = loan.contactId?.let { contactById[it] }
        if (contact != null) "c:${contact.id}" else "n:${loan.personName.trim().lowercase()}"
    }
    return grouped.map { (key, list) ->
        val first = list.first()
        val contact = first.contactId?.let { contactById[it] }
        val name = contact?.name ?: first.personName
        val openCount = list.count { !it.isClosed() }
        val settledCount = list.size - openCount
        val netByCurrency = list.groupBy { it.currency }.mapValues { (_, curLoans) ->
            curLoans.sumOf { loan ->
                val out = loan.outstandingMinor()
                if (loan.isLent) out else -out
            }
        }
        LoanPersonGroup(
            key = key,
            contactId = contact?.id,
            name = name,
            loans = list.sortedWith(compareBy<LedgerLoanEntity> { it.isClosed() }.thenBy { it.dueDate ?: Long.MAX_VALUE }.thenByDescending { it.startedAt }),
            openCount = openCount,
            settledCount = settledCount,
            netByCurrency = netByCurrency,
        )
    }.sortedBy { it.name.lowercase() }
}
