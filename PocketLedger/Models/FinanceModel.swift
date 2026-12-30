import Foundation
#if DEBUG && os(iOS)
import LedgerShared
#endif

enum LedgerCurrency: String, Codable, CaseIterable, Identifiable, Hashable, Sendable {
    case usd = "USD"
    case lbp = "LBP"
    case eur = "EUR"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .usd:
            return "US Dollar"
        case .lbp:
            return "Lebanese Pound"
        case .eur:
            return "Euro"
        }
    }

    var fractionDigits: Int {
        switch self {
        case .usd:
            return 2
        case .lbp:
            return 0
        case .eur:
            return 2
        }
    }

    var minorUnitScale: Int64 {
        switch self {
        case .usd:
            return 100
        case .lbp:
            return 1
        case .eur:
            return 100
        }
    }

    func formatted(minorUnits: Int64, locale: Locale = .current) -> String {
        let amount = Decimal(minorUnits) / Decimal(minorUnitScale)
        let formatter = NumberFormatter()
        formatter.locale = locale
        formatter.numberStyle = .currency
        formatter.currencyCode = rawValue
        formatter.minimumFractionDigits = fractionDigits
        formatter.maximumFractionDigits = fractionDigits
        return formatter.string(from: NSDecimalNumber(decimal: amount))
            ?? stableFormatted(minorUnits: minorUnits)
    }

    func stableFormatted(minorUnits: Int64) -> String {
        let isNegative = minorUnits < 0
        let amount = Decimal(minorUnits) / Decimal(minorUnitScale)
        let formatter = NumberFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.numberStyle = .decimal
        formatter.minimumFractionDigits = fractionDigits
        formatter.maximumFractionDigits = fractionDigits
        let number = formatter.string(from: NSDecimalNumber(decimal: amount)) ?? String(describing: amount)
        let unsignedNumber = number.hasPrefix("-") ? String(number.dropFirst()) : number
        let sign = isNegative ? "-" : ""

        switch self {
        case .usd:
            return "\(sign)$\(unsignedNumber)"
        case .lbp:
            return "\(sign)LBP \(unsignedNumber)"
        case .eur:
            return "\(sign)€\(unsignedNumber)"
        }
    }

    /// Group digits while preserving incomplete decimals and trailing zeros during editing.
    func formattedEditingInput(_ rawValue: String, locale: Locale = .current) -> String {
        let separator = locale.decimalSeparator ?? "."
        let grouping = locale.groupingSeparator ?? ","
        let ungrouped = rawValue.replacingOccurrences(of: grouping, with: "")
        let parts = ungrouped.components(separatedBy: separator)
        guard parts.count <= 2 else { return rawValue }
        let negative = parts[0].hasPrefix("-")
        let integer = negative ? String(parts[0].dropFirst()) : parts[0]
        guard integer.allSatisfy(\.isNumber),
              parts.dropFirst().allSatisfy({ $0.allSatisfy(\.isNumber) }) else { return rawValue }
        guard !integer.isEmpty else { return rawValue }
        let formatter = NumberFormatter()
        formatter.locale = locale
        formatter.numberStyle = .decimal
        formatter.maximumFractionDigits = 0
        formatter.usesGroupingSeparator = true
        let number = NSDecimalNumber(string: integer, locale: Locale(identifier: "en_US_POSIX"))
        guard number != .notANumber, let grouped = formatter.string(from: number) else { return rawValue }
        let fraction = parts.count == 2 ? separator + parts[1] : ""
        return (negative ? "-" : "") + grouped + fraction
    }

    func formattedInput(_ rawValue: String, locale: Locale = .current) -> String {
        let trimmed = rawValue.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let money = Money.parse(trimmed, currency: self, locale: locale) else {
            return rawValue
        }

        return formattedInput(minorUnits: money.minorUnits, locale: locale)
    }

    func formattedInput(minorUnits: Int64, locale: Locale = .current) -> String {
        let amount = Decimal(minorUnits) / Decimal(minorUnitScale)
        let formatter = NumberFormatter()
        formatter.locale = locale
        formatter.numberStyle = .decimal
        formatter.usesGroupingSeparator = true
        formatter.minimumFractionDigits = fractionDigits
        formatter.maximumFractionDigits = fractionDigits
        return formatter.string(from: NSDecimalNumber(decimal: amount)) ?? String(describing: amount)
    }
}

struct Money: Codable, Equatable, Sendable {
    let currency: LedgerCurrency
    let minorUnits: Int64

    var formatted: String {
        formatted(locale: .current)
    }

    func formatted(locale: Locale) -> String {
        currency.formatted(minorUnits: minorUnits, locale: locale)
    }

    var stableFormatted: String {
        currency.stableFormatted(minorUnits: minorUnits)
    }

    func recast(to currency: LedgerCurrency) -> Money {
        guard self.currency != currency else { return self }

        let amount = Decimal(minorUnits) / Decimal(self.currency.minorUnitScale)
        let scaled = amount * Decimal(currency.minorUnitScale)
        var rounded = Decimal()
        var value = scaled
        NSDecimalRound(&rounded, &value, 0, .plain)
        #if DEBUG && os(iOS)
        let shared = LedgerMoney.shared.recast(
            minorUnits: minorUnits, fromCurrency: self.currency.rawValue, toCurrency: currency.rawValue
        )
        if rounded >= Decimal(Int64.min), rounded <= Decimal(Int64.max) {
            assert(shared?.int64Value == NSDecimalNumber(decimal: rounded).int64Value, "Currency precision mismatch")
        } else {
            assert(shared == nil, "Shared recast accepted an out-of-range amount")
        }
        #endif
        return Money(
            currency: currency,
            minorUnits: NSDecimalNumber(decimal: rounded).int64Value
        )
    }

    func compactFormatted(locale: Locale = .current) -> String {
        let rawAmount = abs(NSDecimalNumber(decimal: Decimal(minorUnits) / Decimal(currency.minorUnitScale)).doubleValue)
        let (scaledAmount, suffix): (Double, String) = {
            switch rawAmount {
            case 1_000_000_000...:
                return (rawAmount / 1_000_000_000, "B")
            case 1_000_000...:
                return (rawAmount / 1_000_000, "M")
            case 1_000...:
                return (rawAmount / 1_000, "K")
            default:
                return (rawAmount, "")
            }
        }()

        let formatter = NumberFormatter()
        formatter.locale = locale
        formatter.numberStyle = .decimal
        formatter.minimumFractionDigits = 0
        formatter.maximumFractionDigits = suffix.isEmpty ? currency.fractionDigits : 1
        let number = formatter.string(from: NSNumber(value: scaledAmount)) ?? String(scaledAmount)
        let sign = minorUnits < 0 ? "-" : ""
        let prefix: String
        switch currency {
        case .usd:
            prefix = "$"
        case .lbp:
            prefix = "LBP "
        case .eur:
            prefix = "€"
        }
        return "\(sign)\(prefix)\(number)\(suffix)"
    }

    static func parse(_ rawValue: String, currency: LedgerCurrency, locale: Locale = .current) -> Money? {
        let groupingSeparator = locale.groupingSeparator ?? ","
        let decimalSeparator = locale.decimalSeparator ?? "."
        var normalized = rawValue
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: groupingSeparator, with: "")

        if decimalSeparator != "." {
            normalized = normalized.replacingOccurrences(of: decimalSeparator, with: ".")
        }

        if !normalized.utf8.allSatisfy({ $0 < 128 }) {
            normalized = normalized.map { digit in
                guard digit.unicodeScalars.allSatisfy(CharacterSet.decimalDigits.contains),
                      let value = digit.wholeNumberValue else { return String(digit) }
                return String(value)
            }.joined()
        }
        let parts = normalized.components(separatedBy: ".")
        let fraction = parts.count == 2 ? parts[1] : ""
        let whole = parts[0]
        let digits = whole.dropFirst(whole.hasPrefix("-") || whole.hasPrefix("+") ? 1 : 0)
        let units: Int64?
        if parts.count <= 2, !digits.isEmpty, digits.allSatisfy(\.isNumber),
           parts.count == 1 || !fraction.isEmpty, fraction.count <= currency.fractionDigits,
           fraction.allSatisfy(\.isNumber) {
            units = Int64(whole + fraction + String(repeating: "0", count: currency.fractionDigits - fraction.count))
        } else {
            units = nil
        }
        #if DEBUG && os(iOS)
        let shared = LedgerMoney.shared.parseMinorUnits(text: normalized, currency: currency.rawValue)?.int64Value
        assert(shared == units, "Shared money parser differs from Swift")
        #endif
        return units.map { Money(currency: currency, minorUnits: $0) }
    }
}

