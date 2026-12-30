import Foundation
import LedgerShared

enum TransactionFilter: String, CaseIterable, Identifiable, Hashable {
    case all = "All"
    case expense = "Expenses"
    case income = "Income"
    case transfer = "Transfers"
    case uncategorized = "Uncategorized"

    var id: String { rawValue }

}

enum TransactionPeriod: String, CaseIterable, Identifiable, Hashable {
    case all = "All time"
    case thisMonth = "This month"
    case lastMonth = "Last month"
    case thisYear = "This year"
    case custom = "Custom range"

    var id: String { rawValue }

    func includes(_ date: Date, calendar: Calendar = .current) -> Bool {
        switch self {
        case .all:
            return true
        case .thisMonth:
            guard let month = calendar.dateInterval(of: .month, for: .now) else { return true }
            return date >= month.start && date < month.end
        case .lastMonth:
            guard let lastMonth = calendar.date(byAdding: .month, value: -1, to: .now) else {
                return true
            }
            return calendar.dateInterval(of: .month, for: lastMonth)?.contains(date) ?? true
        case .thisYear:
            return calendar.dateInterval(of: .year, for: .now)?.contains(date) ?? true
        case .custom:
            return true
        }
    }
}

enum TransactionQuickFilter: String, CaseIterable, Identifiable {
    case none
    case thisMonth
    case uncategorized
    case needsReceipt
    case cash

    var id: String { rawValue }

    var title: String {
        switch self {
        case .none:
            return "All transactions"
        case .thisMonth:
            return "This month"
        case .uncategorized:
            return "Uncategorized"
        case .needsReceipt:
            return "Needs receipt"
        case .cash:
            return "Cash"
        }
    }
}

struct TransactionDay: Identifiable {
    let date: Date
    let transactions: [LedgerTransaction]

    var id: Date { date }
}

struct TransactionListSnapshot {
    let filteredTransactions: [LedgerTransaction]
    let pageTransactions: [LedgerTransaction]
    let groupedTransactions: [TransactionDay]
    let pageCount: Int
    let displayedPage: Int
    let expenseTotals: [LedgerCurrency: Int64]
    let incomeTotals: [LedgerCurrency: Int64]

    static var empty: TransactionListSnapshot {
        TransactionListSnapshot(
            filteredTransactions: [],
            pageTransactions: [],
            groupedTransactions: [],
            pageCount: 1,
            displayedPage: 0,
            expenseTotals: [:],
            incomeTotals: [:]
        )
    }

