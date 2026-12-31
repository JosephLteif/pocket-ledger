package com.josephlteif.pocketledger.shared

data class LoanOperationContact(val id: String, val name: String)

data class LoanMutationRecord(
    val id: String,
    val counterparty: String,
    val contactId: String? = null,
    val hiddenFromPeople: Boolean? = null,
)

data class LoanPersonLoan(
    val id: String,
    val personName: String,
    val currency: String,
    val isLent: Boolean,
    val principalMinor: Long,
    val settledMinor: Long,
    val contactId: String? = null,
    val hiddenFromPeople: Boolean = false,
    val dueDateEpochMillis: Long? = null,
    val startedAtEpochMillis: Long = 0L,
    val resolvedAtEpochMillis: Long? = null,
)

data class LoanContactMutationResult(
    val contacts: List<LoanOperationContact>,
    val loans: List<LoanMutationRecord>,
    val error: LoanContactMutationCode? = null,
)

enum class LoanContactMutationCode {
    INVALID_NAME,
    DUPLICATE_ID,
    DUPLICATE_NAME,
    NOT_FOUND,
}

enum class LoanStatus { ACTIVE, PARTIALLY_SETTLED, DUE_SOON, OVERDUE, SETTLED, RESOLVED }

enum class LoanFilter { ALL, OPEN, LENT, BORROWED, DUE_SOON, OVERDUE, SETTLED }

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
    val loans: List<LoanPersonLoan>,
    val openCount: Int,
    val settledCount: Int,
    val netByCurrency: Map<String, Long>,
)

data class LoanSavedExchangeRate(
    val id: String,
    val baseCurrency: String,
    val quoteCurrency: String,
    val rateText: String,
)

data class LoanConversionResult(val minorUnits: Long, val rateId: String?)

data class SettlementLoanInput(
    val id: String,
    val isLent: Boolean,
    val outstandingMinorUnits: Long,
    val startedAtDayEpochSeconds: Long,
)

data class SettlementSplitInput(
    val accountId: String,
    val minorUnits: Long,
)

data class SettlementOffsetStep(
    val lentLoanId: String,
    val borrowedLoanId: String,
    val minorUnits: Long,
)

data class SettlementCashStep(
    val loanId: String,
    val accountId: String,
    val isLent: Boolean,
    val minorUnits: Long,
)

enum class SettlementPlanError {
    ZERO_NET_BALANCE,
    INVALID_SPLIT_AMOUNT,
    OFFSET_BEFORE_LOAN_START,
    PAYMENT_BEFORE_LOAN_START,
    EXCEEDS_REMAINING,
}

data class PersonSettlementPlan(
    val offsets: List<SettlementOffsetStep>,
    val cashPayments: List<SettlementCashStep>,
    val error: SettlementPlanError? = null,
)

object LedgerLoanOperations {
    fun addContact(
        contact: LoanOperationContact,
        contacts: List<LoanOperationContact>,
        loans: List<LoanMutationRecord>,
    ): LoanContactMutationResult {
        if (contacts.any { it.id == contact.id }) return failure(contacts, loans, LoanContactMutationCode.DUPLICATE_ID)
        val people = mutationPeople(contacts, loans)
        val error = nameError(contact.name, people)
        if (error != null) return failure(contacts, loans, error)
        val name = contact.name.trim()
        return LoanContactMutationResult(contacts + contact.copy(name = name), loans)
    }

    fun updateContact(
        contact: LoanOperationContact,
        contacts: List<LoanOperationContact>,
        loans: List<LoanMutationRecord>,
    ): LoanContactMutationResult {
        val people = mutationPeople(contacts, loans)
        val error = nameError(contact.name, people, contact.id)
        if (error != null) return failure(contacts, loans, error)
        val name = contact.name.trim()
        return replaceContact(contact.id, contact.copy(name = name), contacts, loans)
    }

    fun deleteContact(
        id: String,
        contacts: List<LoanOperationContact>,
        loans: List<LoanMutationRecord>,
    ): LoanContactMutationResult = replaceContact(id, null, contacts, loans)

    fun mergeContacts(
        sourceId: String,
        targetId: String,
        contacts: List<LoanOperationContact>,
        loans: List<LoanMutationRecord>,
    ): LoanContactMutationResult {
        val people = mutationPeople(contacts, loans)
        val target = people.firstOrNull { it.id == targetId }
        if (sourceId == targetId || target == null) {
            return failure(contacts, loans, LoanContactMutationCode.NOT_FOUND)
        }
        return replaceContact(sourceId, target, contacts, loans)
    }