enum AccountType: String, Codable, CaseIterable, Identifiable, Hashable, Sendable {
    case cash
    case bankAccount
    case loan
    case physicalAsset
    case investment

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .cash:
            return "Cash"
        case .bankAccount:
            return "Bank account"
        case .loan:
            return "Loan"
        case .physicalAsset:
            return "Physical asset"
        case .investment:
            return "Investment"
        }
    }

    var systemImage: String {
        switch self {
        case .cash:
            return "banknote"
        case .bankAccount:
            return "building.columns"
        case .loan:
            return "arrow.triangle.2.circlepath"
        case .physicalAsset:
            return "diamond.fill"
        case .investment:
            return "chart.line.uptrend.xyaxis"
        }
    }
}

struct Account: Identifiable, Codable, Equatable {
    let id: UUID
    var name: String
    var type: AccountType
    var currency: LedgerCurrency
    var openingBalance: Money
    var includeInTotals: Bool
    var isArchived: Bool
    var tracking: AccountTracking?

    init(
        id: UUID = UUID(),
        name: String,
        type: AccountType,
        currency: LedgerCurrency,
        openingBalance: Money,
        includeInTotals: Bool = true,
        isArchived: Bool = false,
        tracking: AccountTracking? = nil
    ) {
        self.id = id
        self.name = name
        self.type = type
        self.currency = currency
        self.openingBalance = openingBalance
        self.includeInTotals = includeInTotals
        self.isArchived = isArchived
        self.tracking = tracking
    }

    private enum CodingKeys: String, CodingKey {
        case id
        case name
        case type
        case currency
        case openingBalance
        case includeInTotals
        case isArchived
        case tracking
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(UUID.self, forKey: .id)
        name = try container.decode(String.self, forKey: .name)
        type = try container.decode(AccountType.self, forKey: .type)
        currency = try container.decode(LedgerCurrency.self, forKey: .currency)
        openingBalance = try container.decode(Money.self, forKey: .openingBalance)
        includeInTotals = try container.decodeIfPresent(Bool.self, forKey: .includeInTotals) ?? true
        isArchived = try container.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        tracking = try container.decodeIfPresent(AccountTracking.self, forKey: .tracking)
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(name, forKey: .name)
        try container.encode(type, forKey: .type)
        try container.encode(currency, forKey: .currency)
        try container.encode(openingBalance, forKey: .openingBalance)
        try container.encode(includeInTotals, forKey: .includeInTotals)
        try container.encode(isArchived, forKey: .isArchived)
        try container.encodeIfPresent(tracking, forKey: .tracking)
    }
}

enum FinanceAccountCurrencyMigration {
    static func migrating(
        _ data: FinanceData,
        accountID: UUID,
        from oldCurrency: LedgerCurrency,
        to newCurrency: LedgerCurrency,
        preserveMovementCurrencies: Bool = false
    ) -> FinanceData {
        guard oldCurrency != newCurrency else { return data }

        var updated = data
        guard let accountIndex = updated.accounts.firstIndex(where: { $0.id == accountID }) else {
            return data
        }

        updated.accounts[accountIndex].currency = newCurrency
        updated.accounts[accountIndex].openingBalance = updated.accounts[accountIndex].openingBalance.recast(
            to: newCurrency
        )

        for index in updated.transactions.indices {
            var transaction = updated.transactions[index]
            migrate(
                outflows: &transaction.outflows,
                inflows: &transaction.inflows,
                amountDue: &transaction.amountDue,
                exchangeRate: &transaction.exchangeRate,
                changeAdjustment: &transaction.changeAdjustment,
                accountID: accountID,
                from: oldCurrency,
                to: newCurrency,
                preserveMovementCurrencies: preserveMovementCurrencies,
                kind: transaction.kind
            )
            updated.transactions[index] = transaction
        }

        for index in updated.scheduledTransactions.indices {
            var transaction = updated.scheduledTransactions[index]
            migrate(
                outflows: &transaction.outflows,
                inflows: &transaction.inflows,
                amountDue: &transaction.amountDue,
                exchangeRate: &transaction.exchangeRate,
                changeAdjustment: &transaction.changeAdjustment,
                accountID: accountID,
                from: oldCurrency,
                to: newCurrency,
                preserveMovementCurrencies: preserveMovementCurrencies,
                kind: transaction.kind
            )
            updated.scheduledTransactions[index] = transaction
        }

        for index in updated.templates.indices {
            var template = updated.templates[index]
            migrate(
                outflows: &template.outflows,
                inflows: &template.inflows,
                amountDue: &template.amountDue,
                exchangeRate: &template.exchangeRate,
                changeAdjustment: &template.changeAdjustment,
                accountID: accountID,
                from: oldCurrency,
                to: newCurrency,
                preserveMovementCurrencies: preserveMovementCurrencies,
                kind: template.kind
            )
            updated.templates[index] = template
        }

        return updated
    }

    private static func migrate(
        outflows: inout [MoneyMovement],
        inflows: inout [MoneyMovement],
        amountDue: inout Money?,
        exchangeRate: inout ExchangeRate?,
        changeAdjustment: inout ChangeAdjustment?,
        accountID: UUID,
        from oldCurrency: LedgerCurrency,
        to newCurrency: LedgerCurrency,
        preserveMovementCurrencies: Bool,
        kind: TransactionKind
    ) {
        var didMigrateMovement = false
        let originalExchangeRate = exchangeRate

        func positiveMoney(_ money: Money) -> Money {
            guard money.minorUnits < 0 else { return money }
            return Money(currency: money.currency, minorUnits: -money.minorUnits)
        }

        func migratedMoney(_ money: Money) -> Money {
            let normalizedMoney = positiveMoney(money)
            if let convertedMinorUnits = originalExchangeRate.flatMap({
                financeConvertedMinorUnits(
                    normalizedMoney,
                    to: newCurrency,
                    using: $0
                )
            }) {
                return Money(currency: newCurrency, minorUnits: convertedMinorUnits)
            }
            return normalizedMoney.recast(to: newCurrency)
        }

        func migrateMovements(_ movements: inout [MoneyMovement]) {
            for index in movements.indices where movements[index].accountID == accountID {
                if preserveMovementCurrencies {
                    let normalizedMoney = positiveMoney(movements[index].money)
                    guard normalizedMoney != movements[index].money else { continue }
                    movements[index].money = normalizedMoney
                } else {
                    guard movements[index].money.currency == oldCurrency else { continue }
                    movements[index].money = migratedMoney(movements[index].money)
                }
                didMigrateMovement = true
            }
        }

        migrateMovements(&outflows)
        migrateMovements(&inflows)
        guard didMigrateMovement else { return }

        if let value = amountDue, value.currency == oldCurrency {
            amountDue = migratedMoney(value)
        }

        if let change = changeAdjustment {
            changeAdjustment = ChangeAdjustment(
                requested: change.requested.currency == oldCurrency
                    ? migratedMoney(change.requested)
                    : change.requested,
                actual: change.actual.currency == oldCurrency
                    ? migratedMoney(change.actual)
                    : change.actual
            )
        }

        if var rate = exchangeRate {
            if rate.baseCurrency == oldCurrency {
                rate.baseCurrency = newCurrency
            }
            if rate.quoteCurrency == oldCurrency {
                rate.quoteCurrency = newCurrency
            }
            exchangeRate = rate.baseCurrency == rate.quoteCurrency ? nil : rate
        }

        guard kind == .transfer,
              Set((outflows + inflows).map { $0.money.currency }).count > 1,
              exchangeRate == nil,
              let source = outflows.first?.money,
              let destination = inflows.first?.money,
              source.minorUnits > 0,
              destination.minorUnits > 0 else {
            return
        }

        let sourceUnits = Decimal(source.minorUnits) / Decimal(source.currency.minorUnitScale)
        let destinationUnits = Decimal(destination.minorUnits) / Decimal(destination.currency.minorUnitScale)
        guard sourceUnits > 0, destinationUnits > 0 else { return }
        exchangeRate = ExchangeRate(
            baseCurrency: source.currency,
            quoteCurrency: destination.currency,
            quoteUnitsPerBaseUnit: destinationUnits / sourceUnits
        )
    }
}

