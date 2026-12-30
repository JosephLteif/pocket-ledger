import Foundation
#if canImport(LedgerShared)
import LedgerShared
#endif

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

enum FinanceTransactionValidator {
    static func validate(
        _ transaction: LedgerTransaction,
        in data: FinanceData,
        allowArchivedReferences: Bool = false,
        requireDistinctTransferAccounts: Bool = false
    ) -> FinanceTransactionValidationError? {
        let movements = transaction.outflows + transaction.inflows
        if transaction.hasLoanActivity, !isValidLoanActivity(transaction, in: data) {
            return .invalidLoanActivity
        }
        guard !movements.isEmpty || transaction.loanFundingMethod == .expensePaidForBorrower else {
            return .noMovements
        }

        for movement in movements {
            guard let account = data.accounts.first(where: { $0.id == movement.accountID }) else {
                return .missingMovementAccount
            }
            if let categoryID = movement.categoryID {
                guard let category = data.categories.first(where: { $0.id == categoryID }) else {
                    return .missingCategory
                }
                if category.isArchived && !allowArchivedReferences {
                    return .archivedCategory
                }
            }
            if account.isArchived && !allowArchivedReferences {
                return .archivedMovementAccount
            }
            if movement.money.currency != account.currency,
               financeConvertedMinorUnits(
                   movement.money,
                   to: account.currency,
                   using: transaction.exchangeRate
               ) == nil {
                return .missingExchangeRate
            }
            guard movement.money.minorUnits > 0 else {
                return .nonPositiveMovement
            }
        }

        switch transaction.kind {
        case .expense:
            guard !transaction.outflows.isEmpty else { return .noMovements }
            if let categoryID = transaction.categoryID {
                guard let category = data.categories.first(where: { $0.id == categoryID }) else {
                    return .missingCategory
                }
                if category.isArchived && !allowArchivedReferences {
                    return .archivedCategory
                }
            }
        case .income:
            guard !transaction.inflows.isEmpty else { return .noMovements }
        case .transfer:
            guard transaction.loanID != nil
                    || (!transaction.outflows.isEmpty && !transaction.inflows.isEmpty) else {
                return .noMovements
            }
        }

        if let amountDue = transaction.amountDue, amountDue.minorUnits <= 0 {
            return .invalidAmountDue
        }

        if let change = transaction.changeAdjustment {
            guard change.requested.currency == change.actual.currency,
                  change.requested.minorUnits >= 0,
                  change.actual.minorUnits >= 0 else {
                return .invalidChange
            }
        }

        guard transaction.attachmentIDs.allSatisfy({ attachmentID in
            data.attachments.contains { $0.id == attachmentID }
        }) else {
            return .missingAttachment
        }

        let currencies = Set(movements.map { $0.money.currency })
        if transaction.kind == .transfer, transaction.loanID == nil {
            #if canImport(LedgerShared)
            if currencies.count == 1 {
                let sharedTransfer = LedgerBalances.shared.sameCurrencyTransfer(
                    outflows: transaction.outflows.map {
                        TransferLeg(accountId: $0.accountID.uuidString, minorUnits: $0.money.minorUnits)
                    },
                    inflows: transaction.inflows.map {
                        TransferLeg(accountId: $0.accountID.uuidString, minorUnits: $0.money.minorUnits)
                    },
                    requireDistinctAccounts: requireDistinctTransferAccounts
                )
                if let error = sharedTransfer.error {
                    switch error {
                    case .sameTransferAccount:
                        return .sameTransferAccount
                    case .unbalancedTransfer:
                        return .unbalancedTransfer
                    default:
                        return .unbalancedTransfer
                    }
                }
            } else {
                if requireDistinctTransferAccounts,
                   transaction.outflows.count == 1, transaction.inflows.count == 1,
                   transaction.outflows[0].accountID == transaction.inflows[0].accountID {
                    return .sameTransferAccount
                }
                if transaction.exchangeRate == nil {
                    return .missingExchangeRate
                }
            }
            #else
            if requireDistinctTransferAccounts,
               transaction.outflows.count == 1, transaction.inflows.count == 1,
               transaction.outflows[0].accountID == transaction.inflows[0].accountID {
                return .sameTransferAccount
            }
            if currencies.count == 1 {
                let outflowTotal = transaction.outflows.reduce(Int64.zero) { $0 + $1.money.minorUnits }
                let inflowTotal = transaction.inflows.reduce(Int64.zero) { $0 + $1.money.minorUnits }
                guard outflowTotal == inflowTotal else {
                    return .unbalancedTransfer
                }
            } else if transaction.exchangeRate == nil {
                return .missingExchangeRate
            }
            #endif
        }

        return nil
    }

