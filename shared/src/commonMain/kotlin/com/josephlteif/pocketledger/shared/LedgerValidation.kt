package com.josephlteif.pocketledger.shared

enum class TransactionValidationError {
    NO_MOVEMENTS,
    MISSING_MOVEMENT_ACCOUNT,
    ARCHIVED_MOVEMENT_ACCOUNT,
    MOVEMENT_CURRENCY_MISMATCH,
    NON_POSITIVE_MOVEMENT,
    MISSING_CATEGORY,
    ARCHIVED_CATEGORY,
    INVALID_AMOUNT_DUE,
    INVALID_CHANGE,
    MISSING_ATTACHMENT,
    SAME_TRANSFER_ACCOUNT,
    UNBALANCED_TRANSFER,
    MISSING_EXCHANGE_RATE,
    INVALID_LOAN_ACTIVITY,
}

enum class ValidationTransactionKind { EXPENSE, INCOME, TRANSFER }
enum class ValidationAccountType { CASH, BANK_ACCOUNT, LOAN, PHYSICAL_ASSET, INVESTMENT }
enum class ValidationLoanDirection { LENT, BORROWED }
enum class ValidationLoanActivity { FUNDING, PAYMENT }
enum class ValidationLoanFundingMethod { CASH_MOVEMENT, EXPENSE_PAID_FOR_BORROWER, EXPENSE_SPLIT }
enum class ValidationMetalPricingMode { AUTOMATIC, MANUAL }
enum class ValidationLedgerErrorCode {
    DUPLICATE_IDS,
    ACCOUNT_CURRENCY_MISMATCH,
    CATEGORY_PARENT_MISSING,
    CATEGORY_CYCLE,
    INVALID_TRANSACTION,
    INVALID_SCHEDULED_TRANSACTION,
    INVALID_SCHEDULE_RULE,
    INVALID_TEMPLATE,
    INVALID_BUDGET,
    INVALID_SAVINGS_GOAL,
    INVALID_EXCHANGE_RATE,
    INVALID_LOAN,
    INVALID_ASSET_TRACKING,
}

data class ValidationMoney(val currency: String, val minorUnits: Long)
data class ValidationMovement(
    val accountId: String,
    val money: ValidationMoney,
    val categoryId: String? = null,
)
data class ValidationChangeAdjustment(val requested: ValidationMoney, val actual: ValidationMoney)
data class ValidationLoanAllocation(val loanId: String, val amount: ValidationMoney)

data class ValidationTransaction(
    val id: String,
    val dateEpochSeconds: Double,
    val kind: ValidationTransactionKind,
    val categoryId: String? = null,
    val amountDue: ValidationMoney? = null,
    val outflows: List<ValidationMovement> = emptyList(),
    val inflows: List<ValidationMovement> = emptyList(),
    val exchangeRate: ExchangeRateSpec? = null,
    val changeAdjustment: ValidationChangeAdjustment? = null,
    val attachmentIds: List<String> = emptyList(),
    val loanId: String? = null,
    val loanPaymentId: String? = null,
    val loanActivity: ValidationLoanActivity? = null,
    val loanFundingMethod: ValidationLoanFundingMethod? = null,
    val loanPrincipalAmount: ValidationMoney? = null,
    val loanFundingAllocations: List<ValidationLoanAllocation> = emptyList(),
) {
    val hasLoanActivity: Boolean
        get() = loanId != null || loanPaymentId != null || loanActivity != null ||
            loanFundingMethod != null || loanPrincipalAmount != null || loanFundingAllocations.isNotEmpty()

    val expenseLoanAllocations: List<ValidationLoanAllocation>
        get() = loanFundingAllocations.ifEmpty {
            if (loanFundingMethod == ValidationLoanFundingMethod.EXPENSE_SPLIT &&
                loanId != null && loanPrincipalAmount != null
            ) listOf(ValidationLoanAllocation(loanId, loanPrincipalAmount)) else emptyList()
        }
}

data class ValidationCategory(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val isArchived: Boolean = false,
)

data class ValidationMetalPricing(
    val metal: String,
    val mode: ValidationMetalPricingMode,
    val manualPricePerGram: String? = null,
    val asOfEpochSeconds: String? = null,
)

data class ValidationMetalSale(
    val id: String,
    val weightGrams: String,
    val cost: ValidationMoney,
    val proceeds: ValidationMoney,
)

data class ValidationMetalPurchase(
    val id: String,
    val metal: String,
    val quantity: String,
    val weightPerItem: String,
    val purity: String,
    val weightGrams: String,
    val totalCost: ValidationMoney,
    val previousOpeningBalance: ValidationMoney? = null,
    val sales: List<ValidationMetalSale> = emptyList(),
)