enum TransactionKind: String, Codable, CaseIterable, Identifiable, Hashable {
    case expense
    case income
    case transfer

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .expense:
            return "Expense"
        case .income:
            return "Income"
        case .transfer:
            return "Transfer"
        }
    }
}

enum ScheduleFrequency: String, Codable, CaseIterable, Identifiable, Hashable, Sendable {
    case once
    case daily
    case weekly
    case monthly
    case yearly

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .once:
            return "Once"
        case .daily:
            return "Daily"
        case .weekly:
            return "Weekly"
        case .monthly:
            return "Monthly"
        case .yearly:
            return "Yearly"
        }
    }

    func nextDate(
        after date: Date,
        calendar: Calendar = .current,
        monthlyDay: Int? = nil,
        monthlyRule: ScheduleMonthlyRule = .dayOfMonth
    ) -> Date? {
        let result = nextLocalDate(after: date, calendar: calendar, monthlyDay: monthlyDay, monthlyRule: monthlyRule)
        #if DEBUG && os(iOS)
        if calendar.identifier == .gregorian, calendar.component(.year, from: date) >= 1583 {
            let frequency: RecurrenceFrequency = switch self {
            case .once: .once
            case .daily: .daily
            case .weekly: .weekly
            case .monthly: .monthly
            case .yearly: .yearly
            }
            let start = CalendarDate(
                year: Int32(calendar.component(.year, from: date)),
                month: Int32(calendar.component(.month, from: date)),
                day: Int32(calendar.component(.day, from: date))
            )
            let shared = LedgerSchedules.shared.nextDate(
                after: start, frequency: frequency,
                monthlyDay: monthlyDay.map { KotlinInt(value: Int32(clamping: $0)) },
                monthlyRule: monthlyRule == .lastDayOfMonth ? .lastDayOfMonth : .dayOfMonth
            )
            if let result {
                assert(shared?.year == Int32(calendar.component(.year, from: result))
                    && shared?.month == Int32(calendar.component(.month, from: result))
                    && shared?.day == Int32(calendar.component(.day, from: result)), "Shared recurrence differs from Swift")
            } else {
                assert(shared == nil, "Shared recurrence expected another occurrence")
            }
        }
        #endif
        return result
    }

    private func nextLocalDate(
        after date: Date, calendar: Calendar, monthlyDay: Int?, monthlyRule: ScheduleMonthlyRule
    ) -> Date? {
        switch self {
        case .once:
            return nil
        case .daily:
            return calendar.date(byAdding: .day, value: 1, to: date)
        case .weekly:
            return calendar.date(byAdding: .weekOfYear, value: 1, to: date)
        case .monthly:
            guard let nextMonth = calendar.date(byAdding: .month, value: 1, to: date),
                  let nextMonthInterval = calendar.dateInterval(of: .month, for: nextMonth),
                  let followingMonth = calendar.date(byAdding: .month, value: 1, to: nextMonthInterval.start),
                  let lastDay = calendar.date(byAdding: .day, value: -1, to: followingMonth) else {
                return nil
            }

            let maximumDay = calendar.component(.day, from: lastDay)
            let targetDay: Int
            switch monthlyRule {
            case .dayOfMonth:
                targetDay = min(max(monthlyDay ?? calendar.component(.day, from: date), 1), maximumDay)
            case .lastDayOfMonth:
                targetDay = maximumDay
            }

            var components = calendar.dateComponents([.year, .month, .hour, .minute, .second, .nanosecond], from: nextMonth)
            components.day = targetDay
            return calendar.date(from: components)
        case .yearly:
            return calendar.date(byAdding: .year, value: 1, to: date)
        }
    }
}

enum ScheduleMonthlyRule: String, Codable, CaseIterable, Identifiable, Hashable, Sendable {
    case dayOfMonth
    case lastDayOfMonth

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .dayOfMonth:
            return "Same day each month"
        case .lastDayOfMonth:
            return "Last day of each month"
        }
    }
}

enum ScheduledReminderTiming: String, Codable, CaseIterable, Identifiable, Hashable, Sendable {
    case atDue
    case oneHourBefore
    case oneDayBefore
    case threeDaysBefore
    case oneWeekBefore
    case none

    var id: String { rawValue }

    var title: String {
        switch self {
        case .atDue:
            return "At due time"
        case .oneHourBefore:
            return "1 hour before"
        case .oneDayBefore:
            return "1 day before"
        case .threeDaysBefore:
            return "3 days before"
        case .oneWeekBefore:
            return "1 week before"
        case .none:
            return "Never"
        }
    }

    var leadTime: TimeInterval {
        switch self {
        case .atDue:
            return 0
        case .oneHourBefore:
            return 60 * 60
        case .oneDayBefore:
            return 24 * 60 * 60
        case .threeDaysBefore:
            return 3 * 24 * 60 * 60
        case .oneWeekBefore:
            return 7 * 24 * 60 * 60
        case .none:
            return .infinity
        }
    }
}

enum TransactionTiming: String, CaseIterable, Identifiable, Hashable, Sendable {
    case now
    case scheduled

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .now:
            return "Now"
        case .scheduled:
            return "Schedule"
        }
    }
}

struct MoneyMovement: Identifiable, Codable, Equatable {
    let id: UUID
    var accountID: UUID
    var money: Money
    var categoryID: UUID?

    init(id: UUID = UUID(), accountID: UUID, money: Money, categoryID: UUID? = nil) {
        self.id = id
        self.accountID = accountID
        self.money = money
        self.categoryID = categoryID
    }
}

struct ExchangeRate: Codable, Equatable, Identifiable {
    var baseCurrency: LedgerCurrency
    var quoteCurrency: LedgerCurrency
    var quoteUnitsPerBaseUnit: Decimal

    var id: String {
        "\(baseCurrency.rawValue)-\(quoteCurrency.rawValue)"
    }

    var summary: String {
        let number = Self.formattedValue(quoteUnitsPerBaseUnit)
        return "1 \(baseCurrency.rawValue) = \(number) \(quoteCurrency.rawValue)"
    }

    var displaySummary: String {
        summary
    }

    static func parseInput(_ rawValue: String, locale: Locale = .current) -> Decimal? {
        let separator = locale.decimalSeparator ?? "."
        let grouping = locale.groupingSeparator ?? ","
        let parts = rawValue.trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: separator)
        guard parts.count <= 2 else { return nil }

        let groups = parts[0].components(separatedBy: grouping)
        if groups.count > 1 {
            let formatter = NumberFormatter()
            formatter.locale = locale
            formatter.numberStyle = .decimal
            let primarySize = formatter.groupingSize
            let secondarySize = formatter.secondaryGroupingSize > 0 ? formatter.secondaryGroupingSize : primarySize
            guard groups.last?.count == primarySize,
                  (1...max(1, secondarySize)).contains(groups[0].count),
                  groups.dropFirst().dropLast().allSatisfy({ $0.count == secondarySize }) else { return nil }
        }

        let normalized = ([groups.joined()] + parts.dropFirst()).joined(separator: ".")
        guard normalized.allSatisfy({ $0 == "." || $0.unicodeScalars.allSatisfy(CharacterSet.decimalDigits.contains) }) else { return nil }
        let ascii = normalized.map { character in
            character.wholeNumberValue.map { String($0) } ?? String(character)
        }.joined()
        guard let value = Decimal(string: ascii, locale: Locale(identifier: "en_US_POSIX")), value > 0 else { return nil }
        return value
    }

    static func formattedInput(_ value: Decimal, locale: Locale = .current) -> String {
        NSDecimalNumber(decimal: value).stringValue.replacingOccurrences(of: ".", with: locale.decimalSeparator ?? ".")
    }

    static func formattedValue(_ value: Decimal) -> String {
        let formatter = NumberFormatter()
        formatter.locale = .current
        formatter.numberStyle = .decimal
        formatter.usesGroupingSeparator = true
        formatter.minimumFractionDigits = 0
        formatter.maximumFractionDigits = 8
        return formatter.string(from: NSDecimalNumber(decimal: value)) ?? formattedInput(value)
    }
}

struct ChangeAdjustment: Codable, Equatable {
    var requested: Money
    var actual: Money

    var shortfall: Money? {
        guard requested.currency == actual.currency else { return nil }
        let difference = requested.minorUnits - actual.minorUnits
        guard difference != 0 else { return nil }
        return Money(currency: requested.currency, minorUnits: difference)
    }
}

