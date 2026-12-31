import Foundation
import LedgerShared

enum FinanceAttentionDestination: Hashable {
    case uncategorizedTransactions
    case transferTransactions
    case scheduledTransactions
    case budgets
}

enum FinanceAttentionSeverity: Hashable {
    case notice
    case warning
}

private struct DashboardBudgetSummaryResult {
    let snapshots: [DashboardBudgetSnapshot]
    let metrics: [BudgetSummaryMetrics]
}

private struct DashboardScheduleProjection {
    let entryCounts: [LedgerCurrency: Int]
    let changes: [LedgerCurrency: Int64]
    let shortfalls: [LedgerCurrency: Date]
}

private struct DashboardMonthActivity {
    let transactionCount: Int
    let categoryCounts: [UUID: Int]
    let flows: [CashFlowMovement]
}

private struct DashboardMonthSummary {
    let income: [LedgerCurrency: Int64]
    let expenses: [LedgerCurrency: Int64]
    let transactionCount: Int
    let topCategoryID: UUID?
}

struct FinanceAttentionItem: Identifiable, Equatable {
    let id: String
    let title: String
    let detail: String
    let systemImage: String
    let severity: FinanceAttentionSeverity
    let count: Int
    let destination: FinanceAttentionDestination
}

struct MetricsCategorySnapshot: Identifiable {
    let id: String
    let categoryID: UUID?
    let title: String
    let currency: LedgerCurrency
    let amount: Int64
    let count: Int
}

struct MetricsAccountSnapshot: Identifiable {
	let id: String
    let accountID: UUID
    let title: String
    let currency: LedgerCurrency
    let amount: Int64
    let count: Int
}

struct MetricsSnapshot {
    let filteredTransactions: [LedgerTransaction]
    let income: Int64
    let expenses: Int64
    let activityCounts: [TransactionKind: Int]
    let categories: [MetricsCategorySnapshot]
    let accounts: [MetricsAccountSnapshot]
    let spendingByCurrency: [LedgerCurrency: Int64]

    static var empty: MetricsSnapshot {
        MetricsSnapshot(
            filteredTransactions: [],
            income: 0,
            expenses: 0,
            activityCounts: [:],
            categories: [],
            accounts: [],
            spendingByCurrency: [:]
        )
    }

    static func make(
        index: LedgerIndex,
        interval: DateInterval,
        selectedCurrency: LedgerCurrency,
        selectedCategoryID: UUID?
    ) -> MetricsSnapshot {
        let shared = LedgerSnapshotsEngine.shared.computeMetricsSnapshot(
            transactions: sharedSnapshotTransactions(index),
            accounts: sharedSnapshotAccounts(index),
            categoriesById: sharedSnapshotCategories(index),
            startEpochMillis: interval.start.timeIntervalSince1970 * 1_000,
            endEpochMillis: interval.end.timeIntervalSince1970 * 1_000,
            targetCurrency: selectedCurrency.rawValue,
            selectedCategoryId: selectedCategoryID?.uuidString,
            balanceAdjustmentOverride: sharedBalanceAdjustmentOverride(index)
        )
        return MetricsSnapshot(
            filteredTransactions: Self.filteredTransactions(index.sortedTransactions, ids: shared.filteredTransactionIds),
            income: shared.incomeMinorUnits,
            expenses: shared.expensesMinorUnits,
            activityCounts: Self.activityCounts(shared.activityCounts),
            categories: Self.categorySnapshots(shared.categorySnapshots, currency: selectedCurrency),
            accounts: Self.accountSnapshots(shared.accountSnapshots, currency: selectedCurrency),
            spendingByCurrency: Self.spendingTotals(shared.spendingByCurrency)
        )
    }

    private static func filteredTransactions(_ transactions: [LedgerTransaction], ids: [String]) -> [LedgerTransaction] {
        let includedIDs = Set(ids)
        return transactions.filter { includedIDs.contains($0.id.uuidString) }
    }

    private static func activityCounts(_ items: [SnapshotCount]) -> [TransactionKind: Int] {
        Dictionary(uniqueKeysWithValues: items.compactMap { item in
            TransactionKind(rawValue: item.key).map { ($0, Int(item.count)) }
        })
    }

    private static func categorySnapshots(
        _ items: [SnapshotCategoryMetric],
        currency: LedgerCurrency
    ) -> [MetricsCategorySnapshot] {
        items.map { item in
            MetricsCategorySnapshot(
                id: "\(item.categoryId ?? "uncategorized")-\(currency.rawValue)",
                categoryID: item.categoryId.flatMap { UUID(uuidString: $0) },
                title: item.title,
                currency: currency,
                amount: item.amountMinorUnits,
                count: Int(item.count)
            )
        }
    }

