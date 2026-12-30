import Combine
import Foundation
import LedgerShared

@MainActor
final class LedgerStore: ObservableObject {
    @Published private(set) var data: FinanceData
    @Published private(set) var storageUnavailable: Bool
    @Published private(set) var lastActionStatus: String?
    @Published private(set) var proAccessRequired: ProFeature?
    @Published private(set) var ledgerRevision = 0
    @Published private(set) var metalPriceFailures: Set<PreciousMetal> = []
    @Published private(set) var metalPriceRefreshes: Set<PreciousMetal> = []

    private let storage: FinanceStorage
    private let hasProAccess: () -> Bool
    private(set) var ledgerIndex: LedgerIndex

    init(
        storage: FinanceStorage = FinanceStorage(context: "main-app"),
        hasProAccess: @escaping () -> Bool = { ProEntitlementStore.shared.hasProAccess }
    ) {
        self.storage = storage
        self.hasProAccess = hasProAccess
        var loadedData = storage.load()
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-DesignReviewMode") {
            let fixture = DesignReviewFixture.make()
            _ = storage.save(fixture, expected: loadedData, allowingCorruptedReplacement: true)
            loadedData = fixture
        }
        #endif
        data = loadedData
        storageUnavailable = storage.loadStatus == .unavailable
        ledgerIndex = LedgerIndex(data: loadedData)
        ledgerRevision = 1
    }

    var storageAvailable: Bool {
        !storageUnavailable && !storage.isCorrupted
    }

    var hasRecoverySnapshot: Bool {
        storage.hasRecoverySnapshot
    }

    var sharedStorageAvailable: Bool {
        storage.isAppGroupAvailable
    }

    var storageStatus: String {
        if storageUnavailable { return "Persistent database unavailable" }
        if storage.isCorrupted {
            return "Persistent database could not be decoded; restore or reset required"
        }
        if storage.isAppGroupAvailable {
            return "Persistent database is working"
        }
        if storage.isLocalFallback {
            return "Persistent local database is working; Siri and Shortcuts data sharing is unavailable"
        }
        return "Persistent database unavailable"
    }

    var recentTransactions: [LedgerTransaction] {
        ledgerIndex.sortedTransactions
    }

    var attentionItems: [FinanceAttentionItem] {
        var items: [FinanceAttentionItem] = []
        var uncategorizedCount = 0
        var missingRateCount = 0

        for transaction in data.transactions {
            if transaction.kind == .expense,
               transaction.categoryID == nil,
               transactionHasIncludedAccount(transaction) {
                uncategorizedCount += 1
            }

            guard transaction.kind == .transfer, transaction.exchangeRate == nil else {
                continue
            }
            let currencies = Set((transaction.outflows + transaction.inflows).map { $0.money.currency })
            if currencies.count > 1 {
                missingRateCount += 1
            }
        }

        if uncategorizedCount > 0 {
            items.append(
                FinanceAttentionItem(
                    id: "uncategorized-expenses",
                    title: "Uncategorized expenses",
                    detail: "Assign categories so budgets and metrics stay accurate.",
                    systemImage: "tag",
                    severity: .notice,
                    count: uncategorizedCount,
                    destination: .uncategorizedTransactions
                )
            )
        }

        if missingRateCount > 0 {
            items.append(
                FinanceAttentionItem(
                    id: "missing-exchange-rates",
                    title: "Transfers need exchange rates",
                    detail: "Review cross-currency transfers before relying on their totals.",
                    systemImage: "arrow.left.arrow.right",
                    severity: .warning,
                    count: missingRateCount,
                    destination: .transferTransactions
                )
            )
        }

        let overduePausedCount = data.scheduledTransactions.filter { schedule in
            !schedule.isEnabled
                && schedule.nextRunDate <= .now
                && !(schedule.frequency == .once && schedule.lastRunDate != nil)
                && schedule.lastSkippedDate == nil
        }.count
        if overduePausedCount > 0 {
            items.append(
                FinanceAttentionItem(
                    id: "paused-scheduled-transactions",
                    title: "Paused scheduled entries",
                    detail: "Some recurring entries are past their next run date.",
                    systemImage: "pause.circle",
                    severity: .warning,
                    count: overduePausedCount,
                    destination: .scheduledTransactions
                )
            )
        }

        let overBudgetCount = data.budgets.filter { budget in
            budgetProjection(budget).minorUnits > budgetAllowance(budget).minorUnits
        }.count
        if overBudgetCount > 0 {
            items.append(
                FinanceAttentionItem(
                    id: "over-budget",
                    title: "Budgets need attention",
                    detail: "Review categories that are over limit or projected to exceed it.",
                    systemImage: "exclamationmark.triangle",
                    severity: .warning,
                    count: overBudgetCount,
                    destination: .budgets
                )
            )
        }

        return items.filter { !data.attentionState.dismissedIDs.contains($0.id) }
    }

    @discardableResult
    func dismissAttention(id: String) -> Bool {
        var updated = data
        updated.attentionState.dismissedIDs.insert(id)
        return persist(updated, successMessage: "Attention item dismissed")
    }

    @discardableResult
    func restoreDismissedAttention() -> Bool {
        guard !data.attentionState.dismissedIDs.isEmpty else { return true }
        var updated = data
        updated.attentionState.dismissedIDs.removeAll()
        return persist(updated, successMessage: "Dismissed attention items restored")
    }

    var rootCategories: [LedgerCategory] {
        ledgerIndex.rootCategories
    }

    var activeAccounts: [Account] {
        ledgerIndex.activeAccounts
    }

    private func denyForPro(_ status: String, feature: ProFeature) -> Bool {
        lastActionStatus = status
        proAccessRequired = feature
        ProEntitlementStore.shared.requestUpgrade(for: feature)
        return false
    }

    var activeCategories: [LedgerCategory] {
        ledgerIndex.activeCategories
    }

    var monthTransactionCount: Int {
        ledgerIndex.sortedTransactions.filter { transaction in
            transaction.date >= monthStart && transactionHasIncludedAccount(transaction)
        }.count
    }

    var topCategoryThisMonth: String? {
        var counts: [UUID: Int] = [:]
        for transaction in ledgerIndex.sortedTransactions where transaction.kind == .expense
            && transaction.date >= monthStart
            && ledgerIndex.categoryIncludedInTotals(transaction.categoryID)
            && transaction.outflows.contains(where: { includesInTotals(accountID: $0.accountID) }) {
            guard let categoryID = transaction.categoryID else { continue }
            counts[categoryID, default: 0] += 1
        }

        guard let categoryID = counts.max(by: { $0.value < $1.value })?.key else {
            return nil
        }
        return categoryPath(for: categoryID)
    }

    @discardableResult
    func addTransaction(_ transaction: LedgerTransaction) -> Bool {
        guard validate(transaction, requireDistinctTransferAccounts: true) else { return false }
        var updated = data
        updated.transactions.append(transaction)
        return persist(updated, successMessage: "Transaction saved")
    }

    @discardableResult
    func updateTransaction(_ transaction: LedgerTransaction) -> Bool {
        guard let index = data.transactions.firstIndex(where: { $0.id == transaction.id }) else {
            lastActionStatus = "Transaction not found"
            return false
        }
        guard !data.transactions[index].hasLoanActivity else {
            lastActionStatus = "Edit loan activity from the loan details."
            return false
        }

        guard validate(transaction, allowArchivedReferences: true, requireDistinctTransferAccounts: true) else { return false }

        var updated = data
        updated.transactions[index] = transaction
        return persist(updated, successMessage: "Transaction updated")
    }

    @discardableResult
    func deleteTransaction(id: UUID) -> Bool {
        guard !data.transactions.contains(where: { $0.id == id && $0.hasLoanActivity }) else {
            lastActionStatus = "Remove loan activity from the loan details."
            return false
        }
        var updated = data
        let originalCount = updated.transactions.count
        updated.transactions.removeAll { $0.id == id }
        guard updated.transactions.count != originalCount else {
            lastActionStatus = "Transaction not found"
            return false
        }
        return persist(updated, successMessage: "Transaction deleted")
    }

    @discardableResult
    func restoreTransaction(_ transaction: LedgerTransaction) -> Bool {
        guard !data.transactions.contains(where: { $0.id == transaction.id }) else {
            lastActionStatus = "Transaction is already in the ledger"
            return false
        }
        guard validate(transaction, allowArchivedReferences: true) else { return false }
        var updated = data
        updated.transactions.append(transaction)
        return persist(updated, successMessage: "Transaction restored")
    }

    @discardableResult
    func restoreTransactions(_ transactions: [LedgerTransaction]) -> Bool {
        let missing = transactions.filter { transaction in
            !data.transactions.contains(where: { $0.id == transaction.id })
        }
        guard !missing.isEmpty else {
            lastActionStatus = "Transactions are already in the ledger"
            return false
        }
        guard missing.allSatisfy({ validate($0, allowArchivedReferences: true) }) else {
            return false
        }
        var updated = data
        updated.transactions.append(contentsOf: missing)
        return persist(updated, successMessage: "Transactions restored")
    }

    @discardableResult
    func updateTransactionCategories(
        ids: Set<UUID>,
        categoryID: UUID?,
        replaceSplitCategories: Bool
    ) -> Set<UUID>? {
        if let categoryID {
            guard activeCategories.contains(where: { $0.id == categoryID }),
                  !activeCategories.contains(where: { $0.parentID == categoryID }) else {
                lastActionStatus = "Choose an active category without subcategories."
                return nil
            }
        }

        let linkedIDs = data.accounts.reduce(into: Set<UUID>()) { $0.formUnion($1.tracking?.transactionIDs ?? []) }
        var updated = data
        var updatedIDs: Set<UUID> = []
        for index in updated.transactions.indices where ids.contains(updated.transactions[index].id) {
            let transaction = updated.transactions[index]
            guard !transaction.hasLoanActivity, !linkedIDs.contains(transaction.id),
                  replaceSplitCategories || !hasDistinctPaymentCategories(transaction) else { continue }
            updated.transactions[index].categoryID = categoryID
            for movementIndex in updated.transactions[index].outflows.indices {
                updated.transactions[index].outflows[movementIndex].categoryID = categoryID
            }
            for movementIndex in updated.transactions[index].inflows.indices {
                updated.transactions[index].inflows[movementIndex].categoryID = categoryID
            }
            updatedIDs.insert(transaction.id)
        }
        guard !updatedIDs.isEmpty else { return [] }
        return persist(updated, successMessage: "Transaction categories updated") ? updatedIDs : nil
    }

    func hasDistinctPaymentCategories(_ transaction: LedgerTransaction) -> Bool {
        transaction.kind == .expense && Set(ledgerIndex.categoryIDs(for: transaction)).count > 1
    }

    @discardableResult
    func updateSingleAccountTransactions(
        ids: Set<UUID>,
        accountID: UUID
    ) -> Set<UUID>? {
        guard let targetAccount = activeAccounts.first(where: { $0.id == accountID }) else {
            lastActionStatus = "Choose an active account."
            return nil
        }

        let linkedIDs = data.accounts.reduce(into: Set<UUID>()) { $0.formUnion($1.tracking?.transactionIDs ?? []) }
        var updated = data
        var updatedIDs: Set<UUID> = []
        for index in updated.transactions.indices where ids.contains(updated.transactions[index].id) {
            var transaction = updated.transactions[index]
            guard !transaction.hasLoanActivity, !linkedIDs.contains(transaction.id) else { continue }
            guard transaction.outflows.count + transaction.inflows.count == 1 else { continue }

            if let movementIndex = transaction.outflows.indices.first,
               transaction.outflows[movementIndex].money.currency == targetAccount.currency {
                transaction.outflows[movementIndex].accountID = accountID
            } else if let movementIndex = transaction.inflows.indices.first,
                      transaction.inflows[movementIndex].money.currency == targetAccount.currency {
                transaction.inflows[movementIndex].accountID = accountID
            } else {
                continue
            }

            guard FinanceTransactionValidator.validate(
                transaction,
                in: updated,
                allowArchivedReferences: true
            ) == nil else {
                continue
            }
            updated.transactions[index] = transaction
            updatedIDs.insert(transaction.id)
        }

        guard !updatedIDs.isEmpty else { return [] }
        return persist(updated, successMessage: "Transaction accounts updated") ? updatedIDs : nil
    }

    @discardableResult
    func deleteTransactions(ids: Set<UUID>) -> Bool {
        var updated = data
        let originalCount = updated.transactions.count
        updated.transactions.removeAll { ids.contains($0.id) && !$0.hasLoanActivity }
        guard updated.transactions.count != originalCount else {
            lastActionStatus = "No transactions selected"
            return false
        }
        return persist(
            updated,
            successMessage: "Deleted \(originalCount - updated.transactions.count) transactions"
        )
    }

    @discardableResult
    func duplicateTransaction(id: UUID) -> Bool {
        guard let transaction = data.transactions.first(where: { $0.id == id }) else {
            lastActionStatus = "Transaction not found"
            return false
        }
        guard !transaction.hasLoanActivity else {
            lastActionStatus = "Duplicate loan activity from the loan details."
            return false
        }

        let duplicate = LedgerTransaction(
            note: transaction.note,
            kind: transaction.kind,
            categoryID: transaction.categoryID,
            amountDue: transaction.amountDue,
            outflows: transaction.outflows.map {
                MoneyMovement(accountID: $0.accountID, money: $0.money, categoryID: $0.categoryID)
            },
            inflows: transaction.inflows.map {
                MoneyMovement(accountID: $0.accountID, money: $0.money, categoryID: $0.categoryID)
            },
            exchangeRate: transaction.exchangeRate,
            changeAdjustment: transaction.changeAdjustment,
            attachmentIDs: transaction.attachmentIDs
        )
        guard validate(duplicate, allowArchivedReferences: true) else { return false }
        var updated = data
        updated.transactions.append(duplicate)
        return persist(updated, successMessage: "Transaction duplicated")
    }

    @discardableResult
    func addScheduledTransaction(_ scheduledTransaction: ScheduledTransaction) -> Bool {
        proAccessRequired = nil
        guard validate(scheduledTransaction.transactionTemplate, requireDistinctTransferAccounts: true) else { return false }
        if scheduledTransaction.isEnabled,
           !PocketLedgerTierPolicy.canActivateSchedule(
            isEnabled: scheduledTransaction.isEnabled,
            isAlreadyEnabled: false,
            enabledCount: data.scheduledTransactions.filter(\.isEnabled).count,
            hasPro: hasProAccess()
           ) {
            return denyForPro("Free includes up to ten enabled schedules.", feature: .schedules)
        }
        var updated = data
        updated.scheduledTransactions.append(scheduledTransaction)

        guard persist(updated, successMessage: "Transaction scheduled") else { return false }
        if scheduledTransaction.isEnabled,
           scheduledTransaction.nextRunDate <= .now {
            processDueScheduledTransactions()
        }
        return true
    }

    @discardableResult
    func updateScheduledTransaction(_ scheduledTransaction: ScheduledTransaction) -> Bool {
        proAccessRequired = nil
        guard let index = data.scheduledTransactions.firstIndex(where: { $0.id == scheduledTransaction.id }) else {
            lastActionStatus = "Scheduled transaction not found"
            return false
        }
        if scheduledTransaction.isEnabled,
           !PocketLedgerTierPolicy.canActivateSchedule(
            isEnabled: scheduledTransaction.isEnabled,
            isAlreadyEnabled: data.scheduledTransactions[index].isEnabled,
            enabledCount: data.scheduledTransactions.filter(\.isEnabled).count,
            hasPro: hasProAccess()
           ) {
            return denyForPro("Free includes up to ten enabled schedules.", feature: .schedules)
        }
        guard validate(scheduledTransaction.transactionTemplate, allowArchivedReferences: true, requireDistinctTransferAccounts: true) else { return false }

        var updated = data
        updated.scheduledTransactions[index] = scheduledTransaction
        guard persist(updated, successMessage: "Scheduled transaction updated") else { return false }

        if scheduledTransaction.isEnabled,
           scheduledTransaction.nextRunDate <= .now {
            processDueScheduledTransactions()
        }
        return true
    }

    @discardableResult
    func setScheduledTransactionEnabled(
        id: UUID,
        isEnabled: Bool,
        skipsMissedOccurrences: Bool = false,
        now: Date = .now
    ) -> Bool {
        proAccessRequired = nil
        guard let index = data.scheduledTransactions.firstIndex(where: { $0.id == id }) else {
            lastActionStatus = "Scheduled transaction not found"
            return false
        }

        var scheduledTransaction = data.scheduledTransactions[index]
        guard !(isEnabled && scheduledTransaction.frequency == .once && scheduledTransaction.lastRunDate != nil) else {
            lastActionStatus = "Completed one-time transactions cannot be re-enabled"
            return false
        }
        if isEnabled, skipsMissedOccurrences,
           let lastMissed = scheduledTransaction.occurrences(through: now).last {
            scheduledTransaction.lastSkippedDate = now
            if let nextDate = scheduledTransaction.nextOccurrence(after: lastMissed) {
                scheduledTransaction.nextRunDate = nextDate
                scheduledTransaction.isEnabled = true
            } else {
                scheduledTransaction.isEnabled = false
            }
        } else {
            scheduledTransaction.isEnabled = isEnabled
        }
        if !PocketLedgerTierPolicy.canActivateSchedule(
            isEnabled: scheduledTransaction.isEnabled,
            isAlreadyEnabled: data.scheduledTransactions[index].isEnabled,
            enabledCount: data.scheduledTransactions.filter(\.isEnabled).count,
            hasPro: hasProAccess()
        ) {
            return denyForPro("Free includes up to ten enabled schedules.", feature: .schedules)
        }
        var updated = data
        updated.scheduledTransactions[index] = scheduledTransaction
        let persisted = persist(
            updated,
            successMessage: skipsMissedOccurrences ? "Missed entries skipped"
                : isEnabled ? "Scheduled transaction enabled" : "Scheduled transaction paused"
        )
        if persisted, scheduledTransaction.isEnabled, scheduledTransaction.nextRunDate <= now {
            processDueScheduledTransactions(now: now)
        }
        return persisted
    }

    @discardableResult
    func skipNextScheduledTransaction(id: UUID) -> Bool {
        guard let index = data.scheduledTransactions.firstIndex(where: { $0.id == id }) else {
            lastActionStatus = "Scheduled transaction not found"
            return false
        }

        var schedule = data.scheduledTransactions[index]
        guard schedule.isEnabled else {
            lastActionStatus = "Enable the scheduled transaction before skipping it"
            return false
        }

        schedule.lastSkippedDate = .now
        if schedule.frequency == .once {
            schedule.isEnabled = false
        } else if let nextDate = schedule.nextOccurrence(after: schedule.nextRunDate) {
            schedule.nextRunDate = nextDate
        } else {
            schedule.isEnabled = false
        }

        var updated = data
        updated.scheduledTransactions[index] = schedule
        return persist(updated, successMessage: "Next scheduled entry skipped")
    }

    @discardableResult
    func recordScheduledTransactionNow(id: UUID, now: Date = .now) -> ScheduleRecordUndoReceipt? {
        guard let index = data.scheduledTransactions.firstIndex(where: { $0.id == id }) else {
            lastActionStatus = "Scheduled transaction not found"
            return nil
        }

        let previousSchedule = data.scheduledTransactions[index]
        var schedule = data.scheduledTransactions[index]
        guard schedule.isEnabled else {
            lastActionStatus = "Enable the scheduled transaction before recording it"
            return nil
        }

        let transaction = schedule.materializedTransaction(on: now)
        guard validate(transaction, allowArchivedReferences: true) else { return nil }

        var updated = data
        updated.transactions.append(transaction)
        schedule.lastRunDate = now
        schedule.lastSkippedDate = nil

        if schedule.frequency == .once {
            schedule.isEnabled = false
        } else {
            var nextDate = schedule.nextRunDate
            repeat {
                guard let candidate = schedule.frequency.nextDate(
                    after: nextDate,
                    calendar: .current,
                    monthlyDay: schedule.recurrenceDay,
                    monthlyRule: schedule.monthlyRule
                ),
                candidate > nextDate else {
                    schedule.isEnabled = false
                    break
                }
                nextDate = candidate
            } while nextDate <= now
            schedule.nextRunDate = nextDate
        }

        updated.scheduledTransactions[index] = schedule
        guard persist(updated, successMessage: "Scheduled transaction recorded") else { return nil }
        NotificationService.notifyScheduledEntriesRecorded(count: 1)
        return ScheduleRecordUndoReceipt(
            transaction: transaction,
            previousSchedule: previousSchedule,
            recordedSchedule: schedule
        )
    }

    @discardableResult
    func undoScheduledTransactionRecord(_ receipt: ScheduleRecordUndoReceipt) -> Bool {
        guard let restored = financeUndoScheduleRecord(receipt, in: data) else {
            lastActionStatus = "Undo is unavailable because the schedule or transaction has changed."
            return false
        }
        return persist(restored, successMessage: "Scheduled transaction undone")
    }

    @discardableResult
    func deleteScheduledTransaction(id: UUID) -> Bool {
        var updated = data
        let originalCount = updated.scheduledTransactions.count
        updated.scheduledTransactions.removeAll { $0.id == id }
        guard updated.scheduledTransactions.count != originalCount else {
            lastActionStatus = "Scheduled transaction not found"
            return false
        }
        return persist(updated, successMessage: "Scheduled transaction deleted")
    }

    @discardableResult
    func processDueScheduledTransactions(now: Date = .now) -> Int {
        var updated = data
        var materializedCount = 0
        var changed = false
        let calendar = Calendar.current

        for index in updated.scheduledTransactions.indices {
            var scheduledTransaction = updated.scheduledTransactions[index]
            guard scheduledTransaction.isEnabled else { continue }

            var dueDate = scheduledTransaction.nextRunDate
            while LedgerStoreReducers.shared.isScheduleOccurrenceDue(
                isEnabled: scheduledTransaction.isEnabled,
                occurrenceEpochSeconds: dueDate.timeIntervalSince1970,
                nowEpochSeconds: now.timeIntervalSince1970
            ) {
                updated.transactions.append(scheduledTransaction.materializedTransaction(on: dueDate))
                materializedCount += 1
                changed = true
                scheduledTransaction.lastRunDate = dueDate
                scheduledTransaction.lastSkippedDate = nil

                guard let nextDate = nextScheduledOccurrence(after: dueDate, schedule: scheduledTransaction, calendar: calendar) else {
                    scheduledTransaction.isEnabled = false
                    break
                }

                scheduledTransaction.nextRunDate = nextDate
                dueDate = nextDate
            }

            updated.scheduledTransactions[index] = scheduledTransaction
        }

        guard changed else { return 0 }
        guard persist(
            updated,
            successMessage: "Added \(materializedCount) scheduled transaction\(materializedCount == 1 ? "" : "s")"
        ) else { return 0 }
        NotificationService.notifyScheduledEntriesRecorded(count: materializedCount)
        return materializedCount
    }

    var legacyLoanAccountsNeedingSetup: [Account] {
        data.accounts.filter { account in
            account.type == .loan
                && !data.loans.contains { $0.legacyAccountID == account.id }
                && !data.managedLegacyLoanAccountIDs.contains(account.id)
        }
    }

    func isManagedLegacyLoanAccount(_ accountID: UUID) -> Bool {
        data.managedLegacyLoanAccountIDs.contains(accountID)
            || data.loans.contains { $0.legacyAccountID == accountID }
    }

    func loan(with id: UUID) -> Loan? {
        ledgerIndex.loan(with: id)
    }

    func addLoanContact(_ contact: LoanContact) throws {
        let updated = try LoanContactDataOperation.adding(contact, to: data)
        guard persist(updated, successMessage: "Loan contact added") else {
            throw LoanContactMutationError.saveFailed
        }
    }

    func updateLoanContact(_ contact: LoanContact) throws {
        let updated = try LoanContactDataOperation.updating(contact, in: data)
        guard persist(updated, successMessage: "Loan contact updated") else {
            throw LoanContactMutationError.saveFailed
        }
    }

    func mergeLoanContact(id: UUID, into targetID: UUID) throws {
        let updated = try LoanContactDataOperation.merging(id, into: targetID, in: data)
        guard persist(updated, successMessage: "People merged") else {
            throw LoanContactMutationError.saveFailed
        }
    }

    func deleteLoanContact(id: UUID) throws {
        let updated = try LoanContactDataOperation.deleting(id: id, from: data)
        guard persist(updated, successMessage: "Loan contact deleted") else {
            throw LoanContactMutationError.saveFailed
        }
    }

    @discardableResult
    func addLoan(
        _ loan: Loan,
        fundingTransaction: LedgerTransaction,
        replacingExistingExpense: Bool = false
    ) -> Bool {
        guard !data.loans.contains(where: { $0.id == loan.id }),
              loan.legacyAccountID == nil,
              loan.startedAt <= .now,
              loan.fundingTransactionID == fundingTransaction.id,
              fundingTransaction.loanID == loan.id else {
            lastActionStatus = "The loan funding entry is invalid."
            return false
        }

        var updated = data
        updated.loans.append(loan)
        if replacingExistingExpense {
            guard fundingTransaction.loanFundingMethod == .expenseSplit,
                  let index = updated.transactions.firstIndex(where: {
                      $0.id == fundingTransaction.id && $0.kind == .expense && $0.loanID == nil
                  }) else {
                lastActionStatus = "The original expense is unavailable or already linked to a loan."
                return false
            }
            updated.transactions[index] = fundingTransaction
        } else {
            updated.transactions.append(fundingTransaction)
        }
        if fundingTransaction.loanFundingMethod == .expenseSplit,
           let error = FinanceTransactionValidator.validate(
               fundingTransaction,
               in: updated,
               allowArchivedReferences: replacingExistingExpense
           ) {
            lastActionStatus = error.localizedDescription
            return false
        }
        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The loan could not be saved. Check its amount and funding account."
            return false
        }
        return persist(updated, successMessage: fundingTransaction.loanFundingMethod == .expenseSplit
            ? "Expense and loan saved"
            : "Loan added")
    }

    @discardableResult
    func addLoans(
        _ loans: [Loan],
        fundingTransaction: LedgerTransaction,
        replacingExistingExpense: Bool = false
    ) -> Bool {
        let loanIDs = Set(loans.map(\.id))
        let allocationIDs = Set(fundingTransaction.expenseLoanAllocations.map(\.loanID))
        guard !loans.isEmpty,
              loanIDs.count == loans.count,
              !loanIDs.contains(where: { id in data.loans.contains { $0.id == id } }),
              loans.allSatisfy({
                  $0.legacyAccountID == nil
                      && $0.startedAt <= .now
                      && $0.fundingTransactionID == fundingTransaction.id
              }),
              fundingTransaction.loanFundingMethod == .expenseSplit,
              fundingTransaction.loanID == nil,
              fundingTransaction.loanActivity == .funding,
              allocationIDs == loanIDs else {
            lastActionStatus = "The expense loan allocations are invalid."
            return false
        }

        var updated = data
        updated.loans.append(contentsOf: loans)
        if replacingExistingExpense {
            guard let index = updated.transactions.firstIndex(where: {
                $0.id == fundingTransaction.id && $0.kind == .expense && !$0.hasLoanActivity
            }) else {
                lastActionStatus = "The original expense is unavailable or already linked to a loan."
                return false
            }
            updated.transactions[index] = fundingTransaction
        } else {
            updated.transactions.append(fundingTransaction)
        }
        guard FinanceTransactionValidator.validate(fundingTransaction, in: updated) == nil,
              FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The expense and loans could not be saved. Check the payment and loan amounts."
            return false
        }
        return persist(updated, successMessage: "Expense and loans saved")
    }

    @discardableResult
    func updateLoan(_ loan: Loan) -> Bool {
        guard let index = data.loans.firstIndex(where: { $0.id == loan.id }) else {
            lastActionStatus = "Loan not found"
            return false
        }
        var updated = data
        updated.loans[index] = loan
        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The loan could not be updated."
            return false
        }
        return persist(updated, successMessage: "Loan updated")
    }

    func removeLoanFromExpense(loanID: UUID) -> Bool {
        guard let loanIndex = data.loans.firstIndex(where: { $0.id == loanID }),
              data.loans[loanIndex].payments.isEmpty,
              data.loans[loanIndex].resolvedAt == nil,
              let fundingID = data.loans[loanIndex].fundingTransactionID,
              let transactionIndex = data.transactions.firstIndex(where: {
                  $0.id == fundingID
                      && $0.loanFundingMethod == .expenseSplit
                      && $0.expenseLoanAllocations.contains { $0.loanID == loanID }
              }) else {
            lastActionStatus = "Only an open expense loan with no payments can be removed."
            return false
        }

        var updated = data
        updated.loans.remove(at: loanIndex)
        if updated.transactions[transactionIndex].loanFundingAllocations.isEmpty {
            updated.transactions[transactionIndex].loanID = nil
            updated.transactions[transactionIndex].loanActivity = nil
            updated.transactions[transactionIndex].loanFundingMethod = nil
            updated.transactions[transactionIndex].loanPrincipalAmount = nil
        } else {
            updated.transactions[transactionIndex].loanFundingAllocations.removeAll {
                $0.loanID == loanID
            }
            if updated.transactions[transactionIndex].loanFundingAllocations.isEmpty {
                updated.transactions[transactionIndex].loanActivity = nil
                updated.transactions[transactionIndex].loanFundingMethod = nil
            }
        }
        return persist(updated, successMessage: "Loan removed from expense")
    }

    @discardableResult
    func resolveLoans(ids: [UUID]) -> Bool {
        let loanIDs = Set(ids)
        let selectedLoans = data.loans.filter { loanIDs.contains($0.id) }
        let canResolve = LedgerStoreReducers.shared.canResolveLoans(
            principalMinorUnits: selectedLoans.map { KotlinLong(longLong: $0.startingAmount.minorUnits) },
            settledMinorUnits: selectedLoans.map {
                KotlinLong(longLong: $0.startingAmount.minorUnits - $0.outstandingAmount.minorUnits)
            },
            requestedCount: Int32(ids.count)
        )
        guard !loanIDs.isEmpty, loanIDs.count == ids.count, canResolve else {
            lastActionStatus = "One or more loans are no longer outstanding."
            return false
        }

        var updated = data
        for index in updated.loans.indices where loanIDs.contains(updated.loans[index].id) {
            updated.loans[index].resolvedAt = .now
        }
        return persist(updated, successMessage: "Loan balance resolved")
    }

    @discardableResult
    func settleLoansWithPerson(loanIDs: [UUID], accountSplits: [MoneyMovement], date: Date = .now) -> Bool {
        let selectedIDs = Set(loanIDs)
        guard !selectedIDs.isEmpty, selectedIDs.count == loanIDs.count,
              let firstLoan = data.loans.first(where: { $0.id == loanIDs[0] }) else {
            lastActionStatus = "Choose the person's open loans to settle."
            return false
        }

        let personKey = loanCounterpartyKey(for: firstLoan, in: data)
        let activeLoans = data.loans.filter {
            !$0.isSettled
                && $0.currency == firstLoan.currency
                && loanCounterpartyKey(for: $0, in: data) == personKey
        }
        guard Set(activeLoans.map(\.id)) == selectedIDs else {
            lastActionStatus = "The person's open loans changed. Review the settlement and try again."
            return false
        }

        let orderedLoans = activeLoans.sorted {
            if $0.startedAt != $1.startedAt { return $0.startedAt < $1.startedAt }
            return $0.id.uuidString < $1.id.uuidString
        }
        let calendar = Calendar.current
        let settlementDay = calendar.startOfDay(for: date)
        guard settlementDay <= calendar.startOfDay(for: .now) else {
            lastActionStatus = "Choose a settlement date through today."
            return false
        }
        let netBalance = orderedLoans.reduce(Int64.zero) { total, loan in
            total + (loan.direction == .lent ? loan.outstandingAmount.minorUnits : -loan.outstandingAmount.minorUnits)
        }
        let settlementAmount = accountSplits.reduce(Int64.zero) { $0 + $1.money.minorUnits }
        guard netBalance != 0,
              !accountSplits.isEmpty,
              accountSplits.allSatisfy({ split in
                  split.money.currency == firstLoan.currency
                      && split.money.minorUnits > 0
                      && split.categoryID == nil
                      && data.accounts.contains(where: { account in
                          account.id == split.accountID
                              && !account.isArchived
                              && account.currency == firstLoan.currency
                              && (account.type == .cash || account.type == .bankAccount)
                      })
              }),
              settlementAmount <= abs(netBalance) else {
            lastActionStatus = "Split a positive amount across cash or bank accounts in \(firstLoan.currency.rawValue), up to the net balance."
            return false
        }

        let lentLoans = orderedLoans.filter { $0.direction == .lent }
        let borrowedLoans = orderedLoans.filter { $0.direction == .borrowed }
        var lentIndex = 0
        var borrowedIndex = 0
        var lentRemaining = lentLoans.first?.outstandingAmount.minorUnits ?? 0
        var borrowedRemaining = borrowedLoans.first?.outstandingAmount.minorUnits ?? 0
        var offsetRemaining = min(
            lentLoans.reduce(Int64.zero) { $0 + $1.outstandingAmount.minorUnits },
            borrowedLoans.reduce(Int64.zero) { $0 + $1.outstandingAmount.minorUnits }
        )

        var updated = data
        let settlementID = UUID()
        while offsetRemaining > 0 {
            let offset = min(lentRemaining, borrowedRemaining)
            guard offset > 0,
                  lentIndex < lentLoans.count,
                  borrowedIndex < borrowedLoans.count,
                  let currentLentIndex = updated.loans.firstIndex(where: { $0.id == lentLoans[lentIndex].id }),
                  let currentBorrowedIndex = updated.loans.firstIndex(where: { $0.id == borrowedLoans[borrowedIndex].id }) else {
                lastActionStatus = "The reciprocal loan balances could not be offset."
                return false
            }
            guard settlementDay >= calendar.startOfDay(for: lentLoans[lentIndex].startedAt),
                  settlementDay >= calendar.startOfDay(for: borrowedLoans[borrowedIndex].startedAt) else {
                lastActionStatus = "The settlement date must be on or after each loan it offsets."
                return false
            }
            let offsetAmount = Money(currency: firstLoan.currency, minorUnits: offset)
            updated.loans[currentLentIndex].payments.append(
                LoanPayment(date: date, amount: offsetAmount, settlementID: settlementID)
            )
            updated.loans[currentBorrowedIndex].payments.append(
                LoanPayment(date: date, amount: offsetAmount, settlementID: settlementID)
            )
            offsetRemaining -= offset
            lentRemaining -= offset
            borrowedRemaining -= offset
            if lentRemaining == 0 {
                lentIndex += 1
                lentRemaining = lentIndex < lentLoans.count
                    ? lentLoans[lentIndex].outstandingAmount.minorUnits
                    : 0
            }
            if borrowedRemaining == 0 {
                borrowedIndex += 1
                borrowedRemaining = borrowedIndex < borrowedLoans.count
                    ? borrowedLoans[borrowedIndex].outstandingAmount.minorUnits
                    : 0
            }
        }

        let settlementDirection: LoanDirection = netBalance > 0 ? .lent : .borrowed
        let cashLoans = orderedLoans.filter { $0.direction == settlementDirection }
        var cashLoanIndex = 0
        for split in accountSplits {
            var splitRemaining = split.money.minorUnits
            while splitRemaining > 0 {
                while cashLoanIndex < cashLoans.count,
                      let currentIndex = updated.loans.firstIndex(where: { $0.id == cashLoans[cashLoanIndex].id }),
                      updated.loans[currentIndex].outstandingAmount.minorUnits == 0 {
                    cashLoanIndex += 1
                }
                guard cashLoanIndex < cashLoans.count,
                      let loanIndex = updated.loans.firstIndex(where: { $0.id == cashLoans[cashLoanIndex].id }) else {
                    lastActionStatus = "The settlement exceeds the remaining loans."
                    return false
                }

                let loan = updated.loans[loanIndex]
                guard settlementDay >= calendar.startOfDay(for: loan.startedAt) else {
                    lastActionStatus = "The settlement date must be on or after each loan it pays."
                    return false
                }
                let applied = min(splitRemaining, loan.outstandingAmount.minorUnits)
                let amount = Money(currency: loan.currency, minorUnits: applied)
                let paymentID = UUID()
                let transactionID = UUID()
                let movement = MoneyMovement(
                    accountID: split.accountID,
                    money: Money(currency: split.money.currency, minorUnits: applied)
                )
                let transaction = LedgerTransaction(
                    id: transactionID,
                    date: date,
                    note: "Settlement with \(firstLoan.counterparty)",
                    kind: .transfer,
                    categoryID: nil,
                    outflows: loan.direction == .borrowed ? [movement] : [],
                    inflows: loan.direction == .lent ? [movement] : [],
                    loanID: loan.id,
                    loanPaymentID: paymentID,
                    loanActivity: .payment,
                    loanPrincipalAmount: amount
                )
                updated.loans[loanIndex].payments.append(
                    LoanPayment(
                        id: paymentID,
                        date: date,
                        amount: amount,
                        transactionID: transactionID,
                        settlementID: settlementID
                    )
                )
                updated.transactions.append(transaction)
                splitRemaining -= applied
            }
        }

        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The person settlement could not be saved. Review the account allocations."
            return false
        }
        return persist(updated, successMessage: "Person settlement recorded")
    }

    @discardableResult
    func recordLoanPayment(
        _ payment: LoanPayment,
        for loanID: UUID,
        transaction: LedgerTransaction
    ) -> Bool {
        guard let index = data.loans.firstIndex(where: { $0.id == loanID }) else {
            lastActionStatus = "Loan not found"
            return false
        }
        let loan = data.loans[index]
        guard !loan.isSettled,
              payment.amount.currency == loan.currency,
              payment.amount.minorUnits > 0,
              payment.amount.minorUnits <= loan.outstandingAmount.minorUnits,
              payment.date <= .now,
              payment.settlementID == nil,
              payment.transactionID == transaction.id,
              transaction.loanID == loanID,
              transaction.loanPaymentID == payment.id,
              transaction.loanActivity == .payment,
              transaction.loanPrincipalAmount == payment.amount else {
            lastActionStatus = "Enter a payment no greater than the remaining loan balance."
            return false
        }

        var updated = data
        let principal = loan.startingAmount.minorUnits
        guard LedgerStoreReducers.shared.canRecordLoanPayment(
            principalMinorUnits: KotlinLong(longLong: principal),
            settledMinorUnits: KotlinLong(longLong: principal - loan.outstandingAmount.minorUnits),
            paymentMinorUnits: KotlinLong(longLong: payment.amount.minorUnits)
        ) else {
            lastActionStatus = "Enter a payment no greater than the remaining loan balance."
            return false
        }
        updated.loans[index].payments.append(payment)
        updated.transactions.append(transaction)
        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The payment could not be saved. Check the account and exchange rate."
            return false
        }
        return persist(updated, successMessage: "Loan payment recorded")
    }

    @discardableResult
    func updateLoanPayment(
        _ payment: LoanPayment,
        for loanID: UUID,
        transaction: LedgerTransaction
    ) -> Bool {
        guard let loanIndex = data.loans.firstIndex(where: { $0.id == loanID }),
              let paymentIndex = data.loans[loanIndex].payments.firstIndex(where: { $0.id == payment.id }),
              payment.settlementID == nil,
              let transactionID = payment.transactionID,
              let transactionIndex = data.transactions.firstIndex(where: { $0.id == transactionID }),
              payment.transactionID == transaction.id,
              transaction.loanID == loanID,
              transaction.loanPaymentID == payment.id,
              transaction.loanActivity == .payment,
              transaction.loanPrincipalAmount == payment.amount else {
            lastActionStatus = "Loan payment not found"
            return false
        }

        let loan = data.loans[loanIndex]
        let availableToUpdate = loan.outstandingAmount.minorUnits
            + loan.payments[paymentIndex].amount.minorUnits
        guard payment.amount.currency == loan.currency,
              payment.amount.minorUnits > 0,
              payment.amount.minorUnits <= availableToUpdate,
              payment.date <= .now else {
            lastActionStatus = "Enter a payment no greater than the remaining loan balance."
            return false
        }

        var updated = data
        updated.loans[loanIndex].payments[paymentIndex] = payment
        updated.transactions[transactionIndex] = transaction
        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The payment could not be updated. Check the account and exchange rate."
            return false
        }
        return persist(updated, successMessage: "Loan payment updated")
    }

    @discardableResult
    func deleteLoanPayment(loanID: UUID, paymentID: UUID) -> Bool {
        guard let loanIndex = data.loans.firstIndex(where: { $0.id == loanID }),
              let paymentIndex = data.loans[loanIndex].payments.firstIndex(where: { $0.id == paymentID }),
              data.loans[loanIndex].payments[paymentIndex].settlementID == nil,
              let transactionID = data.loans[loanIndex].payments[paymentIndex].transactionID else {
            lastActionStatus = "Loan payment not found"
            return false
        }
        var updated = data
        updated.loans[loanIndex].payments.remove(at: paymentIndex)
        updated.transactions.removeAll { $0.id == transactionID }
        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The loan payment could not be removed."
            return false
        }
        return persist(updated, successMessage: "Loan payment removed")
    }

    @discardableResult
    func deleteLoanSettlement(id: UUID) -> Bool {
        let payments = data.loans.flatMap { loan in
            loan.payments.filter { $0.settlementID == id }
        }
        guard !payments.isEmpty else {
            lastActionStatus = "Person settlement not found"
            return false
        }
        let transactionIDs = Set(payments.compactMap(\.transactionID))
        var updated = data
        for index in updated.loans.indices {
            updated.loans[index].payments.removeAll { $0.settlementID == id }
        }
        updated.transactions.removeAll { transactionIDs.contains($0.id) }
        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The person settlement could not be undone."
            return false
        }
        return persist(updated, successMessage: "Person settlement undone")
    }

    @discardableResult
    func convertLegacyLoanAccount(accountID: UUID, into loans: [Loan]) -> Bool {
        guard let accountIndex = data.accounts.firstIndex(where: { $0.id == accountID }),
              data.accounts[accountIndex].type == .loan,
              !isManagedLegacyLoanAccount(accountID) else {
            lastActionStatus = "Choose an existing loan account to convert."
            return false
        }
        let account = data.accounts[accountIndex]
        let currentBalance = balance(for: account)
        let startingTotal = loans.reduce(Int64.zero) { $0 + $1.startingAmount.minorUnits }
        let validZeroBalanceConversion = currentBalance.minorUnits == 0 && loans.isEmpty
        let validPositiveBalanceConversion = currentBalance.minorUnits > 0 && !loans.isEmpty
            && startingTotal == currentBalance.minorUnits
        guard currentBalance.minorUnits >= 0,
              loans.allSatisfy({ loan in
                  loan.currency == account.currency
                      && loan.startingAmount.currency == account.currency
                      && loan.startingAmount.minorUnits > 0
                      && loan.legacyAccountID == accountID
                      && loan.fundingTransactionID == nil
                      && loan.payments.isEmpty
              }),
              validZeroBalanceConversion || validPositiveBalanceConversion else {
            lastActionStatus = "Split the current balance across loans without changing its total."
            return false
        }

        var updated = data
        updated.accounts[accountIndex].includeInTotals = false
        updated.accounts[accountIndex].isArchived = true
        updated.managedLegacyLoanAccountIDs.insert(accountID)
        updated.loans.append(contentsOf: loans)
        guard FinanceDataValidator.validate(updated) == nil else {
            lastActionStatus = "The existing loan account could not be converted."
            return false
        }
        return persist(updated, successMessage: "Existing loan account converted")
    }

    @discardableResult
    func addAccount(_ account: Account) -> Bool {
        proAccessRequired = nil
        let accountName = LedgerStoreReducers.shared.normalizeAccountName(name: account.name)
        guard LedgerStoreReducers.shared.validateAccountName(name: accountName) else {
            lastActionStatus = "Enter an account name"
            return false
        }
        guard LedgerStoreReducers.shared.validateAccountOpeningBalance(
            accountCurrency: account.currency.rawValue,
            balanceCurrency: account.openingBalance.currency.rawValue
        ) else {
            lastActionStatus = "The opening balance must match the account currency."
            return false
        }
        guard PocketLedgerTierPolicy.canCreateAccount(
            type: account.type,
            activeCount: data.accounts.filter { !$0.isArchived }.count,
            hasPro: hasProAccess()
        ) else {
            let feature: ProFeature = PocketLedgerTierPolicy.accountTypeRequiresPro(account.type)
                ? .accountTypes : .accounts
            return denyForPro(
                feature == .accountTypes
                    ? "Pro unlocks investment and physical-asset accounts."
                    : "Free includes up to five active accounts.",
                feature: feature
            )
        }
        var accountToSave = account
        accountToSave.name = accountName
        var updated = data
        updated.accounts.append(accountToSave)
        return persist(updated, successMessage: "Account added")
    }

    @discardableResult
    func updateAccount(_ account: Account) -> Bool {
        proAccessRequired = nil
        guard let index = data.accounts.firstIndex(where: { $0.id == account.id }) else {
            lastActionStatus = "Account not found"
            return false
        }
        let accountName = LedgerStoreReducers.shared.normalizeAccountName(name: account.name)
        guard LedgerStoreReducers.shared.validateAccountName(name: accountName) else {
            lastActionStatus = "Enter an account name"
            return false
        }
        guard LedgerStoreReducers.shared.validateAccountOpeningBalance(
            accountCurrency: account.currency.rawValue,
            balanceCurrency: account.openingBalance.currency.rawValue
        ) else {
            lastActionStatus = "The opening balance must match the account currency."
            return false
        }
        let original = data.accounts[index]
        if original.tracking?.hasHistory == true,
           account.type != original.type || account.currency != original.currency {
            lastActionStatus = "An account with asset history must keep its original type and currency."
            return false
        }
        if account.type != original.type,
           PocketLedgerTierPolicy.accountTypeRequiresPro(account.type),
           !hasProAccess() {
            return denyForPro(
                "Pro unlocks investment and physical-asset accounts.",
                feature: .accountTypes
            )
        }
        if original.isArchived, !account.isArchived,
           PocketLedgerTierPolicy.accountTypeRequiresPro(account.type),
           !hasProAccess() {
            return denyForPro(
                "Pro unlocks investment and physical-asset accounts.",
                feature: .accountTypes
            )
        }
        if original.isArchived, !account.isArchived,
           !hasProAccess(),
           data.accounts.filter({ !$0.isArchived }).count >= PocketLedgerTierPolicy.freeAccountLimit {
            return denyForPro("Free includes up to five active accounts.", feature: .accounts)
        }
        var accountToSave = account
        accountToSave.name = accountName
        if isManagedLegacyLoanAccount(account.id) {
            guard account.type == .loan,
                  account.currency == original.currency,
                  account.openingBalance == original.openingBalance else {
                lastActionStatus = "A converted loan account can only change its name."
                return false
            }
            accountToSave.includeInTotals = false
            accountToSave.isArchived = true
        }

        var updated = original.currency == accountToSave.currency
            ? data
            : FinanceAccountCurrencyMigration.migrating(
                data,
                accountID: account.id,
                from: original.currency,
                to: accountToSave.currency
            )
        updated.accounts[index] = accountToSave
        return persist(updated, successMessage: "Account updated")
    }

    @discardableResult
    func deleteAccount(id: UUID) -> Bool {
        guard data.accounts.contains(where: { $0.id == id }) else {
            lastActionStatus = "Account not found"
            return false
        }

        let directlyLinkedTransactions = data.transactions.filter { transaction in
            (transaction.outflows + transaction.inflows).contains { $0.accountID == id }
        }
        var affectedLoanIDs = Set(data.loans.filter {
            $0.settlementAccountID == id || $0.legacyAccountID == id
        }.map(\.id))
        affectedLoanIDs.formUnion(directlyLinkedTransactions.compactMap(\.loanID))
        affectedLoanIDs.formUnion(directlyLinkedTransactions.flatMap {
            $0.expenseLoanAllocations.map(\.loanID)
        })

        let deletedTransactions = data.transactions.filter { transaction in
            transaction.hasLoanActivity && (
                transaction.loanID.map(affectedLoanIDs.contains) == true
                    || !Set(transaction.expenseLoanAllocations.map(\.loanID)).isDisjoint(with: affectedLoanIDs)
            )
                || (transaction.outflows + transaction.inflows).contains { $0.accountID == id }
        }
        let linkedScheduleCount = data.scheduledTransactions.filter { schedule in
            (schedule.outflows + schedule.inflows).contains { $0.accountID == id }
        }.count
        guard LedgerStoreReducers.shared.canDeleteAccount(
            accountExists: true,
            transactionCount: KotlinLong(longLong: Int64(deletedTransactions.count)),
            scheduleCount: KotlinLong(longLong: Int64(linkedScheduleCount)),
            loanCount: KotlinLong(longLong: Int64(affectedLoanIDs.count)),
            confirmRelatedHistoryDeletion: true
        ) else {
            lastActionStatus = "Account deletion could not be validated."
            return false
        }
        let deletedTransactionIDs = Set(deletedTransactions.map(\.id))
        let retainedTransactions = data.transactions.filter { !deletedTransactionIDs.contains($0.id) }
        let candidateAttachmentIDs = Set(deletedTransactions.flatMap(\.attachmentIDs))
        let orphanedAttachments = data.attachments.filter { attachment in
            candidateAttachmentIDs.contains(attachment.id)
                && !retainedTransactions.contains { $0.attachmentIDs.contains(attachment.id) }
        }

        var updated = data
        updated.accounts.removeAll { $0.id == id }
        updated.transactions.removeAll { deletedTransactionIDs.contains($0.id) }
        updated.loans.removeAll { affectedLoanIDs.contains($0.id) }
        updated.managedLegacyLoanAccountIDs.remove(id)
        updated.scheduledTransactions.removeAll { schedule in
            (schedule.outflows + schedule.inflows).contains { $0.accountID == id }
        }
        updated.templates.removeAll { template in
            (template.outflows + template.inflows).contains { $0.accountID == id }
        }
        updated.attachments.removeAll { attachment in
            orphanedAttachments.contains(where: { $0.id == attachment.id })
        }
        updated.reconciliations.removeValue(forKey: id)

        if let validationError = FinanceDataValidator.validate(updated) {
            lastActionStatus = "Account was not deleted: \(validationError.localizedDescription)"
            return false
        }
        guard persist(updated, successMessage: "Account and related history deleted") else {
            return false
        }
        for attachment in orphanedAttachments {
            storage.deleteAttachment(relativePath: attachment.relativePath)
        }
        return true
    }

    @discardableResult
    func setAccountArchived(accountID: UUID, isArchived: Bool) -> Bool {
        proAccessRequired = nil
        guard let index = data.accounts.firstIndex(where: { $0.id == accountID }) else {
            lastActionStatus = "Account not found"
            return false
        }
        guard LedgerStoreReducers.shared.canArchiveAccount(
            isArchiving: isArchived,
            isManagedLegacyLoanAccount: isManagedLegacyLoanAccount(accountID)
        ) else {
            lastActionStatus = "This archived account is retained as the history for managed loans."
            return false
        }
        if !isArchived,
           PocketLedgerTierPolicy.accountTypeRequiresPro(data.accounts[index].type),
           !hasProAccess() {
            return denyForPro(
                "Pro unlocks investment and physical-asset accounts.",
                feature: .accountTypes
            )
        }
        if !isArchived,
           !hasProAccess(),
           data.accounts.filter({ !$0.isArchived }).count >= PocketLedgerTierPolicy.freeAccountLimit {
            return denyForPro("Free includes up to five active accounts.", feature: .accounts)
        }
        var updated = data
        updated.accounts[index].isArchived = isArchived
        return persist(
            updated,
            successMessage: isArchived ? "Account archived" : "Account restored"
        )
    }

    @discardableResult
    func moveAccount(accountID: UUID, by offset: Int) -> Bool {
        guard offset == -1 || offset == 1,
              let sourceIndex = data.accounts.firstIndex(where: { $0.id == accountID }),
              !data.accounts[sourceIndex].isArchived else {
            return false
        }

        let accountType = data.accounts[sourceIndex].type
        let typeIndices = data.accounts.indices.filter { index in
            let account = data.accounts[index]
            return !account.isArchived && account.type == accountType
        }
        guard let position = typeIndices.firstIndex(of: sourceIndex) else { return false }
        let targetPosition = position + offset
        guard typeIndices.indices.contains(targetPosition) else { return false }

        var updated = data
        updated.accounts.swapAt(sourceIndex, typeIndices[targetPosition])
        return persist(updated, successMessage: "Account order updated")
    }

    @discardableResult
    func moveAccount(accountID: UUID, beforeAccountID: UUID) -> Bool {
        guard accountID != beforeAccountID,
              let sourceIndex = data.accounts.firstIndex(where: { $0.id == accountID }),
              let targetIndex = data.accounts.firstIndex(where: { $0.id == beforeAccountID }),
              !data.accounts[sourceIndex].isArchived,
              !data.accounts[targetIndex].isArchived,
              data.accounts[sourceIndex].type == data.accounts[targetIndex].type else {
            return false
        }

        let sectionIndices = data.accounts.indices.filter { index in
            let account = data.accounts[index]
            return !account.isArchived && account.type == data.accounts[sourceIndex].type
        }
        var sectionAccounts = sectionIndices.map { data.accounts[$0] }
        guard let sourcePosition = sectionAccounts.firstIndex(where: { $0.id == accountID }) else {
            return false
        }
        let movingAccount = sectionAccounts.remove(at: sourcePosition)
        guard let targetPosition = sectionAccounts.firstIndex(where: { $0.id == beforeAccountID }) else {
            return false
        }
        sectionAccounts.insert(movingAccount, at: targetPosition)

        var updated = data
        for (index, account) in zip(sectionIndices, sectionAccounts) {
            updated.accounts[index] = account
        }
        return persist(updated, successMessage: "Account order updated")
    }

    @discardableResult
    func setAccountIncludedInTotals(accountID: UUID, included: Bool) -> Bool {
        guard let accountIndex = data.accounts.firstIndex(where: { $0.id == accountID }) else {
            lastActionStatus = "Account not found"
            return false
        }
        if isManagedLegacyLoanAccount(accountID), included {
            lastActionStatus = "This balance is represented by managed loans."
            return false
        }

        var updated = data
        updated.accounts[accountIndex].includeInTotals = included
        return persist(
            updated,
            successMessage: included ? "Account included in totals" : "Account excluded from totals"
        )
    }

    @discardableResult
    func addCategory(_ category: LedgerCategory) -> Bool {
        var categoryToSave = category
        categoryToSave.name = LedgerStoreReducers.shared.normalizeCategoryName(name: category.name)
        guard !categoryToSave.name.isEmpty else {
            lastActionStatus = "Enter a category name"
            return false
        }
        let categoriesByID = sharedCategoryNodes(data.categories)
        guard LedgerStoreReducers.shared.validateCategoryParent(
            categoryId: category.id.uuidString,
            newParentId: category.parentID?.uuidString,
            categoriesById: categoriesByID
        ) else {
            lastActionStatus = "Choose an existing parent category"
            return false
        }
        guard !LedgerStoreReducers.shared.hasDuplicateCategorySiblingName(
            categoryId: category.id.uuidString,
            parentId: category.parentID?.uuidString,
            name: categoryToSave.name,
            categories: Array(categoriesByID.values)
        ) else {
            lastActionStatus = "A category with this name already exists here"
            return false
        }
        var updated = data
        updated.categories.append(categoryToSave)
        return persist(updated, successMessage: "Category added")
    }

    @discardableResult
    func updateCategory(_ category: LedgerCategory) -> Bool {
        guard let index = data.categories.firstIndex(where: { $0.id == category.id }) else {
            lastActionStatus = "Category not found"
            return false
        }
        var categoryToSave = category
        categoryToSave.name = LedgerStoreReducers.shared.normalizeCategoryName(name: category.name)
        guard !categoryToSave.name.isEmpty else {
            lastActionStatus = "Enter a category name"
            return false
        }
        let categoriesByID = sharedCategoryNodes(data.categories)
        guard LedgerStoreReducers.shared.validateCategoryParent(
            categoryId: category.id.uuidString,
            newParentId: category.parentID?.uuidString,
            categoriesById: categoriesByID
        ) else {
            let isCycle = category.parentID == category.id ||
                category.parentID.map { categoriesByID[$0.uuidString] != nil } == true
            lastActionStatus = isCycle ? "A category cannot be its own ancestor" : "Choose a valid parent category"
            return false
        }
        guard !LedgerStoreReducers.shared.hasDuplicateCategorySiblingName(
            categoryId: category.id.uuidString,
            parentId: category.parentID?.uuidString,
            name: categoryToSave.name,
            categories: Array(categoriesByID.values)
        ) else {
            lastActionStatus = "A category with this name already exists here"
            return false
        }

        var updated = data
        updated.categories[index] = categoryToSave
        return persist(updated, successMessage: "Category updated")
    }

    @discardableResult
    func setCategoryArchived(categoryID: UUID, isArchived: Bool) -> Bool {
        guard let index = data.categories.firstIndex(where: { $0.id == categoryID }) else {
            lastActionStatus = "Category not found"
            return false
        }
        if isArchived, activeCategories.contains(where: {
            $0.id != categoryID && ledgerIndex.categoryMatches($0.id, selectedCategoryID: categoryID)
        }) {
            lastActionStatus = "Archive this category's active subcategories first."
            return false
        }
        if !isArchived, data.categories.contains(where: {
            $0.id != categoryID && $0.isArchived && ledgerIndex.categoryMatches(categoryID, selectedCategoryID: $0.id)
        }) {
            lastActionStatus = "Restore the parent category first."
            return false
        }
        var updated = data
        updated.categories[index].isArchived = isArchived
        return persist(
            updated,
            successMessage: isArchived ? "Category archived" : "Category restored"
        )
    }

    @discardableResult
    func upsertBudget(_ budget: LedgerBudget) -> Bool {
        proAccessRequired = nil
        guard LedgerStoreReducers.shared.validateBudgetInput(
            categoryExists: data.categories.contains(where: { $0.id == budget.categoryID }),
            limitMinorUnits: KotlinLong(longLong: budget.monthlyLimit.minorUnits),
            currency: budget.currency.rawValue,
            limitCurrency: budget.monthlyLimit.currency.rawValue
        ) else {
            lastActionStatus = "Enter a valid budget"
            return false
        }

        let existingIndex = data.budgets.firstIndex(where: { $0.id == budget.id })
        let existing = existingIndex.map { data.budgets[$0] }
        if existing == nil,
           !PocketLedgerTierPolicy.canCreateBudget(count: data.budgets.count, hasPro: hasProAccess()) {
            return denyForPro("Free includes up to five budgets.", feature: .budgets)
        }
        if budget.rollover,
           !PocketLedgerTierPolicy.canUseRollover(
            isAlreadyEnabled: existing?.rollover == true,
            hasPro: hasProAccess()
           ) {
            return denyForPro("Budget rollover is included with Pro.", feature: .budgetRollover)
        }

        var updated = data
        if let existingIndex, let existing {
            let now = Date.now
            if existing.categoryID != budget.categoryID || existing.currency != budget.currency || existing.rollover != budget.rollover {
                updated.archiveBudgetMonths(for: existing, before: now, using: ledgerIndex)
            }
            if existing.currency == budget.currency {
                var revised = existing
                revised.categoryID = budget.categoryID
                revised.rollover = budget.rollover
                revised.setLimit(budget.monthlyLimit, for: now)
                updated.budgets[existingIndex] = revised
            } else {
                updated.budgets[existingIndex] = LedgerBudget(
                    id: budget.id,
                    categoryID: budget.categoryID,
                    currency: budget.currency,
                    monthlyLimit: budget.monthlyLimit,
                    rollover: budget.rollover,
                    startedAt: now
                )
            }
        } else {
            updated.budgets.append(budget)
        }
        return persist(updated, successMessage: "Budget saved")
    }

    @discardableResult
    func updateBudgetLimit(id: UUID, limit: Money, for date: Date) -> Bool {
        let calendar = Calendar.current
        let month = calendar.dateComponents([.era, .year, .month], from: date)
        guard let index = data.budgets.firstIndex(where: { $0.id == id }) else {
            lastActionStatus = "This month's budget limit could not be saved"
            return false
        }
        let budget = data.budgets[index]
        let interval = calendar.dateInterval(of: .month, for: date)
        let start = budget.startedAt ?? ledgerIndex.sortedTransactions.last?.date
        let monthAlreadyArchived = data.budgetHistory.contains { $0.budgetID == id && $0.month == month }
        guard LedgerStoreReducers.shared.validateBudgetLimitChange(
            limitMinorUnits: KotlinLong(longLong: limit.minorUnits),
            budgetCurrency: budget.currency.rawValue,
            limitCurrency: limit.currency.rawValue,
            budgetExists: true,
            dateNotFuture: date <= .now,
            budgetStartedBeforeMonthEnd: interval.map { interval in start.map { $0 < interval.end } ?? false } ?? false,
            monthAlreadyArchived: monthAlreadyArchived
        ) else {
            lastActionStatus = "This month's budget limit could not be saved"
            return false
        }

        var updated = data
        updated.budgets[index].setLimit(limit, for: date, calendar: calendar)
        return persist(updated, successMessage: "Budget limit saved")
    }

    @discardableResult
    func deleteBudget(id: UUID) -> Bool {
        guard let index = data.budgets.firstIndex(where: { $0.id == id }) else {
            lastActionStatus = "Budget not found"
            return false
        }
        var updated = data
        updated.archiveBudgetMonths(for: data.budgets[index], before: .now, using: ledgerIndex)
        updated.budgets.remove(at: index)
        return persist(updated, successMessage: "Budget deleted")
    }

    @discardableResult
    func upsertSavingsGoal(_ goal: SavingsGoal) -> Bool {
        var goal = goal
        goal.name = LedgerStoreReducers.shared.normalizeSavingsGoalName(name: goal.name)
        let existing = data.savingsGoals.first(where: { $0.id == goal.id })
        guard LedgerStoreReducers.shared.validateSavingsGoalInput(
            name: goal.name,
            targetMinorUnits: KotlinLong(longLong: goal.targetAmount.minorUnits),
            targetCurrency: goal.targetAmount.currency.rawValue,
            savedMinorUnits: KotlinLong(longLong: goal.currentAmount.minorUnits),
            savedCurrency: goal.currentAmount.currency.rawValue,
            previousSavedMinorUnits: existing.map { KotlinLong(longLong: $0.currentAmount.minorUnits) },
            previousCurrency: existing?.currentAmount.currency.rawValue
        ) else {
            lastActionStatus = "Enter a name, a positive target, and a valid saved amount."
            return false
        }

        var updated = data
        if let index = updated.savingsGoals.firstIndex(where: { $0.id == goal.id }) {
            updated.savingsGoals[index] = goal
        } else {
            updated.savingsGoals.append(goal)
        }
        return persist(updated, successMessage: "Savings goal saved")
    }

    @discardableResult
    func deleteSavingsGoal(id: UUID) -> Bool {
        var updated = data
        let originalCount = updated.savingsGoals.count
        updated.savingsGoals.removeAll { $0.id == id }
        guard updated.savingsGoals.count != originalCount else {
            lastActionStatus = "Savings goal not found"
            return false
        }
        return persist(updated, successMessage: "Savings goal deleted")
    }

    @discardableResult
    func addTemplate(_ template: LedgerTemplate) -> Bool {
        guard validate(template.transactionTemplate, allowArchivedReferences: true, requireDistinctTransferAccounts: true) else { return false }
        var updated = data
        updated.templates.append(template)
        return persist(updated, successMessage: "Template saved")
    }

    @discardableResult
    func updateTemplate(_ template: LedgerTemplate) -> Bool {
        guard let index = data.templates.firstIndex(where: { $0.id == template.id }) else {
            lastActionStatus = "Template not found"
            return false
        }
        var template = template
        template.name = template.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !template.name.isEmpty else {
            lastActionStatus = "Enter a name for this template"
            return false
        }
        guard validate(template.transactionTemplate, allowArchivedReferences: true, requireDistinctTransferAccounts: true) else { return false }
        var updated = data
        updated.templates[index] = template
        return persist(updated, successMessage: "Template updated")
    }

    @discardableResult
    func deleteTemplate(id: UUID) -> Bool {
        var updated = data
        let originalCount = updated.templates.count
        updated.templates.removeAll { $0.id == id }
        guard updated.templates.count != originalCount else {
            lastActionStatus = "Template not found"
            return false
        }
        return persist(updated, successMessage: "Template deleted")
    }

    func budgetSpent(_ budget: LedgerBudget, in interval: DateInterval? = nil) -> Money {
        financeBudgetSpent(budget, in: data, interval: interval, using: ledgerIndex)
    }

    func budgetAllowance(_ budget: LedgerBudget, for interval: DateInterval? = nil) -> Money {
        financeBudgetAllowance(budget, in: data, interval: interval, using: ledgerIndex)
    }

    func budgetProjection(_ budget: LedgerBudget, on date: Date = .now) -> Money {
        let spent = budgetSpent(budget)
        let calendar = Calendar.current
        let dayCount = calendar.range(of: .day, in: .month, for: date)?.count ?? 30
        let elapsedDay = calendar.component(.day, from: date)
        let progress = min(
            max(Double(elapsedDay) / Double(max(dayCount, 1)), 0.01),
            1
        )
        return Money(
            currency: budget.currency,
            minorUnits: Int64((Double(spent.minorUnits) / progress).rounded())
        )
    }

    func exchangeRate(base: LedgerCurrency, quote: LedgerCurrency) -> ExchangeRate? {
        guard base != quote else { return nil }

        if let exact = data.exchangeRates.first(where: {
            $0.baseCurrency == base && $0.quoteCurrency == quote
        }) {
            return exact
        }

        guard let reverse = data.exchangeRates.first(where: {
            $0.baseCurrency == quote && $0.quoteCurrency == base
        }), reverse.quoteUnitsPerBaseUnit > 0 else {
            return nil
        }

        return ExchangeRate(
            baseCurrency: base,
            quoteCurrency: quote,
            quoteUnitsPerBaseUnit: Decimal(1) / reverse.quoteUnitsPerBaseUnit
        )
    }

    @discardableResult
    func upsertExchangeRate(_ exchangeRate: ExchangeRate) -> Bool {
        let rateText = LedgerStoreReducers.shared.normalizeExchangeRateText(
            rateText: NSDecimalNumber(decimal: exchangeRate.quoteUnitsPerBaseUnit).stringValue
        )
        guard LedgerStoreReducers.shared.validateExchangeRate(
            baseCurrency: exchangeRate.baseCurrency.rawValue,
            quoteCurrency: exchangeRate.quoteCurrency.rawValue,
            rateText: rateText
        ) else {
            lastActionStatus = "Enter a positive rate between two different currencies"
            return false
        }

        var updated = data
        updated.exchangeRates.removeAll {
            LedgerStoreReducers.shared.isSameExchangeRatePair(
                firstBaseCurrency: $0.baseCurrency.rawValue,
                firstQuoteCurrency: $0.quoteCurrency.rawValue,
                secondBaseCurrency: exchangeRate.baseCurrency.rawValue,
                secondQuoteCurrency: exchangeRate.quoteCurrency.rawValue
            )
        }
        updated.exchangeRates.append(exchangeRate)
        return persist(updated, successMessage: "Exchange rate saved")
    }

    @discardableResult
    func deleteExchangeRate(_ exchangeRate: ExchangeRate) -> Bool {
        var updated = data
        let originalCount = updated.exchangeRates.count
        updated.exchangeRates.removeAll { $0.id == exchangeRate.id }
        guard updated.exchangeRates.count != originalCount else {
            lastActionStatus = "Exchange rate not found"
            return false
        }
        return persist(updated, successMessage: "Exchange rate deleted")
    }

    @discardableResult
    func resetLedger() -> Bool {
        if !storage.isCorrupted,
           !storage.writeRecoverySnapshot(data) {
            lastActionStatus = "Reset was not started because the last-good recovery snapshot could not be saved."
            return false
        }
        let saved = persist(.empty, successMessage: "Ledger reset", allowingCorruptedReplacement: true)
        if saved { storage.deleteAllAttachments() }
        return saved
    }

    @discardableResult
    func deleteRecoverySnapshot() -> Bool {
        guard storage.deleteRecoverySnapshot() else {
            lastActionStatus = "The recovery snapshot could not be deleted."
            return false
        }
        lastActionStatus = "Recovery snapshot deleted"
        return true
    }

    @discardableResult
    func replaceData(
        _ imported: FinanceData,
        attachmentFiles: [UUID: Data] = [:],
        preservingRecoverySnapshot: Bool = false
    ) -> Bool {
        guard validateImportedData(imported) else { return false }
        if !preservingRecoverySnapshot,
           !storage.isCorrupted,
           !storage.writeRecoverySnapshot(data) {
            lastActionStatus = "Restore was not started because the last-good recovery snapshot could not be saved."
            return false
        }
        let oldPaths = Set(data.attachments.map(\.relativePath))
        guard persistImport(imported, files: attachmentFiles, replacing: true) else {
            return false
        }
        for path in oldPaths {
            storage.deleteAttachment(relativePath: path)
        }
        return true
    }

    @discardableResult
    func restoreLastGoodSnapshot() -> Bool {
        guard let snapshot = storage.loadRecoverySnapshot() else {
            lastActionStatus = "No last-good recovery snapshot is available."
            return false
        }
        return replaceData(
            snapshot.data,
            attachmentFiles: snapshot.attachmentData,
            preservingRecoverySnapshot: true
        )
    }

    @discardableResult
    func mergeData(_ imported: FinanceData, attachmentFiles: [UUID: Data] = [:]) -> Bool {
        var updated = data
        let accountIDs = Set(updated.accounts.map(\.id))
        let categoryIDs = Set(updated.categories.map(\.id))
        let transactionIDs = Set(updated.transactions.map(\.id))
        let scheduledTransactionIDs = Set(updated.scheduledTransactions.map(\.id))
        let budgetIDs = Set(updated.budgets.map(\.id))
        let savingsGoalIDs = Set(updated.savingsGoals.map(\.id))
        let templateIDs = Set(updated.templates.map(\.id))
        let attachmentIDs = Set(updated.attachments.map(\.id))
        let loanIDs = Set(updated.loans.map(\.id))
        let contactIDs = Set(updated.loanContacts.map(\.id))

        for account in imported.accounts {
            guard let tracking = account.tracking,
                  let index = updated.accounts.firstIndex(where: { $0.id == account.id }) else { continue }
            guard updated.accounts[index].type == account.type,
                  updated.accounts[index].currency == account.currency else {
                lastActionStatus = "Tracked account \"\(account.name)\" has a different type or currency. Use Replace to restore this backup exactly."
                return false
            }
            if updated.accounts[index].tracking == nil {
                updated.accounts[index].tracking = tracking
            } else {
                updated.accounts[index].tracking?.merge(tracking)
            }
        }
        for quote in imported.metalQuotes {
            if let index = updated.metalQuotes.firstIndex(where: { $0.metal == quote.metal }) {
                if quote.fetchedAt > updated.metalQuotes[index].fetchedAt {
                    updated.metalQuotes[index] = quote
                }
            } else {
                updated.metalQuotes.append(quote)
            }
        }
        updated.accounts.append(contentsOf: imported.accounts.filter { !accountIDs.contains($0.id) })
        updated.loans.append(contentsOf: imported.loans.filter { !loanIDs.contains($0.id) })
        updated.loanContacts.append(contentsOf: imported.loanContacts.filter { !contactIDs.contains($0.id) })
        updated.managedLegacyLoanAccountIDs.formUnion(imported.managedLegacyLoanAccountIDs)
        updated.categories.append(contentsOf: imported.categories.filter { !categoryIDs.contains($0.id) })
        updated.transactions.append(contentsOf: imported.transactions.filter { !transactionIDs.contains($0.id) })
        updated.scheduledTransactions.append(
            contentsOf: imported.scheduledTransactions.filter { !scheduledTransactionIDs.contains($0.id) }
        )
        updated.budgets.append(contentsOf: imported.budgets.filter { !budgetIDs.contains($0.id) })
        var budgetMonthIDs = Set(updated.budgetHistory.map(\.id))
        updated.budgetHistory.append(contentsOf: imported.budgetHistory.filter { budgetMonthIDs.insert($0.id).inserted })
        updated.savingsGoals.append(contentsOf: imported.savingsGoals.filter { !savingsGoalIDs.contains($0.id) })
        updated.templates.append(contentsOf: imported.templates.filter { !templateIDs.contains($0.id) })
        updated.attachments.append(contentsOf: imported.attachments.filter { !attachmentIDs.contains($0.id) })
        for rate in imported.exchangeRates {
            updated.exchangeRates.removeAll {
                Set([$0.baseCurrency, $0.quoteCurrency]) == Set([rate.baseCurrency, rate.quoteCurrency])
            }
            updated.exchangeRates.append(rate)
        }

        guard validateImportedData(updated) else { return false }
        return persistImport(updated, files: attachmentFiles, replacing: false)
    }

    @discardableResult
    func addAttachment(
        data attachmentData: Data,
        fileName: String,
        contentType: String,
        receiptItems: [LedgerReceiptLineItem] = [],
        extractedTotal: Money? = nil
    ) -> LedgerAttachment? {
        do {
            let relativePath = try storage.storeAttachment(
                attachmentData,
                fileExtension: URL(fileURLWithPath: fileName).pathExtension
            )
            let attachment = LedgerAttachment(
                fileName: fileName,
                contentType: contentType,
                relativePath: relativePath,
                receiptItems: receiptItems,
                extractedTotal: extractedTotal
            )
            var updated = data
            updated.attachments.append(attachment)
            guard persist(updated, successMessage: "Attachment saved") else {
                storage.deleteAttachment(relativePath: relativePath)
                return nil
            }
            return attachment
        } catch {
            lastActionStatus = "Attachment could not be saved"
            return nil
        }
    }

    func attachmentData(for attachmentID: UUID) -> Data? {
        guard let attachment = data.attachments.first(where: { $0.id == attachmentID }) else {
            return nil
        }
        return storage.attachmentData(relativePath: attachment.relativePath)
    }

    func attachmentURL(for attachmentID: UUID) -> URL? {
        guard let attachment = data.attachments.first(where: { $0.id == attachmentID }) else {
            return nil
        }
        return storage.attachmentURL(relativePath: attachment.relativePath)
    }

    func attachmentFiles() -> [UUID: Data] {
        data.attachments.reduce(into: [UUID: Data]()) { files, attachment in
            guard let data = attachmentData(for: attachment.id) else { return }
            files[attachment.id] = data
        }
    }

    @discardableResult
    func deleteAttachment(id: UUID) -> Bool {
        guard let attachment = data.attachments.first(where: { $0.id == id }) else {
            lastActionStatus = "Attachment not found"
            return false
        }
        var updated = data
        updated.attachments.removeAll { $0.id == id }
        updated.transactions = updated.transactions.map { transaction in
            var transaction = transaction
            transaction.attachmentIDs.removeAll { $0 == id }
            return transaction
        }
        guard persist(updated, successMessage: "Attachment deleted") else { return false }
        storage.deleteAttachment(relativePath: attachment.relativePath)
        return true
    }

    @discardableResult
    func replaceAttachment(
        id: UUID,
        data attachmentData: Data,
        fileName: String,
        contentType: String
    ) -> Bool {
        guard let index = data.attachments.firstIndex(where: { $0.id == id }) else {
            lastActionStatus = "Attachment not found"
            return false
        }

        do {
            let oldPath = data.attachments[index].relativePath
            let newPath = try storage.storeAttachment(
                attachmentData,
                fileExtension: URL(fileURLWithPath: fileName).pathExtension
            )
            var updated = data
            updated.attachments[index].fileName = fileName
            updated.attachments[index].contentType = contentType
            updated.attachments[index].relativePath = newPath
            guard persist(updated, successMessage: "Attachment replaced") else {
                storage.deleteAttachment(relativePath: newPath)
                return false
            }
            storage.deleteAttachment(relativePath: oldPath)
            return true
        } catch {
            lastActionStatus = "Attachment could not be replaced"
            return false
        }
    }

    private func persistImport(_ imported: FinanceData, files: [UUID: Data], replacing: Bool) -> Bool {
        var prepared = imported
        var stagedPaths: [String] = []
        var saved = false
        defer {
            if !saved {
                for path in stagedPaths { storage.deleteAttachment(relativePath: path) }
            }
        }
        // Merges append new attachments after the existing ones.
        let start = replacing ? 0 : data.attachments.count
        for index in start..<prepared.attachments.count {
            let attachment = prepared.attachments[index]
            guard let file = files[attachment.id] else {
                prepared.attachments[index].relativePath = "missing-\(attachment.id.uuidString)"
                continue
            }
            do {
                let path = try storage.storeAttachment(
                    file,
                    fileExtension: URL(fileURLWithPath: attachment.fileName).pathExtension
                )
                stagedPaths.append(path)
                prepared.attachments[index].relativePath = path
            } catch {
                lastActionStatus = "Import stopped because a receipt could not be saved. Your ledger is unchanged."
                return false
            }
        }
        saved = persist(
            prepared,
            successMessage: replacing ? "Ledger restored" : "Import completed",
            allowingCorruptedReplacement: replacing,
            allowingAssetActivity: !replacing
        )
        return saved
    }

    func reload() {
        let loaded = storage.load()
        let unavailable = storage.loadStatus == .unavailable
        if storageUnavailable != unavailable { storageUnavailable = unavailable }
        guard storageAvailable else { return }
        replaceData(loaded)
    }

    func account(with id: UUID) -> Account? {
        ledgerIndex.account(with: id)
    }

    func includesInTotals(accountID: UUID) -> Bool {
        ledgerIndex.includesInTotals(accountID: accountID)
    }

    func transactionHasIncludedAccount(_ transaction: LedgerTransaction) -> Bool {
        (transaction.outflows + transaction.inflows).contains {
            includesInTotals(accountID: $0.accountID)
        }
    }

    func balance(for account: Account) -> Money {
        ledgerIndex.balance(for: account)
    }

    func valuation(for account: Account) -> Money { ledgerIndex.valuation(for: account) }

    func gainLoss(for account: Account) -> Money? {
        FinanceAssetTracking.gainLoss(account: account, recordedBalance: balance(for: account), data: data)
    }

    func captureDailyPhysicalAssetGainHistory() {
        _ = persist(data, successMessage: nil, allowingAssetActivity: true)
    }

    func metalPricePerGram(account: Account, metal: PreciousMetal) -> Decimal? {
        FinanceAssetTracking.pricePerGram(account: account, metal: metal, data: data)
    }

    func metalValuation(account: Account, purchase: MetalPurchase) -> Money? {
        guard let price = metalPricePerGram(account: account, metal: purchase.metal) else { return nil }
        return try? FinanceAssetTracking.money(purchase.pureWeightGrams * price, currency: account.currency)
    }

    func metalQuoteDescription(account: Account, metal: PreciousMetal) -> String {
        let setting = account.tracking?.metalPricing.first { $0.metal == metal }
        guard setting?.isAutomaticEnabled == true else {
            if setting?.mode == .automatic {
                return "Price needed · opt in to Automatic or enter a manual price"
            }
            return "Manual · \(setting?.asOf?.formatted(date: .abbreviated, time: .shortened) ?? "Price needed")"
        }
        let refreshFailed = metalPriceFailures.contains(metal)
        guard let quote = data.metalQuotes.first(where: { $0.metal == metal }) else {
            return refreshFailed
                ? "Couldn’t refresh the quote. Try again or enter a manual price."
                : "Price needed · refresh or enter a manual price"
        }
        let stale = refreshFailed || Date.now.timeIntervalSince(quote.marketDate) > 900
        let conversion = account.currency != .usd && metalPricePerGram(account: account, metal: metal) == nil
            ? " · Exchange rate needed; enter a manual price" : ""
        let retry = refreshFailed ? " · Refresh failed. Try again or enter a manual price." : ""
        return "Gold API\(stale ? " · Stale" : "") · As of \(quote.marketDate.formatted(date: .abbreviated, time: .shortened))\(conversion)\(retry)"
    }

    func refreshMetalPrices(force: Bool = false) async {
        let metals = Set(data.accounts.filter { !$0.isArchived && $0.type == .physicalAsset }.flatMap { account in
            let selectedMetal = account.tracking?.physicalAssetSubtype?.metal.map { [$0] } ?? []
            let heldMetals = (account.tracking?.metalPurchases ?? [])
                .filter { $0.remainingWeightGrams > 0 }
                .map(\.metal)
            return (selectedMetal + heldMetals).filter { metal in
                account.tracking?.metalPricing.first(where: { $0.metal == metal })?.isAutomaticEnabled == true
            }
        })
        for metal in metals {
            guard metalPriceRefreshes.insert(metal).inserted else { continue }
            defer { metalPriceRefreshes.remove(metal) }
            do {
                let quote = try await MetalPriceService.shared.fetch(metal: metal, cached: data.metalQuotes.first { $0.metal == metal }, force: force)
                var updated = data
                updated.metalQuotes.removeAll { $0.metal == metal }
                updated.metalQuotes.append(quote)
                if persist(updated, successMessage: "Metal prices updated") { metalPriceFailures.remove(metal) }
                else { metalPriceFailures.insert(metal) }
            } catch {
                metalPriceFailures.insert(metal)
                lastActionStatus = "Price refresh failed. Last saved quotes remain available; you can enter a manual price."
            }
        }
    }

    @discardableResult
    private func saveAssetActivity(_ change: () throws -> FinanceData, message: String) -> Bool {
        do { return persist(try change(), successMessage: message, allowingAssetActivity: true) }
        catch { lastActionStatus = error.localizedDescription; return false }
    }

    @discardableResult
    func addMetalPurchase(accountID: UUID, purchase: MetalPurchase, fundingAccountID: UUID?, reconcileOpeningBalance: Bool) -> Bool {
        saveAssetActivity({ try FinanceAssetTracking.addPurchase(in: data, accountID: accountID, purchase: purchase, fundingAccountID: fundingAccountID, reconcileOpeningBalance: reconcileOpeningBalance) }, message: "Metal purchase saved")
    }

    @discardableResult
    func sellMetal(accountID: UUID, purchaseID: UUID, weightGrams: Decimal, proceeds: Money, date: Date, destinationAccountID: UUID) -> Bool {
        saveAssetActivity({ try FinanceAssetTracking.sell(in: data, accountID: accountID, purchaseID: purchaseID, weightGrams: weightGrams, proceeds: proceeds, date: date, destinationAccountID: destinationAccountID) }, message: "Metal sale saved")
    }

    @discardableResult
    func sellOtherAsset(accountID: UUID, sharePercent: Decimal, proceeds: Money, date: Date, destinationAccountID: UUID) -> Bool {
        saveAssetActivity({ try FinanceAssetTracking.sellOtherAsset(in: data, accountID: accountID, sharePercent: sharePercent, proceeds: proceeds, date: date, destinationAccountID: destinationAccountID) }, message: "Asset sale saved")
    }

    @discardableResult
    func updateInvestmentValuation(accountID: UUID, amount: Money, date: Date, confirmRecordedBalance: Bool) -> Bool {
        saveAssetActivity({ try FinanceAssetTracking.updateInvestment(in: data, accountID: accountID, amount: amount, date: date, confirmRecordedBalance: confirmRecordedBalance) }, message: "Investment valuation updated")
    }

    @discardableResult
    func realizeInvestment(accountID: UUID, amount: Money, date: Date) -> Bool {
        saveAssetActivity({ try FinanceAssetTracking.realizeInvestment(in: data, accountID: accountID, amount: amount, date: date) }, message: "Investment gain or loss realized")
    }

    @discardableResult
    func undoLatestAssetActivity(accountID: UUID) -> Bool {
        saveAssetActivity({ try FinanceAssetTracking.undoLatest(in: data, accountID: accountID) }, message: "Latest tracking entry undone")
    }

    @discardableResult
    func disableAssetTracking(accountID: UUID) -> Bool {
        guard let index = data.accounts.firstIndex(where: { $0.id == accountID }), data.accounts[index].tracking?.hasHistory != true else {
            lastActionStatus = "Undo tracking history before disabling tracking."
            return false
        }
        var updated = data
        updated.accounts[index].tracking = nil
        return persist(updated, successMessage: "Tracking disabled", allowingAssetActivity: true)
    }

    @discardableResult
    func setMetalPricing(accountID: UUID, setting: MetalPriceSetting) -> Bool {
        guard let index = data.accounts.firstIndex(where: { $0.id == accountID && $0.type == .physicalAsset && !$0.isArchived }), data.accounts[index].tracking != nil else {
            lastActionStatus = "Add a purchase before setting its price."
            return false
        }
        if setting.mode == .manual {
            guard let price = setting.manualPricePerGram else {
                var updated = data
                updated.accounts[index].tracking?.metalPricing.removeAll { $0.metal == setting.metal }
                return persist(updated, successMessage: "Metal pricing updated", allowingAssetActivity: true)
            }
            guard !price.isNaN, price > 0, price < 1_000_000_000,
                  let date = setting.asOf, Calendar.current.startOfDay(for: date) <= Calendar.current.startOfDay(for: .now) else {
                lastActionStatus = "Enter a positive pure-metal price and a date that is not in the future."
                return false
            }
        } else if setting.automaticPricingConsent != true {
            lastActionStatus = "Confirm the automatic pricing disclosure before enabling price retrieval."
            return false
        }
        var updated = data
        updated.accounts[index].tracking?.metalPricing.removeAll { $0.metal == setting.metal }
        updated.accounts[index].tracking?.metalPricing.append(setting)
        return persist(updated, successMessage: "Metal pricing updated", allowingAssetActivity: true)
    }


    func reconciliation(for accountID: UUID) -> AccountReconciliation? {
        data.reconciliations[accountID]
    }

    @discardableResult
    func updateAccountBalance(
        accountID: UUID,
        targetBalance: Money,
        recordAsTransaction: Bool,
        note: String
    ) -> Bool {
        guard let account = account(with: accountID),
              account.currency == targetBalance.currency else {
            lastActionStatus = "Balance update failed: currency mismatch."
            return false
        }
        guard !isManagedLegacyLoanAccount(accountID) else {
            lastActionStatus = "Update the managed loan balance from Loans."
            return false
        }

        let currentBalance = balance(for: account)
        let difference = targetBalance.minorUnits - currentBalance.minorUnits

        guard difference != 0 else {
            var updated = data
            updated.reconciliations[accountID] = AccountReconciliation(
                lastReconciledAt: .now,
                difference: Money(currency: account.currency, minorUnits: 0)
            )
            return persist(updated, successMessage: "Balance reconciled")
        }

        var updated = data
        if recordAsTransaction {
            let categoryID = LedgerCategory.balanceAdjustmentID
            if let categoryIndex = updated.categories.firstIndex(where: { $0.id == categoryID }) {
                updated.categories[categoryIndex].isArchived = false
            } else {
                updated.categories.append(
                    LedgerCategory(
                        id: categoryID,
                        name: "Balance adjustments",
                        systemImage: "arrow.left.arrow.right",
                        includeInTotals: false
                    )
                )
            }

            let adjustmentMoney = Money(
                currency: account.currency,
                minorUnits: Swift.abs(difference)
            )
            let adjustment = LedgerTransaction(
                date: .now,
                note: note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? "Balance adjustment"
                    : note.trimmingCharacters(in: .whitespacesAndNewlines),
                kind: difference > 0 ? .income : .expense,
                categoryID: categoryID,
                outflows: difference < 0
                    ? [MoneyMovement(accountID: account.id, money: adjustmentMoney)]
                    : [],
                inflows: difference > 0
                    ? [MoneyMovement(accountID: account.id, money: adjustmentMoney)]
                    : []
            )
            updated.transactions.append(adjustment)
        } else if let accountIndex = updated.accounts.firstIndex(where: { $0.id == accountID }) {
            updated.accounts[accountIndex].openingBalance = Money(
                currency: account.currency,
                minorUnits: account.openingBalance.minorUnits + difference
            )
        }
        updated.reconciliations[accountID] = AccountReconciliation(
            lastReconciledAt: .now,
            difference: Money(currency: account.currency, minorUnits: difference)
        )

        return persist(
            updated,
            successMessage: recordAsTransaction
                ? "Balance adjustment saved as a transaction"
                : "Balance updated without a transaction"
        )
    }

    func availableBalance(for currency: LedgerCurrency) -> Money {
        ledgerIndex.availableBalance(for: currency)
    }

    func loanBalance(for currency: LedgerCurrency) -> Money {
        ledgerIndex.loanBalance(for: currency)
    }

    func assetBalance(for currency: LedgerCurrency) -> Money {
        Money(
            currency: currency,
            minorUnits: availableBalance(for: currency).minorUnits
                + ledgerIndex.lentLoanBalance(for: currency).minorUnits
        )
    }

    func liabilityBalance(for currency: LedgerCurrency) -> Money {
        Money(
            currency: currency,
            minorUnits: loanBalance(for: currency).minorUnits
                + ledgerIndex.borrowedLoanBalance(for: currency).minorUnits
        )
    }

    func netWorth(for currency: LedgerCurrency) -> Money {
        Money(
            currency: currency,
            minorUnits: assetBalance(for: currency).minorUnits - liabilityBalance(for: currency).minorUnits
        )
    }

    func monthlyExpenseTotals() -> [LedgerCurrency: Int64] {
        ledgerIndex.monthlyExpenseTotals(for: .now)
    }

    func categoryPath(for categoryID: UUID?) -> String {
        ledgerIndex.categoryPath(for: categoryID)
    }

    private func validate(
        _ transaction: LedgerTransaction,
        allowArchivedReferences: Bool = false,
        requireDistinctTransferAccounts: Bool = false
    ) -> Bool {
        guard let error = FinanceTransactionValidator.validate(
            transaction,
            in: data,
            allowArchivedReferences: allowArchivedReferences,
            requireDistinctTransferAccounts: requireDistinctTransferAccounts
        ) else {
            return true
        }
        lastActionStatus = error.localizedDescription
        return false
    }

    private func sharedCategoryNodes(_ categories: [LedgerCategory]) -> [String: CategoryNode] {
        Dictionary(uniqueKeysWithValues: categories.map { category in
            (category.id.uuidString, CategoryNode(
                id: category.id.uuidString,
                name: category.name,
                parentId: category.parentID?.uuidString,
                includeInTotals: category.includeInTotals,
                isArchived: category.isArchived
            ))
        })
    }

    private func sharedRecurrenceFrequency(_ frequency: ScheduleFrequency) -> RecurrenceFrequency {
        switch frequency {
        case .once: .once
        case .daily: .daily
        case .weekly: .weekly
        case .monthly: .monthly
        case .yearly: .yearly
        }
    }

    private func nextScheduledOccurrence(
        after date: Date,
        schedule: ScheduledTransaction,
        calendar: Calendar
    ) -> Date? {
        guard calendar.identifier == .gregorian, calendar.component(.year, from: date) >= 1583 else {
            return schedule.nextOccurrence(after: date, calendar: calendar)
        }
        let start = CalendarDate(
            year: Int32(calendar.component(.year, from: date)),
            month: Int32(calendar.component(.month, from: date)),
            day: Int32(calendar.component(.day, from: date))
        )
        let frequency = sharedRecurrenceFrequency(schedule.frequency)
        let monthlyRule: MonthlyRecurrenceRule = schedule.monthlyRule == .lastDayOfMonth ? .lastDayOfMonth : .dayOfMonth
        guard let next = LedgerStoreReducers.shared.nextScheduleOccurrence(
            after: start,
            frequency: frequency,
            monthlyDay: Int32(schedule.recurrenceDay),
            monthlyRule: monthlyRule
        ) else { return nil }
        var components = calendar.dateComponents([.hour, .minute, .second, .nanosecond], from: date)
        components.year = Int(next.year)
        components.month = Int(next.month)
        components.day = Int(next.day)
        guard let nextDate = calendar.date(from: components), nextDate > date else { return nil }
        return nextDate
    }

    func transactionSummary(
        _ transaction: LedgerTransaction,
        reportingCurrency: LedgerCurrency? = nil
    ) -> String {
        if transaction.loanFundingMethod == .expensePaidForBorrower,
           let amount = transaction.loanPrincipalAmount {
            return amount.formatted
        }
        if transaction.kind == .expense {
            let movements = transaction.outflows + transaction.inflows
            let targetCurrency = reportingCurrency
                ?? transaction.amountDue?.currency
                ?? transaction.exchangeRate?.baseCurrency
                ?? movements.first?.money.currency

            if let targetCurrency {
                func convertedTotal(_ movements: [MoneyMovement]) -> Int64? {
                    movements.reduce(Int64.zero) { total, movement in
                        guard let converted = financeConvertedMinorUnits(
                            movement.money,
                            to: targetCurrency,
                            using: transaction.exchangeRate
                        ) else {
                            return total
                        }
                        return total + converted
                    }
                }

                let canConvertEveryMovement = movements.allSatisfy {
                    financeConvertedMinorUnits(
                        $0.money,
                        to: targetCurrency,
                        using: transaction.exchangeRate
                    ) != nil
                }
                if canConvertEveryMovement,
                   let outflowTotal = convertedTotal(transaction.outflows),
                   let inflowTotal = convertedTotal(transaction.inflows) {
                    let net = outflowTotal - inflowTotal
                    guard net != 0 else { return Money(currency: targetCurrency, minorUnits: 0).formatted }
                    return "\(net > 0 ? "−" : "+") \(Money(currency: targetCurrency, minorUnits: Swift.abs(net)).formatted)"
                }
            }

            var currencies: [LedgerCurrency] = []
            for movement in movements where !currencies.contains(movement.money.currency) {
                currencies.append(movement.money.currency)
            }
            let currencySummaries = currencies.compactMap { currency -> String? in
                let outflowTotal = transaction.outflows
                    .filter { $0.money.currency == currency }
                    .reduce(Int64.zero) { $0 + $1.money.minorUnits }
                let inflowTotal = transaction.inflows
                    .filter { $0.money.currency == currency }
                    .reduce(Int64.zero) { $0 + $1.money.minorUnits }
                let net = outflowTotal - inflowTotal
                guard net != 0 else { return nil }
                return "\(net > 0 ? "−" : "+") \(Money(currency: currency, minorUnits: Swift.abs(net)).formatted)"
            }
            return currencySummaries.joined(separator: " · ")
        }

        let outflowText = transaction.outflows.map { $0.money.formatted }.joined(separator: " + ")
        let inflowText = transaction.inflows.map { $0.money.formatted }.joined(separator: " + ")

        if outflowText.isEmpty { return "+ \(inflowText)" }
        if inflowText.isEmpty { return "− \(outflowText)" }
        return "\(outflowText)  →  \(inflowText)"
    }

    private var monthStart: Date {
        Calendar.current.dateInterval(of: .month, for: .now)?.start ?? .distantPast
    }

    @discardableResult
    private func persist(
        _ proposed: FinanceData,
        successMessage: String?,
        allowingCorruptedReplacement: Bool = false,
        allowingAssetActivity: Bool = false
    ) -> Bool {
        var updated = proposed
        if let error = FinanceAssetTracking.validationError(in: updated) {
            lastActionStatus = error
            return false
        }
        if !allowingAssetActivity && !allowingCorruptedReplacement {
            let linkedIDs = data.accounts.reduce(into: Set<UUID>()) { $0.formUnion($1.tracking?.transactionIDs ?? []) }
            guard data.transactions.filter({ linkedIDs.contains($0.id) }) == updated.transactions.filter({ linkedIDs.contains($0.id) }),
                  data.accounts.filter({ $0.tracking != nil }).allSatisfy({ old in
                      updated.accounts.contains { $0.id == old.id && $0.tracking == old.tracking }
                  }) else {
                lastActionStatus = "Correct linked investment or metal activity from its account tracking history."
                return false
            }
        }
        if allowingAssetActivity
            || data.metalQuotes != updated.metalQuotes
            || data.exchangeRates != updated.exchangeRates {
            recordDailyPhysicalAssetGainHistory(in: &updated)
        }
        guard data != updated else {
            if let successMessage { lastActionStatus = successMessage }
            return true
        }

        let schedulesChanged = data.scheduledTransactions != updated.scheduledTransactions
        let loansChanged = data.loans != updated.loans
        let shortcutInputsChanged = data.accounts != updated.accounts
            || data.categories != updated.categories
            || data.savingsGoals != updated.savingsGoals
            || data.templates != updated.templates
        let spotlightInputsChanged = data.accounts != updated.accounts
            || data.categories != updated.categories
            || data.transactions != updated.transactions
        let proposedIndex: LedgerIndex? = nil
        let persisted = storage.save(
            updated,
            expected: data,
            allowingCorruptedReplacement: allowingCorruptedReplacement
        )
        guard persisted else {
            if storage.checkpointFailed {
                lastActionStatus = "Your ledger is unchanged. Check free space and receipt availability, then retry the upgrade backup."
                return false
            }
            if storage.saveConflict {
                reload()
                let action = successMessage ?? "Daily physical asset history"
                lastActionStatus = storageAvailable
                    ? "\(action) was not saved because the ledger changed in another surface. Reloaded the latest data."
                    : "\(action) was not saved because the latest ledger could not be loaded."
                return false
            }
            let reason = storage.isCorrupted
                ? "the persistent database could not be decoded; restore or reset it"
                : "the persistent database is unavailable"
            let action = successMessage ?? "Daily physical asset history"
            lastActionStatus = "\(action) was not saved because \(reason)."
            return false
        }

        replaceData(updated, proposedIndex: proposedIndex)
        if shortcutInputsChanged {
            PocketLedgerShortcuts.updateAppShortcutParameters()
        }
        if spotlightInputsChanged {
            Task {
                await FinanceIntentIndexing.shared.refresh()
            }
        }
        if schedulesChanged {
            let schedules = updated.scheduledTransactions
            Task {
                await NotificationService.refreshScheduledTransactionNotifications(
                    schedules: schedules
                )
            }
        }
        if loansChanged {
            let loans = updated.loans
            Task {
                await NotificationService.refreshLoanNotifications(loans: loans)
            }
        }
        if let successMessage { lastActionStatus = successMessage }
        return true
    }

    private func recordDailyPhysicalAssetGainHistory(in updated: inout FinanceData) {
        let date = Calendar.current.startOfDay(for: .now)
        let index = LedgerIndex(data: updated)

        for accountIndex in updated.accounts.indices {
            var account = updated.accounts[accountIndex]
            guard !account.isArchived,
                  account.type == .physicalAsset,
                  var tracking = account.tracking else { continue }

            let gainLoss = FinanceAssetTracking.gainLoss(
                account: account,
                recordedBalance: index.balance(for: account),
                data: updated
            )
            let gainLossByMetal = Dictionary(uniqueKeysWithValues: PreciousMetal.allCases.compactMap { metal in
                FinanceAssetTracking.gainLoss(account: account, metal: metal, data: updated)
                    .map { (metal, $0) }
            })
            guard gainLoss != nil || !gainLossByMetal.isEmpty else { continue }

            var history = tracking.physicalAssetGainHistory ?? []
            let snapshot = PhysicalAssetGainSnapshot(
                date: date,
                gainLoss: gainLoss,
                gainLossByMetal: gainLossByMetal.isEmpty ? nil : gainLossByMetal
            )
            if let snapshotIndex = history.firstIndex(where: {
                Calendar.current.isDate($0.date, inSameDayAs: date)
            }) {
                history[snapshotIndex] = snapshot
            } else {
                history.append(snapshot)
            }
            history.sort { $0.date < $1.date }
            guard tracking.physicalAssetGainHistory != history else { continue }
            tracking.physicalAssetGainHistory = history
            account.tracking = tracking
            updated.accounts[accountIndex] = account
        }
    }

    private func replaceData(_ updated: FinanceData, proposedIndex: LedgerIndex? = nil) {
        guard data != updated else { return }
        let indexInputsChanged = data.accounts != updated.accounts
            || data.categories != updated.categories
            || data.transactions != updated.transactions
            || data.loans != updated.loans
            || data.metalQuotes != updated.metalQuotes
            || data.exchangeRates != updated.exchangeRates
        data = updated
        if indexInputsChanged {
            ledgerIndex = proposedIndex ?? LedgerIndex(data: updated)
        }
        ledgerRevision &+= 1
    }

    private func validateImportedData(_ imported: FinanceData) -> Bool {
        guard let error = FinanceDataValidator.validate(imported) else {
            return true
        }
        lastActionStatus = "Import rejected: \(error.localizedDescription)"
        return false
    }
}