struct LedgerCategory: Identifiable, Codable, Equatable {
    static let balanceAdjustmentID = UUID(uuidString: "6BFD8D43-EBD4-4B87-A024-A51032A440A1")!

    let id: UUID
    var name: String
    var parentID: UUID?
    var systemImage: String
    var includeInTotals: Bool
    var isArchived: Bool

    var displayName: String {
        let cleanedName = name
            .filter { !Self.isEmojiGrapheme($0) }
            .split(whereSeparator: \.isWhitespace)
            .joined(separator: " ")
        return cleanedName.isEmpty ? "Unnamed category" : cleanedName
    }

    var iconEmoji: String? {
        name.first(where: Self.isEmojiGrapheme).map { String($0) }
    }

    init(
        id: UUID = UUID(),
        name: String,
        parentID: UUID? = nil,
        systemImage: String = "tag",
        includeInTotals: Bool = true,
        isArchived: Bool = false
    ) {
        self.id = id
        self.name = name
        self.parentID = parentID
        self.systemImage = systemImage
        self.includeInTotals = includeInTotals
        self.isArchived = isArchived
    }

    private enum CodingKeys: String, CodingKey {
        case id
        case name
        case parentID
        case systemImage
        case includeInTotals
        case isArchived
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(UUID.self, forKey: .id)
        name = try container.decode(String.self, forKey: .name)
        parentID = try container.decodeIfPresent(UUID.self, forKey: .parentID)
        systemImage = try container.decodeIfPresent(String.self, forKey: .systemImage) ?? "tag"
        includeInTotals = try container.decodeIfPresent(Bool.self, forKey: .includeInTotals) ?? true
        isArchived = try container.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(name, forKey: .name)
        try container.encodeIfPresent(parentID, forKey: .parentID)
        try container.encode(systemImage, forKey: .systemImage)
        try container.encode(includeInTotals, forKey: .includeInTotals)
        try container.encode(isArchived, forKey: .isArchived)
    }

    private static func isEmojiGrapheme(_ character: Character) -> Bool {
        let scalars = Array(character.unicodeScalars)
        guard !scalars.contains(where: { $0.value == 0xFE0E }) else { return false }

        if scalars.last?.value == 0x20E3,
           let base = scalars.first?.value,
           (0x30...0x39).contains(base) || base == 0x23 || base == 0x2A,
           scalars.dropFirst().dropLast().allSatisfy({ $0.value == 0xFE0F }) {
            return true
        }

        let emojiScalars = scalars.filter {
            $0.properties.isEmoji && !$0.properties.isEmojiModifier
        }
        guard !emojiScalars.isEmpty else { return false }

        if emojiScalars.allSatisfy({ (0x1F1E6...0x1F1FF).contains($0.value) }) {
            return emojiScalars.count == 2
        }

        return scalars.contains(where: { $0.value == 0xFE0F })
            || emojiScalars.contains(where: \.properties.isEmojiPresentation)
    }
}

struct LedgerTransaction: Identifiable, Codable, Equatable {
    let id: UUID
    var date: Date
    var note: String
    var kind: TransactionKind
    var categoryID: UUID?
    var amountDue: Money?
    var outflows: [MoneyMovement]
    var inflows: [MoneyMovement]
    var exchangeRate: ExchangeRate?
    var changeAdjustment: ChangeAdjustment?
    var attachmentIDs: [UUID]
    var loanID: UUID?
    var loanPaymentID: UUID?
    var loanActivity: LoanLedgerActivity?
    var loanFundingMethod: LoanFundingMethod?
    var loanPrincipalAmount: Money?
    var loanFundingAllocations: [LoanFundingAllocation]

    func categoryID(for movement: MoneyMovement) -> UUID? {
        movement.categoryID ?? categoryID
    }

    var expenseLoanAllocations: [LoanFundingAllocation] {
        if !loanFundingAllocations.isEmpty {
            return loanFundingAllocations
        }
        guard loanFundingMethod == .expenseSplit,
              let loanID,
              let loanPrincipalAmount else {
            return []
        }
        return [LoanFundingAllocation(loanID: loanID, amount: loanPrincipalAmount)]
    }

    var hasLoanActivity: Bool {
        loanID != nil
            || loanPaymentID != nil
            || loanActivity != nil
            || loanFundingMethod != nil
            || loanPrincipalAmount != nil
            || !loanFundingAllocations.isEmpty
    }

    var expenseOutflows: [MoneyMovement] {
        guard loanFundingMethod == .expenseSplit,
              outflows.count == 1,
              var payment = outflows.first,
              let expense = financeExpenseSplitRemainder(
                  payment: payment.money,
                  principals: expenseLoanAllocations.map(\.amount),
                  refunds: [],
                  exchangeRate: exchangeRate
              ) else {
            return outflows
        }
        guard expense.minorUnits > 0 else {
            return []
        }
        payment.money = Money(
            currency: payment.money.currency,
            minorUnits: expense.minorUnits
        )
        return [payment]
    }

    init(
        id: UUID = UUID(),
        date: Date = .now,
        note: String,
        kind: TransactionKind,
        categoryID: UUID?,
        amountDue: Money? = nil,
        outflows: [MoneyMovement],
        inflows: [MoneyMovement],
        exchangeRate: ExchangeRate? = nil,
        changeAdjustment: ChangeAdjustment? = nil,
        attachmentIDs: [UUID] = [],
        loanID: UUID? = nil,
        loanPaymentID: UUID? = nil,
        loanActivity: LoanLedgerActivity? = nil,
        loanFundingMethod: LoanFundingMethod? = nil,
        loanPrincipalAmount: Money? = nil,
        loanFundingAllocations: [LoanFundingAllocation] = []
    ) {
        self.id = id
        self.date = date
        self.note = note
        self.kind = kind
        self.categoryID = categoryID
        self.amountDue = amountDue
        self.outflows = outflows
        self.inflows = inflows
        self.exchangeRate = exchangeRate
        self.changeAdjustment = changeAdjustment
        self.attachmentIDs = attachmentIDs
        self.loanID = loanID
        self.loanPaymentID = loanPaymentID
        self.loanActivity = loanActivity
        self.loanFundingMethod = loanFundingMethod
        self.loanPrincipalAmount = loanPrincipalAmount
        self.loanFundingAllocations = loanFundingAllocations
    }

    private enum CodingKeys: String, CodingKey {
        case id
        case date
        case note
        case kind
        case categoryID
        case amountDue
        case outflows
        case inflows
        case exchangeRate
        case changeAdjustment
        case attachmentIDs
        case loanID
        case loanPaymentID
        case loanActivity
        case loanFundingMethod
        case loanPrincipalAmount
        case loanFundingAllocations
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(UUID.self, forKey: .id)
        date = try container.decode(Date.self, forKey: .date)
        note = try container.decode(String.self, forKey: .note)
        kind = try container.decode(TransactionKind.self, forKey: .kind)
        categoryID = try container.decodeIfPresent(UUID.self, forKey: .categoryID)
        amountDue = try container.decodeIfPresent(Money.self, forKey: .amountDue)
        outflows = try container.decode([MoneyMovement].self, forKey: .outflows)
        inflows = try container.decode([MoneyMovement].self, forKey: .inflows)
        exchangeRate = try container.decodeIfPresent(ExchangeRate.self, forKey: .exchangeRate)
        changeAdjustment = try container.decodeIfPresent(ChangeAdjustment.self, forKey: .changeAdjustment)
        attachmentIDs = try container.decodeIfPresent([UUID].self, forKey: .attachmentIDs) ?? []
        loanID = try container.decodeIfPresent(UUID.self, forKey: .loanID)
        loanPaymentID = try container.decodeIfPresent(UUID.self, forKey: .loanPaymentID)
        loanActivity = try container.decodeIfPresent(LoanLedgerActivity.self, forKey: .loanActivity)
        loanFundingMethod = try container.decodeIfPresent(LoanFundingMethod.self, forKey: .loanFundingMethod)
        loanPrincipalAmount = try container.decodeIfPresent(Money.self, forKey: .loanPrincipalAmount)
        loanFundingAllocations = try container.decodeIfPresent(
            [LoanFundingAllocation].self,
            forKey: .loanFundingAllocations
        ) ?? []
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(date, forKey: .date)
        try container.encode(note, forKey: .note)
        try container.encode(kind, forKey: .kind)
        try container.encodeIfPresent(categoryID, forKey: .categoryID)
        try container.encodeIfPresent(amountDue, forKey: .amountDue)
        try container.encode(outflows, forKey: .outflows)
        try container.encode(inflows, forKey: .inflows)
        try container.encodeIfPresent(exchangeRate, forKey: .exchangeRate)
        try container.encodeIfPresent(changeAdjustment, forKey: .changeAdjustment)
        try container.encode(attachmentIDs, forKey: .attachmentIDs)
        try container.encodeIfPresent(loanID, forKey: .loanID)
        try container.encodeIfPresent(loanPaymentID, forKey: .loanPaymentID)
        try container.encodeIfPresent(loanActivity, forKey: .loanActivity)
        try container.encodeIfPresent(loanFundingMethod, forKey: .loanFundingMethod)
        try container.encodeIfPresent(loanPrincipalAmount, forKey: .loanPrincipalAmount)
        try container.encode(loanFundingAllocations, forKey: .loanFundingAllocations)
    }
}

