import Foundation
import LedgerShared

enum FinanceTransactionValidationError: LocalizedError, Equatable {
    case noMovements
    case missingMovementAccount
    case archivedMovementAccount
    case movementCurrencyMismatch
    case nonPositiveMovement
    case missingCategory
    case archivedCategory
    case invalidAmountDue
    case invalidChange
    case missingAttachment
    case sameTransferAccount
    case unbalancedTransfer
    case missingExchangeRate
    case invalidLoanActivity

    var errorDescription: String? {
        switch self {
        case .noMovements:
            return "Add at least one account movement."
        case .missingMovementAccount:
            return "Every movement must use an existing account."
        case .archivedMovementAccount:
            return "Choose an active account for this transaction."
        case .movementCurrencyMismatch:
            return "A movement amount must use its account's currency, or include a valid exchange rate."
        case .nonPositiveMovement:
            return "Movement amounts must be greater than zero."
        case .missingCategory:
            return "Choose an existing category or leave the expense uncategorized."
        case .archivedCategory:
            return "Choose an active category for this transaction."
        case .invalidAmountDue:
            return "The bill total must be greater than zero."
        case .invalidChange:
            return "Requested and actual change must use the same currency and cannot be negative."
        case .missingAttachment:
            return "Every transaction attachment must exist in the ledger."
        case .sameTransferAccount:
            return "Choose different sending and receiving accounts."
        case .unbalancedTransfer:
            return "A same-currency transfer must send and receive the same amount."
        case .missingExchangeRate:
            return "Add an exchange rate for this cross-currency transaction."
        case .invalidLoanActivity:
            return "Loan activity must match its linked loan and funding or payment entry."
        }
    }
}

private func validationMoney(_ money: Money) -> ValidationMoney {
    ValidationMoney(currency: money.currency.rawValue, minorUnits: money.minorUnits)
}

private func validationRate(_ rate: ExchangeRate?) -> ExchangeRateSpec? {
    guard let rate else { return nil }
    return ExchangeRateSpec(
        baseCurrency: rate.baseCurrency.rawValue,
        quoteCurrency: rate.quoteCurrency.rawValue,
        quoteUnitsPerBaseUnit: NSDecimalNumber(decimal: rate.quoteUnitsPerBaseUnit).stringValue
    )
}

private func validationKind(_ kind: TransactionKind) -> ValidationTransactionKind {
    switch kind {
    case .expense: .expense
    case .income: .income
    case .transfer: .transfer
    }
}

private func validationMovement(_ movement: MoneyMovement) -> ValidationMovement {
    ValidationMovement(
        accountId: movement.accountID.uuidString,
        money: validationMoney(movement.money),
        categoryId: movement.categoryID?.uuidString
    )
}

private func validationLoanActivity(_ activity: LoanLedgerActivity?) -> ValidationLoanActivity? {
    activity.map { $0 == .funding ? .funding : .payment }
}

private func validationFundingMethod(_ method: LoanFundingMethod?) -> ValidationLoanFundingMethod? {
    method.map {
        switch $0 {
        case .cashMovement: .cashMovement
        case .expensePaidForBorrower: .expensePaidForBorrower
        case .expenseSplit: .expenseSplit
        }
    }
}

private func validationChange(_ change: ChangeAdjustment?) -> ValidationChangeAdjustment? {
    change.map { ValidationChangeAdjustment(requested: validationMoney($0.requested), actual: validationMoney($0.actual)) }
}

private func validationAllocations(_ allocations: [LoanFundingAllocation]) -> [ValidationLoanAllocation] {
    allocations.map { ValidationLoanAllocation(loanId: $0.loanID.uuidString, amount: validationMoney($0.amount)) }
}

private func validationTransaction(_ transaction: LedgerTransaction) -> ValidationTransaction {
    ValidationTransaction(
        id: transaction.id.uuidString,
        dateEpochSeconds: transaction.date.timeIntervalSince1970,
        kind: validationKind(transaction.kind),
        categoryId: transaction.categoryID?.uuidString,
        amountDue: transaction.amountDue.map(validationMoney),
        outflows: transaction.outflows.map(validationMovement),
        inflows: transaction.inflows.map(validationMovement),
        exchangeRate: validationRate(transaction.exchangeRate),
        changeAdjustment: validationChange(transaction.changeAdjustment),
        attachmentIds: transaction.attachmentIDs.map(\.uuidString),
        loanId: transaction.loanID?.uuidString,
        loanPaymentId: transaction.loanPaymentID?.uuidString,
        loanActivity: validationLoanActivity(transaction.loanActivity),
        loanFundingMethod: validationFundingMethod(transaction.loanFundingMethod),
        loanPrincipalAmount: transaction.loanPrincipalAmount.map(validationMoney),
        loanFundingAllocations: validationAllocations(transaction.loanFundingAllocations)
    )
}

