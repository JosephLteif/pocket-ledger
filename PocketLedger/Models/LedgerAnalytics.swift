import Foundation
#if canImport(LedgerShared)
import LedgerShared
#endif

struct LedgerIndex {
    struct MonthCategoryCurrencyKey: Hashable {
        let monthStart: Date
        let categoryID: UUID?
        let currency: LedgerCurrency
    }

    let accountsByID: [UUID: Account]
    let loansByID: [UUID: Loan]
    let categoriesByID: [UUID: LedgerCategory]
    let includedAccountIDs: Set<UUID>
    let activeAccounts: [Account]
    let loans: [Loan]
    let activeCategories: [LedgerCategory]
    let rootCategories: [LedgerCategory]
    let categoryPathsByID: [UUID: String]
    let categoryAncestorsByID: [UUID: [UUID]]
    let sortedTransactions: [LedgerTransaction]
    let balancesByAccountID: [UUID: Int64]
    let valuationData: FinanceData
    let expenseTotalsByMonthCategoryCurrency: [MonthCategoryCurrencyKey: Int64]
    #if canImport(LedgerShared)
    private let sharedCategories: [String: CategoryNode]
    #endif

    init(data: FinanceData, calendar: Calendar = .current) {
        valuationData = data
        let accountsByID = Dictionary(uniqueKeysWithValues: data.accounts.map { ($0.id, $0) })
        let loansByID = Dictionary(uniqueKeysWithValues: data.loans.map { ($0.id, $0) })
        let categoriesByID = Dictionary(uniqueKeysWithValues: data.categories.map { ($0.id, $0) })
        let includedAccountIDs = Set(
            data.accounts.filter(\.includeInTotals).map(\.id)
        )

        self.accountsByID = accountsByID
        self.loansByID = loansByID
        self.categoriesByID = categoriesByID
        self.includedAccountIDs = includedAccountIDs
        self.activeAccounts = data.accounts.filter { !$0.isArchived }
        self.loans = data.loans
        self.activeCategories = data.categories.filter { !$0.isArchived }
        self.rootCategories = data.categories.filter { $0.parentID == nil && !$0.isArchived }

        var categoryAncestorsByID: [UUID: [UUID]] = [:]
        var categoryPathsByID: [UUID: String] = [:]
        for category in data.categories {
            var ancestors: [UUID] = []
            var visited: Set<UUID> = []
            var currentID: UUID? = category.id

            while let id = currentID,
                  visited.insert(id).inserted,
                  let current = categoriesByID[id] {
                ancestors.append(id)
                currentID = current.parentID
            }

            categoryAncestorsByID[category.id] = ancestors
            let names = ancestors.reversed().compactMap { categoriesByID[$0]?.name }
            categoryPathsByID[category.id] = names.isEmpty
                ? "Uncategorized"
                : names.joined(separator: " / ")
        }
        self.categoryAncestorsByID = categoryAncestorsByID
        #if canImport(LedgerShared)
        let nodes = Dictionary(uniqueKeysWithValues: data.categories.map { category in
            (category.id.uuidString, CategoryNode(
                id: category.id.uuidString, name: category.name, parentId: category.parentID?.uuidString,
                includeInTotals: category.includeInTotals, isArchived: category.isArchived
            ))
        })
        self.sharedCategories = nodes
        var sharedPaths: [UUID: String] = [:]
        for category in data.categories {
            sharedPaths[category.id] = LedgerCategories.shared.path(
                categoryId: category.id.uuidString,
                byId: nodes
            )
        }
        self.categoryPathsByID = sharedPaths
        #else
        self.categoryPathsByID = categoryPathsByID
        #endif

        self.sortedTransactions = data.transactions.sorted { lhs, rhs in
            if lhs.date != rhs.date {
                return lhs.date > rhs.date
            }
            return lhs.id.uuidString < rhs.id.uuidString
        }

        #if canImport(LedgerShared)
        let openings = Dictionary(uniqueKeysWithValues: data.accounts.map {
            ($0.id.uuidString, KotlinLong(longLong: $0.openingBalance.minorUnits))
        })
        var movements: [BalanceMovement] = []
        for transaction in data.transactions {
            for movement in transaction.outflows {
                guard let account = accountsByID[movement.accountID],
                      let amount = financeConvertedMinorUnits(
                          movement.money,
                          to: account.currency,
                          using: transaction.exchangeRate
                      ) else {
                    continue
                }
                movements.append(BalanceMovement(accountId: movement.accountID.uuidString, minorUnits: amount, isOutflow: true))
            }
            for movement in transaction.inflows {
                guard let account = accountsByID[movement.accountID],
                      let amount = financeConvertedMinorUnits(
                          movement.money,
                          to: account.currency,
                          using: transaction.exchangeRate
                      ) else {
                    continue
                }
                movements.append(BalanceMovement(accountId: movement.accountID.uuidString, minorUnits: amount, isOutflow: false))
            }
        }
        let sharedBalances = LedgerBalances.shared.calculate(openingBalances: openings, movements: movements)
        var balancesByAccountID: [UUID: Int64] = [:]
        for account in data.accounts {
            balancesByAccountID[account.id] = sharedBalances?[account.id.uuidString]?.int64Value ?? account.openingBalance.minorUnits
        }
        self.balancesByAccountID = balancesByAccountID
        #else
        var balancesByAccountID = data.accounts.reduce(into: [UUID: Int64]()) {
            $0[$1.id] = $1.openingBalance.minorUnits
        }
        for transaction in data.transactions {
            for movement in transaction.outflows {
                guard let account = accountsByID[movement.accountID],
                      let amount = financeConvertedMinorUnits(
                          movement.money,
                          to: account.currency,
                          using: transaction.exchangeRate
                      ) else {
                    continue
                }
                balancesByAccountID[movement.accountID, default: 0] -= amount
            }
            for movement in transaction.inflows {
                guard let account = accountsByID[movement.accountID],
                      let amount = financeConvertedMinorUnits(
                          movement.money,
                          to: account.currency,
                          using: transaction.exchangeRate
                      ) else {
                    continue
                }
                balancesByAccountID[movement.accountID, default: 0] += amount
            }
        }
        self.balancesByAccountID = balancesByAccountID
        #endif

        self.expenseTotalsByMonthCategoryCurrency = Self.makeExpenseTotals(
            transactions: data.transactions,
            accountsByID: accountsByID,
            categoriesByID: categoriesByID,
            categoryAncestorsByID: categoryAncestorsByID,
            calendar: calendar
        )
    }