data class ValidationInvestmentEntry(val id: String, val amount: ValidationMoney)
data class ValidationAssetTracking(
    val physicalAssetSubtype: String? = null,
    val transactionIds: List<String> = emptyList(),
    val metalPricing: List<ValidationMetalPricing> = emptyList(),
    val metalPurchases: List<ValidationMetalPurchase> = emptyList(),
    val investmentEntries: List<ValidationInvestmentEntry> = emptyList(),
)

data class ValidationAccount(
    val id: String,
    val name: String,
    val type: ValidationAccountType,
    val currency: String,
    val openingBalance: ValidationMoney,
    val includeInTotals: Boolean = true,
    val isArchived: Boolean = false,
    val tracking: ValidationAssetTracking? = null,
)

data class ValidationLoanPayment(
    val id: String,
    val dateEpochSeconds: Double,
    val amount: ValidationMoney,
    val transactionId: String? = null,
    val settlementId: String? = null,
)

data class ValidationLoan(
    val id: String,
    val counterparty: String,
    val counterpartyContactId: String? = null,
    val direction: ValidationLoanDirection,
    val currency: String,
    val startingAmount: ValidationMoney,
    val startedAtEpochSeconds: Double,
    val settlementAccountId: String? = null,
    val fundingTransactionId: String? = null,
    val legacyAccountId: String? = null,
    val payments: List<ValidationLoanPayment> = emptyList(),
)

data class ValidationLoanContact(val id: String, val name: String)
data class ValidationBudget(
    val id: String,
    val categoryId: String,
    val currency: String,
    val monthlyLimit: ValidationMoney,
    val limitChanges: List<Long> = emptyList(),
)
data class ValidationSchedule(val id: String, val recurrenceDay: Int, val transaction: ValidationTransaction)
data class ValidationTemplate(val id: String, val transaction: ValidationTransaction)
data class ValidationSavingsGoal(
    val id: String,
    val name: String,
    val targetAmount: ValidationMoney,
    val currentAmount: ValidationMoney,
)

data class ValidationLedgerSnapshot(
    val accounts: List<ValidationAccount>,
    val categories: List<ValidationCategory>,
    val transactions: List<ValidationTransaction>,
    val loans: List<ValidationLoan> = emptyList(),
    val loanContacts: List<ValidationLoanContact> = emptyList(),
    val managedLegacyLoanAccountIds: List<String> = emptyList(),
    val scheduledTransactions: List<ValidationSchedule> = emptyList(),
    val exchangeRates: List<ExchangeRateSpec> = emptyList(),
    val budgets: List<ValidationBudget> = emptyList(),
    val savingsGoals: List<ValidationSavingsGoal> = emptyList(),
    val templates: List<ValidationTemplate> = emptyList(),
    val attachmentIds: List<String> = emptyList(),
)

data class ValidationLedgerIssue(
    val code: ValidationLedgerErrorCode,
    val collection: String = "",
    val index: Int = -1,
    val name: String = "",
    val transactionError: TransactionValidationError? = null,
)

object LedgerValidation {
    fun invalidTransactions(
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean = true,
    ): List<ValidationLedgerIssue> {
        val attachmentSet = snapshot.attachmentIds.toSet()
        return snapshot.transactions.mapIndexedNotNull { index, transaction ->
            validateTransaction(
                transaction = transaction,
                snapshot = snapshot,
                allowArchivedReferences = allowArchivedReferences,
                requireDistinctTransferAccounts = false,
                attachmentIdSet = attachmentSet,
            )?.let { error ->
                ValidationLedgerIssue(
                    code = ValidationLedgerErrorCode.INVALID_TRANSACTION,
                    index = index,
                    transactionError = error,
                )
            }
        }
    }

    fun validateTransaction(
        transaction: ValidationTransaction,
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean = false,
        requireDistinctTransferAccounts: Boolean = false,
    ): TransactionValidationError? = validateTransaction(
        transaction = transaction,
        snapshot = snapshot,
        allowArchivedReferences = allowArchivedReferences,
        requireDistinctTransferAccounts = requireDistinctTransferAccounts,
        attachmentIdSet = null,
    )

    private fun validateTransaction(
        transaction: ValidationTransaction,
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean,
        requireDistinctTransferAccounts: Boolean,
        attachmentIdSet: Set<String>?,
    ): TransactionValidationError? {
        if (transaction.hasLoanActivity && !isValidLoanActivity(transaction, snapshot)) {
            return TransactionValidationError.INVALID_LOAN_ACTIVITY
        }
        if (transaction.outflows.isEmpty() && transaction.inflows.isEmpty() &&
            transaction.loanFundingMethod != ValidationLoanFundingMethod.EXPENSE_PAID_FOR_BORROWER
        ) return TransactionValidationError.NO_MOVEMENTS
        for (movement in transaction.outflows + transaction.inflows) {
            validateMovement(movement, transaction, snapshot, allowArchivedReferences)?.let { return it }
        }
        validateKind(transaction, snapshot, allowArchivedReferences)?.let { return it }
        if (transaction.amountDue?.minorUnits?.let { it <= 0L } == true) return TransactionValidationError.INVALID_AMOUNT_DUE
        if (!isValidChange(transaction.changeAdjustment)) return TransactionValidationError.INVALID_CHANGE
        val validAttachments = attachmentIdSet ?: snapshot.attachmentIds.toSet()
        if (!validAttachments.containsAll(transaction.attachmentIds)) {
            return TransactionValidationError.MISSING_ATTACHMENT
        }
        return validateTransfer(transaction, requireDistinctTransferAccounts)
    }

