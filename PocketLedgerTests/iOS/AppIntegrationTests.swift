import XCTest
import UniformTypeIdentifiers
@testable import PocketLedger

final class AppIntegrationTests: XCTestCase {
    func testSharedMonthlySummaryBudgetAndBackupRoundTrip() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(secondsFromGMT: 0))
        let date = try XCTUnwrap(calendar.date(from: DateComponents(year: 2024, month: 1, day: 31, hour: 15)))
        let month = try XCTUnwrap(calendar.dateInterval(of: .month, for: date))
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 0))
        let food = LedgerCategory(name: "Food")
        let lunch = LedgerCategory(name: "Lunch", parentID: food.id)
        func movement(_ amount: Int64) -> MoneyMovement {
            MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: amount))
        }
        let expense = LedgerTransaction(
            date: date, note: "Meal", kind: .expense, categoryID: lunch.id,
            outflows: [movement(1_000)], inflows: [movement(125)]
        )
        let income = LedgerTransaction(
            date: date, note: "Deposit", kind: .income, categoryID: nil,
            outflows: [], inflows: [movement(2_500)]
        )
        let budget = LedgerBudget(
            categoryID: food.id, currency: .usd, monthlyLimit: Money(currency: .usd, minorUnits: 950), startedAt: date
        )
        let ledger = FinanceData(accounts: [cash], categories: [food, lunch], transactions: [income, expense], budgets: [budget])
        let exported = try LedgerBackupCodec.encode(ledger)
        let imported = try LedgerBackupCodec.decode(exported).data
        let index = LedgerIndex(data: imported, calendar: calendar)
        XCTAssertEqual(index.categoryPath(for: lunch.id), "Food / Lunch")
        XCTAssertTrue(index.categoryIncludedInTotals(lunch.id))
        XCTAssertEqual(index.budgetSpent(budget, interval: month, calendar: calendar).minorUnits, 875)
        let summary = DashboardSnapshot.make(data: imported, index: index, attentionItems: [], date: date, calendar: calendar)
        XCTAssertEqual(summary.monthIncome[.usd], 2_500)
        XCTAssertEqual(summary.monthExpenses[.usd], 875)
        var rolling = budget
        rolling.rollover = true
        let february = try XCTUnwrap(calendar.dateInterval(of: .month, for: month.end))
        rolling.setLimit(Money(currency: .usd, minorUnits: 800), for: february.start, calendar: calendar)
        XCTAssertEqual(financeBudgetAllowance(
            rolling, in: imported, interval: february, using: index, calendar: calendar
        ).minorUnits, 875)
        let bundle = try LedgerBackupCodec.encodeBundle(imported, attachmentData: [:])
        XCTAssertEqual(try LedgerBackupCodec.decodeBundle(bundle).data, imported)

        let next = try XCTUnwrap(ScheduleFrequency.monthly.nextDate(
            after: date, calendar: calendar, monthlyDay: 31, monthlyRule: .lastDayOfMonth
        ))
        XCTAssertEqual(calendar.component(.day, from: next), 29)
        XCTAssertEqual(calendar.component(.hour, from: next), 15)
        XCTAssertNil(ScheduleFrequency.once.nextDate(after: date, calendar: calendar))
        let locale = Locale(identifier: "de_DE")
        XCTAssertEqual(Money.parse("1.200,45", currency: .eur, locale: locale)?.minorUnits, 120_045)
        XCTAssertNil(Money.parse("1.200,456", currency: .eur, locale: locale))
    }

    func testMetricsReportWritesExistingShareablePDF() throws {
        let report = MetricsReportData(
            periodTitle: "September 2026",
            dateRange: "Sep 1, 2026 – Sep 30, 2026",
            currency: .usd,
            categoryScope: "All categories",
            income: Money(currency: .usd, minorUnits: 0),
            expenses: Money(currency: .usd, minorUnits: 0),
            entryCount: 0,
            activityCounts: [:],
            categories: [],
            generatedAt: .now
        )

        let url = try MetricsReportPDF.writeShareableFile(for: report)
        defer { try? FileManager.default.removeItem(at: url) }

        var isDirectory: ObjCBool = false
        XCTAssertTrue(FileManager.default.fileExists(atPath: url.path, isDirectory: &isDirectory))
        XCTAssertFalse(isDirectory.boolValue)
        XCTAssertFalse(url.lastPathComponent.contains("/"))
        XCTAssertEqual(url.pathExtension, "pdf")
        XCTAssertGreaterThan(try Data(contentsOf: url).count, 0)
    }

    func testBackupBundleFileTypeMatchesExportedExtension() throws {
        let contentType = PocketLedgerBackupBundleDocument.contentType
        XCTAssertTrue(contentType.conforms(to: .data))
        XCTAssertEqual(contentType.preferredFilenameExtension, "pocketledger")
        XCTAssertEqual(try XCTUnwrap(UTType(filenameExtension: "pocketledger")), contentType)
        XCTAssertEqual(PocketLedgerBackupBundleDocument.readableContentTypes, [contentType])
    }

    func testAvailableBalanceMatchesSharedEngine() {
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 1250))
        let debt = Account(name: "Overdraft", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: -350))
        let ledger = FinanceData(accounts: [cash, debt], categories: [], transactions: [])
        XCTAssertEqual(LedgerIndex(data: ledger).availableBalance(for: .usd).minorUnits, 900)
    }

    func testDebugParityForCurrencyPrecisionAndMovements() {
        XCTAssertEqual(Money(currency: .usd, minorUnits: 150).recast(to: .lbp).minorUnits, 2)
        XCTAssertEqual(Money(currency: .eur, minorUnits: -150).recast(to: .lbp).minorUnits, -2)
        XCTAssertEqual(Money(currency: .lbp, minorUnits: 75).recast(to: .usd).minorUnits, 7_500)

        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 10_000))
        let savings = Account(name: "Savings", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 0))
        func movement(_ account: Account, _ amount: Int64) -> MoneyMovement {
            MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: amount))
        }
        let ledger = FinanceData(accounts: [cash, savings], categories: [], transactions: [
            LedgerTransaction(note: "Lunch", kind: .expense, categoryID: nil,
                              outflows: [movement(cash, 2_000)], inflows: [movement(cash, 765)]),
            LedgerTransaction(note: "Income", kind: .income, categoryID: nil,
                              outflows: [], inflows: [movement(cash, 2_500)]),
            LedgerTransaction(note: "Transfer", kind: .transfer, categoryID: nil,
                              outflows: [movement(cash, 1_500)], inflows: [movement(savings, 1_500)])
        ])
        let index = LedgerIndex(data: ledger)
        XCTAssertEqual(index.balancesByAccountID, [cash.id: 9_765, savings.id: 1_500])
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 11_265)
    }

    func testDebugParityForAvailableBalanceFiltersAndTransfersWithChange() {
        let usdCash = Account(name: "USD Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 10_000))
        let usdSavings = Account(name: "USD Savings", type: .bankAccount, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 2_500))
        let usdArchived = Account(name: "Old USD", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 9_000), isArchived: true)
        let usdExcluded = Account(name: "Excluded USD", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 4_000), includeInTotals: false)
        let usdLoan = Account(name: "USD Loan", type: .loan, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: -3_000))
        let eurWallet = Account(name: "EUR Wallet", type: .cash, currency: .eur, openingBalance: Money(currency: .eur, minorUnits: 5_000))
        let lbpWallet = Account(name: "LBP Wallet", type: .cash, currency: .lbp, openingBalance: Money(currency: .lbp, minorUnits: 1_500_000))

        let transferWithChange = LedgerTransaction(
            note: "Transfer with change",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: usdCash.id, money: Money(currency: .usd, minorUnits: 2_000))],
            inflows: [
                MoneyMovement(accountID: usdSavings.id, money: Money(currency: .usd, minorUnits: 1_500)),
                MoneyMovement(accountID: usdCash.id, money: Money(currency: .usd, minorUnits: 500))
            ]
        )
        let ledger = FinanceData(
            accounts: [usdCash, usdSavings, usdArchived, usdExcluded, usdLoan, eurWallet, lbpWallet],
            categories: [],
            transactions: [transferWithChange]
        )

        XCTAssertNil(FinanceTransactionValidator.validate(transferWithChange, in: ledger, requireDistinctTransferAccounts: true))
        let index = LedgerIndex(data: ledger)
        XCTAssertEqual(index.balancesByAccountID[usdCash.id], 8_500)
        XCTAssertEqual(index.balancesByAccountID[usdSavings.id], 4_000)
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 12_500)
        XCTAssertEqual(index.availableBalance(for: .eur).minorUnits, 5_000)
        XCTAssertEqual(index.availableBalance(for: .lbp).minorUnits, 1_500_000)
    }
}