    func account(with id: UUID) -> Account? {
        accountsByID[id]
    }

    func loan(with id: UUID) -> Loan? {
        loansByID[id]
    }

    func includesInTotals(accountID: UUID) -> Bool {
        accountsByID[accountID] == nil || includedAccountIDs.contains(accountID)
    }

    func transactionHasIncludedAccount(_ transaction: LedgerTransaction) -> Bool {
        let movements: [MoneyMovement]
        switch transaction.kind {
        case .expense:
            movements = transaction.outflows
        case .income:
            movements = transaction.inflows
        case .transfer:
            movements = transaction.outflows + transaction.inflows
        }
        return movements.contains { includesInTotals(accountID: $0.accountID) }
    }

    private var balanceAdjustmentOverride: Bool?

    func forMetrics(includeBalanceAdjustments: Bool) -> LedgerIndex {
        var index = self
        index.balanceAdjustmentOverride = includeBalanceAdjustments
        return index
    }

    func categoryIncludedInTotals(_ categoryID: UUID?) -> Bool {
        #if canImport(LedgerShared)
        return LedgerCategories.shared.isIncludedInTotals(
            categoryId: categoryID?.uuidString,
            byId: sharedCategories,
            balanceAdjustmentOverride: balanceAdjustmentOverride.map { KotlinBoolean(bool: $0) }
        )
        #else
        return Self.categoryIsIncluded(
            categoryID,
            categoriesByID: categoriesByID,
            categoryAncestorsByID: categoryAncestorsByID,
            balanceAdjustmentOverride: balanceAdjustmentOverride
        )
        #endif
    }

