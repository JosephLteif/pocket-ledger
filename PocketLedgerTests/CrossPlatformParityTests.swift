import XCTest
@testable import PocketLedger

/// Reference cases mirrored in `shared/.../CrossPlatformParityTest.kt` to guard
/// Swift/Kotlin parity across host and JVM test suites.
final class CrossPlatformParityTests: XCTestCase {
    func testMoneyRecastParityCases() {
        let cases: [(Int64, LedgerCurrency, LedgerCurrency, Int64)] = [
            (125, .usd, .eur, 125),
            (125, .lbp, .usd, 12_500),
            (-125, .lbp, .eur, -12_500),
            (75, .lbp, .usd, 7_500),
            (50, .usd, .lbp, 1),
            (-50, .eur, .lbp, -1),
            (49, .usd, .lbp, 0),
            (-49, .usd, .lbp, 0),
            (150, .usd, .lbp, 2),
            (-150, .eur, .lbp, -2),
            (149, .usd, .lbp, 1),
            (-149, .eur, .lbp, -1)
        ]

        for (minorUnits, from, to, expected) in cases {
            let actual = Money(currency: from, minorUnits: minorUnits).recast(to: to).minorUnits
            XCTAssertEqual(actual, expected, "Recast \(minorUnits) \(from.rawValue) -> \(to.rawValue)")
        }
    }

    func testSignedMovementsAndTransferWithChangeParityCases() {
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 10_000))
        let savings = Account(name: "Savings", type: .bankAccount, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 2_000))

        let expenseWithRefund = LedgerTransaction(
            note: "Lunch with change",
            kind: .expense,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 2_000))],
            inflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 765))]
        )
        let income = LedgerTransaction(
            note: "Bonus",
            kind: .income,
            categoryID: nil,
            outflows: [],
            inflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 2_500))]
        )
        let transferWithChange = LedgerTransaction(
            note: "Deposit with cash back",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 2_000))],
            inflows: [
                MoneyMovement(accountID: savings.id, money: Money(currency: .usd, minorUnits: 1_500)),
                MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 500))
            ]
        )
        let signedCorrection = LedgerTransaction(
            note: "Signed adjustment",
            kind: .expense,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: savings.id, money: Money(currency: .usd, minorUnits: -250))],
            inflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: -100))]
        )
        let ledger = FinanceData(
            accounts: [cash, savings],
            categories: [],
            transactions: [expenseWithRefund, income, transferWithChange, signedCorrection]
        )

        XCTAssertNil(FinanceTransactionValidator.validate(transferWithChange, in: ledger, requireDistinctTransferAccounts: true))
        let unbalanced = LedgerTransaction(
            note: "Unbalanced",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 2_000))],
            inflows: [
                MoneyMovement(accountID: savings.id, money: Money(currency: .usd, minorUnits: 1_500)),
                MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 400))
            ]
        )
        XCTAssertEqual(FinanceTransactionValidator.validate(unbalanced, in: ledger), .unbalancedTransfer)

        let index = LedgerIndex(data: ledger)
        XCTAssertEqual(index.balancesByAccountID[cash.id], 9_665)
        XCTAssertEqual(index.balancesByAccountID[savings.id], 3_750)
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 13_415)
    }

    func testArchivedExcludedLoanAndCurrencySeparatedTotalsParityCases() {
        let usdCash = Account(name: "USD Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 10_000))
        let usdBank = Account(name: "USD Bank", type: .bankAccount, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: -350))
        let usdArchived = Account(name: "Old USD", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 50_000), isArchived: true)
        let usdExcluded = Account(name: "Excluded USD", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 25_000), includeInTotals: false)
        let usdLoan = Account(name: "USD Loan", type: .loan, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: -4_000))
        let eurCash = Account(name: "EUR Cash", type: .cash, currency: .eur, openingBalance: Money(currency: .eur, minorUnits: 8_250))
        let eurArchived = Account(name: "Old EUR", type: .cash, currency: .eur, openingBalance: Money(currency: .eur, minorUnits: 1_000), isArchived: true)
        let lbpCash = Account(name: "LBP Cash", type: .cash, currency: .lbp, openingBalance: Money(currency: .lbp, minorUnits: 1_500_000))
        let lbpExcluded = Account(name: "Excluded LBP", type: .cash, currency: .lbp, openingBalance: Money(currency: .lbp, minorUnits: 250_000), includeInTotals: false)

        let ledger = FinanceData(
            accounts: [usdCash, usdBank, usdArchived, usdExcluded, usdLoan, eurCash, eurArchived, lbpCash, lbpExcluded],
            categories: [],
            transactions: []
        )
        let index = LedgerIndex(data: ledger)

        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 9_650)
        XCTAssertEqual(index.availableBalance(for: .eur).minorUnits, 8_250)
        XCTAssertEqual(index.availableBalance(for: .lbp).minorUnits, 1_500_000)
    }

    func testExchangeRateConversionParityCases() {
        let usdToLbp = ExchangeRate(baseCurrency: .usd, quoteCurrency: .lbp, quoteUnitsPerBaseUnit: Decimal(89_500))
        let eurToUsd = ExchangeRate(
            baseCurrency: .eur,
            quoteCurrency: .usd,
            quoteUnitsPerBaseUnit: Decimal(string: "1.085", locale: Locale(identifier: "en_US_POSIX"))!
        )

        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .usd, minorUnits: 1_000), to: .lbp, using: usdToLbp), 895_000)
        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .lbp, minorUnits: 895_000), to: .usd, using: usdToLbp), 1_000)
        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .lbp, minorUnits: 1_500_000), to: .usd, using: usdToLbp), 1_676)
        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .lbp, minorUnits: -1_500_000), to: .usd, using: usdToLbp), -1_676)
        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .eur, minorUnits: 1_000), to: .usd, using: eurToUsd), 1_085)
        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .eur, minorUnits: 100), to: .usd, using: eurToUsd), 109)
        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .eur, minorUnits: -100), to: .usd, using: eurToUsd), -109)
        XCTAssertEqual(financeConvertedMinorUnits(Money(currency: .usd, minorUnits: 1_000), to: .eur, using: eurToUsd), 922)
        XCTAssertNil(financeConvertedMinorUnits(Money(currency: .usd, minorUnits: 1_000), to: .eur, using: usdToLbp))
    }
}