    private static func accountSnapshots(
        _ items: [SnapshotAccountMetric],
        currency: LedgerCurrency
    ) -> [MetricsAccountSnapshot] {
        items.compactMap { item -> MetricsAccountSnapshot? in
            guard let accountID = UUID(uuidString: item.accountId) else { return nil }
            return MetricsAccountSnapshot(
                id: "\(item.accountId)-\(currency.rawValue)",
                accountID: accountID,
                title: item.title,
                currency: currency,
                amount: item.amountMinorUnits,
                count: Int(item.count)
            )
        }
    }

    private static func spendingTotals(_ items: [SnapshotCurrencyTotal]) -> [LedgerCurrency: Int64] {
        Dictionary(uniqueKeysWithValues: items.compactMap { item in
            LedgerCurrency(rawValue: item.currency).map { ($0, item.amountMinorUnits) }
        })
    }

    static func subcategoryBreakdown(
        index: LedgerIndex,
        categoryID: UUID?,
        interval: DateInterval,
        selectedCurrency: LedgerCurrency
    ) -> [MetricsCategorySnapshot] {
        guard let categoryID else { return [] }

        var totals: [UUID: (title: String, amount: Int64, count: Int)] = [:]
        for transaction in index.sortedTransactions {
            guard transaction.kind == .expense,
                  interval.contains(transaction.date),
                  index.transactionMatchesCategory(
                    transaction,
                    selectedCategoryID: categoryID
                  ),
                  index.transactionCategoryIncludedInTotals(
                    transaction,
                    selectedCategoryID: categoryID
                  ) else {
                continue
            }

            let amounts = index.expenseAmountsByCategory(transaction, currency: selectedCurrency)
            for (movementCategoryID, amount) in amounts where amount != 0 {
                guard index.categoryMatches(movementCategoryID, selectedCategoryID: categoryID),
                      let subcategoryID = index.directDescendantCategoryID(
                        for: movementCategoryID,
                        under: categoryID
                      ) else {
                    continue
                }
                let current = totals[subcategoryID]
                    ?? (index.categoryName(for: subcategoryID), 0, 0)
                totals[subcategoryID] = (
                    current.title,
                    current.amount + amount,
                    current.count + 1
                )
            }
        }

        return totals
            .map { categoryID, value in
                (categoryID: categoryID, title: value.title, amount: value.amount, count: value.count)
            }
            .sorted { lhs, rhs in
                if lhs.amount != rhs.amount { return lhs.amount > rhs.amount }
                if lhs.title != rhs.title { return lhs.title < rhs.title }
                return lhs.categoryID.uuidString < rhs.categoryID.uuidString
            }
            .map { value in
                MetricsCategorySnapshot(
                    id: "detail-\(value.categoryID.uuidString)-\(selectedCurrency.rawValue)",
                    categoryID: value.categoryID,
                    title: value.title,
                    currency: selectedCurrency,
                    amount: value.amount,
                    count: value.count
                )
            }
    }
}

private func sharedSnapshotTransactions(_ index: LedgerIndex) -> [SnapshotTransaction] {
    index.sortedTransactions.map { transaction in
        let refundCategoryID = transaction.categoryID ?? transaction.outflows.first.flatMap { transaction.categoryID(for: $0) }
        let outflows = transaction.outflows.map { sharedSnapshotMovement($0, categoryID: transaction.categoryID(for: $0), index: index) }
        let inflows = transaction.inflows.map { movement in
            sharedSnapshotMovement(movement, categoryID: movement.categoryID ?? refundCategoryID, index: index)
        }
        return SnapshotTransaction(
            id: transaction.id.uuidString,
            kind: transaction.kind.rawValue,
            dateEpochMillis: transaction.date.timeIntervalSince1970 * 1_000,
            categoryId: transaction.categoryID?.uuidString,
            outflows: outflows,
            inflows: inflows,
            exchangeRate: sharedSnapshotRate(transaction.exchangeRate),
            refundCategoryId: refundCategoryID?.uuidString
        )
    }
}

private func sharedSnapshotMovement(
    _ movement: MoneyMovement,
    categoryID: UUID?,
    index: LedgerIndex
) -> AnalyticsMovement {
    AnalyticsMovement(
        accountId: movement.accountID.uuidString,
        currency: movement.money.currency.rawValue,
        minorUnits: movement.money.minorUnits,
        includeInTotals: index.includesInTotals(accountID: movement.accountID),
        categoryId: categoryID?.uuidString
    )
}