    private fun validateMovement(
        movement: ValidationMovement,
        transaction: ValidationTransaction,
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean,
    ): TransactionValidationError? {
        val account = snapshot.accounts.firstOrNull { it.id == movement.accountId }
            ?: return TransactionValidationError.MISSING_MOVEMENT_ACCOUNT
        movement.categoryId?.let { id ->
            val category = snapshot.categories.firstOrNull { it.id == id }
                ?: return TransactionValidationError.MISSING_CATEGORY
            if (category.isArchived && !allowArchivedReferences) return TransactionValidationError.ARCHIVED_CATEGORY
        }
        if (account.isArchived && !allowArchivedReferences) return TransactionValidationError.ARCHIVED_MOVEMENT_ACCOUNT
        if (movement.money.currency != account.currency) {
            val rate = transaction.exchangeRate ?: return TransactionValidationError.MISSING_EXCHANGE_RATE
            if (LedgerConversion.convertMinorUnits(movement.money.minorUnits, movement.money.currency, account.currency, rate) == null) {
                return TransactionValidationError.MOVEMENT_CURRENCY_MISMATCH
            }
        }
        return if (movement.money.minorUnits <= 0L) TransactionValidationError.NON_POSITIVE_MOVEMENT else null
    }

    private fun validateKind(
        transaction: ValidationTransaction,
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean,
    ): TransactionValidationError? = when (transaction.kind) {
        ValidationTransactionKind.EXPENSE -> {
            if (transaction.outflows.isEmpty()) TransactionValidationError.NO_MOVEMENTS
            else validateCategory(transaction.categoryId, snapshot, allowArchivedReferences)
        }
        ValidationTransactionKind.INCOME ->
            if (transaction.inflows.isEmpty()) TransactionValidationError.NO_MOVEMENTS else null
        ValidationTransactionKind.TRANSFER ->
            if (transaction.loanId == null && (transaction.outflows.isEmpty() || transaction.inflows.isEmpty())) {
                TransactionValidationError.NO_MOVEMENTS
            } else null
    }

    private fun validateCategory(
        categoryId: String?,
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean,
    ): TransactionValidationError? {
        if (categoryId == null) return null
        val category = snapshot.categories.firstOrNull { it.id == categoryId }
            ?: return TransactionValidationError.MISSING_CATEGORY
        return if (category.isArchived && !allowArchivedReferences) TransactionValidationError.ARCHIVED_CATEGORY else null
    }

    private fun isValidChange(change: ValidationChangeAdjustment?): Boolean = change == null ||
        (change.requested.currency == change.actual.currency &&
            change.requested.minorUnits >= 0L && change.actual.minorUnits >= 0L)

    private fun validateTransfer(
        transaction: ValidationTransaction,
        requireDistinctTransferAccounts: Boolean,
    ): TransactionValidationError? {
        if (transaction.kind != ValidationTransactionKind.TRANSFER || transaction.loanId != null) return null
        val currencies = (transaction.outflows + transaction.inflows).map { it.money.currency }.toSet()
        if (currencies.size == 1) return sameCurrencyTransferError(transaction, requireDistinctTransferAccounts)
        val rate = transaction.exchangeRate ?: return TransactionValidationError.MISSING_EXCHANGE_RATE
        val targetCurrency = transaction.outflows.firstOrNull()?.money?.currency
            ?: return TransactionValidationError.NO_MOVEMENTS
        val outflows = convertLegs(transaction.outflows, targetCurrency, rate)
            ?: return TransactionValidationError.MISSING_EXCHANGE_RATE
        val inflows = convertLegs(transaction.inflows, targetCurrency, rate)
            ?: return TransactionValidationError.MISSING_EXCHANGE_RATE
        return transferError(LedgerBalances.sameCurrencyTransfer(outflows, inflows, requireDistinctTransferAccounts).error)
    }

    private fun convertLegs(
        movements: List<ValidationMovement>,
        currency: String,
        rate: ExchangeRateSpec,
    ): List<TransferLeg>? = movements.map { movement ->
        val amount = LedgerConversion.convertMinorUnits(movement.money.minorUnits, movement.money.currency, currency, rate)
            ?: return null
        TransferLeg(movement.accountId, amount)
    }