    static func make(
        index: LedgerIndex,
        filter: TransactionFilter,
        period: TransactionPeriod,
        quickFilter: TransactionQuickFilter,
        searchText: String,
        customStartDate: Date,
        customEndDate: Date,
        page: Int,
        pageSize: Int,
        categoryID: UUID? = nil,
        includesCategoryDescendants: Bool = true,
        accountID: UUID? = nil,
        reportingCurrency: LedgerCurrency? = nil,
        includeAmountsInSearch: Bool = true,
        calendar: Calendar = .current
    ) -> TransactionListSnapshot {
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let sharedFilterKind: LedgerShared.TransactionFilterKind
        switch filter {
        case .all: sharedFilterKind = .all
        case .expense: sharedFilterKind = .expense
        case .income: sharedFilterKind = .income
        case .transfer: sharedFilterKind = .transfer
        case .uncategorized: sharedFilterKind = .uncategorized
        }
        let sharedQuickFilter: LedgerShared.TransactionQuickFilterKind
        switch quickFilter {
        case .none: sharedQuickFilter = .none
        case .thisMonth: sharedQuickFilter = .thisMonth
        case .uncategorized: sharedQuickFilter = .uncategorized
        case .needsReceipt: sharedQuickFilter = .needsReceipt
        case .cash: sharedQuickFilter = .cash
        }
        let sharedCategoriesByID = Dictionary(uniqueKeysWithValues: index.categoriesByID.values.map { category in
            (category.id.uuidString, LedgerShared.CategoryNode(
                id: category.id.uuidString,
                name: category.name,
                parentId: category.parentID?.uuidString,
                includeInTotals: category.includeInTotals,
                isArchived: category.isArchived
            ))
        })
        let sharedCriteria = LedgerShared.TransactionFilterCriteria(
            filterKind: sharedFilterKind,
            quickFilter: sharedQuickFilter,
            accountId: accountID?.uuidString,
            categoryId: categoryID?.uuidString,
            includesCategoryDescendants: includesCategoryDescendants,
            categoriesById: sharedCategoriesByID,
            query: query
        )
        let filteredTransactions = index.sortedTransactions.filter { transaction in
            let matchesPeriod: Bool
            if period == .custom {
                let start = calendar.startOfDay(for: customStartDate)
                let end = calendar.date(
                    byAdding: DateComponents(day: 1),
                    to: calendar.startOfDay(for: customEndDate)
                ) ?? customEndDate
                matchesPeriod = transaction.date >= start && transaction.date < end
            } else {
                matchesPeriod = period.includes(transaction.date, calendar: calendar)
            }
            guard matchesPeriod else { return false }

            let sharedTransactionKind: LedgerShared.LedgerTransactionKind
            switch transaction.kind {
            case .expense: sharedTransactionKind = .expense
            case .income: sharedTransactionKind = .income
            case .transfer: sharedTransactionKind = .transfer
            }
            let movements = transaction.outflows + transaction.inflows
            let candidate = LedgerShared.TransactionFilterCandidate(
                transactionKind: sharedTransactionKind,
                categoryIds: index.categoryIDs(for: transaction).map { $0?.uuidString },
                accountIds: movements.map { $0.accountID.uuidString },
                hasCashAccount: movements.contains { index.account(with: $0.accountID)?.type == .cash },
                hasAttachments: !transaction.attachmentIDs.isEmpty,
                searchableFields: [FinanceSearch.searchableText(
                    for: transaction,
                    index: index,
                    includeAmounts: includeAmountsInSearch
                )]
            )
            guard LedgerPresentation.shared.matchesTransactionFilter(
                transaction: candidate,
                criteria: sharedCriteria
            ) else { return false }

            if let accountID, let reportingCurrency {
                let accountOutflows = transaction.outflows.filter { $0.accountID == accountID }
                let accountInflows = transaction.inflows.filter { $0.accountID == accountID }
                let accountNet = index.movementTotal(
                    accountOutflows,
                    currency: reportingCurrency,
                    exchangeRate: transaction.exchangeRate
                ) - index.movementTotal(
                    accountInflows,
                    currency: reportingCurrency,
                    exchangeRate: transaction.exchangeRate
                )
                guard accountNet > 0 else { return false }
            }

            if let reportingCurrency, transaction.kind == .expense {
                guard index.netExpenseAmount(transaction, currency: reportingCurrency) > 0 else { return false }
            }

            return true
        }

        var expenseTotals: [LedgerCurrency: Int64] = [:]
        for transaction in filteredTransactions where transaction.kind == .expense {
            for currency in reportingCurrency.map({ [$0] }) ?? LedgerCurrency.allCases {
                let amounts = index.expenseAmountsByCategory(transaction, currency: currency)
                expenseTotals[currency, default: 0] += max(amounts.filter {
                    guard let categoryID else { return true }
                    return includesCategoryDescendants
                        ? index.categoryMatches($0.key, selectedCategoryID: categoryID)
                        : $0.key == categoryID
                }.values.reduce(0, +), 0)
            }
        }

        var incomeTotals: [LedgerCurrency: Int64] = [:]
        for transaction in filteredTransactions where transaction.kind == .income {
            for currency in LedgerCurrency.allCases {
                incomeTotals[currency, default: 0] += index.movementTotal(
                    transaction.inflows,
                    currency: currency,
                    exchangeRate: transaction.exchangeRate
                )
            }
        }

        return TransactionListSnapshot(
            filteredTransactions: filteredTransactions,
            pageTransactions: [],
            groupedTransactions: [],
            pageCount: 1,
            displayedPage: 0,
            expenseTotals: expenseTotals,
            incomeTotals: incomeTotals
        ).showingPage(page, pageSize: pageSize, calendar: calendar)
    }

    func hiddenSelection(in selectedIDs: Set<UUID>) -> Set<UUID> {
        selectedIDs.subtracting(pageTransactions.lazy.map(\.id))
    }

    func showingPage(
        _ page: Int,
        pageSize: Int,
        calendar: Calendar = .current
    ) -> TransactionListSnapshot {
        let pageCount = max(1, (filteredTransactions.count + pageSize - 1) / pageSize)
        let displayedPage = min(page, pageCount - 1)
        let pageStart = displayedPage * pageSize
        let pageTransactions = Array(filteredTransactions.dropFirst(pageStart).prefix(pageSize))
        let grouped = Dictionary(grouping: pageTransactions) {
            calendar.startOfDay(for: $0.date)
        }
        let groupedTransactions = grouped.keys.sorted(by: >).map { date in
            TransactionDay(date: date, transactions: grouped[date] ?? [])
        }

        return TransactionListSnapshot(
            filteredTransactions: filteredTransactions,
            pageTransactions: pageTransactions,
            groupedTransactions: groupedTransactions,
            pageCount: pageCount,
            displayedPage: displayedPage,
            expenseTotals: expenseTotals,
            incomeTotals: incomeTotals
        )
    }
}