private func sharedSnapshotAccounts(_ index: LedgerIndex) -> [SnapshotAccount] {
    index.accountsByID.values.map { SnapshotAccount(id: $0.id.uuidString, name: $0.name) }
}

private func sharedSnapshotCategories(_ index: LedgerIndex) -> [String: CategoryNode] {
    Dictionary(uniqueKeysWithValues: index.categoriesByID.values.map { category in
        (category.id.uuidString, CategoryNode(
            id: category.id.uuidString,
            name: category.name,
            parentId: category.parentID?.uuidString,
            includeInTotals: category.includeInTotals,
            isArchived: category.isArchived
        ))
    })
}

private func sharedBalanceAdjustmentOverride(_ index: LedgerIndex) -> KotlinBoolean? {
    let categories = Array(index.categoriesByID.values)
    let legacyAdjustmentIncluded = categories.contains { category in
        category.parentID == nil
            && category.name.trimmingCharacters(in: .whitespacesAndNewlines)
                .localizedCaseInsensitiveCompare("Modified Bal.") == .orderedSame
            && index.categoryIncludedInTotals(category.id)
    }
    if legacyAdjustmentIncluded { return KotlinBoolean(bool: true) }
    if let adjustment = categories.first(where: { $0.id == LedgerCategory.balanceAdjustmentID }) {
        let included = index.categoryIncludedInTotals(adjustment.id)
        if included != adjustment.includeInTotals { return KotlinBoolean(bool: included) }
    }
    return nil
}

private func sharedSnapshotRate(_ rate: ExchangeRate?) -> ExchangeRateSpec? {
    guard let rate else { return nil }
    return ExchangeRateSpec(
        baseCurrency: rate.baseCurrency.rawValue,
        quoteCurrency: rate.quoteCurrency.rawValue,
        quoteUnitsPerBaseUnit: NSDecimalNumber(decimal: rate.quoteUnitsPerBaseUnit).stringValue
    )
}

struct BudgetTotal: Identifiable {
    let spent: Money
    let allowance: Money
    let includesSubcategories: Bool
    var id: LedgerCurrency { allowance.currency }

    static func totals(
        _ rows: [(category: UUID?, path: String, spent: Money, allowance: Money)],
        index: LedgerIndex
    ) -> [BudgetTotal] {
        LedgerCurrency.allCases.compactMap { currency in
            let budgets = rows.filter { $0.allowance.currency == currency }
            guard !budgets.isEmpty else { return nil }
            let roots = budgets.filter { budget in
                !budgets.contains { parent in
                    if let childID = budget.category, let parentID = parent.category {
                        return childID != parentID && index.categoryMatches(childID, selectedCategoryID: parentID)
                    }
                    return budget.path.hasPrefix(parent.path + " / ")
                }
            }
            var seenCategories = Set<UUID>()
            var seenPaths = Set<String>()
            let spending = roots.reduce(Int64.zero) { sum, row in
                let first = row.category.map { seenCategories.insert($0).inserted } ?? seenPaths.insert(row.path).inserted
                return first ? sum + row.spent.minorUnits : sum
            }
            return BudgetTotal(
                spent: Money(currency: currency, minorUnits: spending),
                allowance: Money(currency: currency, minorUnits: roots.reduce(0) { $0 + $1.allowance.minorUnits }),
                includesSubcategories: roots.count < budgets.count
            )
        }
    }
}

struct DashboardBudgetSnapshot: Identifiable {
    let budget: LedgerBudget
    let categoryPath: String
    let spent: Money
    let allowance: Money
    let projected: Money
    let remaining: Int64
    let ratio: Double
    let isOver: Bool
    let isProjectedOver: Bool
    let percentUsed: Int
    let daysLeft: Int

    var id: UUID { budget.id }
}

struct DashboardSnapshot {
    let attentionItems: [FinanceAttentionItem]
    let availableBalances: [LedgerCurrency: Money]
    let activeAccounts: [Account]
    let includedAccountCount: Int
    let excludedAccountCount: Int
    let monthIncome: [LedgerCurrency: Int64]
    let monthExpenses: [LedgerCurrency: Int64]
    let monthTransactionCount: Int
    let topCategoryID: UUID?
    let recentTransactions: [LedgerTransaction]
    let upcomingSchedules: [ScheduledTransaction]
    let scheduledEntryCounts: [LedgerCurrency: Int]
    let scheduledChanges: [LedgerCurrency: Int64]
    let firstProjectedShortfalls: [LedgerCurrency: Date]
    let budgetSummaries: [DashboardBudgetSnapshot]