    fun loanStatus(
        principalMinor: Long,
        settledMinor: Long,
        resolvedAtEpochMillis: Long?,
        dueDate: CalendarDate?,
        today: CalendarDate,
    ): LoanStatus {
        if (resolvedAtEpochMillis != null) return LoanStatus.RESOLVED
        if (outstandingMinor(principalMinor, settledMinor) == 0L) return LoanStatus.SETTLED
        if (dueDate != null && compareDates(dueDate, today) < 0) return LoanStatus.OVERDUE
        if (dueDate != null && isWithinNextSevenDays(dueDate, today)) return LoanStatus.DUE_SOON
        return if (settledMinor > 0L) LoanStatus.PARTIALLY_SETTLED else LoanStatus.ACTIVE
    }

    fun matchesLoanFilter(
        filter: LoanFilter,
        isLent: Boolean,
        principalMinor: Long,
        settledMinor: Long,
        resolvedAtEpochMillis: Long?,
        dueDate: CalendarDate?,
        today: CalendarDate,
    ): Boolean {
        val status = loanStatus(principalMinor, settledMinor, resolvedAtEpochMillis, dueDate, today)
        val closed = status == LoanStatus.SETTLED || status == LoanStatus.RESOLVED
        return when (filter) {
            LoanFilter.ALL -> true
            LoanFilter.OPEN -> !closed
            LoanFilter.LENT -> isLent
            LoanFilter.BORROWED -> !isLent
            LoanFilter.DUE_SOON -> status == LoanStatus.DUE_SOON
            LoanFilter.OVERDUE -> status == LoanStatus.OVERDUE
            LoanFilter.SETTLED -> closed
        }
    }

    fun buildLoanPeople(
        contacts: List<LoanOperationContact>,
        loans: List<LoanPersonLoan>,
    ): List<LoanPersonEntry> {
        val result = linkedMapOf<String, LoanPersonEntry>()
        contacts.sortedBy { it.name.lowercase() }.forEach { contact ->
            val name = contact.name.trim()
            val normalized = name.lowercase()
            if (name.isNotEmpty() && normalized !in result) {
                result[normalized] = LoanPersonEntry("c:${contact.id}", contact.id, name, true)
            }
        }
        loans.filterNot { it.hiddenFromPeople }.forEach { loan ->
            val name = loan.personName.trim()
            val normalized = name.lowercase()
            if (name.isNotEmpty() && normalized !in result) {
                result[normalized] = LoanPersonEntry("n:$normalized", null, name, false)
            }
        }
        return result.values.sortedBy { it.name.lowercase() }
    }

    fun groupLoansByPerson(
        loans: List<LoanPersonLoan>,
        contacts: List<LoanOperationContact>,
    ): List<LoanPersonGroup> {
        val contactById = contacts.associateBy { it.id }
        val groups = loans.groupBy { loan -> loan.contactId?.takeIf { it in contactById }?.let { "c:$it" }
            ?: "n:${loan.personName.trim().lowercase()}" }
        return groups.map { (key, groupLoans) -> buildGroup(key, groupLoans, contactById) }
            .sortedBy { it.name.lowercase() }
    }

    fun convertWithSavedRates(
        minorUnits: Long,
        fromCurrency: String,
        toCurrency: String,
        rates: List<LoanSavedExchangeRate>,
    ): LoanConversionResult? {
        if (fromCurrency == toCurrency) return LoanConversionResult(minorUnits, null)
        val rate = rates.firstOrNull {
            (it.baseCurrency == fromCurrency && it.quoteCurrency == toCurrency) ||
                (it.baseCurrency == toCurrency && it.quoteCurrency == fromCurrency)
        } ?: return null
        val spec = ExchangeRateSpec(rate.baseCurrency, rate.quoteCurrency, rate.rateText)
        val converted = LedgerConversion.convertMinorUnits(minorUnits, fromCurrency, toCurrency, spec) ?: return null
        return LoanConversionResult(converted, rate.id)
    }

    private fun nameError(
        rawName: String,
        people: List<LoanOperationContact>,
        excludingId: String? = null,
    ): LoanContactMutationCode? {
        val name = rawName.trim()
        if (name.isEmpty()) return LoanContactMutationCode.INVALID_NAME
        if (people.any { it.id != excludingId && it.name.trim().equals(name, ignoreCase = true) }) {
            return LoanContactMutationCode.DUPLICATE_NAME
        }
        return null
    }