private func validationMetalPricing(_ setting: MetalPriceSetting) -> ValidationMetalPricing {
    ValidationMetalPricing(
        metal: setting.metal.rawValue,
        mode: setting.mode == .manual ? .manual : .automatic,
        manualPricePerGram: setting.manualPricePerGram.map { NSDecimalNumber(decimal: $0).stringValue },
        asOfEpochSeconds: setting.asOf.map { String($0.timeIntervalSince1970) }
    )
}

private func validationMetalSale(_ sale: MetalSale) -> ValidationMetalSale {
    ValidationMetalSale(
        id: sale.id.uuidString,
        weightGrams: NSDecimalNumber(decimal: sale.weightGrams).stringValue,
        cost: validationMoney(sale.cost),
        proceeds: validationMoney(sale.proceeds)
    )
}

private func validationMetalPurchase(_ purchase: MetalPurchase) -> ValidationMetalPurchase {
    ValidationMetalPurchase(
        id: purchase.id.uuidString,
        metal: purchase.metal.rawValue,
        quantity: NSDecimalNumber(decimal: purchase.quantity).stringValue,
        weightPerItem: NSDecimalNumber(decimal: purchase.weightPerItem).stringValue,
        purity: NSDecimalNumber(decimal: purchase.purity).stringValue,
        weightGrams: NSDecimalNumber(decimal: purchase.weightGrams).stringValue,
        totalCost: validationMoney(purchase.totalCost),
        previousOpeningBalance: purchase.previousOpeningBalance.map(validationMoney),
        sales: purchase.sales.map(validationMetalSale)
    )
}

private func validationTracking(_ tracking: AccountTracking) -> ValidationAssetTracking {
    ValidationAssetTracking(
        physicalAssetSubtype: tracking.physicalAssetSubtype?.rawValue,
        transactionIds: Array(tracking.transactionIDs).map(\.uuidString),
        metalPricing: tracking.metalPricing.map(validationMetalPricing),
        metalPurchases: tracking.metalPurchases.map(validationMetalPurchase),
        investmentEntries: tracking.investmentEntries.map {
            ValidationInvestmentEntry(id: $0.id.uuidString, amount: validationMoney($0.amount))
        }
    )
}

private func validationAccount(_ account: Account) -> ValidationAccount {
    let type: ValidationAccountType
    switch account.type {
    case .cash: type = .cash
    case .bankAccount: type = .bankAccount
    case .loan: type = .loan
    case .physicalAsset: type = .physicalAsset
    case .investment: type = .investment
    }
    return ValidationAccount(
        id: account.id.uuidString,
        name: account.name,
        type: type,
        currency: account.currency.rawValue,
        openingBalance: validationMoney(account.openingBalance),
        includeInTotals: account.includeInTotals,
        isArchived: account.isArchived,
        tracking: account.tracking.map(validationTracking)
    )
}

private func validationLoan(_ loan: Loan) -> ValidationLoan {
    ValidationLoan(
        id: loan.id.uuidString,
        counterparty: loan.counterparty,
        counterpartyContactId: loan.counterpartyContactID?.uuidString,
        direction: loan.direction == .lent ? .lent : .borrowed,
        currency: loan.currency.rawValue,
        startingAmount: validationMoney(loan.startingAmount),
        startedAtEpochSeconds: loan.startedAt.timeIntervalSince1970,
        settlementAccountId: loan.settlementAccountID?.uuidString,
        fundingTransactionId: loan.fundingTransactionID?.uuidString,
        legacyAccountId: loan.legacyAccountID?.uuidString,
        payments: loan.payments.map {
            ValidationLoanPayment(
                id: $0.id.uuidString,
                dateEpochSeconds: $0.date.timeIntervalSince1970,
                amount: validationMoney($0.amount),
                transactionId: $0.transactionID?.uuidString,
                settlementId: $0.settlementID?.uuidString
            )
        }
    )
}

private func validationCategory(_ category: LedgerCategory) -> ValidationCategory {
    ValidationCategory(
        id: category.id.uuidString,
        name: category.name,
        parentId: category.parentID?.uuidString,
        isArchived: category.isArchived
    )
}