    private fun sameCurrencyTransferError(
        transaction: ValidationTransaction,
        requireDistinctTransferAccounts: Boolean,
    ): TransactionValidationError? = transferError(
        LedgerBalances.sameCurrencyTransfer(
            transaction.outflows.map { TransferLeg(it.accountId, it.money.minorUnits) },
            transaction.inflows.map { TransferLeg(it.accountId, it.money.minorUnits) },
            requireDistinctTransferAccounts,
        ).error,
    )

    private fun transferError(error: SameCurrencyTransferError?): TransactionValidationError? = when (error) {
        null -> null
        SameCurrencyTransferError.SAME_TRANSFER_ACCOUNT -> TransactionValidationError.SAME_TRANSFER_ACCOUNT
        SameCurrencyTransferError.UNBALANCED_TRANSFER, SameCurrencyTransferError.NON_POSITIVE_AMOUNT ->
            TransactionValidationError.UNBALANCED_TRANSFER
        SameCurrencyTransferError.NO_MOVEMENTS -> TransactionValidationError.NO_MOVEMENTS
    }

    private fun isValidLoanActivity(transaction: ValidationTransaction, snapshot: ValidationLedgerSnapshot): Boolean {
        if (transaction.loanFundingMethod == ValidationLoanFundingMethod.EXPENSE_SPLIT) {
            return isValidExpenseLoanSplit(transaction, snapshot)
        }
        val loanId = transaction.loanId ?: return false
        val activity = transaction.loanActivity ?: return false
        val principal = transaction.loanPrincipalAmount ?: return false
        val loan = snapshot.loans.firstOrNull { it.id == loanId } ?: return false
        if (principal.minorUnits <= 0L || principal.currency != loan.currency) return false
        if (transaction.kind != ValidationTransactionKind.TRANSFER || transaction.categoryId != null ||
            transaction.amountDue != null || transaction.changeAdjustment != null
        ) return false
        return when (activity) {
            ValidationLoanActivity.FUNDING -> isValidFunding(transaction, snapshot, loan, principal)
            ValidationLoanActivity.PAYMENT -> isValidPayment(transaction, snapshot, loan, principal)
        }
    }

    private fun isValidFunding(
        transaction: ValidationTransaction,
        snapshot: ValidationLedgerSnapshot,
        loan: ValidationLoan,
        principal: ValidationMoney,
    ): Boolean {
        if (transaction.loanPaymentId != null || loan.fundingTransactionId != transaction.id ||
            transaction.dateEpochSeconds != loan.startedAtEpochSeconds
        ) return false
        if (transaction.loanFundingMethod == ValidationLoanFundingMethod.EXPENSE_PAID_FOR_BORROWER) {
            return loan.direction == ValidationLoanDirection.BORROWED && principal == loan.startingAmount &&
                loan.settlementAccountId == null && transaction.exchangeRate == null &&
                transaction.outflows.isEmpty() && transaction.inflows.isEmpty()
        }
        val movement = oneLoanMovement(transaction) ?: return false
        val account = snapshot.accounts.firstOrNull { it.id == movement.accountId } ?: return false
        if (!isCashAccount(account) || convertedAmount(movement.money, loan.currency, transaction.exchangeRate) != principal.minorUnits ||
            loan.settlementAccountId != movement.accountId
        ) return false
        return if (loan.direction == ValidationLoanDirection.LENT) transaction.outflows.isNotEmpty()
        else transaction.inflows.isNotEmpty()
    }

    private fun isValidPayment(
        transaction: ValidationTransaction,
        snapshot: ValidationLedgerSnapshot,
        loan: ValidationLoan,
        principal: ValidationMoney,
    ): Boolean {
        if (transaction.loanFundingMethod != null) return false
        val movement = oneLoanMovement(transaction) ?: return false
        val account = snapshot.accounts.firstOrNull { it.id == movement.accountId } ?: return false
        val payment = loan.payments.firstOrNull { it.id == transaction.loanPaymentId } ?: return false
        if (!isCashAccount(account) || convertedAmount(movement.money, loan.currency, transaction.exchangeRate) != principal.minorUnits ||
            payment.transactionId != transaction.id || payment.dateEpochSeconds != transaction.dateEpochSeconds || payment.amount != principal
        ) return false
        return if (loan.direction == ValidationLoanDirection.LENT) transaction.inflows.isNotEmpty()
        else transaction.outflows.isNotEmpty()
    }

