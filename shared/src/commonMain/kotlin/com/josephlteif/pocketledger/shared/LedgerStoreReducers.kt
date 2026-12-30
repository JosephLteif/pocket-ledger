package com.josephlteif.pocketledger.shared

data class TransactionDefaultAccount(
    val id: String,
    val currency: String,
    val isArchived: Boolean,
)

object LedgerStoreReducers {
    fun normalizeCategoryName(name: String): String = name.trim()

    fun validateCategoryParent(
        categoryId: String,
        newParentId: String?,
        categoriesById: Map<String, CategoryNode>,
    ): Boolean {
        if (newParentId == null) return true
        if (newParentId == categoryId || newParentId !in categoriesById) return false
        val visited = mutableSetOf(categoryId)
        var parentId: String? = newParentId
        while (parentId != null) {
            if (!visited.add(parentId)) return false
            parentId = categoriesById[parentId]?.parentId
        }
        return true
    }

    fun hasDuplicateCategorySiblingName(
        categoryId: String?,
        parentId: String?,
        name: String,
        categories: List<CategoryNode>,
    ): Boolean {
        val normalized = normalizeCategoryName(name)
        return categories.any {
            it.id != categoryId && it.parentId == parentId && normalizeCategoryName(it.name).equals(normalized, ignoreCase = true)
        }
    }

    fun normalizeAccountName(name: String): String = name.trim()

    fun validateAccountName(name: String): Boolean = normalizeAccountName(name).isNotEmpty()

    fun canArchiveAccount(isArchiving: Boolean, isManagedLegacyLoanAccount: Boolean): Boolean =
        isArchiving || !isManagedLegacyLoanAccount

    fun canDeleteAccount(
        accountExists: Boolean,
        transactionCount: Long,
        scheduleCount: Long,
        loanCount: Long,
        confirmRelatedHistoryDeletion: Boolean,
    ): Boolean {
        if (!accountExists || transactionCount < 0L || scheduleCount < 0L || loanCount < 0L) return false
        return confirmRelatedHistoryDeletion || (transactionCount == 0L && scheduleCount == 0L && loanCount == 0L)
    }

    fun validateAccountOpeningBalance(accountCurrency: String, balanceCurrency: String): Boolean =
        accountCurrency == balanceCurrency

    fun validateBudgetInput(
        categoryExists: Boolean,
        limitMinorUnits: Long,
        currency: String,
        limitCurrency: String,
    ): Boolean = categoryExists && limitMinorUnits > 0L && currency == limitCurrency

    fun validateBudgetLimitChange(
        limitMinorUnits: Long,
        budgetCurrency: String,
        limitCurrency: String,
        budgetExists: Boolean,
        dateNotFuture: Boolean,
        budgetStartedBeforeMonthEnd: Boolean,
        monthAlreadyArchived: Boolean,
    ): Boolean =
        budgetExists && limitMinorUnits > 0L && budgetCurrency == limitCurrency && dateNotFuture &&
            budgetStartedBeforeMonthEnd && !monthAlreadyArchived

    fun normalizeSavingsGoalName(name: String): String = name.trim()

    fun validateSavingsGoalInput(
        name: String,
        targetMinorUnits: Long,
        targetCurrency: String,
        savedMinorUnits: Long,
        savedCurrency: String,
        previousSavedMinorUnits: Long?,
        previousCurrency: String?,
    ): Boolean {
        if (normalizeSavingsGoalName(name).isEmpty() || targetMinorUnits <= 0L || savedMinorUnits < 0L) return false
        if (targetCurrency != savedCurrency) return false
        val previous = previousSavedMinorUnits ?: return true
        if (previousCurrency != savedCurrency || previous < 0L || previous == savedMinorUnits) return true
        return LedgerSavings.balanceAfterChange(previous, savedMinorUnits - previous) == savedMinorUnits
    }

    fun normalizeExchangeRateText(rateText: String): String = rateText.trim()