    func categoryMatches(_ categoryID: UUID?, selectedCategoryID: UUID?) -> Bool {
        guard let selectedCategoryID else { return true }
        guard let categoryID else { return false }
        #if canImport(LedgerShared)
        return LedgerCategories.shared.matches(
            categoryId: categoryID.uuidString,
            selectedCategoryId: selectedCategoryID.uuidString,
            byId: sharedCategories
        )
        #else
        return categoryAncestorsByID[categoryID]?.contains(selectedCategoryID) ?? (categoryID == selectedCategoryID)
        #endif
    }

    func categoryIDs(for transaction: LedgerTransaction) -> [UUID?] {
        transaction.kind == .expense
            ? transaction.outflows.map { transaction.categoryID(for: $0) }
            : [transaction.categoryID]
    }

    func transactionMatchesCategory(
        _ transaction: LedgerTransaction,
        selectedCategoryID: UUID?,
        includesDescendants: Bool = true
    ) -> Bool {
        guard let selectedCategoryID else { return true }
        return categoryIDs(for: transaction).contains { categoryID in
            guard let categoryID else { return false }
            return includesDescendants
                ? categoryMatches(categoryID, selectedCategoryID: selectedCategoryID)
                : categoryID == selectedCategoryID
        }
    }

    func transactionCategoryIncludedInTotals(
        _ transaction: LedgerTransaction,
        selectedCategoryID: UUID? = nil
    ) -> Bool {
        guard transaction.kind == .expense else {
            return categoryIncludedInTotals(transaction.categoryID)
        }
        return transaction.outflows.contains {
            includesInTotals(accountID: $0.accountID)
                && categoryIncludedInTotals(transaction.categoryID(for: $0))
                && categoryMatches(transaction.categoryID(for: $0), selectedCategoryID: selectedCategoryID)
        }
    }

    func categoryPath(for categoryID: UUID?) -> String {
        guard let categoryID else { return "Uncategorized" }
        return categoryPathsByID[categoryID] ?? "Uncategorized"
    }

    func categoryName(for categoryID: UUID?) -> String {
        guard let categoryID else { return "Uncategorized" }
        return categoriesByID[categoryID]?.name ?? "Uncategorized"
    }

    func topLevelCategoryID(for categoryID: UUID?) -> UUID? {
        guard let categoryID else { return nil }
        return categoryAncestorsByID[categoryID]?.last
    }

    func directDescendantCategoryID(
        for categoryID: UUID?,
        under ancestorID: UUID
    ) -> UUID? {
        guard let categoryID,
              let ancestors = categoryAncestorsByID[categoryID],
              let ancestorIndex = ancestors.firstIndex(of: ancestorID),
              ancestorIndex > 0 else {
            return nil
        }
        return ancestors[ancestorIndex - 1]
    }

    func categorySystemImage(for categoryID: UUID?) -> String {
        guard let categoryID else { return "tag.fill" }
        return categoriesByID[categoryID]?.systemImage ?? "tag.fill"
    }

    func balance(for account: Account) -> Money {
        Money(
            currency: account.currency,
            minorUnits: balancesByAccountID[account.id] ?? account.openingBalance.minorUnits
        )
    }

    func valuation(for account: Account) -> Money {
        FinanceAssetTracking.valuation(account: account, recordedBalance: balance(for: account), data: valuationData)
    }