enum LoanDirection: String, Codable, CaseIterable, Identifiable, Hashable, Sendable {
    case lent
    case borrowed

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .lent: "Lent"
        case .borrowed: "Borrowed"
        }
    }

    var counterpartyLabel: String {
        switch self {
        case .lent: "Borrower"
        case .borrowed: "Lender"
        }
    }
}

enum LoanLedgerActivity: String, Codable, Hashable, Sendable {
    case funding
    case payment
}

enum LoanFundingMethod: String, Codable, Hashable, Sendable {
    case cashMovement
    case expensePaidForBorrower
    case expenseSplit
}

struct LoanFundingAllocation: Codable, Equatable, Identifiable, Sendable {
    let loanID: UUID
    var amount: Money

    var id: UUID { loanID }
}

struct LoanPayment: Identifiable, Codable, Equatable, Sendable {
    let id: UUID
    var date: Date
    var amount: Money
    var transactionID: UUID?
    var settlementID: UUID?

    init(
        id: UUID = UUID(),
        date: Date,
        amount: Money,
        transactionID: UUID? = nil,
        settlementID: UUID? = nil
    ) {
        self.id = id
        self.date = date
        self.amount = amount
        self.transactionID = transactionID
        self.settlementID = settlementID
    }

    var isSettlementOffset: Bool { transactionID == nil && settlementID != nil }
}

struct LoanContact: Identifiable, Codable, Equatable, Sendable {
    let id: UUID
    var name: String

    init(id: UUID = UUID(), name: String) {
        self.id = id
        self.name = name
    }
}

struct Loan: Identifiable, Codable, Equatable, Sendable {
    let id: UUID
    var counterparty: String
    var counterpartyContactID: UUID?
    var hiddenFromPeople: Bool?
    var description: String?
    var direction: LoanDirection
    var currency: LedgerCurrency
    var startingAmount: Money
    var startedAt: Date
    var dueDate: Date?
    var settlementAccountID: UUID?
    var fundingTransactionID: UUID?
    var legacyAccountID: UUID?
    var payments: [LoanPayment]
    /// Manually closed without a payment transaction.
    var resolvedAt: Date?

    init(
        id: UUID = UUID(),
        counterparty: String,
        counterpartyContactID: UUID? = nil,
        description: String? = nil,
        direction: LoanDirection,
        currency: LedgerCurrency,
        startingAmount: Money,
        startedAt: Date = .now,
        dueDate: Date? = nil,
        settlementAccountID: UUID? = nil,
        fundingTransactionID: UUID? = nil,
        legacyAccountID: UUID? = nil,
        payments: [LoanPayment] = [],
        resolvedAt: Date? = nil
    ) {
        self.id = id
        self.counterparty = counterparty
        self.counterpartyContactID = counterpartyContactID
        self.description = description
        self.direction = direction
        self.currency = currency
        self.startingAmount = startingAmount
        self.startedAt = startedAt
        self.dueDate = dueDate
        self.settlementAccountID = settlementAccountID
        self.fundingTransactionID = fundingTransactionID
        self.legacyAccountID = legacyAccountID
        self.payments = payments
        self.resolvedAt = resolvedAt
    }

    var outstandingAmount: Money {
        Money(
            currency: currency,
            minorUnits: resolvedAt == nil
                ? startingAmount.minorUnits - payments.reduce(Int64.zero) { $0 + $1.amount.minorUnits }
                : 0
        )
    }

    var isSettled: Bool { outstandingAmount.minorUnits == 0 }
}

extension FinanceData {
    var loanPeople: [LoanContact] {
        var people = loanContacts
        var names = Set(people.map { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).localizedLowercase })
        let savedIDs = Set(people.map(\.id))
        for loan in loans where loan.hiddenFromPeople != true {
            if let id = loan.counterpartyContactID, savedIDs.contains(id) { continue }
            let name = loan.counterparty.trimmingCharacters(in: .whitespacesAndNewlines)
            if !name.isEmpty, names.insert(name.localizedLowercase).inserted {
                people.append(LoanContact(id: loan.id, name: name))
            }
        }
        return people.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }
}

func loanCounterpartyKey(for loan: Loan, in data: FinanceData) -> String {
    let contactID = loan.counterpartyContactID
        ?? data.loanContacts.first {
            $0.name.localizedCaseInsensitiveCompare(loan.counterparty) == .orderedSame
        }?.id
    if let contactID {
        return "contact:\(contactID.uuidString)"
    }
    return "name:\(loan.counterparty.trimmingCharacters(in: .whitespacesAndNewlines).localizedLowercase)"
}

struct ScheduledTransaction: Identifiable, Codable, Equatable {
    let id: UUID
    var nextRunDate: Date
    var frequency: ScheduleFrequency
    var monthlyRule: ScheduleMonthlyRule
    var recurrenceDay: Int
    var isEnabled: Bool
    /// `nil` means the global reminder preference is used.
    var reminderTiming: ScheduledReminderTiming?
    var lastRunDate: Date?
    var lastSkippedDate: Date?
    var note: String
    var kind: TransactionKind
    var categoryID: UUID?
    var amountDue: Money?
    var outflows: [MoneyMovement]
    var inflows: [MoneyMovement]
    var exchangeRate: ExchangeRate?
    var changeAdjustment: ChangeAdjustment?

    func nextOccurrence(after date: Date, calendar: Calendar = .current) -> Date? {
        guard let nextDate = frequency.nextDate(
            after: date,
            calendar: calendar,
            monthlyDay: recurrenceDay,
            monthlyRule: monthlyRule
        ), nextDate > date else { return nil }
        return nextDate
    }

    func occurrences(through end: Date, calendar: Calendar = .current) -> [Date] {
        var dates: [Date] = []
        var occurrence: Date? = nextRunDate
        while let date = occurrence, date <= end {
            dates.append(date)
            occurrence = nextOccurrence(after: date, calendar: calendar)
        }
        return dates
    }

    init(
        id: UUID = UUID(),
        nextRunDate: Date,
        frequency: ScheduleFrequency,
        monthlyRule: ScheduleMonthlyRule = .dayOfMonth,
        recurrenceDay: Int? = nil,
        isEnabled: Bool = true,
        reminderTiming: ScheduledReminderTiming? = nil,
        lastRunDate: Date? = nil,
        lastSkippedDate: Date? = nil,
        note: String,
        kind: TransactionKind,
        categoryID: UUID?,
        amountDue: Money? = nil,
        outflows: [MoneyMovement],
        inflows: [MoneyMovement],
        exchangeRate: ExchangeRate? = nil,
        changeAdjustment: ChangeAdjustment? = nil
    ) {
        self.id = id
        self.nextRunDate = nextRunDate
        self.frequency = frequency
        self.monthlyRule = monthlyRule
        self.recurrenceDay = min(max(recurrenceDay ?? Calendar.current.component(.day, from: nextRunDate), 1), 31)
        self.isEnabled = isEnabled
        self.reminderTiming = reminderTiming
        self.lastRunDate = lastRunDate
        self.lastSkippedDate = lastSkippedDate
        self.note = note
        self.kind = kind
        self.categoryID = categoryID
        self.amountDue = amountDue
        self.outflows = outflows
        self.inflows = inflows
        self.exchangeRate = exchangeRate
        self.changeAdjustment = changeAdjustment
    }