    private fun mutationPeople(
        contacts: List<LoanOperationContact>,
        loans: List<LoanMutationRecord>,
    ): List<LoanOperationContact> {
        val people = contacts.toMutableList()
        val names = contacts.map { it.name.trim().lowercase() }.toMutableSet()
        val savedIds = contacts.map { it.id }.toSet()
        loans.filter { it.hiddenFromPeople != true && (it.contactId == null || it.contactId !in savedIds) }.forEach { loan ->
            val name = loan.counterparty.trim()
            if (name.isNotEmpty() && names.add(name.lowercase())) people += LoanOperationContact(loan.id, name)
        }
        return people.sortedBy { it.name.lowercase() }
    }

    private fun replaceContact(
        sourceId: String,
        target: LoanOperationContact?,
        contacts: List<LoanOperationContact>,
        loans: List<LoanMutationRecord>,
    ): LoanContactMutationResult {
        val source = mutationPeople(contacts, loans).firstOrNull { it.id == sourceId }
            ?: return failure(contacts, loans, LoanContactMutationCode.NOT_FOUND)
        val updatedContacts = contacts.filterNot { it.id == sourceId }.toMutableList()
        if (target != null && updatedContacts.none { it.id == target.id }) updatedContacts += target
        val savedIds = contacts.map { it.id }.toSet()
        val updatedLoans = loans.map { updateLoanContact(it, source, target, savedIds) }
        return LoanContactMutationResult(updatedContacts, updatedLoans)
    }

    private fun updateLoanContact(
        loan: LoanMutationRecord,
        source: LoanOperationContact,
        target: LoanOperationContact?,
        savedIds: Set<String>,
    ): LoanMutationRecord {
        val linkedToSavedContact = loan.contactId != null && loan.contactId in savedIds
        val name = loan.counterparty.trim()
        val matches = if (linkedToSavedContact) loan.contactId == source.id else
            name.equals(source.name, ignoreCase = true) || (target != null && name.equals(target.name, ignoreCase = true))
        return if (matches) {
            loan.copy(
                counterparty = target?.name ?: loan.counterparty,
                contactId = target?.id,
                hiddenFromPeople = if (target == null) true else null,
            )
        } else loan
    }

    private fun buildGroup(
        key: String,
        loans: List<LoanPersonLoan>,
        contactById: Map<String, LoanOperationContact>,
    ): LoanPersonGroup {
        val first = loans.first()
        val contact = first.contactId?.let { contactById[it] }
        val openCount = loans.count { !isClosed(it) }
        val net = loans.groupBy { it.currency }.mapValues { (_, sameCurrency) ->
            sameCurrency.sumOf { (if (it.isLent) 1L else -1L) * outstandingMinor(it) }
        }
        return LoanPersonGroup(key, contact?.id, contact?.name ?: first.personName, sortLoans(loans), openCount, loans.size - openCount, net)
    }

    private fun sortLoans(loans: List<LoanPersonLoan>): List<LoanPersonLoan> =
        loans.sortedWith(compareBy<LoanPersonLoan> { isClosed(it) }.thenBy { it.dueDateEpochMillis ?: Long.MAX_VALUE }
            .thenByDescending { it.startedAtEpochMillis })

    private fun isClosed(loan: LoanPersonLoan): Boolean =
        loan.resolvedAtEpochMillis != null || outstandingMinor(loan) == 0L

    private fun outstandingMinor(loan: LoanPersonLoan): Long =
        if (loan.resolvedAtEpochMillis != null) 0L else outstandingMinor(loan.principalMinor, loan.settledMinor)

    private fun outstandingMinor(principalMinor: Long, settledMinor: Long): Long =
        if (settledMinor >= principalMinor) 0L else (principalMinor - settledMinor).coerceAtLeast(0L)

    private fun isWithinNextSevenDays(dueDate: CalendarDate, today: CalendarDate): Boolean {
        if (compareDates(dueDate, today) < 0) return false
        val end = daysAfter(today, 7) ?: return false
        return compareDates(dueDate, end) <= 0
    }

    private fun daysAfter(date: CalendarDate, count: Int): CalendarDate? {
        var result = date
        repeat(count) {
            val maxDay = LedgerSchedules.daysInMonth(result.year, result.month)
            result = when {
                result.day < maxDay -> result.copy(day = result.day + 1)
                result.month < 12 -> CalendarDate(result.year, result.month + 1, 1)
                result.year < Int.MAX_VALUE -> CalendarDate(result.year + 1, 1, 1)
                else -> return null
            }
        }
        return result
    }

    private fun compareDates(left: CalendarDate, right: CalendarDate): Int = when {
        left.year != right.year -> left.year.compareTo(right.year)
        left.month != right.month -> left.month.compareTo(right.month)
        else -> left.day.compareTo(right.day)
    }