    private static func isValidLoanActivity(
        _ transaction: LedgerTransaction,
        in data: FinanceData
    ) -> Bool {
        if transaction.loanFundingMethod == .expenseSplit {
            return isValidExpenseLoanSplit(transaction, in: data)
        }
        guard let loanID = transaction.loanID,
              let activity = transaction.loanActivity,
              let principalAmount = transaction.loanPrincipalAmount,
              principalAmount.minorUnits > 0,
              let loan = data.loans.first(where: { $0.id == loanID }),
              principalAmount.currency == loan.currency else {
            return false
        }

        guard transaction.kind == .transfer,
              transaction.categoryID == nil,
              transaction.amountDue == nil,
              transaction.changeAdjustment == nil else {
            return false
        }
        switch activity {
        case .funding:
            guard transaction.loanPaymentID == nil,
                  loan.fundingTransactionID == transaction.id,
                  transaction.date == loan.startedAt else {
                return false
            }
            if transaction.loanFundingMethod == .expensePaidForBorrower {
                return loan.direction == .borrowed
                    && principalAmount == loan.startingAmount
                    && loan.settlementAccountID == nil
                    && transaction.exchangeRate == nil
                    && transaction.outflows.isEmpty
                    && transaction.inflows.isEmpty
            }

            guard transaction.outflows.count + transaction.inflows.count == 1,
                  let movement = (transaction.outflows + transaction.inflows).first,
                  let movementAccount = data.accounts.first(where: { $0.id == movement.accountID }),
                  movementAccount.type == .cash || movementAccount.type == .bankAccount,
                  financeConvertedMinorUnits(
                      movement.money,
                      to: loan.currency,
                      using: transaction.exchangeRate
                  ) == principalAmount.minorUnits,
                  loan.settlementAccountID == movement.accountID else {
                return false
            }
            return loan.direction == .lent
                ? !transaction.outflows.isEmpty
                : !transaction.inflows.isEmpty
        case .payment:
            guard transaction.loanFundingMethod == nil,
                  transaction.outflows.count + transaction.inflows.count == 1,
                  let movement = (transaction.outflows + transaction.inflows).first,
                  let movementAccount = data.accounts.first(where: { $0.id == movement.accountID }),
                  movementAccount.type == .cash || movementAccount.type == .bankAccount,
                  financeConvertedMinorUnits(
                      movement.money,
                      to: loan.currency,
                      using: transaction.exchangeRate
                  ) == principalAmount.minorUnits,
                  let paymentID = transaction.loanPaymentID,
                  let payment = loan.payments.first(where: { $0.id == paymentID }),
                  payment.transactionID == transaction.id,
                  payment.date == transaction.date,
                  payment.amount == principalAmount else {
                return false
            }
            return loan.direction == .lent
                ? !transaction.inflows.isEmpty
                : !transaction.outflows.isEmpty
        }
    }