    private enum CodingKeys: String, CodingKey {
        case id
        case nextRunDate
        case frequency
        case monthlyRule
        case recurrenceDay
        case isEnabled
        case reminderTiming
        case lastRunDate
        case lastSkippedDate
        case note
        case kind
        case categoryID
        case amountDue
        case outflows
        case inflows
        case exchangeRate
        case changeAdjustment
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(UUID.self, forKey: .id)
        nextRunDate = try container.decode(Date.self, forKey: .nextRunDate)
        frequency = try container.decode(ScheduleFrequency.self, forKey: .frequency)
        monthlyRule = try container.decodeIfPresent(
            ScheduleMonthlyRule.self,
            forKey: .monthlyRule
        ) ?? .dayOfMonth
        recurrenceDay = min(
            max(
                try container.decodeIfPresent(Int.self, forKey: .recurrenceDay)
                    ?? Calendar.current.component(.day, from: nextRunDate),
                1
            ),
            31
        )
        isEnabled = try container.decode(Bool.self, forKey: .isEnabled)
        reminderTiming = try container.decodeIfPresent(
            ScheduledReminderTiming.self,
            forKey: .reminderTiming
        )
        lastRunDate = try container.decodeIfPresent(Date.self, forKey: .lastRunDate)
        lastSkippedDate = try container.decodeIfPresent(Date.self, forKey: .lastSkippedDate)
        note = try container.decode(String.self, forKey: .note)
        kind = try container.decode(TransactionKind.self, forKey: .kind)
        categoryID = try container.decodeIfPresent(UUID.self, forKey: .categoryID)
        amountDue = try container.decodeIfPresent(Money.self, forKey: .amountDue)
        outflows = try container.decode([MoneyMovement].self, forKey: .outflows)
        inflows = try container.decode([MoneyMovement].self, forKey: .inflows)
        exchangeRate = try container.decodeIfPresent(ExchangeRate.self, forKey: .exchangeRate)
        changeAdjustment = try container.decodeIfPresent(ChangeAdjustment.self, forKey: .changeAdjustment)
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(nextRunDate, forKey: .nextRunDate)
        try container.encode(frequency, forKey: .frequency)
        try container.encode(monthlyRule, forKey: .monthlyRule)
        try container.encode(recurrenceDay, forKey: .recurrenceDay)
        try container.encode(isEnabled, forKey: .isEnabled)
        try container.encodeIfPresent(reminderTiming, forKey: .reminderTiming)
        try container.encodeIfPresent(lastRunDate, forKey: .lastRunDate)
        try container.encodeIfPresent(lastSkippedDate, forKey: .lastSkippedDate)
        try container.encode(note, forKey: .note)
        try container.encode(kind, forKey: .kind)
        try container.encodeIfPresent(categoryID, forKey: .categoryID)
        try container.encodeIfPresent(amountDue, forKey: .amountDue)
        try container.encode(outflows, forKey: .outflows)
        try container.encode(inflows, forKey: .inflows)
        try container.encodeIfPresent(exchangeRate, forKey: .exchangeRate)
        try container.encodeIfPresent(changeAdjustment, forKey: .changeAdjustment)
    }

    var transactionTemplate: LedgerTransaction {
        LedgerTransaction(
            date: nextRunDate,
            note: note,
            kind: kind,
            categoryID: categoryID,
            amountDue: amountDue,
            outflows: outflows,
            inflows: inflows,
            exchangeRate: exchangeRate,
            changeAdjustment: changeAdjustment
        )
    }

    func materializedTransaction(on date: Date) -> LedgerTransaction {
        LedgerTransaction(
            date: date,
            note: note,
            kind: kind,
            categoryID: categoryID,
            amountDue: amountDue,
            outflows: outflows.map {
                MoneyMovement(accountID: $0.accountID, money: $0.money, categoryID: $0.categoryID)
            },
            inflows: inflows.map {
                MoneyMovement(accountID: $0.accountID, money: $0.money, categoryID: $0.categoryID)
            },
            exchangeRate: exchangeRate,
            changeAdjustment: changeAdjustment
        )
    }
}

struct FinanceBalanceSnapshot: Equatable, Sendable {
    let usdAvailable: Money
    let lbpAvailable: Money
    let eurAvailable: Money
    let latestTransactionDescription: String
    let lastUpdated: Date
    let appGroupAvailable: Bool
    let attentionCount: Int
    let upcomingScheduledCount: Int

    var balanceSummary: String {
        [usdAvailable, lbpAvailable, eurAvailable]
            .map(\.formatted)
            .joined(separator: " · ")
    }
}

struct LedgerBudget: Identifiable, Codable, Equatable {
    struct LimitChange: Codable, Equatable {
        let month: DateComponents
        let minorUnits: Int64
    }

    let id: UUID
    var categoryID: UUID
    var currency: LedgerCurrency
    var monthlyLimit: Money
    var rollover: Bool
    var startedAt: Date?
    private(set) var limitChanges: [LimitChange]?

    init(
        id: UUID = UUID(),
        categoryID: UUID,
        currency: LedgerCurrency,
        monthlyLimit: Money,
        rollover: Bool = false,
        startedAt: Date? = .now
    ) {
        self.id = id
        self.categoryID = categoryID
        self.currency = currency
        self.monthlyLimit = monthlyLimit
        self.rollover = rollover
        self.startedAt = startedAt
    }

    func limit(for date: Date, calendar: Calendar = .current) -> Money {
        let changes = (limitChanges ?? []).compactMap { change -> (date: Date, amount: Int64)? in
            guard let month = calendar.date(from: change.month), month <= date else { return nil }
            return (month, change.minorUnits)
        }
        let amount = changes.max { $0.date < $1.date }?.amount ?? monthlyLimit.minorUnits
        return Money(currency: currency, minorUnits: amount)
    }

    mutating func setLimit(_ limit: Money, for date: Date, calendar: Calendar = .current) {
        guard limit != self.limit(for: date, calendar: calendar) else { return }
        let month = calendar.dateComponents([.era, .year, .month], from: date)
        var changes = limitChanges ?? []
        changes.removeAll { $0.month == month }
        changes.append(LimitChange(month: month, minorUnits: limit.minorUnits))
        limitChanges = changes
    }

    func allowance(for interval: DateInterval, calendar: Calendar, spent: (DateInterval) -> Money) -> Money {
        let monthlyLimit = limit(for: interval.start, calendar: calendar)
        var month = rollover ? calendar.dateInterval(of: .month, for: startedAt ?? interval.start) : nil
        #if DEBUG && os(iOS)
        func monthKey(_ date: Date) -> Int32 {
            Int32(calendar.component(.year, from: date) * 100 + calendar.component(.month, from: date))
        }
        let target = monthKey(interval.start)
        let start = min(target, monthKey(month?.start ?? interval.start))
        var spending: [KotlinInt: KotlinLong] = [:]
        #endif
        var carry = Int64.zero
        while let period = month, period.start < interval.start {
            let limit = limit(for: period.start, calendar: calendar).minorUnits
            let amount = spent(period).minorUnits
            #if DEBUG && os(iOS)
            spending[KotlinInt(value: monthKey(period.start))] = KotlinLong(longLong: amount)
            #endif
            carry = max(carry + limit - amount, 0)
            month = calendar.dateInterval(of: .month, for: period.end)
        }
        let allowance = monthlyLimit.minorUnits + carry
        #if DEBUG && os(iOS)
        if calendar.identifier == .gregorian, start >= 101, target <= 999912 {
            var changes: [KotlinInt: KotlinLong] = [:]
            for change in limitChanges ?? [] {
                guard let date = calendar.date(from: change.month) else { continue }
                changes[KotlinInt(value: monthKey(date))] = KotlinLong(longLong: change.minorUnits)
            }
            let shared = LedgerBudgets.shared.monthlyBudget(
                initialLimit: self.monthlyLimit.minorUnits, startMonth: start, month: target,
                rollover: rollover, limitChanges: changes, spending: spending
            )
            assert(shared?.allowance == allowance && shared?.limit == monthlyLimit.minorUnits,
                   "Shared budget allowance differs from Swift")
        }
        #endif
        return Money(currency: currency, minorUnits: allowance)
    }
}

struct LedgerBudgetMonth: Identifiable, Codable, Equatable {
    struct ID: Hashable {
        let budgetID: UUID
        let month: DateComponents
    }