    func availableBalance(for currency: LedgerCurrency) -> Money {
        #if canImport(LedgerShared)
        let sharedAccounts = valuationData.accounts.map { account in
            AvailableBalanceAccount(
                currency: account.currency.rawValue,
                balanceMinorUnits: valuation(for: account).minorUnits,
                isLoan: account.type == .loan,
                includeInTotals: account.includeInTotals,
                isArchived: account.isArchived
            )
        }
        if let shared = LedgerTotals.shared.availableBalance(
            accounts: sharedAccounts,
            currency: currency.rawValue
        ) {
            return Money(currency: currency, minorUnits: shared.int64Value)
        }
        #endif
        let accounts = activeAccounts.filter { $0.currency == currency && $0.type != .loan && $0.includeInTotals }
        let total = accounts.reduce(Int64.zero) { $0 + valuation(for: $1).minorUnits }
        return Money(currency: currency, minorUnits: total)
    }

    func loanBalance(for currency: LedgerCurrency) -> Money {
        let total = activeAccounts
            .filter { $0.currency == currency && $0.type == .loan && $0.includeInTotals }
            .reduce(Int64.zero) { $0 + (balancesByAccountID[$1.id] ?? $1.openingBalance.minorUnits) }
        return Money(currency: currency, minorUnits: total)
    }

    func lentLoanBalance(for currency: LedgerCurrency) -> Money {
        #if canImport(LedgerShared)
        if let shared = sharedLoanBalance(for: currency, direction: .lent) {
            return Money(currency: currency, minorUnits: shared)
        }
        #endif
        let total = loans
            .filter { $0.currency == currency && $0.direction == .lent }
            .reduce(Int64.zero) { $0 + $1.outstandingAmount.minorUnits }
        return Money(currency: currency, minorUnits: total)
    }

    func borrowedLoanBalance(for currency: LedgerCurrency) -> Money {
        #if canImport(LedgerShared)
        if let shared = sharedLoanBalance(for: currency, direction: .borrowed) {
            return Money(currency: currency, minorUnits: shared)
        }
        #endif
        let total = loans
            .filter { $0.currency == currency && $0.direction == .borrowed }
            .reduce(Int64.zero) { $0 + $1.outstandingAmount.minorUnits }
        return Money(currency: currency, minorUnits: total)
    }

    #if canImport(LedgerShared)
    private func sharedLoanBalance(for currency: LedgerCurrency, direction: LoanDirection) -> Int64? {
        let matching = loans.filter { $0.currency == currency && $0.direction == direction }
        guard matching.allSatisfy({
            let principal = $0.startingAmount.minorUnits
            let outstanding = $0.outstandingAmount.minorUnits
            return principal >= 0 && outstanding >= 0 && outstanding <= principal
        }) else { return nil }
        let sharedLoans = loans.map { loan -> LoanRecord in
            let principal = loan.startingAmount.minorUnits
            let outstanding = loan.outstandingAmount.minorUnits
            let settled = loan.resolvedAt != nil
                ? principal
                : (principal >= 0 && outstanding >= 0 && outstanding <= principal ? principal - outstanding : 0)
            let sharedDir: LedgerShared.LoanDirection = loan.direction == .lent ? .lent : .borrowed
            return LoanRecord(
                id: loan.id.uuidString,
                currency: loan.currency.rawValue,
                direction: sharedDir,
                principalMinorUnits: principal,
                settledMinorUnits: settled
            )
        }
        let targetDir: LedgerShared.LoanDirection = direction == .lent ? .lent : .borrowed
        let sharedTotals = LedgerLoans.shared.totalsByCurrency(loans: sharedLoans, direction: targetDir)
        return matching.isEmpty ? 0 : (sharedTotals[currency.rawValue] as? KotlinLong)?.int64Value
    }
    #endif

    func movementTotal(
        _ movements: [MoneyMovement],
        currency: LedgerCurrency,
        exchangeRate: ExchangeRate?
    ) -> Int64 {
        movements.reduce(Int64.zero) { total, movement in
            guard accountsByID[movement.accountID]?.includeInTotals == true,
                  let converted = financeConvertedMinorUnits(
                      movement.money,
                      to: currency,
                      using: exchangeRate
                  ) else {
                return total
            }
            return total + converted
        }
    }