    static var empty: DashboardSnapshot {
        DashboardSnapshot(
            attentionItems: [],
            availableBalances: [:],
            activeAccounts: [],
            includedAccountCount: 0,
            excludedAccountCount: 0,
            monthIncome: [:],
            monthExpenses: [:],
            monthTransactionCount: 0,
            topCategoryID: nil,
            recentTransactions: [],
            upcomingSchedules: [],
            scheduledEntryCounts: [:],
            scheduledChanges: [:],
            firstProjectedShortfalls: [:],
            budgetSummaries: []
        )
    }

    static func make(
        data: FinanceData,
        index: LedgerIndex,
        attentionItems: [FinanceAttentionItem],
        date: Date = .now,
        calendar: Calendar = .current
    ) -> DashboardSnapshot {
        let activeAccounts = index.activeAccounts
        let includedAccountCount = activeAccounts.filter(\.includeInTotals).count
        let upcomingSchedules = data.scheduledTransactions
            .filter(\.isEnabled)
            .sorted { lhs, rhs in
                if lhs.nextRunDate != rhs.nextRunDate {
                    return lhs.nextRunDate < rhs.nextRunDate
                }
                return lhs.note.localizedCaseInsensitiveCompare(rhs.note) == .orderedAscending
            }
        let scheduleProjection = makeScheduledProjections(
            schedules: upcomingSchedules,
            index: index,
            date: date,
            calendar: calendar
        )
        let availableBalances = Dictionary(uniqueKeysWithValues: LedgerCurrency.allCases.map {
            ($0, index.availableBalance(for: $0))
        })

        let monthSummary = makeMonthSummary(index: index, date: date, calendar: calendar)
        let budgetResult = makeBudgetSummaryResult(data: data, index: index, date: date, calendar: calendar)
        let dueThrough = calendar.date(byAdding: .day, value: 7, to: date) ?? date
        let attentionCounts = LedgerSnapshotsEngine.shared.computeAttentionCounts(
            transactions: sharedSnapshotTransactions(index),
            schedules: sharedScheduleStatuses(data),
            budgets: budgetResult.metrics,
            nowEpochMillis: date.timeIntervalSince1970 * 1_000,
            dueThroughEpochMillis: dueThrough.timeIntervalSince1970 * 1_000
        )
        return DashboardSnapshot(
            attentionItems: applyingSharedAttentionCounts(attentionItems, counts: attentionCounts),
            availableBalances: availableBalances,
            activeAccounts: activeAccounts,
            includedAccountCount: includedAccountCount,
            excludedAccountCount: activeAccounts.count - includedAccountCount,
            monthIncome: monthSummary.income,
            monthExpenses: monthSummary.expenses,
            monthTransactionCount: monthSummary.transactionCount,
            topCategoryID: monthSummary.topCategoryID,
            recentTransactions: index.sortedTransactions,
            upcomingSchedules: upcomingSchedules,
            scheduledEntryCounts: scheduleProjection.entryCounts,
            scheduledChanges: scheduleProjection.changes,
            firstProjectedShortfalls: scheduleProjection.shortfalls,
            budgetSummaries: budgetResult.snapshots
        )
    }

    private static func makeMonthSummary(
        index: LedgerIndex,
        date: Date,
        calendar: Calendar
    ) -> DashboardMonthSummary {
        let month = calendar.dateInterval(of: .month, for: date)
        let activity = makeMonthActivity(index: index, month: month)
        let summaries = LedgerSummary.shared.cashFlowByCurrency(movements: activity.flows)
        var income: [LedgerCurrency: Int64] = [:]
        var expenses: [LedgerCurrency: Int64] = [:]
        for currency in LedgerCurrency.allCases {
            guard let flow = summaries[currency.rawValue] as? CurrencyCashFlow else { continue }
            if flow.incomeMinorUnits != 0 { income[currency] = flow.incomeMinorUnits }
            if flow.expenseMinorUnits != 0 { expenses[currency] = flow.expenseMinorUnits }
        }
        let topCategoryID = activity.categoryCounts.max { lhs, rhs in
            lhs.value == rhs.value
                ? index.categoryPath(for: lhs.key) > index.categoryPath(for: rhs.key)
                : lhs.value < rhs.value
        }?.key
        return DashboardMonthSummary(
            income: income,
            expenses: expenses,
            transactionCount: activity.transactionCount,
            topCategoryID: topCategoryID
        )
    }