    let budgetID: UUID
    let month: DateComponents
    let categoryPath: String
    let spent: Money
    let allowance: Money
    var monthlyLimit: Money? = nil

    var id: ID { ID(budgetID: budgetID, month: month) }
}

struct SavingsGoal: Identifiable, Codable, Equatable {
    let id: UUID
    var name: String
    var targetAmount: Money
    var currentAmount: Money
    var targetDate: Date?

    init(
        id: UUID = UUID(),
        name: String,
        targetAmount: Money,
        currentAmount: Money,
        targetDate: Date? = nil
    ) {
        self.id = id
        self.name = name
        self.targetAmount = targetAmount
        self.currentAmount = currentAmount
        self.targetDate = targetDate
    }
}

struct FinanceAttentionState: Codable, Equatable {
    var dismissedIDs: Set<String>

    init(dismissedIDs: Set<String> = []) {
        self.dismissedIDs = dismissedIDs
    }
}

struct AccountReconciliation: Codable, Equatable {
    var lastReconciledAt: Date
    var difference: Money
}

func financeConvertedMinorUnits(
    _ money: Money,
    to currency: LedgerCurrency,
    using exchangeRate: ExchangeRate?
) -> Int64? {
    guard money.currency != currency else { return money.minorUnits }
    guard let exchangeRate, exchangeRate.quoteUnitsPerBaseUnit > 0 else { return nil }

    let sourceUnits = Decimal(money.minorUnits) / Decimal(money.currency.minorUnitScale)
    let targetUnits: Decimal
    if money.currency == exchangeRate.baseCurrency,
       currency == exchangeRate.quoteCurrency {
        targetUnits = sourceUnits * exchangeRate.quoteUnitsPerBaseUnit
    } else if money.currency == exchangeRate.quoteCurrency,
              currency == exchangeRate.baseCurrency {
        targetUnits = sourceUnits / exchangeRate.quoteUnitsPerBaseUnit
    } else {
        return nil
    }

    var rounded = Decimal()
    var scaled = targetUnits * Decimal(currency.minorUnitScale)
    NSDecimalRound(&rounded, &scaled, 0, .plain)
    let result = NSDecimalNumber(decimal: rounded).int64Value
    #if DEBUG && os(iOS)
    let rateString = NSDecimalNumber(decimal: exchangeRate.quoteUnitsPerBaseUnit).stringValue
    let shared = LedgerConversion.shared.convertMinorUnits(
        minorUnits: money.minorUnits,
        fromCurrency: money.currency.rawValue,
        toCurrency: currency.rawValue,
        exchangeRate: ExchangeRateSpec(
            baseCurrency: exchangeRate.baseCurrency.rawValue,
            quoteCurrency: exchangeRate.quoteCurrency.rawValue,
            quoteUnitsPerBaseUnit: rateString
        )
    )
    if let shared {
        assert(shared.int64Value == result, "Shared exchange-rate conversion differs from Swift")
    }
    #endif
    return result
}

func financeExpenseSplitRemainder(
    payment: Money,
    principal: Money,
    refunds: [MoneyMovement],
    exchangeRate: ExchangeRate?
) -> Money? {
    financeExpenseSplitRemainder(
        payment: payment,
        principals: [principal],
        refunds: refunds,
        exchangeRate: exchangeRate
    )
}

func financeExpenseSplitRemainder(
    payment: Money,
    principals: [Money],
    refunds: [MoneyMovement],
    exchangeRate: ExchangeRate?
) -> Money? {
    guard let currency = principals.first?.currency else { return nil }
    var principalTotal: Int64 = 0
    for principal in principals {
        guard principal.currency == currency, principal.minorUnits > 0 else { return nil }
        let (sum, overflow) = principalTotal.addingReportingOverflow(principal.minorUnits)
        guard !overflow else { return nil }
        principalTotal = sum
    }
    guard payment.currency == currency,
          principalTotal > 0, principalTotal <= payment.minorUnits else { return nil }
    var remaining = payment.minorUnits - principalTotal
    for refund in refunds {
        guard let amount = financeConvertedMinorUnits(refund.money, to: payment.currency, using: exchangeRate),
              amount >= 0, amount <= remaining else { return nil }
        remaining -= amount
    }
    return Money(currency: payment.currency, minorUnits: remaining)
}

func financeNetExpenseAmount(
    _ transaction: LedgerTransaction,
    currency: LedgerCurrency,
    in data: FinanceData,
    categoryID: UUID? = nil
) -> Int64 {
    guard transaction.kind == .expense else { return 0 }
    let refundCategoryID = transaction.categoryID
        ?? transaction.outflows.first.flatMap { transaction.categoryID(for: $0) }

    func includedAmount(_ movements: [MoneyMovement], isRefund: Bool) -> Int64 {
        movements
            .filter { movement in
                let movementCategoryID = isRefund
                    ? movement.categoryID ?? refundCategoryID
                    : transaction.categoryID(for: movement)
                return financeCategoryMatches(
                    movementCategoryID,
                    selectedCategoryID: categoryID,
                    in: data.categories
                )
                    && financeCategoryIncludedInTotals(movementCategoryID, in: data.categories)
            }
            .filter { movement in
                data.accounts.first(where: { $0.id == movement.accountID })?.includeInTotals == true
            }
            .compactMap { movement in
                financeConvertedMinorUnits(
                    movement.money,
                    to: currency,
                    using: transaction.exchangeRate
                )
            }
            .reduce(Int64.zero, +)
    }

    return max(
        includedAmount(transaction.expenseOutflows, isRefund: false)
            - includedAmount(transaction.inflows, isRefund: true),
        0
    )
}

func financeCategoryMatches(
    _ categoryID: UUID?,
    selectedCategoryID: UUID?,
    in categories: [LedgerCategory]
) -> Bool {
    guard let selectedCategoryID else { return true }
    var currentID = categoryID
    var visited: Set<UUID> = []

    while let id = currentID, visited.insert(id).inserted {
        if id == selectedCategoryID { return true }
        currentID = categories.first(where: { $0.id == id })?.parentID
    }

    return false
}

func financeCategoryIncludedInTotals(_ categoryID: UUID?, in categories: [LedgerCategory]) -> Bool {
    guard var currentID = categoryID else { return true }
    var visited: Set<UUID> = []

    while !visited.contains(currentID),
          let category = categories.first(where: { $0.id == currentID }) {
        visited.insert(currentID)
        let categoryName = category.name.trimmingCharacters(in: .whitespacesAndNewlines)
        if category.parentID == nil,
           categoryName.caseInsensitiveCompare("Modified Bal.") == .orderedSame {
            return false
        }
        guard category.includeInTotals else { return false }
        guard let parentID = category.parentID else { return true }
        currentID = parentID
    }

    return true
}

func financeBudgetSpent(
    _ budget: LedgerBudget,
    in data: FinanceData,
    interval: DateInterval? = nil
) -> Money {
    let period = interval ?? (
        Calendar.current.dateInterval(of: .month, for: .now)
            ?? DateInterval(start: .distantPast, duration: .zero)
    )
    let spent = data.transactions
        .filter { transaction in
            transaction.kind == .expense
                && period.contains(transaction.date)
                && transaction.outflows.contains {
                    financeCategoryMatches(
                        transaction.categoryID(for: $0),
                        selectedCategoryID: budget.categoryID,
                        in: data.categories
                    )
                }
        }
        .reduce(Int64.zero) { total, transaction in
            total + financeNetExpenseAmount(
                transaction,
                currency: budget.currency,
                in: data,
                categoryID: budget.categoryID
            )
        }
    return Money(currency: budget.currency, minorUnits: spent)
}

func financeBudgetAllowance(
    _ budget: LedgerBudget,
    in data: FinanceData,
    interval: DateInterval? = nil
) -> Money {
    let calendar = Calendar.current
    let currentMonth = interval ?? (
        calendar.dateInterval(of: .month, for: .now)
            ?? DateInterval(start: .distantPast, duration: .zero)
    )
    return budget.allowance(for: currentMonth, calendar: calendar) { period in
        financeBudgetSpent(budget, in: data, interval: period)
    }
}

struct LedgerTemplate: Identifiable, Codable, Equatable {
    let id: UUID
    var name: String
    var note: String
    var kind: TransactionKind
    var categoryID: UUID?
    var amountDue: Money?
    var outflows: [MoneyMovement]
    var inflows: [MoneyMovement]
    var exchangeRate: ExchangeRate?
    var changeAdjustment: ChangeAdjustment?