    func netExpenseAmount(_ transaction: LedgerTransaction, currency: LedgerCurrency) -> Int64 {
        guard transaction.kind == .expense else { return 0 }
        return max(expenseAmountsByCategory(transaction, currency: currency).values.reduce(0, +), 0)
    }

    func expenseAmountsByCategory(
        _ transaction: LedgerTransaction,
        currency: LedgerCurrency
    ) -> [UUID?: Int64] {
        Self.expenseAmountsByCategory(
            transaction,
            currency: currency,
            accountsByID: accountsByID,
            categoriesByID: categoriesByID,
            categoryAncestorsByID: categoryAncestorsByID,
            balanceAdjustmentOverride: balanceAdjustmentOverride
        )
    }

    func monthlyExpenseTotals(
        for date: Date,
        calendar: Calendar = .current
    ) -> [LedgerCurrency: Int64] {
        guard let interval = calendar.dateInterval(of: .month, for: date) else { return [:] }
        return LedgerCurrency.allCases.reduce(into: [LedgerCurrency: Int64]()) { result, currency in
            let total = dataForMonth(
                interval.start,
                categoryID: nil,
                currency: currency,
                calendar: calendar
            )
            result[currency] = total
        }
    }

    func budgetSpent(
        _ budget: LedgerBudget,
        interval: DateInterval,
        calendar: Calendar = .current
    ) -> Money {
        categorySpent(budget.categoryID, currency: budget.currency, interval: interval, calendar: calendar)
    }

    func categorySpent(
        _ categoryID: UUID,
        currency: LedgerCurrency,
        interval: DateInterval,
        calendar: Calendar = .current
    ) -> Money {
        let budgetCategoryIDs = Set(categoriesByID.keys.filter {
            categoryMatches($0, selectedCategoryID: categoryID)
        })

        guard let month = calendar.dateInterval(of: .month, for: interval.start),
              month.start == interval.start,
              month.end == interval.end else {
            let total = sortedTransactions
                .filter {
                    $0.kind == .expense
                        && interval.contains($0.date)
                }
                .reduce(Int64.zero) { total, transaction in
                    let amounts = expenseAmountsByCategory(transaction, currency: currency)
                    let categoryTotal = amounts.reduce(Int64.zero) { subtotal, amount in
                        guard let categoryID = amount.key,
                              budgetCategoryIDs.contains(categoryID) else {
                            return subtotal
                        }
                        return subtotal + amount.value
                    }
                    return total + categoryTotal
                }
            return Money(currency: currency, minorUnits: total)
        }

        #if canImport(LedgerShared)
        let expenses = expenseTotalsByMonthCategoryCurrency.compactMap { key, amount -> BudgetExpense? in
            guard key.monthStart == month.start, key.currency == currency else { return nil }
            return BudgetExpense(
                categoryId: key.categoryID?.uuidString, currency: key.currency.rawValue,
                minorUnits: amount, includeAccountInTotals: true
            )
        }
        if let shared = LedgerBudgets.shared.spentForCategory(
            budgetCategoryId: categoryID.uuidString,
            currency: currency.rawValue,
            expenses: expenses,
            categoriesById: sharedCategories
        ) {
            return Money(currency: currency, minorUnits: shared.int64Value)
        }
        #endif
        let total = budgetCategoryIDs.reduce(Int64.zero) { total, categoryID in
            total + dataForMonth(
                month.start,
                categoryID: categoryID,
                currency: currency,
                calendar: calendar
            )
        }
        return Money(
            currency: currency,
            minorUnits: total
        )
    }

    func dataForMonth(
        _ monthStart: Date,
        categoryID: UUID?,
        currency: LedgerCurrency,
        calendar: Calendar = .current
    ) -> Int64 {
        let key = MonthCategoryCurrencyKey(
            monthStart: calendar.dateInterval(of: .month, for: monthStart)?.start ?? monthStart,
            categoryID: categoryID,
            currency: currency
        )
        if categoryID != nil {
            return expenseTotalsByMonthCategoryCurrency[key] ?? 0
        }

        return expenseTotalsByMonthCategoryCurrency
            .filter { $0.key.monthStart == key.monthStart && $0.key.currency == currency }
            .reduce(Int64.zero) { $0 + $1.value }
    }