private func validationSchedule(_ schedule: ScheduledTransaction) -> ValidationSchedule {
    ValidationSchedule(
        id: schedule.id.uuidString,
        recurrenceDay: Int32(schedule.recurrenceDay),
        transaction: validationTransaction(schedule.transactionTemplate)
    )
}

private func validationBudget(_ budget: LedgerBudget) -> ValidationBudget {
    ValidationBudget(
        id: budget.id.uuidString,
        categoryId: budget.categoryID.uuidString,
        currency: budget.currency.rawValue,
        monthlyLimit: validationMoney(budget.monthlyLimit),
        limitChanges: (budget.limitChanges ?? []).map { KotlinLong(longLong: $0.minorUnits) }
    )
}

private func validationSavingsGoal(_ goal: SavingsGoal) -> ValidationSavingsGoal {
    ValidationSavingsGoal(
        id: goal.id.uuidString,
        name: goal.name,
        targetAmount: validationMoney(goal.targetAmount),
        currentAmount: validationMoney(goal.currentAmount)
    )
}

private func validationSnapshot(_ data: FinanceData) -> ValidationLedgerSnapshot {
    ValidationLedgerSnapshot(
        accounts: data.accounts.map(validationAccount),
        categories: data.categories.map(validationCategory),
        transactions: data.transactions.map(validationTransaction),
        loans: data.loans.map(validationLoan),
        loanContacts: data.loanContacts.map { ValidationLoanContact(id: $0.id.uuidString, name: $0.name) },
        managedLegacyLoanAccountIds: data.managedLegacyLoanAccountIDs.map(\.uuidString),
        scheduledTransactions: data.scheduledTransactions.map(validationSchedule),
        exchangeRates: data.exchangeRates.compactMap { validationRate($0) },
        budgets: data.budgets.map(validationBudget),
        savingsGoals: data.savingsGoals.map(validationSavingsGoal),
        templates: data.templates.map { ValidationTemplate(id: $0.id.uuidString, transaction: validationTransaction($0.transactionTemplate)) },
        attachmentIds: data.attachments.map { $0.id.uuidString }
    )
}

private func financeTransactionError(_ error: LedgerShared.TransactionValidationError) -> FinanceTransactionValidationError {
    switch error {
    case .noMovements: .noMovements
    case .missingMovementAccount: .missingMovementAccount
    case .archivedMovementAccount: .archivedMovementAccount
    case .movementCurrencyMismatch: .movementCurrencyMismatch
    case .nonPositiveMovement: .nonPositiveMovement
    case .missingCategory: .missingCategory
    case .archivedCategory: .archivedCategory
    case .invalidAmountDue: .invalidAmountDue
    case .invalidChange: .invalidChange
    case .missingAttachment: .missingAttachment
    case .sameTransferAccount: .sameTransferAccount
    case .unbalancedTransfer: .unbalancedTransfer
    case .missingExchangeRate: .missingExchangeRate
    case .invalidLoanActivity: .invalidLoanActivity
    default: .invalidLoanActivity
    }
}

private func financeLedgerError(_ issue: ValidationLedgerIssue) -> FinanceDataValidationError {
    switch issue.code {
    case .duplicateIds: .duplicateIDs(issue.collection)
    case .accountCurrencyMismatch: .accountCurrencyMismatch(issue.name)
    case .categoryParentMissing: .categoryParentMissing(issue.name)
    case .categoryCycle: .categoryCycle(issue.name)
    case .invalidTransaction:
        .invalidTransaction(index: Int(issue.index), error: financeTransactionError(issue.transactionError ?? .invalidLoanActivity))
    case .invalidScheduledTransaction:
        .invalidScheduledTransaction(index: Int(issue.index), error: financeTransactionError(issue.transactionError ?? .invalidLoanActivity))
    case .invalidScheduleRule: .invalidScheduleRule(index: Int(issue.index))
    case .invalidTemplate:
        .invalidTemplate(index: Int(issue.index), error: financeTransactionError(issue.transactionError ?? .invalidLoanActivity))
    case .invalidBudget: .invalidBudget(index: Int(issue.index))
    case .invalidSavingsGoal: .invalidSavingsGoal(index: Int(issue.index))
    case .invalidExchangeRate: .invalidExchangeRate(index: Int(issue.index))
    case .invalidLoan: .invalidLoan(issue.name)
    case .invalidAssetTracking: .invalidAssetTracking(issue.name)
    default: .invalidLoan("ledger")
    }
}