    private fun isValidExpenseLoanSplit(transaction: ValidationTransaction, snapshot: ValidationLedgerSnapshot): Boolean {
        val allocations = transaction.expenseLoanAllocations
        if (transaction.kind != ValidationTransactionKind.EXPENSE || transaction.loanActivity != ValidationLoanActivity.FUNDING ||
            transaction.loanPaymentId != null || allocations.isEmpty() || allocations.map { it.loanId }.toSet().size != allocations.size ||
            transaction.outflows.size != 1 || transaction.inflows.any { it.money.minorUnits <= 0L }
        ) return false
        val payment = transaction.outflows.single()
        val account = snapshot.accounts.firstOrNull { it.id == payment.accountId } ?: return false
        if (!isCashAccount(account) || !isValidAllocationShape(transaction, allocations)) return false
        if (expenseSplitRemainder(payment.money, allocations, transaction.inflows, transaction.exchangeRate) == null) return false
        return allocations.all { isValidExpenseLoanAllocation(it, transaction, payment, snapshot) }
    }

    private fun isValidAllocationShape(
        transaction: ValidationTransaction,
        allocations: List<ValidationLoanAllocation>,
    ): Boolean = if (transaction.loanFundingAllocations.isEmpty()) {
        allocations.size == 1 && transaction.loanId == allocations[0].loanId &&
            transaction.loanPrincipalAmount == allocations[0].amount
    } else transaction.loanId == null && transaction.loanPrincipalAmount == null

    private fun isValidExpenseLoanAllocation(
        allocation: ValidationLoanAllocation,
        transaction: ValidationTransaction,
        payment: ValidationMovement,
        snapshot: ValidationLedgerSnapshot,
    ): Boolean {
        val loan = snapshot.loans.firstOrNull { it.id == allocation.loanId } ?: return false
        return loan.direction == ValidationLoanDirection.LENT && loan.currency == allocation.amount.currency &&
            loan.startingAmount == allocation.amount && loan.startedAtEpochSeconds == transaction.dateEpochSeconds &&
            loan.settlementAccountId == payment.accountId && loan.fundingTransactionId == transaction.id
    }

    private fun expenseSplitRemainder(
        payment: ValidationMoney,
        allocations: List<ValidationLoanAllocation>,
        refunds: List<ValidationMovement>,
        exchangeRate: ExchangeRateSpec?,
    ): Long? {
        val currency = allocations.firstOrNull()?.amount?.currency ?: return null
        val principals = allocations.map { it.amount }
        if (principals.any { it.currency != currency || it.minorUnits <= 0L }) return null
        val principalTotal = LedgerTotals.sumMinorUnits(principals.map { it.minorUnits }) ?: return null
        if (payment.currency != currency || principalTotal > payment.minorUnits) return null
        var remaining = payment.minorUnits - principalTotal
        for (refund in refunds) {
            val amount = convertedAmount(refund.money, payment.currency, exchangeRate) ?: return null
            if (amount < 0L || amount > remaining) return null
            remaining -= amount
        }
        return remaining
    }

    private fun oneLoanMovement(transaction: ValidationTransaction): ValidationMovement? {
        if (transaction.outflows.size + transaction.inflows.size != 1) return null
        return (transaction.outflows + transaction.inflows).single()
    }

    private fun isCashAccount(account: ValidationAccount): Boolean =
        account.type == ValidationAccountType.CASH || account.type == ValidationAccountType.BANK_ACCOUNT

    private fun convertedAmount(money: ValidationMoney, currency: String, rate: ExchangeRateSpec?): Long? =
        LedgerConversion.convertMinorUnits(money.minorUnits, money.currency, currency, rate)

    fun validateLedger(
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean = true,
    ): ValidationLedgerIssue? {
        duplicateIssue(snapshot)?.let { return it }
        accountCurrencyIssue(snapshot)?.let { return it }
        validateAssetTracking(snapshot)?.let { return it }
        validateLegacyAccounts(snapshot)?.let { return it }
        validateLoans(snapshot)?.let { return it }
        validateSettlementGroups(snapshot)?.let { return it }
        validateCategories(snapshot)?.let { return it }
        validateTransactions(snapshot, allowArchivedReferences)?.let { return it }
        validateSchedules(snapshot, allowArchivedReferences)?.let { return it }
        validateTemplates(snapshot, allowArchivedReferences)?.let { return it }
        validateBudgets(snapshot)?.let { return it }
        validateSavingsGoals(snapshot)?.let { return it }
        return validateExchangeRates(snapshot)
    }

    private fun duplicateIssue(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        val collections = listOf(
            "accounts" to snapshot.accounts.map { it.id }, "categories" to snapshot.categories.map { it.id },
            "transactions" to snapshot.transactions.map { it.id }, "loans" to snapshot.loans.map { it.id },
            "loan contacts" to snapshot.loanContacts.map { it.id },
            "loan payments" to snapshot.loans.flatMap { loan -> loan.payments.map { it.id } },
            "scheduled transactions" to snapshot.scheduledTransactions.map { it.id },
            "budgets" to snapshot.budgets.map { it.id }, "savings goals" to snapshot.savingsGoals.map { it.id },
            "templates" to snapshot.templates.map { it.id }, "attachments" to snapshot.attachmentIds,
        )
        val duplicate = collections.firstOrNull { (_, ids) -> ids.toSet().size != ids.size } ?: return null
        return ValidationLedgerIssue(ValidationLedgerErrorCode.DUPLICATE_IDS, collection = duplicate.first)
    }