    private static func makeExpenseTotals(
        transactions: [LedgerTransaction],
        accountsByID: [UUID: Account],
        categoriesByID: [UUID: LedgerCategory],
        categoryAncestorsByID: [UUID: [UUID]],
        calendar: Calendar
    ) -> [MonthCategoryCurrencyKey: Int64] {
        var totals: [MonthCategoryCurrencyKey: Int64] = [:]
        for transaction in transactions where transaction.kind == .expense {
            guard let monthStart = calendar.dateInterval(of: .month, for: transaction.date)?.start else {
                continue
            }

            for currency in LedgerCurrency.allCases {
                let amounts = expenseAmountsByCategory(
                    transaction,
                    currency: currency,
                    accountsByID: accountsByID,
                    categoriesByID: categoriesByID,
                    categoryAncestorsByID: categoryAncestorsByID
                )
                for (categoryID, amount) in amounts where amount != 0 {
                    let key = MonthCategoryCurrencyKey(
                        monthStart: monthStart,
                        categoryID: categoryID,
                        currency: currency
                    )
                    totals[key, default: 0] += amount
                }
            }
        }
        return totals
    }

    private static func categoryIsIncluded(
        _ categoryID: UUID?,
        categoriesByID: [UUID: LedgerCategory],
        categoryAncestorsByID: [UUID: [UUID]],
        balanceAdjustmentOverride: Bool?
    ) -> Bool {
        guard let categoryID else { return true }
        for id in categoryAncestorsByID[categoryID] ?? [categoryID] {
            guard let category = categoriesByID[id] else { break }
            let name = category.name.trimmingCharacters(in: .whitespacesAndNewlines)
            let isLegacyAdjustment = category.parentID == nil
                && name.caseInsensitiveCompare("Modified Bal.") == .orderedSame
            if let balanceAdjustmentOverride, id == LedgerCategory.balanceAdjustmentID || isLegacyAdjustment {
                if !balanceAdjustmentOverride { return false }
                continue
            }
            if isLegacyAdjustment || !category.includeInTotals { return false }
        }
        return true
    }

    private static func expenseAmountsByCategory(
        _ transaction: LedgerTransaction,
        currency: LedgerCurrency,
        accountsByID: [UUID: Account],
        categoriesByID: [UUID: LedgerCategory],
        categoryAncestorsByID: [UUID: [UUID]],
        balanceAdjustmentOverride: Bool? = nil
    ) -> [UUID?: Int64] {
        var amounts: [UUID?: Int64] = [:]
        let refundCategoryID = transaction.categoryID
            ?? transaction.outflows.first.flatMap { transaction.categoryID(for: $0) }

        for movement in transaction.expenseOutflows {
            let categoryID = transaction.categoryID(for: movement)
            guard categoryIsIncluded(
                    categoryID,
                    categoriesByID: categoriesByID,
                    categoryAncestorsByID: categoryAncestorsByID,
                    balanceAdjustmentOverride: balanceAdjustmentOverride
                  ),
                  accountsByID[movement.accountID]?.includeInTotals == true,
                  let converted = financeConvertedMinorUnits(
                      movement.money,
                      to: currency,
                      using: transaction.exchangeRate
                  ) else {
                continue
            }
            amounts[categoryID, default: 0] += converted
        }

        for movement in transaction.inflows {
            let categoryID = movement.categoryID ?? refundCategoryID
            guard categoryIsIncluded(
                    categoryID,
                    categoriesByID: categoriesByID,
                    categoryAncestorsByID: categoryAncestorsByID,
                    balanceAdjustmentOverride: balanceAdjustmentOverride
                  ),
                  accountsByID[movement.accountID]?.includeInTotals == true,
                  let converted = financeConvertedMinorUnits(
                      movement.money,
                      to: currency,
                      using: transaction.exchangeRate
                  ) else {
                continue
            }
            amounts[categoryID, default: 0] -= converted
        }

        return amounts
    }
}