    private static func makeMonthActivity(
        index: LedgerIndex,
        month: DateInterval?
    ) -> DashboardMonthActivity {
        var count = 0
        var categories: [UUID: Int] = [:]
        var flows: [CashFlowMovement] = []
        for transaction in index.sortedTransactions where month.map({
            transaction.date >= $0.start && transaction.date < $0.end
        }) == true {
            count += 1
            flows += monthCashFlowMovements(transaction, index: index)
            guard transaction.kind == .expense, index.transactionCategoryIncludedInTotals(transaction) else { continue }
            for id in Set(index.categoryIDs(for: transaction).compactMap { $0 }) {
                categories[id, default: 0] += 1
            }
        }
        return DashboardMonthActivity(transactionCount: count, categoryCounts: categories, flows: flows)
    }

    private static func monthCashFlowMovements(
        _ transaction: LedgerTransaction,
        index: LedgerIndex
    ) -> [CashFlowMovement] {
        LedgerCurrency.allCases.map { currency in
            let amount = transaction.kind == .expense
                ? index.expenseAmountsByCategory(transaction, currency: currency).values.reduce(0, +)
                : index.movementTotal(transaction.inflows, currency: currency, exchangeRate: transaction.exchangeRate)
            return CashFlowMovement(
                currency: currency.rawValue,
                minorUnits: amount,
                isOutflow: transaction.kind == .expense,
                isTransfer: transaction.kind == .transfer,
                includeInTotals: true
            )
        }
    }

    static func computeAttentionCounts(
        data: FinanceData,
        index: LedgerIndex,
        date: Date = .now,
        calendar: Calendar = .current
    ) -> SnapshotAttentionCounts {
        let budgetResult = makeBudgetSummaryResult(data: data, index: index, date: date, calendar: calendar)
        let dueThrough = calendar.date(byAdding: .day, value: 7, to: date) ?? date
        return LedgerSnapshotsEngine.shared.computeAttentionCounts(
            transactions: sharedSnapshotTransactions(index),
            schedules: sharedScheduleStatuses(data),
            budgets: budgetResult.metrics,
            nowEpochMillis: date.timeIntervalSince1970 * 1_000,
            dueThroughEpochMillis: dueThrough.timeIntervalSince1970 * 1_000
        )
    }

    static func makeBudgetSummaries(
        data: FinanceData,
        index: LedgerIndex,
        date: Date = .now,
        calendar: Calendar = .current
    ) -> [DashboardBudgetSnapshot] {
        makeBudgetSummaryResult(data: data, index: index, date: date, calendar: calendar).snapshots
    }

    private static func makeBudgetSummaryResult(
        data: FinanceData,
        index: LedgerIndex,
        date: Date,
        calendar: Calendar
    ) -> DashboardBudgetSummaryResult {
        let interval = calendar.dateInterval(of: .month, for: date) ?? DateInterval(start: date, duration: 0)
        let dayCount = calendar.range(of: .day, in: .month, for: date)?.count ?? 30
        let elapsedDay = calendar.component(.day, from: date)
        var snapshots: [DashboardBudgetSnapshot] = []
        var metrics: [BudgetSummaryMetrics] = []
        for budget in data.budgets {
            let spent = index.budgetSpent(budget, interval: interval, calendar: calendar)
            let allowance = financeBudgetAllowance(budget, in: data, interval: interval, using: index, calendar: calendar)
            let shared = LedgerSnapshotsEngine.shared.computeBudgetSummaryMetrics(
                spentMinorUnits: spent.minorUnits,
                allowanceMinorUnits: allowance.minorUnits,
                elapsedDay: Int64(elapsedDay),
                daysInMonth: Int64(dayCount)
            )
            metrics.append(shared)
            snapshots.append(makeBudgetSnapshot(budget, index: index, spent: spent, allowance: allowance, metrics: shared))
        }
        return DashboardBudgetSummaryResult(snapshots: snapshots, metrics: metrics)
    }