    private fun accountCurrencyIssue(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        val account = snapshot.accounts.firstOrNull { it.openingBalance.currency != it.currency } ?: return null
        return ValidationLedgerIssue(ValidationLedgerErrorCode.ACCOUNT_CURRENCY_MISMATCH, name = account.name)
    }

    private fun validateLegacyAccounts(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        for (accountId in snapshot.managedLegacyLoanAccountIds) {
            val account = snapshot.accounts.firstOrNull { it.id == accountId }
            if (account == null || account.type != ValidationAccountType.LOAN || !account.isArchived || account.includeInTotals) {
                return invalidLoan("legacy account")
            }
        }
        return null
    }

    private fun validateLoans(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        val transactionById = snapshot.transactions.associateBy { it.id }
        val managedLegacyIds = snapshot.managedLegacyLoanAccountIds.toSet()
        for (loan in snapshot.loans) {
            if (!isValidLoanRecord(loan, snapshot, transactionById, managedLegacyIds)) return invalidLoan(loan.counterparty)
        }
        return null
    }

    private fun isValidLoanRecord(
        loan: ValidationLoan,
        snapshot: ValidationLedgerSnapshot,
        transactionById: Map<String, ValidationTransaction>,
        managedLegacyIds: Set<String>,
    ): Boolean {
        val paymentTotal = LedgerTotals.sumMinorUnits(loan.payments.map { it.amount.minorUnits }) ?: return false
        if (loan.counterparty.isBlank() || loan.startingAmount.currency != loan.currency ||
            loan.startingAmount.minorUnits <= 0L || paymentTotal > loan.startingAmount.minorUnits ||
            loan.payments.any { it.amount.currency != loan.currency || it.amount.minorUnits <= 0L }
        ) return false
        if (!isValidLoanAccounts(loan, snapshot, managedLegacyIds)) return false
        if (!areLoanPaymentReferencesValid(loan, snapshot, transactionById)) return false
        val fundingId = loan.fundingTransactionId ?: return loan.legacyAccountId != null
        return transactionById[fundingId]?.let { transaction ->
            transaction.loanActivity == ValidationLoanActivity.FUNDING &&
                (transaction.loanId == loan.id || transaction.expenseLoanAllocations.any { it.loanId == loan.id })
        } == true
    }

    private fun isValidLoanAccounts(
        loan: ValidationLoan,
        snapshot: ValidationLedgerSnapshot,
        managedLegacyIds: Set<String>,
    ): Boolean {
        if (loan.settlementAccountId != null) {
            val settlement = snapshot.accounts.firstOrNull { it.id == loan.settlementAccountId } ?: return false
            if (!isCashAccount(settlement)) return false
        }
        val legacyId = loan.legacyAccountId ?: return loan.fundingTransactionId != null
        val legacy = snapshot.accounts.firstOrNull { it.id == legacyId } ?: return false
        return legacy.type == ValidationAccountType.LOAN && legacy.isArchived && !legacy.includeInTotals &&
            legacyId in managedLegacyIds && loan.fundingTransactionId == null
    }

    private fun areLoanPaymentReferencesValid(
        loan: ValidationLoan,
        snapshot: ValidationLedgerSnapshot,
        transactionById: Map<String, ValidationTransaction>,
    ): Boolean = loan.payments.all { payment ->
        val transactionId = payment.transactionId ?: return@all payment.settlementId != null
        transactionById[transactionId]?.let { transaction ->
            transaction.loanId == loan.id && transaction.loanPaymentId == payment.id &&
                transaction.loanActivity == ValidationLoanActivity.PAYMENT &&
                transaction.loanPrincipalAmount == payment.amount && transaction.dateEpochSeconds == payment.dateEpochSeconds
        } == true
    }

    private fun validateSettlementGroups(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        val payments = snapshot.loans.flatMap { loan -> loan.payments.filter { it.settlementId != null }.map { loan to it } }
        val bySettlement = payments.groupBy { it.second.settlementId }
        for (group in bySettlement.values) {
            if (!isValidSettlementGroup(group, snapshot)) return invalidLoan(group.first().first.counterparty)
        }
        return null
    }

