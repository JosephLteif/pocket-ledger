import Foundation
import XCTest
@testable import PocketLedger

/// Extended Swift reference parity tests for category hierarchy rules,
/// UTC schedule recurrence, and multi-currency loan balances.
final class CrossPlatformExtendedParityTests: XCTestCase {
    func testAndroidBundleRestoresBalancesHistoryAndReceiptBytes() throws {
        let resources = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("androidApp/src/test/resources")
        let bundle = try LedgerBackupCodec.decodeBundle(
            Data(contentsOf: resources.appendingPathComponent("android-bundle.json"))
        )
        let ledger = bundle.data
        XCTAssertNil(FinanceDataValidator.validate(ledger))
        let index = LedgerIndex(data: ledger)
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 9_700)
        XCTAssertEqual(index.lentLoanBalance(for: .usd).minorUnits, 800)
        XCTAssertEqual(ledger.budgets.first?.limitChanges?.first?.minorUnits, 1_300)
        XCTAssertEqual(ledger.savingsGoals.first?.currentAmount.minorUnits, 250)
        XCTAssertEqual(ledger.scheduledTransactions.first?.frequency, .monthly)
        XCTAssertEqual(ledger.templates.count, 1)
        let receipt = try XCTUnwrap(bundle.attachments.first)
        XCTAssertEqual(ledger.transactions.first?.attachmentIDs, [receipt.id])
        XCTAssertEqual(receipt.data, Data([1, 2, 255]))
        let reexport = try LedgerBackupCodec.encodeBundle(ledger, attachmentData: [receipt.id: receipt.data])
        let restored = try LedgerBackupCodec.decodeBundle(reexport)
        XCTAssertEqual(restored.data, ledger)
        XCTAssertEqual(restored.attachments.first?.data, receipt.data)
    }

    func testBackupVersionAndReceiptValidation() throws {
        let bundle = try LedgerBackupCodec.encodeBundle(.empty, attachmentData: [:])
        var json = try XCTUnwrap(JSONSerialization.jsonObject(with: bundle) as? [String: Any])
        for version in [-1, 0, PocketLedgerBackupBundle.currentVersion + 1] {
            json["version"] = version
            XCTAssertThrowsError(try LedgerBackupCodec.decodeBundle(JSONSerialization.data(withJSONObject: json)))
        }
        json["version"] = PocketLedgerBackupBundle.currentVersion
        json["attachments"] = [["id": UUID().uuidString, "data": "AQID"]]
        XCTAssertThrowsError(try LedgerBackupCodec.decodeBundle(JSONSerialization.data(withJSONObject: json)))
    }

    func testNestedCategoryPathsAndCycleProtection() {
        let foodID = UUID()
        let diningID = UUID()
        let coffeeID = UUID()
        let cycleAID = UUID()
        let cycleBID = UUID()

        let categories = [
            LedgerCategory(id: foodID, name: "Food"),
            LedgerCategory(id: diningID, name: "Dining", parentID: foodID),
            LedgerCategory(id: coffeeID, name: "Coffee", parentID: diningID),
            LedgerCategory(id: cycleAID, name: "Cycle A", parentID: cycleBID),
            LedgerCategory(id: cycleBID, name: "Cycle B", parentID: cycleAID)
        ]
        let index = LedgerIndex(data: FinanceData(accounts: [], categories: categories, transactions: []))

        XCTAssertEqual(index.categoryPath(for: nil), "Uncategorized")
        XCTAssertEqual(index.categoryPath(for: foodID), "Food")
        XCTAssertEqual(index.categoryPath(for: diningID), "Food / Dining")
        XCTAssertEqual(index.categoryPath(for: coffeeID), "Food / Dining / Coffee")
        XCTAssertEqual(index.categoryPath(for: cycleAID), "Cycle B / Cycle A")
        XCTAssertEqual(index.categoryPath(for: cycleBID), "Cycle A / Cycle B")
        XCTAssertTrue(index.categoryIncludedInTotals(cycleAID))
    }

    func testCategoryInclusionExclusionLegacyAndBalanceAdjustmentOverride() {
        let foodID = UUID()
        let excludedRootID = UUID()
        let excludedChildID = UUID()
        let legacyRootID = UUID()
        let legacyChildID = UUID()
        let nonRootModifiedBalID = UUID()

        let categories = [
            LedgerCategory(id: foodID, name: "Food"),
            LedgerCategory(id: excludedRootID, name: "Internal", includeInTotals: false),
            LedgerCategory(id: excludedChildID, name: "Reimbursement", parentID: excludedRootID),
            LedgerCategory(id: legacyRootID, name: "  modified bal.  ", parentID: nil, includeInTotals: true),
            LedgerCategory(id: legacyChildID, name: "Sub Adjustment", parentID: legacyRootID),
            LedgerCategory(id: nonRootModifiedBalID, name: "Modified Bal.", parentID: foodID),
            LedgerCategory(
                id: LedgerCategory.balanceAdjustmentID,
                name: "Balance Adjustment",
                includeInTotals: false
            )
        ]
        let index = LedgerIndex(data: FinanceData(accounts: [], categories: categories, transactions: []))
        let includeAdjustments = index.forMetrics(includeBalanceAdjustments: true)
        let excludeAdjustments = index.forMetrics(includeBalanceAdjustments: false)

        XCTAssertTrue(index.categoryIncludedInTotals(foodID))
        XCTAssertFalse(index.categoryIncludedInTotals(excludedRootID))
        XCTAssertFalse(index.categoryIncludedInTotals(excludedChildID))
        XCTAssertFalse(index.categoryIncludedInTotals(legacyRootID))
        XCTAssertFalse(index.categoryIncludedInTotals(legacyChildID))
        XCTAssertTrue(index.categoryIncludedInTotals(nonRootModifiedBalID))
        XCTAssertFalse(index.categoryIncludedInTotals(LedgerCategory.balanceAdjustmentID))

        XCTAssertTrue(includeAdjustments.categoryIncludedInTotals(LedgerCategory.balanceAdjustmentID))
        XCTAssertTrue(includeAdjustments.categoryIncludedInTotals(legacyRootID))
        XCTAssertTrue(includeAdjustments.categoryIncludedInTotals(legacyChildID))
        XCTAssertFalse(includeAdjustments.categoryIncludedInTotals(excludedRootID))
        XCTAssertFalse(excludeAdjustments.categoryIncludedInTotals(LedgerCategory.balanceAdjustmentID))
        XCTAssertFalse(excludeAdjustments.categoryIncludedInTotals(legacyRootID))
    }

    func testScheduleFrequencyNextDateUTCBasicAndYearlyCases() {
        let calendar = makeUTCGregorianCalendar()
        let jan31 = makeUTCDate(year: 2026, month: 1, day: 31, hour: 9, minute: 30, calendar: calendar)
        let feb29Leap = makeUTCDate(year: 2024, month: 2, day: 29, hour: 9, minute: 30, calendar: calendar)

        XCTAssertNil(ScheduleFrequency.once.nextDate(after: jan31, calendar: calendar))
        XCTAssertEqual(
            ScheduleFrequency.daily.nextDate(after: jan31, calendar: calendar),
            makeUTCDate(year: 2026, month: 2, day: 1, hour: 9, minute: 30, calendar: calendar)
        )
        XCTAssertEqual(
            ScheduleFrequency.weekly.nextDate(after: jan31, calendar: calendar),
            makeUTCDate(year: 2026, month: 2, day: 7, hour: 9, minute: 30, calendar: calendar)
        )
        XCTAssertEqual(
            ScheduleFrequency.yearly.nextDate(after: feb29Leap, calendar: calendar),
            makeUTCDate(year: 2025, month: 2, day: 28, hour: 9, minute: 30, calendar: calendar)
        )
    }

    func testScheduleFrequencyNextDateUTCMonthlyRules() {
        let calendar = makeUTCGregorianCalendar()
        let jan31NonLeap = makeUTCDate(year: 2026, month: 1, day: 31, hour: 12, minute: 0, calendar: calendar)
        let jan31Leap = makeUTCDate(year: 2024, month: 1, day: 31, hour: 12, minute: 0, calendar: calendar)
        let jan15NonLeap = makeUTCDate(year: 2026, month: 1, day: 15, hour: 12, minute: 0, calendar: calendar)

        XCTAssertEqual(
            ScheduleFrequency.monthly.nextDate(
                after: jan31NonLeap,
                calendar: calendar,
                monthlyDay: 31,
                monthlyRule: .dayOfMonth
            ),
            makeUTCDate(year: 2026, month: 2, day: 28, hour: 12, minute: 0, calendar: calendar)
        )
        XCTAssertEqual(
            ScheduleFrequency.monthly.nextDate(
                after: jan31Leap,
                calendar: calendar,
                monthlyDay: 31,
                monthlyRule: .dayOfMonth
            ),
            makeUTCDate(year: 2024, month: 2, day: 29, hour: 12, minute: 0, calendar: calendar)
        )
        XCTAssertEqual(
            ScheduleFrequency.monthly.nextDate(
                after: jan15NonLeap,
                calendar: calendar,
                monthlyDay: 15,
                monthlyRule: .lastDayOfMonth
            ),
            makeUTCDate(year: 2026, month: 2, day: 28, hour: 12, minute: 0, calendar: calendar)
        )
    }

    func testLentAndBorrowedLoanBalancesAcrossCurrenciesWithSettlements() {
        let calendar = makeUTCGregorianCalendar()
        let baseDate = makeUTCDate(year: 2026, month: 3, day: 1, hour: 10, minute: 0, calendar: calendar)
        let loans = makeMultiCurrencySampleLoans(baseDate: baseDate)
        let index = LedgerIndex(
            data: FinanceData(accounts: [], categories: [], transactions: [], loans: loans),
            calendar: calendar
        )

        XCTAssertEqual(index.lentLoanBalance(for: .usd), Money(currency: .usd, minorUnits: 6_500))
        XCTAssertEqual(index.borrowedLoanBalance(for: .usd), Money(currency: .usd, minorUnits: 4_750))
        XCTAssertEqual(index.lentLoanBalance(for: .eur), Money(currency: .eur, minorUnits: 5_000))
        XCTAssertEqual(index.borrowedLoanBalance(for: .eur), Money(currency: .eur, minorUnits: 0))
        XCTAssertEqual(index.lentLoanBalance(for: .lbp), Money(currency: .lbp, minorUnits: 1_250_000))
        XCTAssertEqual(index.borrowedLoanBalance(for: .lbp), Money(currency: .lbp, minorUnits: 500_000))
    }

    private func makeMultiCurrencySampleLoans(baseDate: Date) -> [Loan] {
        [
            Loan(
                counterparty: "Alex",
                direction: .lent,
                currency: .usd,
                startingAmount: Money(currency: .usd, minorUnits: 10_000),
                startedAt: baseDate,
                payments: [LoanPayment(date: baseDate, amount: Money(currency: .usd, minorUnits: 3_500))]
            ),
            Loan(
                counterparty: "Sam",
                direction: .lent,
                currency: .usd,
                startingAmount: Money(currency: .usd, minorUnits: 4_000),
                startedAt: baseDate,
                payments: [LoanPayment(date: baseDate, amount: Money(currency: .usd, minorUnits: 4_000))]
            ),
            Loan(
                counterparty: "Jordan",
                direction: .lent,
                currency: .usd,
                startingAmount: Money(currency: .usd, minorUnits: 2_500),
                startedAt: baseDate,
                resolvedAt: baseDate
            ),
            Loan(
                counterparty: "Taylor",
                direction: .borrowed,
                currency: .usd,
                startingAmount: Money(currency: .usd, minorUnits: 8_000),
                startedAt: baseDate,
                payments: [
                    LoanPayment(date: baseDate, amount: Money(currency: .usd, minorUnits: 2_000)),
                    LoanPayment(date: baseDate, amount: Money(currency: .usd, minorUnits: 1_250))
                ]
            ),
            Loan(
                counterparty: "Claire",
                direction: .lent,
                currency: .eur,
                startingAmount: Money(currency: .eur, minorUnits: 5_000),
                startedAt: baseDate
            ),
            Loan(
                counterparty: "Marc",
                direction: .borrowed,
                currency: .eur,
                startingAmount: Money(currency: .eur, minorUnits: 3_000),
                startedAt: baseDate,
                payments: [LoanPayment(date: baseDate, amount: Money(currency: .eur, minorUnits: 3_000))]
            ),
            Loan(
                counterparty: "Nadia",
                direction: .lent,
                currency: .lbp,
                startingAmount: Money(currency: .lbp, minorUnits: 2_000_000),
                startedAt: baseDate,
                payments: [LoanPayment(date: baseDate, amount: Money(currency: .lbp, minorUnits: 750_000))]
            ),
            Loan(
                counterparty: "Karim",
                direction: .borrowed,
                currency: .lbp,
                startingAmount: Money(currency: .lbp, minorUnits: 900_000),
                startedAt: baseDate,
                payments: [LoanPayment(date: baseDate, amount: Money(currency: .lbp, minorUnits: 400_000))]
            )
        ]
    }

    private func makeUTCGregorianCalendar() -> Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        return calendar
    }

    private func makeUTCDate(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        calendar: Calendar
    ) -> Date {
        let components = DateComponents(
            calendar: calendar,
            timeZone: TimeZone(secondsFromGMT: 0),
            year: year,
            month: month,
            day: day,
            hour: hour,
            minute: minute,
            second: 0
        )
        return calendar.date(from: components)!
    }
}