    private static func isValidExpenseLoanSplit(
        _ transaction: LedgerTransaction,
        in data: FinanceData
    ) -> Bool {
        let allocations = transaction.expenseLoanAllocations
        guard transaction.kind == .expense,
              transaction.loanActivity == .funding,
              transaction.loanPaymentID == nil,
              !allocations.isEmpty,
              Set(allocations.map(\.loanID)).count == allocations.count,
              transaction.outflows.count == 1,
              let payment = transaction.outflows.first,
              let account = data.accounts.first(where: { $0.id == payment.accountID }),
              account.type == .cash || account.type == .bankAccount else {
            return false
        }

        if transaction.loanFundingAllocations.isEmpty {
            guard allocations.count == 1,
                  transaction.loanID == allocations[0].loanID,
                  transaction.loanPrincipalAmount == allocations[0].amount else {
                return false
            }
        } else if transaction.loanID != nil || transaction.loanPrincipalAmount != nil {
            return false
        }

        guard financeExpenseSplitRemainder(
            payment: payment.money,
            principals: allocations.map(\.amount),
            refunds: transaction.inflows,
            exchangeRate: transaction.exchangeRate
        ) != nil else {
            return false
        }

        return allocations.allSatisfy { allocation in
            guard let loan = data.loans.first(where: { $0.id == allocation.loanID }) else {
                return false
            }
            return loan.direction == .lent
                && loan.currency == allocation.amount.currency
                && loan.startingAmount == allocation.amount
                && loan.startedAt == transaction.date
                && loan.settlementAccountID == payment.accountID
                && loan.fundingTransactionID == transaction.id
        }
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
        if hasDuplicateIDs(data.accounts.map(\.id)) {
            return .duplicateIDs("accounts")
        }
        if hasDuplicateIDs(data.categories.map(\.id)) {
            return .duplicateIDs("categories")
        }
        if hasDuplicateIDs(data.transactions.map(\.id)) {
            return .duplicateIDs("transactions")
        }
        if hasDuplicateIDs(data.loans.map(\.id)) {
            return .duplicateIDs("loans")
        }
        if hasDuplicateIDs(data.loanContacts.map(\.id)) {
            return .duplicateIDs("loan contacts")
        }
        if hasDuplicateIDs(data.loans.flatMap { $0.payments.map(\.id) }) {
            return .duplicateIDs("loan payments")
        }
        if hasDuplicateIDs(data.scheduledTransactions.map(\.id)) {
            return .duplicateIDs("scheduled transactions")
        }
        if hasDuplicateIDs(data.budgets.map(\.id)) {
            return .duplicateIDs("budgets")
        }
        if hasDuplicateIDs(data.savingsGoals.map(\.id)) {
            return .duplicateIDs("savings goals")
        }
        if hasDuplicateIDs(data.templates.map(\.id)) {
            return .duplicateIDs("templates")
        }
        if hasDuplicateIDs(data.attachments.map(\.id)) {
            return .duplicateIDs("attachments")
        }

        for account in data.accounts where account.openingBalance.currency != account.currency {
            return .accountCurrencyMismatch(account.name)
        }

        let transactionIDs = Set(data.transactions.map(\.id))
        var trackingIDs: Set<UUID> = []
        for account in data.accounts {
            guard let tracking = account.tracking else { continue }
            let isOtherPhysicalAsset = account.type == .physicalAsset && tracking.physicalAssetSubtype == .other
            let subtypeMatchesPurchases = tracking.physicalAssetSubtype?.metal.map { metal in
                tracking.metalPurchases.allSatisfy { $0.metal == metal }
            } ?? true
            guard (isOtherPhysicalAsset && tracking.metalPurchases.isEmpty && tracking.metalPricing.isEmpty
                    || account.type == .physicalAsset && !isOtherPhysicalAsset
                        && tracking.investmentEntries.isEmpty && subtypeMatchesPurchases
                    || account.type == .investment && tracking.physicalAssetSubtype == nil
                        && tracking.metalPurchases.isEmpty),
                  tracking.transactionIDs.isSubset(of: transactionIDs),
                  Set(tracking.metalPricing.map(\.metal)).count == tracking.metalPricing.count else {
                return .invalidAssetTracking(account.name)
            }
            for setting in tracking.metalPricing where setting.mode == .manual {
                guard let price = setting.manualPricePerGram, !price.isNaN, price > 0,
                      let date = setting.asOf, date.timeIntervalSince1970.isFinite else {
                    return .invalidAssetTracking(account.name)
                }
            }
            for purchase in tracking.metalPurchases {
                guard trackingIDs.insert(purchase.id).inserted,
                      !purchase.quantity.isNaN, purchase.quantity > 0,
                      !purchase.weightPerItem.isNaN, purchase.weightPerItem > 0,
                      !purchase.purity.isNaN, purchase.purity > 0, purchase.purity <= 1,
                      !purchase.weightGrams.isNaN, purchase.weightGrams <= 1_000_000_000,
                      purchase.totalCost.currency == account.currency, purchase.totalCost.minorUnits > 0,
                      purchase.previousOpeningBalance == nil || purchase.previousOpeningBalance?.currency == account.currency else {
                    return .invalidAssetTracking(account.name)
                }
                var remainingWeight = purchase.weightGrams
                var remainingCost = purchase.totalCost.minorUnits
                for sale in purchase.sales {
                    guard trackingIDs.insert(sale.id).inserted,
                          !sale.weightGrams.isNaN, sale.weightGrams > 0, sale.weightGrams <= remainingWeight,
                          sale.cost.currency == account.currency, sale.cost.minorUnits >= 0,
                          sale.cost.minorUnits <= remainingCost,
                          sale.proceeds.currency == account.currency, sale.proceeds.minorUnits >= 0 else {
                        return .invalidAssetTracking(account.name)
                    }
                    remainingWeight -= sale.weightGrams
                    remainingCost -= sale.cost.minorUnits
                }
            }
            for entry in tracking.investmentEntries {
                guard trackingIDs.insert(entry.id).inserted, entry.amount.currency == account.currency else {
                    return .invalidAssetTracking(account.name)
                }
            }
        }

        for accountID in data.managedLegacyLoanAccountIDs {
            guard let account = data.accounts.first(where: { $0.id == accountID }),
                  account.type == .loan,
                  account.isArchived,
                  !account.includeInTotals else {
                return .invalidLoan("legacy account")
            }
        }

        for loan in data.loans {
            let paymentTotal = loan.payments.reduce(Int64.zero) { $0 + $1.amount.minorUnits }
            guard !loan.counterparty.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                  loan.startingAmount.currency == loan.currency,
                  loan.startingAmount.minorUnits > 0,
                  paymentTotal <= loan.startingAmount.minorUnits,
                  loan.payments.allSatisfy({
                      $0.amount.currency == loan.currency
                          && $0.amount.minorUnits > 0
                  }) else {
                return .invalidLoan(loan.counterparty)
            }
            if let settlementAccountID = loan.settlementAccountID {
                guard let account = data.accounts.first(where: { $0.id == settlementAccountID }),
                      account.type == .cash || account.type == .bankAccount else {
                    return .invalidLoan(loan.counterparty)
                }
            }
            if let legacyAccountID = loan.legacyAccountID {
                guard let account = data.accounts.first(where: { $0.id == legacyAccountID }),
                      account.type == .loan,
                      account.isArchived,
                      !account.includeInTotals,
                      data.managedLegacyLoanAccountIDs.contains(legacyAccountID),
                      loan.fundingTransactionID == nil else {
                    return .invalidLoan(loan.counterparty)
                }
            } else if loan.fundingTransactionID == nil {
                return .invalidLoan(loan.counterparty)
            }
            guard loan.payments.allSatisfy({ payment in
                guard let transactionID = payment.transactionID else {
                    return payment.settlementID != nil
                }
                return data.transactions.contains(where: {
                    $0.id == transactionID
                        && $0.loanID == loan.id
                        && $0.loanPaymentID == payment.id
                        && $0.loanActivity == .payment
                        && $0.loanPrincipalAmount == payment.amount
                        && $0.date == payment.date
                })
            }) else {
                return .invalidLoan(loan.counterparty)
            }
            if let fundingTransactionID = loan.fundingTransactionID,
               !data.transactions.contains(where: { transaction in
                   transaction.id == fundingTransactionID
                       && transaction.loanActivity == .funding
                       && (transaction.loanID == loan.id
                           || transaction.expenseLoanAllocations.contains { $0.loanID == loan.id })
               }) {
                return .invalidLoan(loan.counterparty)
            }
        }

        let settlementPayments = data.loans.flatMap { loan in
            loan.payments.compactMap { payment in
                payment.settlementID.map { (id: $0, loan: loan, payment: payment) }
            }
        }
        for payments in Dictionary(grouping: settlementPayments, by: \.id).values {
            guard let firstPayment = payments.first else { continue }
            let cashPayments = payments.filter { $0.payment.transactionID != nil }
            let offsets = payments.filter { $0.payment.isSettlementOffset }
            let personKeys = Set(payments.map { loanCounterpartyKey(for: $0.loan, in: data) })
            let currencies = Set(payments.map { $0.payment.amount.currency })
            let cashDirections = Set(cashPayments.map { $0.loan.direction })
            let lentOffset = offsets.filter { $0.loan.direction == .lent }
                .reduce(Int64.zero) { $0 + $1.payment.amount.minorUnits }
            let borrowedOffset = offsets.filter { $0.loan.direction == .borrowed }
                .reduce(Int64.zero) { $0 + $1.payment.amount.minorUnits }
            guard !cashPayments.isEmpty,
                  personKeys.count == 1,
                  currencies.count == 1,
                  cashDirections.count == 1,
                  lentOffset == borrowedOffset else {
                return .invalidLoan(firstPayment.loan.counterparty)
            }
        }

        let categoriesByID = Dictionary(uniqueKeysWithValues: data.categories.map { ($0.id, $0) })
        for category in data.categories {
            if let parentID = category.parentID,
               categoriesByID[parentID] == nil {
                return .categoryParentMissing(category.name)
            }

            var visited: Set<UUID> = []
            var currentID: UUID? = category.id
            while let id = currentID {
                guard visited.insert(id).inserted else {
                    return .categoryCycle(category.name)
                }
                currentID = categoriesByID[id]?.parentID
            }
        }

        for (index, transaction) in data.transactions.enumerated() {
            if let error = FinanceTransactionValidator.validate(
                transaction,
                in: data,
                allowArchivedReferences: allowArchivedReferences
            ) {
                return .invalidTransaction(index: index, error: error)
            }
        }

        for (index, scheduledTransaction) in data.scheduledTransactions.enumerated() {
            if scheduledTransaction.recurrenceDay < 1 || scheduledTransaction.recurrenceDay > 31 {
                return .invalidScheduleRule(index: index)
            }
            if let error = FinanceTransactionValidator.validate(
                scheduledTransaction.transactionTemplate,
                in: data,
                allowArchivedReferences: allowArchivedReferences
            ) {
                return .invalidScheduledTransaction(index: index, error: error)
            }
        }

        for (index, template) in data.templates.enumerated() {
            if let error = FinanceTransactionValidator.validate(
                template.transactionTemplate,
                in: data,
                allowArchivedReferences: allowArchivedReferences
            ) {
                return .invalidTemplate(index: index, error: error)
            }
        }

        for (index, budget) in data.budgets.enumerated() {
            guard data.categories.contains(where: { $0.id == budget.categoryID }),
                  budget.monthlyLimit.currency == budget.currency,
                  budget.monthlyLimit.minorUnits > 0,
                  (budget.limitChanges ?? []).allSatisfy({ $0.minorUnits > 0 }) else {
                return .invalidBudget(index: index)
            }
        }

        for (index, goal) in data.savingsGoals.enumerated() {
            guard !goal.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                  goal.targetAmount.minorUnits > 0,
                  goal.currentAmount.minorUnits >= 0,
                  goal.targetAmount.currency == goal.currentAmount.currency else {
                return .invalidSavingsGoal(index: index)
            }
        }

        for (index, rate) in data.exchangeRates.enumerated() {
            guard rate.baseCurrency != rate.quoteCurrency,
                  rate.quoteUnitsPerBaseUnit > 0 else {
                return .invalidExchangeRate(index: index)
            }
        }

        return nil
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
        data.transactions.enumerated().compactMap { index, transaction in
            guard let error = FinanceTransactionValidator.validate(
                transaction,
                in: data,
                allowArchivedReferences: allowArchivedReferences
            ) else {
                return nil
            }
            return InvalidTransactionIssue(index: index, transaction: transaction, error: error)
        }
    }

    private static func hasDuplicateIDs(_ ids: [UUID]) -> Bool {
        Set(ids).count != ids.count
    }
}