    private fun isValidSettlementGroup(
        group: List<Pair<ValidationLoan, ValidationLoanPayment>>,
        snapshot: ValidationLedgerSnapshot,
    ): Boolean {
        val loans = group.map { it.first }
        val cashPayments = group.filter { it.second.transactionId != null }
        val offsets = group.filter { it.second.transactionId == null && it.second.settlementId != null }
        val keys = loans.map { loanCounterpartyKey(it, snapshot) }.toSet()
        val currencies = group.map { it.second.amount.currency }.toSet()
        val directions = cashPayments.map { it.first.direction }.toSet()
        val lent = LedgerTotals.sumMinorUnits(offsets.filter { it.first.direction == ValidationLoanDirection.LENT }.map { it.second.amount.minorUnits }) ?: return false
        val borrowed = LedgerTotals.sumMinorUnits(offsets.filter { it.first.direction == ValidationLoanDirection.BORROWED }.map { it.second.amount.minorUnits }) ?: return false
        return cashPayments.isNotEmpty() && keys.size == 1 && currencies.size == 1 && directions.size == 1 && lent == borrowed
    }

    private fun loanCounterpartyKey(loan: ValidationLoan, snapshot: ValidationLedgerSnapshot): String {
        val contactId = loan.counterpartyContactId ?: snapshot.loanContacts.firstOrNull {
            it.name.trim().equals(loan.counterparty.trim(), ignoreCase = true)
        }?.id
        return if (contactId != null) "contact:$contactId" else "name:${loan.counterparty.trim().lowercase()}"
    }

    private fun validateCategories(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        val byId = snapshot.categories.associateBy { it.id }
        for (category in snapshot.categories) {
            if (category.parentId != null && category.parentId !in byId) {
                return ValidationLedgerIssue(ValidationLedgerErrorCode.CATEGORY_PARENT_MISSING, name = category.name)
            }
            if (hasCategoryCycle(category, byId)) return ValidationLedgerIssue(ValidationLedgerErrorCode.CATEGORY_CYCLE, name = category.name)
        }
        return null
    }

    private fun hasCategoryCycle(category: ValidationCategory, byId: Map<String, ValidationCategory>): Boolean {
        val visited = mutableSetOf<String>()
        var currentId: String? = category.id
        while (currentId != null) {
            if (!visited.add(currentId)) return true
            currentId = byId[currentId]?.parentId
        }
        return false
    }

    private fun validateTransactions(
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean,
    ): ValidationLedgerIssue? {
        snapshot.transactions.forEachIndexed { index, transaction ->
            validateTransaction(transaction, snapshot, allowArchivedReferences)?.let {
                return transactionIssue(ValidationLedgerErrorCode.INVALID_TRANSACTION, index, it)
            }
        }
        return null
    }

    private fun validateSchedules(
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean,
    ): ValidationLedgerIssue? {
        snapshot.scheduledTransactions.forEachIndexed { index, schedule ->
            if (schedule.recurrenceDay !in 1..31) return ValidationLedgerIssue(ValidationLedgerErrorCode.INVALID_SCHEDULE_RULE, index = index)
            validateTransaction(schedule.transaction, snapshot, allowArchivedReferences)?.let {
                return transactionIssue(ValidationLedgerErrorCode.INVALID_SCHEDULED_TRANSACTION, index, it)
            }
        }
        return null
    }

    private fun validateTemplates(
        snapshot: ValidationLedgerSnapshot,
        allowArchivedReferences: Boolean,
    ): ValidationLedgerIssue? {
        snapshot.templates.forEachIndexed { index, template ->
            validateTransaction(template.transaction, snapshot, allowArchivedReferences)?.let {
                return transactionIssue(ValidationLedgerErrorCode.INVALID_TEMPLATE, index, it)
            }
        }
        return null
    }

    private fun validateBudgets(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        snapshot.budgets.forEachIndexed { index, budget ->
            val valid = snapshot.categories.any { it.id == budget.categoryId } &&
                budget.monthlyLimit.currency == budget.currency && budget.monthlyLimit.minorUnits > 0L &&
                budget.limitChanges.all { it > 0L }
            if (!valid) return ValidationLedgerIssue(ValidationLedgerErrorCode.INVALID_BUDGET, index = index)
        }
        return null
    }

    private fun validateSavingsGoals(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        snapshot.savingsGoals.forEachIndexed { index, goal ->
            val valid = goal.name.isNotBlank() && goal.targetAmount.minorUnits > 0L &&
                goal.currentAmount.minorUnits >= 0L && goal.targetAmount.currency == goal.currentAmount.currency
            if (!valid) return ValidationLedgerIssue(ValidationLedgerErrorCode.INVALID_SAVINGS_GOAL, index = index)
        }
        return null
    }

    private fun validateExchangeRates(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        snapshot.exchangeRates.forEachIndexed { index, rate ->
            val amount = rate.quoteUnitsPerBaseUnit.trim().toDoubleOrNull()
            if (rate.baseCurrency == rate.quoteCurrency || amount == null || !amount.isFinite() || amount <= 0.0) {
                return ValidationLedgerIssue(ValidationLedgerErrorCode.INVALID_EXCHANGE_RATE, index = index)
            }
        }
        return null
    }