    fun validateExchangeRate(baseCurrency: String, quoteCurrency: String, rateText: String): Boolean {
        if (baseCurrency == quoteCurrency) return false
        val rate = ExchangeRateSpec(baseCurrency, quoteCurrency, normalizeExchangeRateText(rateText))
        return LedgerConversion.convertMinorUnits(0L, baseCurrency, quoteCurrency, rate) != null
    }

    fun isSameExchangeRatePair(
        firstBaseCurrency: String,
        firstQuoteCurrency: String,
        secondBaseCurrency: String,
        secondQuoteCurrency: String,
    ): Boolean =
        (firstBaseCurrency == secondBaseCurrency && firstQuoteCurrency == secondQuoteCurrency) ||
            (firstBaseCurrency == secondQuoteCurrency && firstQuoteCurrency == secondBaseCurrency)

    fun defaultAccountId(
        sourceAccountId: String?,
        scheduledAccountId: String?,
        rememberedAccountId: String?,
        preferredCurrency: String?,
        accounts: List<TransactionDefaultAccount>,
    ): String? {
        val explicitId = sourceAccountId ?: scheduledAccountId
        accounts.firstOrNull { it.id == explicitId }?.let { return it.id }
        accounts.firstOrNull {
            it.id == rememberedAccountId && !it.isArchived &&
                (preferredCurrency == null || it.currency == preferredCurrency)
        }?.let { return it.id }
        return accounts.firstOrNull {
            !it.isArchived && (preferredCurrency == null || it.currency == preferredCurrency)
        }?.id
    }

    fun defaultCurrency(
        accountId: String?,
        fallbackCurrency: String?,
        accounts: List<TransactionDefaultAccount>,
    ): String? = accounts.firstOrNull { it.id == accountId }?.currency ?: fallbackCurrency

    fun defaultCategoryId(
        sourceTransactionPresent: Boolean,
        sourceCategoryId: String?,
        scheduledTransactionPresent: Boolean,
        scheduledCategoryId: String?,
        rememberedCategoryId: String?,
        activeCategories: List<CategoryNode>,
    ): String? {
        if (sourceTransactionPresent) return sourceCategoryId
        if (scheduledTransactionPresent) return scheduledCategoryId
        activeCategories.firstOrNull { it.id == rememberedCategoryId && !it.isArchived }?.let { return it.id }
        return activeCategories.firstOrNull { it.parentId != null && !it.isArchived }?.id
            ?: activeCategories.firstOrNull { !it.isArchived }?.id
    }

    fun isScheduleOccurrenceDue(isEnabled: Boolean, occurrenceEpochSeconds: Double, nowEpochSeconds: Double): Boolean =
        isEnabled && occurrenceEpochSeconds <= nowEpochSeconds

    fun nextScheduleOccurrence(
        after: CalendarDate,
        frequency: RecurrenceFrequency,
        monthlyDay: Int,
        monthlyRule: MonthlyRecurrenceRule,
    ): CalendarDate? = LedgerSchedules.nextDate(
        after = after,
        frequency = frequency,
        monthlyDay = monthlyDay,
        monthlyRule = monthlyRule,
    )

    fun canRecordLoanPayment(principalMinorUnits: Long, settledMinorUnits: Long, paymentMinorUnits: Long): Boolean =
        LedgerLoans.settledAfterPayment(principalMinorUnits, settledMinorUnits, paymentMinorUnits) != null

    fun canResolveLoans(
        principalMinorUnits: List<Long>,
        settledMinorUnits: List<Long>,
        requestedCount: Int,
    ): Boolean {
        if (requestedCount <= 0 || principalMinorUnits.size != requestedCount ||
            settledMinorUnits.size != requestedCount
        ) return false
        return principalMinorUnits.indices.all { index ->
            (LedgerLoans.outstandingMinorUnits(principalMinorUnits[index], settledMinorUnits[index]) ?: 0L) > 0L
        }
    }
}