extension FinanceData {
    func firstBudgetMonth(using index: LedgerIndex, calendar: Calendar, now: Date) -> Date {
        let earliest = (budgets.map { $0.startedAt ?? index.sortedTransactions.last?.date ?? now }
            + budgetHistory.compactMap { calendar.date(from: $0.month) }).min() ?? now
        return calendar.dateInterval(of: .month, for: earliest)?.start ?? earliest
    }

    func budgetMonths(for interval: DateInterval, using index: LedgerIndex, calendar: Calendar) -> [LedgerBudgetMonth] {
        let month = calendar.dateComponents([.era, .year, .month], from: interval.start)
        let saved = budgetHistory.filter { $0.month == month }
        let savedIDs = Set(saved.map(\.budgetID))
        let live = budgets.compactMap { budget -> LedgerBudgetMonth? in
            let start = budget.startedAt ?? index.sortedTransactions.last?.date ?? interval.end
            guard start < interval.end, !savedIDs.contains(budget.id) else { return nil }
            return budgetMonth(budget, in: interval, using: index, calendar: calendar)
        }
        return (saved + live).sorted { $0.categoryPath.localizedStandardCompare($1.categoryPath) == .orderedAscending }
    }

    mutating func archiveBudgetMonths(
        for budget: LedgerBudget,
        before date: Date,
        using index: LedgerIndex,
        calendar: Calendar = .current
    ) {
        let start = budget.startedAt ?? index.sortedTransactions.last?.date ?? date
        guard var interval = calendar.dateInterval(of: .month, for: start),
              let currentMonth = calendar.dateInterval(of: .month, for: date) else { return }
        let savedIDs = Set(budgetHistory.lazy.filter { $0.budgetID == budget.id }.map(\.id))
        while interval.end <= currentMonth.start {
            let month = calendar.dateComponents([.era, .year, .month], from: interval.start)
            if !savedIDs.contains(LedgerBudgetMonth.ID(budgetID: budget.id, month: month)) {
                budgetHistory.append(budgetMonth(budget, in: interval, using: index, calendar: calendar))
            }
            guard let next = calendar.dateInterval(of: .month, for: interval.end),
                  next.start > interval.start else { break }
            interval = next
        }
    }

    private func budgetMonth(
        _ budget: LedgerBudget,
        in interval: DateInterval,
        using index: LedgerIndex,
        calendar: Calendar
    ) -> LedgerBudgetMonth {
        LedgerBudgetMonth(
            budgetID: budget.id,
            month: calendar.dateComponents([.era, .year, .month], from: interval.start),
            categoryPath: index.categoryPath(for: budget.categoryID),
            spent: index.budgetSpent(budget, interval: interval, calendar: calendar),
            allowance: financeBudgetAllowance(budget, in: self, interval: interval, using: index, calendar: calendar),
            monthlyLimit: budget.limit(for: interval.start, calendar: calendar)
        )
    }
}

func financeBudgetSpent(
    _ budget: LedgerBudget,
    in _: FinanceData,
    interval: DateInterval? = nil,
    using index: LedgerIndex
) -> Money {
    let period = interval ?? (
        Calendar.current.dateInterval(of: .month, for: .now)
            ?? DateInterval(start: .distantPast, duration: .zero)
    )
    return index.budgetSpent(budget, interval: period)
}

func financeBudgetAllowance(
    _ budget: LedgerBudget,
    in _: FinanceData,
    interval: DateInterval? = nil,
    using index: LedgerIndex,
    calendar: Calendar = .current
) -> Money {
    let currentMonth = interval ?? (
        calendar.dateInterval(of: .month, for: .now)
            ?? DateInterval(start: .distantPast, duration: .zero)
    )
    return budget.allowance(for: currentMonth, calendar: calendar) { period in
        index.budgetSpent(budget, interval: period, calendar: calendar)
    }
}