    init(
        id: UUID = UUID(),
        name: String,
        note: String,
        kind: TransactionKind,
        categoryID: UUID?,
        amountDue: Money?,
        outflows: [MoneyMovement],
        inflows: [MoneyMovement],
        exchangeRate: ExchangeRate?,
        changeAdjustment: ChangeAdjustment?
    ) {
        self.id = id
        self.name = name
        self.note = note
        self.kind = kind
        self.categoryID = categoryID
        self.amountDue = amountDue
        self.outflows = outflows
        self.inflows = inflows
        self.exchangeRate = exchangeRate
        self.changeAdjustment = changeAdjustment
    }

    init(name: String, transaction: LedgerTransaction) {
        self.init(
            name: name,
            note: transaction.note,
            kind: transaction.kind,
            categoryID: transaction.categoryID,
            amountDue: transaction.amountDue,
            outflows: transaction.outflows,
            inflows: transaction.inflows,
            exchangeRate: transaction.exchangeRate,
            changeAdjustment: transaction.changeAdjustment
        )
    }

    var transactionTemplate: LedgerTransaction {
        LedgerTransaction(
            note: note,
            kind: kind,
            categoryID: categoryID,
            amountDue: amountDue,
            outflows: outflows.map {
                MoneyMovement(accountID: $0.accountID, money: $0.money, categoryID: $0.categoryID)
            },
            inflows: inflows.map {
                MoneyMovement(accountID: $0.accountID, money: $0.money, categoryID: $0.categoryID)
            },
            exchangeRate: exchangeRate,
            changeAdjustment: changeAdjustment
        )
    }
}

struct LedgerReceiptLineItem: Identifiable, Codable, Equatable, Sendable {
    let id: UUID
    var name: String
    var quantity: Int
    var unitPrice: Money?
    var lineTotal: Money?

    init(
        id: UUID = UUID(),
        name: String,
        quantity: Int,
        unitPrice: Money?,
        lineTotal: Money?
    ) {
        self.id = id
        self.name = name
        self.quantity = quantity
        self.unitPrice = unitPrice
        self.lineTotal = lineTotal
    }
}

struct LedgerAttachment: Identifiable, Codable, Equatable, Sendable {
    let id: UUID
    var fileName: String
    var contentType: String
    var relativePath: String
    var createdAt: Date
    var receiptItems: [LedgerReceiptLineItem]
    var extractedTotal: Money?

    init(
        id: UUID = UUID(),
        fileName: String,
        contentType: String,
        relativePath: String,
        createdAt: Date = .now,
        receiptItems: [LedgerReceiptLineItem] = [],
        extractedTotal: Money? = nil
    ) {
        self.id = id
        self.fileName = fileName
        self.contentType = contentType
        self.relativePath = relativePath
        self.createdAt = createdAt
        self.receiptItems = receiptItems
        self.extractedTotal = extractedTotal
    }
}

struct FinanceData: Codable, Equatable {
    var metalQuotes: [MetalQuote]
    var accounts: [Account]
    var categories: [LedgerCategory]
    var transactions: [LedgerTransaction]
    var loans: [Loan]
    var loanContacts: [LoanContact]
    var managedLegacyLoanAccountIDs: Set<UUID>
    var scheduledTransactions: [ScheduledTransaction]
    var exchangeRates: [ExchangeRate]
    var budgets: [LedgerBudget]
    var budgetHistory: [LedgerBudgetMonth]
    var savingsGoals: [SavingsGoal]
    var templates: [LedgerTemplate]
    var attachments: [LedgerAttachment]
    var attentionState: FinanceAttentionState
    var reconciliations: [UUID: AccountReconciliation]

    init(
        accounts: [Account],
        categories: [LedgerCategory],
        transactions: [LedgerTransaction],
        loans: [Loan] = [],
        loanContacts: [LoanContact] = [],
        managedLegacyLoanAccountIDs: Set<UUID> = [],
        scheduledTransactions: [ScheduledTransaction] = [],
        exchangeRates: [ExchangeRate] = [],
        budgets: [LedgerBudget] = [],
        budgetHistory: [LedgerBudgetMonth] = [],
        savingsGoals: [SavingsGoal] = [],
        templates: [LedgerTemplate] = [],
        attachments: [LedgerAttachment] = [],
        attentionState: FinanceAttentionState = FinanceAttentionState(),
        reconciliations: [UUID: AccountReconciliation] = [:],
        metalQuotes: [MetalQuote] = []
    ) {
        self.accounts = accounts
        self.categories = categories
        self.transactions = transactions
        self.loans = loans
        self.loanContacts = loanContacts
        self.managedLegacyLoanAccountIDs = managedLegacyLoanAccountIDs
        self.scheduledTransactions = scheduledTransactions
        self.exchangeRates = exchangeRates
        self.budgets = budgets
        self.budgetHistory = budgetHistory
        self.savingsGoals = savingsGoals
        self.templates = templates
        self.attachments = attachments
        self.attentionState = attentionState
        self.reconciliations = reconciliations
        self.metalQuotes = metalQuotes
    }

    private enum CodingKeys: String, CodingKey {
        case metalQuotes
        case accounts
        case categories
        case transactions
        case loans
        case loanContacts
        case managedLegacyLoanAccountIDs
        case scheduledTransactions
        case exchangeRates
        case budgets
        case budgetHistory
        case savingsGoals
        case templates
        case attachments
        case attentionState
        case reconciliations
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        metalQuotes = try container.decodeIfPresent([MetalQuote].self, forKey: .metalQuotes) ?? []
        accounts = try container.decode([Account].self, forKey: .accounts)
        categories = try container.decode([LedgerCategory].self, forKey: .categories)
        transactions = try container.decode([LedgerTransaction].self, forKey: .transactions)
        loans = try container.decodeIfPresent([Loan].self, forKey: .loans) ?? []
        loanContacts = try container.decodeIfPresent([LoanContact].self, forKey: .loanContacts) ?? []
        managedLegacyLoanAccountIDs = try container.decodeIfPresent(
            Set<UUID>.self,
            forKey: .managedLegacyLoanAccountIDs
        ) ?? []
        scheduledTransactions = try container.decodeIfPresent(
            [ScheduledTransaction].self,
            forKey: .scheduledTransactions
        ) ?? []
        exchangeRates = try container.decodeIfPresent(
            [ExchangeRate].self,
            forKey: .exchangeRates
        ) ?? []
        budgets = try container.decodeIfPresent([LedgerBudget].self, forKey: .budgets) ?? []
        budgetHistory = try container.decodeIfPresent([LedgerBudgetMonth].self, forKey: .budgetHistory) ?? []
        savingsGoals = try container.decodeIfPresent([SavingsGoal].self, forKey: .savingsGoals) ?? []
        templates = try container.decodeIfPresent([LedgerTemplate].self, forKey: .templates) ?? []
        attachments = try container.decodeIfPresent([LedgerAttachment].self, forKey: .attachments) ?? []
        attentionState = try container.decodeIfPresent(
            FinanceAttentionState.self,
            forKey: .attentionState
        ) ?? FinanceAttentionState()
        reconciliations = try container.decodeIfPresent(
            [UUID: AccountReconciliation].self,
            forKey: .reconciliations
        ) ?? [:]
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(metalQuotes, forKey: .metalQuotes)
        try container.encode(accounts, forKey: .accounts)
        try container.encode(categories, forKey: .categories)
        try container.encode(transactions, forKey: .transactions)
        try container.encode(loans, forKey: .loans)
        try container.encode(loanContacts, forKey: .loanContacts)
        try container.encode(managedLegacyLoanAccountIDs, forKey: .managedLegacyLoanAccountIDs)
        try container.encode(scheduledTransactions, forKey: .scheduledTransactions)
        try container.encode(exchangeRates, forKey: .exchangeRates)
        try container.encode(budgets, forKey: .budgets)
        try container.encode(budgetHistory, forKey: .budgetHistory)
        try container.encode(savingsGoals, forKey: .savingsGoals)
        try container.encode(templates, forKey: .templates)
        try container.encode(attachments, forKey: .attachments)
        try container.encode(attentionState, forKey: .attentionState)
        try container.encode(reconciliations, forKey: .reconciliations)
    }

    static var empty: FinanceData {
        FinanceData(accounts: [], categories: [], transactions: [], scheduledTransactions: [])
    }
}