    private fun validateAssetTracking(snapshot: ValidationLedgerSnapshot): ValidationLedgerIssue? {
        val transactionIds = snapshot.transactions.map { it.id }.toSet()
        val trackingIds = mutableSetOf<String>()
        for (account in snapshot.accounts) {
            val tracking = account.tracking ?: continue
            if (!isValidTrackingShape(account, tracking, transactionIds) || !isValidPricing(tracking)) {
                return invalidAssetTracking(account.name)
            }
            if (tracking.metalPurchases.any { !isValidPurchase(it, account, trackingIds) } ||
                tracking.investmentEntries.any { !trackingIds.add(it.id) || it.amount.currency != account.currency }
            ) return invalidAssetTracking(account.name)
        }
        return null
    }

    private fun isValidTrackingShape(
        account: ValidationAccount,
        tracking: ValidationAssetTracking,
        transactionIds: Set<String>,
    ): Boolean {
        val subtype = tracking.physicalAssetSubtype
        val isOtherPhysical = account.type == ValidationAccountType.PHYSICAL_ASSET && subtype == "other"
        val subtypeMatches = subtype !in setOf("gold", "silver") || tracking.metalPurchases.all { it.metal == subtype }
        val validType = (isOtherPhysical && tracking.metalPurchases.isEmpty() && tracking.metalPricing.isEmpty()) ||
            (account.type == ValidationAccountType.PHYSICAL_ASSET && !isOtherPhysical && tracking.investmentEntries.isEmpty() && subtypeMatches) ||
            (account.type == ValidationAccountType.INVESTMENT && subtype == null && tracking.metalPurchases.isEmpty())
        return validType && tracking.transactionIds.all { it in transactionIds } &&
            tracking.metalPricing.map { it.metal }.toSet().size == tracking.metalPricing.size
    }

    private fun isValidPricing(tracking: ValidationAssetTracking): Boolean =
        tracking.metalPricing.filter { it.mode == ValidationMetalPricingMode.MANUAL }.all { setting ->
            val price = setting.manualPricePerGram?.toDoubleOrNull()
            val date = setting.asOfEpochSeconds?.toDoubleOrNull()
            price != null && price.isFinite() && price > 0.0 && date != null && date.isFinite()
        }

    private fun isValidPurchase(
        purchase: ValidationMetalPurchase,
        account: ValidationAccount,
        trackingIds: MutableSet<String>,
    ): Boolean {
        val quantity = purchase.quantity.toDoubleOrNull()
        val unitWeight = purchase.weightPerItem.toDoubleOrNull()
        val purity = purchase.purity.toDoubleOrNull()
        val weight = purchase.weightGrams.toDoubleOrNull()
        if (!trackingIds.add(purchase.id) || quantity == null || !quantity.isFinite() || quantity <= 0.0 ||
            unitWeight == null || !unitWeight.isFinite() || unitWeight <= 0.0 || purity == null || !purity.isFinite() || purity <= 0.0 || purity > 1.0 ||
            weight == null || !weight.isFinite() || weight <= 0.0 || weight > 1_000_000_000.0 || purchase.totalCost.currency != account.currency ||
            purchase.totalCost.minorUnits <= 0L || purchase.previousOpeningBalance?.currency?.let { it != account.currency } == true
        ) return false
        return isValidSales(purchase, account, trackingIds, weight, purchase.totalCost.minorUnits)
    }

    private fun isValidSales(
        purchase: ValidationMetalPurchase,
        account: ValidationAccount,
        trackingIds: MutableSet<String>,
        weight: Double,
        cost: Long,
    ): Boolean {
        var remainingWeight = weight
        var remainingCost = cost
        for (sale in purchase.sales) {
            val soldWeight = sale.weightGrams.toDoubleOrNull()
            if (!trackingIds.add(sale.id) || soldWeight == null || !soldWeight.isFinite() || soldWeight <= 0.0 || soldWeight > remainingWeight ||
                sale.cost.currency != account.currency || sale.cost.minorUnits < 0L || sale.cost.minorUnits > remainingCost ||
                sale.proceeds.currency != account.currency || sale.proceeds.minorUnits < 0L
            ) return false
            remainingWeight -= soldWeight
            remainingCost -= sale.cost.minorUnits
        }
        return true
    }

    private fun transactionIssue(
        code: ValidationLedgerErrorCode,
        index: Int,
        error: TransactionValidationError,
    ) = ValidationLedgerIssue(code, index = index, transactionError = error)

    private fun invalidLoan(name: String) = ValidationLedgerIssue(ValidationLedgerErrorCode.INVALID_LOAN, name = name)
    private fun invalidAssetTracking(name: String) = ValidationLedgerIssue(ValidationLedgerErrorCode.INVALID_ASSET_TRACKING, name = name)
}