    private static func makeBudgetSnapshot(
        _ budget: LedgerBudget,
        index: LedgerIndex,
        spent: Money,
        allowance: Money,
        metrics: BudgetSummaryMetrics
    ) -> DashboardBudgetSnapshot {
        DashboardBudgetSnapshot(
            budget: budget,
            categoryPath: index.categoryPath(for: budget.categoryID),
            spent: spent,
            allowance: allowance,
            projected: Money(currency: budget.currency, minorUnits: metrics.projectedMinorUnits),
            remaining: metrics.remainingMinorUnits,
            ratio: metrics.ratio,
            isOver: metrics.isOverBudget,
            isProjectedOver: metrics.isProjectedOverBudget,
            percentUsed: Int(metrics.percentUsed),
            daysLeft: Int(metrics.daysLeft)
        )
    }

    private static func makeScheduledProjections(
        schedules: [ScheduledTransaction],
        index: LedgerIndex,
        date: Date,
        calendar: Calendar
    ) -> DashboardScheduleProjection {
        let horizon = calendar.date(byAdding: .day, value: 30, to: date) ?? date
        let changes = schedules.flatMap {
            scheduleChanges($0, through: horizon, from: date, index: index, calendar: calendar)
        }
        let balances = LedgerCurrency.allCases.map { currency in
            SnapshotCurrencyTotal(
                currency: currency.rawValue,
                amountMinorUnits: index.availableBalance(for: currency).minorUnits
            )
        }
        let result = LedgerSnapshotsEngine.shared.computeScheduledProjections(changes: changes, availableBalances: balances)
        return DashboardScheduleProjection(
            entryCounts: Dictionary(uniqueKeysWithValues: result.totalsByCurrency.compactMap { item in
                LedgerCurrency(rawValue: item.currency).map { ($0, Int(item.entryCount)) }
            }),
            changes: Dictionary(uniqueKeysWithValues: result.totalsByCurrency.compactMap { item in
                LedgerCurrency(rawValue: item.currency).map { ($0, item.amountMinorUnits) }
            }),
            shortfalls: Dictionary(uniqueKeysWithValues: result.firstProjectedShortfalls.compactMap { item in
                LedgerCurrency(rawValue: item.currency).map { ($0, Date(timeIntervalSince1970: item.dateEpochMillis / 1_000)) }
            })
        )
    }

    private static func scheduleChanges(
        _ schedule: ScheduledTransaction,
        through horizon: Date,
        from date: Date,
        index: LedgerIndex,
        calendar: Calendar
    ) -> [ScheduledProjectionChange] {
        let occurrences = schedule.occurrences(through: horizon, calendar: calendar).filter { $0 >= date }
        guard !occurrences.isEmpty else { return [] }
        var changes: [LedgerCurrency: Int64] = [:]
        for (movements, sign) in [(schedule.inflows, Int64(1)), (schedule.outflows, Int64(-1))] {
            for movement in movements {
                guard index.includesInTotals(accountID: movement.accountID),
                      let account = index.account(with: movement.accountID),
                      let amount = financeConvertedMinorUnits(
                          movement.money,
                          to: account.currency,
                          using: schedule.exchangeRate
                      ) else { continue }
                changes[account.currency, default: 0] += sign * amount
            }
        }
        return occurrences.flatMap { occurrence in
            changes.map { currency, amount in
                ScheduledProjectionChange(
                    dateEpochMillis: occurrence.timeIntervalSince1970 * 1_000,
                    currency: currency.rawValue,
                    amountMinorUnits: amount
                )
            }
        }
    }

    private static func sharedScheduleStatuses(_ data: FinanceData) -> [SnapshotScheduleStatus] {
        data.scheduledTransactions.map { schedule in
            SnapshotScheduleStatus(
                nextRunEpochMillis: schedule.nextRunDate.timeIntervalSince1970 * 1_000,
                isEnabled: schedule.isEnabled,
                frequency: schedule.frequency.rawValue,
                hasRun: schedule.lastRunDate != nil,
                hasSkipped: schedule.lastSkippedDate != nil
            )
        }
    }

    private static func applyingSharedAttentionCounts(
        _ items: [FinanceAttentionItem],
        counts: SnapshotAttentionCounts
    ) -> [FinanceAttentionItem] {
        items.compactMap { item in
            let count: Int64
            switch item.id {
            case "uncategorized-expenses": count = counts.uncategorizedExpenses
            case "missing-exchange-rates": count = counts.transfersNeedingReview
            case "paused-scheduled-transactions": count = counts.pausedOverdueSchedules
            case "over-budget": count = counts.projectedOverLimitBudgets
            default: return item
            }
            guard count > 0 else { return nil }
            return FinanceAttentionItem(
                id: item.id,
                title: item.title,
                detail: item.detail,
                systemImage: item.systemImage,
                severity: item.severity,
                count: Int(count),
                destination: item.destination
            )
        }
    }
}
