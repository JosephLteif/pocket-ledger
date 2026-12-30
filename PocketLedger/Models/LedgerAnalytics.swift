import Foundation
import LedgerShared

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
    private let sharedCategories: [String: CategoryNode]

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
        }
        self.categoryAncestorsByID = categoryAncestorsByID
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

        self.sortedTransactions = data.transactions.sorted { lhs, rhs in
            if lhs.date != rhs.date {
                return lhs.date > rhs.date
            }
            return lhs.id.uuidString < rhs.id.uuidString
        }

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
        return LedgerCategories.shared.isIncludedInTotals(
            categoryId: categoryID?.uuidString,
            byId: sharedCategories,
            balanceAdjustmentOverride: balanceAdjustmentOverride.map { KotlinBoolean(bool: $0) }
        )
    }

    func categoryMatches(_ categoryID: UUID?, selectedCategoryID: UUID?) -> Bool {
        guard let selectedCategoryID else { return true }
        guard let categoryID else { return false }
        return LedgerCategories.shared.matches(
            categoryId: categoryID.uuidString,
            selectedCategoryId: selectedCategoryID.uuidString,
            byId: sharedCategories
        )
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
        let accounts = activeAccounts.filter { $0.currency == currency && $0.type != .loan && $0.includeInTotals }
        let total = accounts.reduce(Int64.zero) { $0 + valuation(for: $1).minorUnits }
        return Money(currency: currency, minorUnits: total)
    }

    func loanBalance(for currency: LedgerCurrency) -> Money {
        let accounts = valuationData.accounts.map { account in
            AnalyticsAccount(
                id: account.id.uuidString,
                currency: account.currency.rawValue,
                isLoan: account.type == .loan,
                includeInTotals: account.includeInTotals,
                isArchived: account.isArchived,
                openingBalanceMinorUnits: account.openingBalance.minorUnits
            )
        }
        let balances = Dictionary(uniqueKeysWithValues: balancesByAccountID.map {
            ($0.key.uuidString, KotlinLong(longLong: $0.value))
        })
        let total = LedgerAnalyticsEngine.shared.loanAccountBalance(
            accounts: accounts,
            balancesByAccountId: balances,
            currency: currency.rawValue
        )
        return Money(currency: currency, minorUnits: total)
    }

    func lentLoanBalance(for currency: LedgerCurrency) -> Money {
        if let shared = sharedLoanBalance(for: currency, direction: .lent) {
            return Money(currency: currency, minorUnits: shared)
        }
        let total = loans
            .filter { $0.currency == currency && $0.direction == .lent }
            .reduce(Int64.zero) { $0 + $1.outstandingAmount.minorUnits }
        return Money(currency: currency, minorUnits: total)
    }

    func borrowedLoanBalance(for currency: LedgerCurrency) -> Money {
        if let shared = sharedLoanBalance(for: currency, direction: .borrowed) {
            return Money(currency: currency, minorUnits: shared)
        }
        let total = loans
            .filter { $0.currency == currency && $0.direction == .borrowed }
            .reduce(Int64.zero) { $0 + $1.outstandingAmount.minorUnits }
        return Money(currency: currency, minorUnits: total)
    }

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

    func movementTotal(
        _ movements: [MoneyMovement],
        currency: LedgerCurrency,
        exchangeRate: ExchangeRate?
    ) -> Int64 {
        let sharedMovements = movements.map {
            Self.sharedAnalyticsMovement($0, accountsByID: accountsByID)
        }
        return LedgerAnalyticsEngine.shared.movementTotal(
            movements: sharedMovements,
            targetCurrency: currency.rawValue,
            exchangeRate: Self.sharedAnalyticsRate(exchangeRate)
        )
    }

    func netExpenseAmount(_ transaction: LedgerTransaction, currency: LedgerCurrency) -> Int64 {
        return LedgerAnalyticsEngine.shared.netExpenseAmount(
            transaction: Self.sharedAnalyticsTransaction(transaction, accountsByID: accountsByID),
            targetCurrency: currency.rawValue,
            categoriesById: sharedCategories,
            balanceAdjustmentOverride: balanceAdjustmentOverride.map { KotlinBoolean(bool: $0) }
        )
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
        let transactions = sortedTransactions.map {
            Self.sharedAnalyticsTransaction($0, accountsByID: accountsByID)
        }
        let total = LedgerAnalyticsEngine.shared.categorySpentForRange(
            transactions: transactions,
            budgetCategoryId: categoryID.uuidString,
            currency: currency.rawValue,
            categoriesById: sharedCategories,
            balanceAdjustmentOverride: balanceAdjustmentOverride.map { KotlinBoolean(bool: $0) },
            startEpochMillis: interval.start.timeIntervalSince1970 * 1_000,
            endEpochMillis: interval.end.timeIntervalSince1970 * 1_000
        )
        return Money(currency: currency, minorUnits: total)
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


    private static func expenseAmountsByCategory(
        _ transaction: LedgerTransaction,
        currency: LedgerCurrency,
        accountsByID: [UUID: Account],
        categoriesByID: [UUID: LedgerCategory],
        categoryAncestorsByID: [UUID: [UUID]],
        balanceAdjustmentOverride: Bool? = nil
    ) -> [UUID?: Int64] {
        let values = LedgerAnalyticsEngine.shared.expenseAmountsByCategory(
            transaction: Self.sharedAnalyticsTransaction(transaction, accountsByID: accountsByID),
            targetCurrency: currency.rawValue,
            categoriesById: Self.sharedCategoryNodes(categoriesByID),
            balanceAdjustmentOverride: balanceAdjustmentOverride.map { KotlinBoolean(bool: $0) }
        )
        var amounts: [UUID?: Int64] = [:]
        for value in values {
            amounts[value.categoryId.flatMap { UUID(uuidString: $0) }] = value.minorUnits
        }
        return amounts
    }

    private static func sharedAnalyticsRate(_ rate: ExchangeRate?) -> ExchangeRateSpec? {
        guard let rate else { return nil }
        return ExchangeRateSpec(
            baseCurrency: rate.baseCurrency.rawValue,
            quoteCurrency: rate.quoteCurrency.rawValue,
            quoteUnitsPerBaseUnit: NSDecimalNumber(decimal: rate.quoteUnitsPerBaseUnit).stringValue
        )
    }

    private static func sharedAnalyticsMovement(
        _ movement: MoneyMovement,
        accountsByID: [UUID: Account],
        categoryID: UUID? = nil
    ) -> AnalyticsMovement {
        AnalyticsMovement(
            accountId: movement.accountID.uuidString,
            currency: movement.money.currency.rawValue,
            minorUnits: movement.money.minorUnits,
            includeInTotals: accountsByID[movement.accountID]?.includeInTotals == true,
            categoryId: (categoryID ?? movement.categoryID)?.uuidString
        )
    }

    private static func sharedAnalyticsTransaction(
        _ transaction: LedgerTransaction,
        accountsByID: [UUID: Account]
    ) -> AnalyticsTransaction {
        AnalyticsTransaction(
            isExpense: transaction.kind == .expense,
            dateEpochMillis: transaction.date.timeIntervalSince1970 * 1_000,
            categoryId: transaction.categoryID?.uuidString,
            outflows: transaction.expenseOutflows.map {
                Self.sharedAnalyticsMovement($0, accountsByID: accountsByID, categoryID: transaction.categoryID(for: $0))
            },
            inflows: transaction.inflows.map { Self.sharedAnalyticsMovement($0, accountsByID: accountsByID) },
            exchangeRate: Self.sharedAnalyticsRate(transaction.exchangeRate),
            refundCategoryId: (transaction.categoryID
                ?? transaction.outflows.first.flatMap { transaction.categoryID(for: $0) })?.uuidString
        )
    }

    private static func sharedCategoryNodes(
        _ categoriesByID: [UUID: LedgerCategory]
    ) -> [String: CategoryNode] {
        Dictionary(uniqueKeysWithValues: categoriesByID.values.map { category in
            (category.id.uuidString, CategoryNode(
                id: category.id.uuidString,
                name: category.name,
                parentId: category.parentID?.uuidString,
                includeInTotals: category.includeInTotals,
                isArchived: category.isArchived
            ))
        })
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