enum FinanceTransactionValidator {
    static func validate(
        _ transaction: LedgerTransaction,
        in data: FinanceData,
        allowArchivedReferences: Bool = false,
        requireDistinctTransferAccounts: Bool = false
    ) -> FinanceTransactionValidationError? {
        guard let error = LedgerValidation.shared.validateTransaction(
            transaction: validationTransaction(transaction),
            snapshot: validationSnapshot(data),
            allowArchivedReferences: allowArchivedReferences,
            requireDistinctTransferAccounts: requireDistinctTransferAccounts
        ) else { return nil }
        return financeTransactionError(error)
    }

}

enum FinanceDataValidationError: LocalizedError, Equatable {
    case duplicateIDs(String)
    case accountCurrencyMismatch(String)
    case categoryParentMissing(String)
    case categoryCycle(String)
    case invalidTransaction(index: Int, error: FinanceTransactionValidationError)
    case invalidScheduledTransaction(index: Int, error: FinanceTransactionValidationError)
    case invalidScheduleRule(index: Int)
    case invalidTemplate(index: Int, error: FinanceTransactionValidationError)
    case invalidBudget(index: Int)
    case invalidSavingsGoal(index: Int)
    case invalidExchangeRate(index: Int)
    case invalidLoan(String)
    case invalidAssetTracking(String)

    var errorDescription: String? {
        switch self {
        case .duplicateIDs(let collection):
            return "The backup contains duplicate IDs in \(collection)."
        case .accountCurrencyMismatch(let accountName):
            return "Account \"\(accountName)\" has an opening balance in the wrong currency."
        case .categoryParentMissing(let categoryName):
            return "Category \"\(categoryName)\" refers to a missing parent category."
        case .categoryCycle(let categoryName):
            return "Category \"\(categoryName)\" is part of a parent cycle."
        case .invalidTransaction(let index, let error):
            return "Transaction \(index + 1) is invalid: \(error.localizedDescription)"
        case .invalidScheduledTransaction(let index, let error):
            return "Scheduled transaction \(index + 1) is invalid: \(error.localizedDescription)"
        case .invalidScheduleRule(let index):
            return "Scheduled transaction \(index + 1) has an invalid monthly recurrence rule."
        case .invalidTemplate(let index, let error):
            return "Template \(index + 1) is invalid: \(error.localizedDescription)"
        case .invalidBudget(let index):
            return "Budget \(index + 1) has a missing category, invalid amount, or currency mismatch."
        case .invalidSavingsGoal(let index):
            return "Savings goal \(index + 1) has an invalid name or amount."
        case .invalidExchangeRate(let index):
            return "Exchange rate \(index + 1) is invalid."
        case .invalidLoan(let counterparty):
            return "Loan with \(counterparty) has invalid amounts, references, or payment history."
        case .invalidAssetTracking(let accountName):
            return "Asset tracking for \"\(accountName)\" has invalid amounts, references, or purchase history."
        }
    }
}

enum FinanceDataValidator {
    static func validate(_ data: FinanceData, allowArchivedReferences: Bool = true) -> FinanceDataValidationError? {
        autoreleasepool {
            guard let issue = LedgerValidation.shared.validateLedger(
                snapshot: validationSnapshot(data),
                allowArchivedReferences: allowArchivedReferences
            ) else { return nil }
            return financeLedgerError(issue)
        }
    }

    struct InvalidTransactionIssue: Identifiable, Equatable {
        let index: Int
        let transaction: LedgerTransaction
        let error: FinanceTransactionValidationError

        var id: UUID { transaction.id }
    }

    static func invalidTransactions(
        in data: FinanceData,
        allowArchivedReferences: Bool = true
    ) -> [InvalidTransactionIssue] {
        autoreleasepool {
            let snapshot = validationSnapshot(data)
            let issues = LedgerValidation.shared.invalidTransactions(
                snapshot: snapshot,
                allowArchivedReferences: allowArchivedReferences
            )
            return issues.compactMap { issue in
                let idx = Int(issue.index)
                guard data.transactions.indices.contains(idx) else { return nil }
                return InvalidTransactionIssue(
                    index: idx,
                    transaction: data.transactions[idx],
                    error: financeTransactionError(issue.transactionError ?? .invalidLoanActivity)
                )
            }
        }
    }

}