    fun planPersonSettlement(
        orderedLoans: List<SettlementLoanInput>,
        splits: List<SettlementSplitInput>,
        settlementDayEpochSeconds: Long,
    ): PersonSettlementPlan {
        val netBalance = orderedLoans.fold(0L) { total, loan ->
            total + if (loan.isLent) loan.outstandingMinorUnits else -loan.outstandingMinorUnits
        }
        val splitTotal = splits.fold(0L) { total, split -> total + split.minorUnits }
        if (netBalance == 0L) return PersonSettlementPlan(emptyList(), emptyList(), SettlementPlanError.ZERO_NET_BALANCE)
        if (splits.isEmpty() || splits.any { it.minorUnits <= 0L } || splitTotal > kotlin.math.abs(netBalance)) {
            return PersonSettlementPlan(emptyList(), emptyList(), SettlementPlanError.INVALID_SPLIT_AMOUNT)
        }
        val remaining = orderedLoans.associate { it.id to it.outstandingMinorUnits }.toMutableMap()
        val offsets = mutableListOf<SettlementOffsetStep>()
        planReciprocalOffsets(orderedLoans, remaining, settlementDayEpochSeconds, offsets)?.let { error ->
            return PersonSettlementPlan(emptyList(), emptyList(), error)
        }
        val cashPayments = mutableListOf<SettlementCashStep>()
        planCashPayments(orderedLoans, remaining, splits, netBalance > 0L, settlementDayEpochSeconds, cashPayments)?.let { error ->
            return PersonSettlementPlan(emptyList(), emptyList(), error)
        }
        return PersonSettlementPlan(offsets, cashPayments)
    }

    private fun planReciprocalOffsets(
        orderedLoans: List<SettlementLoanInput>,
        remaining: MutableMap<String, Long>,
        settlementDayEpochSeconds: Long,
        offsets: MutableList<SettlementOffsetStep>,
    ): SettlementPlanError? {
        val lent = orderedLoans.filter { it.isLent }
        val borrowed = orderedLoans.filter { !it.isLent }
        var li = 0
        var bi = 0
        while (li < lent.size && bi < borrowed.size) {
            val lLoan = lent[li]
            val bLoan = borrowed[bi]
            val lRem = remaining[lLoan.id] ?: 0L
            val bRem = remaining[bLoan.id] ?: 0L
            if (lRem <= 0L) { li += 1; continue }
            if (bRem <= 0L) { bi += 1; continue }
            if (settlementDayEpochSeconds < lLoan.startedAtDayEpochSeconds ||
                settlementDayEpochSeconds < bLoan.startedAtDayEpochSeconds
            ) return SettlementPlanError.OFFSET_BEFORE_LOAN_START
            val offset = minOf(lRem, bRem)
            offsets.add(SettlementOffsetStep(lLoan.id, bLoan.id, offset))
            remaining[lLoan.id] = lRem - offset
            remaining[bLoan.id] = bRem - offset
            if (lRem == offset) li += 1
            if (bRem == offset) bi += 1
        }
        return null
    }

    private fun planCashPayments(
        orderedLoans: List<SettlementLoanInput>,
        remaining: MutableMap<String, Long>,
        splits: List<SettlementSplitInput>,
        settleLent: Boolean,
        settlementDayEpochSeconds: Long,
        cashPayments: MutableList<SettlementCashStep>,
    ): SettlementPlanError? {
        val cashLoans = orderedLoans.filter { it.isLent == settleLent }
        var idx = 0
        for (split in splits) {
            var splitRem = split.minorUnits
            while (splitRem > 0L) {
                while (idx < cashLoans.size && (remaining[cashLoans[idx].id] ?: 0L) <= 0L) idx += 1
                if (idx >= cashLoans.size) return SettlementPlanError.EXCEEDS_REMAINING
                val loan = cashLoans[idx]
                if (settlementDayEpochSeconds < loan.startedAtDayEpochSeconds) {
                    return SettlementPlanError.PAYMENT_BEFORE_LOAN_START
                }
                val loanRem = remaining[loan.id] ?: 0L
                val applied = minOf(splitRem, loanRem)
                cashPayments.add(SettlementCashStep(loan.id, split.accountId, loan.isLent, applied))
                remaining[loan.id] = loanRem - applied
                splitRem -= applied
            }
        }
        return null
    }

    private fun failure(
        contacts: List<LoanOperationContact>,
        loans: List<LoanMutationRecord>,
        error: LoanContactMutationCode,
    ) = LoanContactMutationResult(contacts, loans, error)
}
