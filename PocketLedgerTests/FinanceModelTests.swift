import XCTest
import UniformTypeIdentifiers
import CryptoKit
@testable import PocketLedger

final class FinanceModelTests: XCTestCase {
    func testLedgerCategoryUsesEmojiGraphemesForDisplayAndIcon() {
        let cases = [
            ("🧑‍🤝‍🧑 Social Life", "Social Life", "🧑‍🤝‍🧑"),
            ("👨🏽‍👩🏻‍👧🏿 Family", "Family", "👨🏽‍👩🏻‍👧🏿"),
            ("🇱🇧 Home", "Home", "🇱🇧"),
            ("1️⃣ Savings", "Savings", "1️⃣"),
            ("#️⃣ Plans", "Plans", "#️⃣"),
            ("©️ License", "License", "©️"),
            ("Home ❤️ Extra 🏡", "Home Extra", "❤️")
        ]

        for (storedName, displayName, iconEmoji) in cases {
            let category = LedgerCategory(name: storedName)
            XCTAssertEqual(category.displayName, displayName, storedName)
            XCTAssertEqual(category.iconEmoji, iconEmoji, storedName)
            XCTAssertEqual(category.name, storedName, "Display properties must not rewrite the stored name")
        }
    }

    func testLedgerCategoryKeepsPlainTextEmojiCandidatesInItsName() {
        for name in ["123", "#", "*", "©"] {
            let category = LedgerCategory(name: name)
            XCTAssertNil(category.iconEmoji, name)
            XCTAssertEqual(category.displayName, name, name)
        }
    }

    func testLedgerCategoryEmojiOnlyNameHasReadableFallback() {
        let category = LedgerCategory(name: "💸")

        XCTAssertEqual(category.displayName, "Unnamed category")
        XCTAssertEqual(category.iconEmoji, "💸")
    }

    func testLedgerIndexAndMetricsSnapshotPreserveFilteredTotals() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        let january = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 1, day: 15)))
        let february = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 2, day: 15)))
        let march = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 3, day: 15)))
        let yearInterval = try XCTUnwrap(calendar.dateInterval(of: .year, for: january))
        let januaryInterval = try XCTUnwrap(calendar.dateInterval(of: .month, for: january))
        let februaryInterval = try XCTUnwrap(calendar.dateInterval(of: .month, for: february))

        let cash = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 10_000)
        )
        let excludedCash = Account(
            name: "Excluded cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 20_000),
            includeInTotals: false
        )
        let living = LedgerCategory(name: "Living")
        let food = LedgerCategory(name: "Food", parentID: living.id)
        let excludedRoot = LedgerCategory(name: "Modified Bal.", includeInTotals: true)
        let excludedChild = LedgerCategory(name: "Adjustments", parentID: excludedRoot.id)

        func expense(
            _ date: Date,
            _ amount: Int64,
            categoryID: UUID?,
            accountID: UUID? = nil,
            returned: Int64 = 0
        ) -> LedgerTransaction {
            LedgerTransaction(
                date: date,
                note: "Expense",
                kind: .expense,
                categoryID: categoryID,
                outflows: [
                    MoneyMovement(
                        accountID: accountID ?? cash.id,
                        money: Money(currency: .usd, minorUnits: amount)
                    )
                ],
                inflows: returned == 0
                    ? []
                    : [
                        MoneyMovement(
                            accountID: accountID ?? cash.id,
                            money: Money(currency: .usd, minorUnits: returned)
                        )
                    ]
            )
        }

        let transactions = [
            expense(january, 1_000, categoryID: food.id),
            expense(february, 2_000, categoryID: food.id, returned: 500),
            expense(february, 4_000, categoryID: excludedChild.id),
            expense(february, 7_000, categoryID: food.id, accountID: excludedCash.id),
            LedgerTransaction(
                date: march,
                note: "Salary",
                kind: .income,
                categoryID: nil,
                outflows: [],
                inflows: [
                    MoneyMovement(
                        accountID: cash.id,
                        money: Money(currency: .usd, minorUnits: 3_000)
                    )
                ]
            )
        ]
        let data = FinanceData(
            accounts: [cash, excludedCash],
            categories: [living, food, excludedRoot, excludedChild],
            transactions: transactions
        )
        let index = LedgerIndex(data: data, calendar: calendar)

        XCTAssertEqual(index.categoryPath(for: food.id), "Living / Food")
        XCTAssertFalse(index.categoryIncludedInTotals(excludedChild.id))
        XCTAssertEqual(index.sortedTransactions.first?.date, march)
        XCTAssertEqual(index.balance(for: cash).minorUnits, 6_500)
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 6_500)
        XCTAssertEqual(index.monthlyExpenseTotals(for: february, calendar: calendar)[.usd], 1_500)

        let month = MetricsSnapshot.make(
            index: index,
            interval: februaryInterval,
            selectedCurrency: .usd,
            selectedCategoryID: living.id
        )
        XCTAssertEqual(month.expenses, 1_500)
        XCTAssertEqual(month.income, 0)
        XCTAssertEqual(month.filteredTransactions.count, 1)
        XCTAssertEqual(month.categories.first?.amount, 1_500)
        XCTAssertEqual(month.categories.first?.title, "Living")
        XCTAssertEqual(month.accounts.first?.title, "Cash")
        XCTAssertEqual(month.accounts.first?.amount, 1_500)
        XCTAssertEqual(month.activityCounts[.expense], 1)

        let adjustment = LedgerCategory(
            id: LedgerCategory.balanceAdjustmentID, name: "Balance adjustments", includeInTotals: false
        )
        var adjustedData = data
        adjustedData.categories.append(adjustment)
        adjustedData.transactions.append(expense(february, 200, categoryID: adjustment.id))
        adjustedData.transactions.append(LedgerTransaction(
            date: february, note: "Correction", kind: .income, categoryID: adjustment.id,
            outflows: [], inflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 300))]
        ))
        let adjustedIndex = LedgerIndex(data: adjustedData, calendar: calendar)
        func metrics(includeAdjustments: Bool) -> MetricsSnapshot {
            MetricsSnapshot.make(
                index: adjustedIndex.forMetrics(includeBalanceAdjustments: includeAdjustments),
                interval: februaryInterval,
                selectedCurrency: .usd,
                selectedCategoryID: nil
            )
        }
        let included = metrics(includeAdjustments: true)
        XCTAssertEqual(included.expenses, 5_700)
        XCTAssertEqual(included.income, 300)
        XCTAssertEqual(included.filteredTransactions.count, 4)
        XCTAssertEqual(included.accounts.first?.amount, 5_700)
        XCTAssertEqual(included.spendingByCurrency[.usd], 5_700)
        let excluded = metrics(includeAdjustments: false)
        XCTAssertEqual(excluded.expenses, 1_500)
        XCTAssertEqual(excluded.income, 0)
        XCTAssertEqual(excluded.filteredTransactions.count, 1)
        XCTAssertFalse(adjustedIndex.categoryIncludedInTotals(adjustment.id))

        let februarySubcategories = MetricsSnapshot.subcategoryBreakdown(
            index: index,
            categoryID: living.id,
            interval: februaryInterval,
            selectedCurrency: .usd
        )
        XCTAssertEqual(februarySubcategories.first?.title, "Food")
        XCTAssertEqual(februarySubcategories.first?.amount, 1_500)

        let year = MetricsSnapshot.make(
            index: index,
            interval: yearInterval,
            selectedCurrency: .usd,
            selectedCategoryID: nil
        )
        XCTAssertEqual(year.expenses, 2_500)
        XCTAssertEqual(year.income, 3_000)
        XCTAssertEqual(year.activityCounts[.expense], 2)
        XCTAssertEqual(year.activityCounts[.income], 1)

        let exchangeRate = ExchangeRate(
            baseCurrency: .usd,
            quoteCurrency: .eur,
            quoteUnitsPerBaseUnit: try XCTUnwrap(Decimal(string: "0.9"))
        )
        let convertedTransaction = LedgerTransaction(
            date: january,
            note: "Converted expense",
            kind: .expense,
            categoryID: food.id,
            outflows: [
                MoneyMovement(
                    accountID: cash.id,
                    money: Money(currency: .usd, minorUnits: 1_000)
                )
            ],
            inflows: [],
            exchangeRate: exchangeRate
        )
        let currencyIndex = LedgerIndex(
            data: FinanceData(
                accounts: [cash],
                categories: [living, food],
                transactions: [convertedTransaction]
            ),
            calendar: calendar
        )
        let euroMetrics = MetricsSnapshot.make(
            index: currencyIndex,
            interval: januaryInterval,
            selectedCurrency: .eur,
            selectedCategoryID: living.id
        )
        XCTAssertEqual(euroMetrics.expenses, 900)

        let budget = LedgerBudget(
            categoryID: food.id,
            currency: .usd,
            monthlyLimit: Money(currency: .usd, minorUnits: 5_000),
            rollover: true,
            startedAt: january
        )
        XCTAssertEqual(index.budgetSpent(budget, interval: februaryInterval, calendar: calendar).minorUnits, 1_500)
        XCTAssertEqual(
            financeBudgetAllowance(
                budget,
                in: data,
                interval: februaryInterval,
                using: index,
                calendar: calendar
            ).minorUnits,
            9_000
        )
        XCTAssertEqual(index.budgetSpent(budget, interval: januaryInterval, calendar: calendar).minorUnits, 1_000)
    }

    func testSplitPaymentCategoriesAffectMetricsAndLegacyMovementsInheritParent() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        let date = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 2, day: 15)))
        let month = try XCTUnwrap(calendar.dateInterval(of: .month, for: date))
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 10_000)
        )
        let food = LedgerCategory(name: "Food")
        let travel = LedgerCategory(name: "Travel")
        let transaction = LedgerTransaction(
            date: date,
            note: "Trip",
            kind: .expense,
            categoryID: food.id,
            outflows: [
                MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 600)),
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 400),
                    categoryID: travel.id
                )
            ],
            inflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 100))]
        )
        let data = FinanceData(
            accounts: [account],
            categories: [food, travel],
            transactions: [transaction]
        )
        let legacyMovementData = try JSONEncoder().encode(transaction.outflows[0])
        let legacyMovementObject = try XCTUnwrap(
            JSONSerialization.jsonObject(with: legacyMovementData) as? [String: Any]
        )
        XCTAssertNil(legacyMovementObject["categoryID"])
        XCTAssertNil(try JSONDecoder().decode(MoneyMovement.self, from: legacyMovementData).categoryID)

        let roundTripped = try JSONDecoder().decode(
            LedgerTransaction.self,
            from: JSONEncoder().encode(transaction)
        )
        XCTAssertEqual(roundTripped.outflows[1].categoryID, travel.id)
        XCTAssertEqual(roundTripped.categoryID(for: roundTripped.outflows[0]), food.id)

        let index = LedgerIndex(data: data, calendar: calendar)
        let amounts = index.expenseAmountsByCategory(transaction, currency: .usd)
        XCTAssertEqual(amounts[food.id], 500)
        XCTAssertEqual(amounts[travel.id], 400)
        XCTAssertEqual(index.netExpenseAmount(transaction, currency: .usd), 900)
        XCTAssertEqual(
            financeNetExpenseAmount(transaction, currency: .usd, in: data, categoryID: travel.id),
            400
        )

        let travelMetrics = MetricsSnapshot.make(
            index: index,
            interval: month,
            selectedCurrency: .usd,
            selectedCategoryID: travel.id
        )
        XCTAssertEqual(travelMetrics.expenses, 400)
        XCTAssertEqual(travelMetrics.spendingByCurrency, [.usd: 400])
        XCTAssertEqual(travelMetrics.categories.first?.title, "Travel")

        let travelBudget = LedgerBudget(
            categoryID: travel.id,
            currency: .usd,
            monthlyLimit: Money(currency: .usd, minorUnits: 1_000),
            rollover: false,
            startedAt: date
        )
        XCTAssertEqual(index.budgetSpent(travelBudget, interval: month, calendar: calendar).minorUnits, 400)
        XCTAssertEqual(financeBudgetSpent(travelBudget, in: data, interval: month).minorUnits, 400)

        var invalidTransaction = transaction
        invalidTransaction.outflows[1].categoryID = UUID()
        XCTAssertEqual(
            FinanceTransactionValidator.validate(invalidTransaction, in: data),
            .missingCategory
        )
    }

    func testMetricsSnapshotBenchmarkUsesOneAggregatedPass() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        let date = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 1, day: 15)))
        let account = Account(
            name: "Benchmark cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let category = LedgerCategory(name: "Benchmark")
        let transactions = (0..<2_000).map { index in
            LedgerTransaction(
                date: calendar.date(byAdding: .day, value: index % 365, to: date) ?? date,
                note: "Benchmark \(index)",
                kind: .expense,
                categoryID: category.id,
                outflows: [
                    MoneyMovement(
                        accountID: account.id,
                        money: Money(currency: .usd, minorUnits: Int64(index + 1))
                    )
                ],
                inflows: []
            )
        }
        let index = LedgerIndex(
            data: FinanceData(accounts: [account], categories: [category], transactions: transactions),
            calendar: calendar
        )
        let interval = try XCTUnwrap(calendar.dateInterval(of: .year, for: date))

        measure {
            _ = MetricsSnapshot.make(
                index: index,
                interval: interval,
                selectedCurrency: .usd,
                selectedCategoryID: nil
            )
        }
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

    func testLegacyModelFieldsDecodeToSafeDefaults() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let category = LedgerCategory(name: "Food")
        let transaction = LedgerTransaction(
            note: "Coffee",
            kind: .expense,
            categoryID: category.id,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 500)
                )
            ],
            inflows: []
        )
        let encoded = try JSONEncoder().encode(
            FinanceData(accounts: [account], categories: [category], transactions: [transaction])
        )
        var object = try XCTUnwrap(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
        object.removeValue(forKey: "attachments")
        object.removeValue(forKey: "attentionState")
        object.removeValue(forKey: "reconciliations")
        object.removeValue(forKey: "loans")
        object.removeValue(forKey: "managedLegacyLoanAccountIDs")
        var accounts = try XCTUnwrap(object["accounts"] as? [[String: Any]])
        accounts[0].removeValue(forKey: "isArchived")
        object["accounts"] = accounts
        var categories = try XCTUnwrap(object["categories"] as? [[String: Any]])
        categories[0].removeValue(forKey: "isArchived")
        object["categories"] = categories
        var transactions = try XCTUnwrap(object["transactions"] as? [[String: Any]])
        transactions[0].removeValue(forKey: "attachmentIDs")
        object["transactions"] = transactions

        let legacyData = try JSONSerialization.data(withJSONObject: object)
        let decoded = try JSONDecoder().decode(FinanceData.self, from: legacyData)

        XCTAssertFalse(decoded.accounts[0].isArchived)
        XCTAssertFalse(decoded.categories[0].isArchived)
        XCTAssertEqual(decoded.transactions[0].attachmentIDs, [])
        XCTAssertEqual(decoded.attachments, [])
        XCTAssertEqual(decoded.attentionState.dismissedIDs, [])
        XCTAssertEqual(decoded.reconciliations, [:])
        XCTAssertEqual(decoded.loans, [])
        XCTAssertEqual(decoded.managedLegacyLoanAccountIDs, [])
    }

    func testManagedLegacyLoanConversionKeepsHistoryAndCountsBalanceOnce() throws {
        let cash = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 10_000)
        )
        let legacyLoanAccount = Account(
            name: "Old loan account",
            type: .loan,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 10_000)
        )
        let historicalTransaction = LedgerTransaction(
            note: "Old loan payment",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(
                accountID: legacyLoanAccount.id,
                money: Money(currency: .usd, minorUnits: 2_000)
            )],
            inflows: [MoneyMovement(
                accountID: cash.id,
                money: Money(currency: .usd, minorUnits: 2_000)
            )]
        )
        let firstLoan = Loan(
            counterparty: "Lender A",
            direction: .borrowed,
            currency: .usd,
            startingAmount: Money(currency: .usd, minorUnits: 3_000),
            legacyAccountID: legacyLoanAccount.id
        )
        let secondLoan = Loan(
            counterparty: "Lender B",
            direction: .borrowed,
            currency: .usd,
            startingAmount: Money(currency: .usd, minorUnits: 5_000),
            legacyAccountID: legacyLoanAccount.id
        )

        var converted = FinanceData(
            accounts: [cash, legacyLoanAccount],
            categories: [],
            transactions: [historicalTransaction],
            loans: [firstLoan, secondLoan],
            managedLegacyLoanAccountIDs: [legacyLoanAccount.id]
        )
        converted.accounts[1].isArchived = true
        converted.accounts[1].includeInTotals = false

        XCTAssertNil(FinanceDataValidator.validate(converted))
        XCTAssertEqual(converted.transactions, [historicalTransaction])

        let index = LedgerIndex(data: converted)
        XCTAssertEqual(index.balance(for: legacyLoanAccount).minorUnits, 8_000)
        XCTAssertEqual(index.loanBalance(for: .usd).minorUnits, 0)
        XCTAssertEqual(index.borrowedLoanBalance(for: .usd).minorUnits, 8_000)
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 12_000)
        XCTAssertEqual(financeNetExpenseAmount(historicalTransaction, currency: .usd, in: converted), 0)

        let encoded = try JSONEncoder().encode(converted)
        XCTAssertEqual(try JSONDecoder().decode(FinanceData.self, from: encoded), converted)
    }

    func testLoanFundingChangesAssetAndLiabilityBalancesWithoutIncomeOrExpense() throws {
        let fundingDate = Date(timeIntervalSince1970: 1_760_000_000)
        let cash = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 10_000)
        )
        let lentFundingID = UUID()
        let borrowedFundingID = UUID()
        let lentLoan = Loan(
            counterparty: "Friend",
            direction: .lent,
            currency: .usd,
            startingAmount: Money(currency: .usd, minorUnits: 5_000),
            startedAt: fundingDate,
            settlementAccountID: cash.id,
            fundingTransactionID: lentFundingID
        )
        let borrowedLoan = Loan(
            counterparty: "Bank",
            direction: .borrowed,
            currency: .usd,
            startingAmount: Money(currency: .usd, minorUnits: 2_000),
            startedAt: fundingDate,
            settlementAccountID: cash.id,
            fundingTransactionID: borrowedFundingID
        )
        let lentFunding = LedgerTransaction(
            id: lentFundingID,
            date: fundingDate,
            note: "Loan to Friend",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(
                accountID: cash.id,
                money: Money(currency: .usd, minorUnits: 4_000)
            )],
            inflows: [],
            loanID: lentLoan.id,
            loanActivity: .funding,
            loanPrincipalAmount: Money(currency: .usd, minorUnits: 4_000)
        )
        let borrowedFunding = LedgerTransaction(
            id: borrowedFundingID,
            date: fundingDate,
            note: "Loan from Bank",
            kind: .transfer,
            categoryID: nil,
            outflows: [],
            inflows: [MoneyMovement(accountID: cash.id, money: borrowedLoan.startingAmount)],
            loanID: borrowedLoan.id,
            loanActivity: .funding,
            loanPrincipalAmount: borrowedLoan.startingAmount
        )
        let data = FinanceData(
            accounts: [cash],
            categories: [],
            transactions: [lentFunding, borrowedFunding],
            loans: [lentLoan, borrowedLoan]
        )

        XCTAssertNil(FinanceDataValidator.validate(data))
        let index = LedgerIndex(data: data)
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 8_000)
        XCTAssertEqual(index.lentLoanBalance(for: .usd).minorUnits, 5_000)
        XCTAssertEqual(index.borrowedLoanBalance(for: .usd).minorUnits, 2_000)
        XCTAssertEqual(
            index.availableBalance(for: .usd).minorUnits
                + index.lentLoanBalance(for: .usd).minorUnits
                - index.borrowedLoanBalance(for: .usd).minorUnits,
            11_000
        )
        XCTAssertEqual(
            financeNetExpenseAmount(lentFunding, currency: .usd, in: data)
                + financeNetExpenseAmount(borrowedFunding, currency: .usd, in: data),
            0
        )
        XCTAssertTrue(data.transactions.allSatisfy { $0.kind == .transfer })
    }

    func testExpenseLoanSplitKeepsOnePaymentAndExcludesPrincipalFromSpending() throws {
        let date = Date(timeIntervalSince1970: 1_760_000_000)
        let cash = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 15_000)
        )
        let category = LedgerCategory(name: "Dining")
        let borrower = LoanContact(name: "Sam")
        let transactionID = UUID()
        let principal = Money(currency: .usd, minorUnits: 2_000)
        let loan = Loan(
            counterparty: borrower.name,
            counterpartyContactID: borrower.id,
            direction: .lent,
            currency: .usd,
            startingAmount: principal,
            startedAt: date,
            settlementAccountID: cash.id,
            fundingTransactionID: transactionID
        )
        let transaction = LedgerTransaction(
            id: transactionID,
            date: date,
            note: "Dinner",
            kind: .expense,
            categoryID: category.id,
            outflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 10_000))],
            inflows: [],
            loanID: loan.id,
            loanActivity: .funding,
            loanFundingMethod: .expenseSplit,
            loanPrincipalAmount: principal
        )
        let budget = LedgerBudget(
            categoryID: category.id,
            currency: .usd,
            monthlyLimit: Money(currency: .usd, minorUnits: 12_000),
            startedAt: date
        )
        let data = FinanceData(
            accounts: [cash],
            categories: [category],
            transactions: [transaction],
            loans: [loan],
            loanContacts: [borrower],
            budgets: [budget]
        )
        let restored = try JSONDecoder().decode(FinanceData.self, from: JSONEncoder().encode(data))
        XCTAssertEqual(restored.transactions, [transaction])
        XCTAssertNil(FinanceDataValidator.validate(restored))

        let index = LedgerIndex(data: restored)
        let month = try XCTUnwrap(Calendar.current.dateInterval(of: .month, for: date))
        XCTAssertEqual(index.balance(for: cash).minorUnits, 5_000)
        XCTAssertEqual(index.lentLoanBalance(for: .usd), principal)
        XCTAssertEqual(index.netExpenseAmount(transaction, currency: .usd), 8_000)
        XCTAssertEqual(index.budgetSpent(budget, interval: month).minorUnits, 8_000)
        XCTAssertEqual(financeBudgetSpent(budget, in: restored, interval: month).minorUnits, 8_000)

        var invalid = restored
        invalid.transactions[0].inflows = [
            MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 8_000))
        ]
        XCTAssertNotNil(FinanceDataValidator.validate(invalid))
    }

    func testPartialAndFullLoanPaymentsKeepDueDateAndExchangeRateLinked() throws {
        let startDate = Date(timeIntervalSince1970: 1_760_000_000)
        let dueDate = Date(timeIntervalSince1970: 1_762_592_000)
        let usdCash = Account(
            name: "USD cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 100_000)
        )
        let eurBank = Account(
            name: "Euro bank",
            type: .bankAccount,
            currency: .eur,
            openingBalance: Money(currency: .eur, minorUnits: 0)
        )
        let fundingID = UUID()
        let loanID = UUID()
        let originalAmount = Money(currency: .usd, minorUnits: 5_000)
        let funding = LedgerTransaction(
            id: fundingID,
            date: startDate,
            note: "Loan to Alex",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: usdCash.id, money: originalAmount)],
            inflows: [],
            loanID: loanID,
            loanActivity: .funding,
            loanPrincipalAmount: originalAmount
        )
        let loan = Loan(
            id: loanID,
            counterparty: "Alex",
            direction: .lent,
            currency: .usd,
            startingAmount: originalAmount,
            startedAt: startDate,
            dueDate: dueDate,
            settlementAccountID: usdCash.id,
            fundingTransactionID: fundingID
        )
        let euroToDollar = ExchangeRate(
            baseCurrency: .eur,
            quoteCurrency: .usd,
            quoteUnitsPerBaseUnit: try XCTUnwrap(Decimal(string: "1.1111111111"))
        )
        let firstPaymentID = UUID()
        let firstPaymentTransaction = LedgerTransaction(
            date: startDate.addingTimeInterval(86_400),
            note: "Loan collection from Alex",
            kind: .transfer,
            categoryID: nil,
            outflows: [],
            inflows: [MoneyMovement(
                accountID: eurBank.id,
                money: Money(currency: .eur, minorUnits: 1_800)
            )],
            exchangeRate: euroToDollar,
            loanID: loanID,
            loanPaymentID: firstPaymentID,
            loanActivity: .payment,
            loanPrincipalAmount: Money(currency: .usd, minorUnits: 2_000)
        )
        let firstPayment = LoanPayment(
            id: firstPaymentID,
            date: firstPaymentTransaction.date,
            amount: Money(currency: .usd, minorUnits: 2_000),
            transactionID: firstPaymentTransaction.id
        )
        var partiallyPaidLoan = loan
        partiallyPaidLoan.payments = [firstPayment]
        var partialData = FinanceData(
            accounts: [usdCash, eurBank],
            categories: [],
            transactions: [funding, firstPaymentTransaction],
            loans: [partiallyPaidLoan],
            exchangeRates: [euroToDollar]
        )

        XCTAssertNil(FinanceDataValidator.validate(partialData))
        XCTAssertEqual(partiallyPaidLoan.outstandingAmount.minorUnits, 3_000)
        XCTAssertEqual(partiallyPaidLoan.dueDate, dueDate)
        XCTAssertEqual(
            financeConvertedMinorUnits(
                firstPaymentTransaction.inflows[0].money,
                to: .usd,
                using: firstPaymentTransaction.exchangeRate
            ),
            2_000
        )

        var overpaidLoan = partiallyPaidLoan
        overpaidLoan.payments[0].amount = Money(currency: .usd, minorUnits: 5_001)
        var overpaidPaymentTransaction = firstPaymentTransaction
        overpaidPaymentTransaction.loanPrincipalAmount = overpaidLoan.payments[0].amount
        var overpaidData = partialData
        overpaidData.loans = [overpaidLoan]
        overpaidData.transactions[1] = overpaidPaymentTransaction
        XCTAssertNotNil(FinanceDataValidator.validate(overpaidData))

        let finalPaymentID = UUID()
        let finalPaymentDate = startDate.addingTimeInterval(172_800)
        let finalPaymentTransaction = LedgerTransaction(
            date: finalPaymentDate,
            note: "Loan collection from Alex",
            kind: .transfer,
            categoryID: nil,
            outflows: [],
            inflows: [MoneyMovement(
                accountID: usdCash.id,
                money: Money(currency: .usd, minorUnits: 3_000)
            )],
            loanID: loanID,
            loanPaymentID: finalPaymentID,
            loanActivity: .payment,
            loanPrincipalAmount: Money(currency: .usd, minorUnits: 3_000)
        )
        let finalPayment = LoanPayment(
            id: finalPaymentID,
            date: finalPaymentDate,
            amount: Money(currency: .usd, minorUnits: 3_000),
            transactionID: finalPaymentTransaction.id
        )
        partiallyPaidLoan.payments.append(finalPayment)
        partialData.loans = [partiallyPaidLoan]
        partialData.transactions.append(finalPaymentTransaction)

        XCTAssertNil(FinanceDataValidator.validate(partialData))
        XCTAssertEqual(partiallyPaidLoan.outstandingAmount.minorUnits, 0)
        XCTAssertTrue(partiallyPaidLoan.isSettled)
        XCTAssertEqual(partiallyPaidLoan.dueDate, dueDate)
        XCTAssertEqual(partialData.transactions.count, 3)
        XCTAssertEqual(partiallyPaidLoan.payments.count, 2)

        let backup = try LedgerBackupCodec.encodeBundle(partialData, attachmentData: [:])
        XCTAssertEqual(try LedgerBackupCodec.decodeBundle(backup).data, partialData)
    }

    func testAttentionStateRoundTripsWithFinanceData() throws {
        let data = FinanceData(
            accounts: [],
            categories: [],
            transactions: [],
            attentionState: FinanceAttentionState(
                dismissedIDs: ["over-budget", "uncategorized-expenses"]
            )
        )

        let encoded = try JSONEncoder().encode(data)
        let decoded = try JSONDecoder().decode(FinanceData.self, from: encoded)

        XCTAssertEqual(decoded.attentionState.dismissedIDs, data.attentionState.dismissedIDs)
    }

    func testReconciliationStateRoundTripsWithFinanceData() throws {
        let accountID = UUID()
        let reconciliation = AccountReconciliation(
            lastReconciledAt: Date(timeIntervalSince1970: 1_700_000_000),
            difference: Money(currency: .usd, minorUnits: 125)
        )
        let data = FinanceData(
            accounts: [],
            categories: [],
            transactions: [],
            reconciliations: [accountID: reconciliation]
        )

        let encoded = try JSONEncoder().encode(data)
        let decoded = try JSONDecoder().decode(FinanceData.self, from: encoded)

        XCTAssertEqual(decoded.reconciliations[accountID], reconciliation)
    }

    func testSameCurrencyTransferMustBalance() {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let destination = Account(
            name: "Bank",
            type: .bankAccount,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let transaction = LedgerTransaction(
            note: "Unbalanced",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 100))],
            inflows: [MoneyMovement(accountID: destination.id, money: Money(currency: .usd, minorUnits: 90))]
        )
        let data = FinanceData(accounts: [account, destination], categories: [], transactions: [])

        XCTAssertEqual(
            FinanceTransactionValidator.validate(transaction, in: data),
            .unbalancedTransfer
        )
    }

    func testArchivedAccountsCannotBeUsedForNewTransactions() {
        let account = Account(
            name: "Old cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0),
            isArchived: true
        )
        let transaction = LedgerTransaction(
            note: "Expense",
            kind: .expense,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 100))],
            inflows: []
        )
        let data = FinanceData(accounts: [account], categories: [], transactions: [])

        XCTAssertEqual(
            FinanceTransactionValidator.validate(transaction, in: data),
            .archivedMovementAccount
        )
    }

    func testSimpleTransferRequiresDifferentAccountsWhenSaved() {
        let source = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let destination = Account(
            name: "Bank",
            type: .bankAccount,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let amount = Money(currency: .usd, minorUnits: 100)
        let sameAccount = LedgerTransaction(
            note: "Transfer",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: source.id, money: amount)],
            inflows: [MoneyMovement(accountID: source.id, money: amount)]
        )
        let data = FinanceData(accounts: [source, destination], categories: [], transactions: [sameAccount])
        var differentAccounts = sameAccount
        differentAccounts.inflows = [MoneyMovement(accountID: destination.id, money: amount)]

        XCTAssertNil(FinanceDataValidator.validate(data))
        XCTAssertEqual(
            FinanceTransactionValidator.validate(sameAccount, in: data, requireDistinctTransferAccounts: true),
            .sameTransferAccount
        )
        XCTAssertNil(FinanceTransactionValidator.validate(differentAccounts, in: data, requireDistinctTransferAccounts: true))
    }

    func testMissingAttachmentReferenceIsRejected() {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let transaction = LedgerTransaction(
            note: "Receipt",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 100)
                )
            ],
            inflows: [],
            attachmentIDs: [UUID()]
        )
        let data = FinanceData(accounts: [account], categories: [], transactions: [])

        XCTAssertEqual(
            FinanceTransactionValidator.validate(transaction, in: data),
            .missingAttachment
        )
    }

    func testDataValidatorRejectsMissingTransactionAccount() {
        let transaction = LedgerTransaction(
            note: "Broken import",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: UUID(),
                    money: Money(currency: .usd, minorUnits: 100)
                )
            ],
            inflows: []
        )
        let data = FinanceData(accounts: [], categories: [], transactions: [transaction])

        XCTAssertEqual(
            FinanceDataValidator.validate(data),
            .invalidTransaction(index: 0, error: .missingMovementAccount)
        )
    }

    func testDataValidatorRejectsCategoryCyclesAndDuplicateIDs() {
        let categoryID = UUID()
        let first = LedgerCategory(id: categoryID, name: "First", parentID: nil)
        let second = LedgerCategory(name: "Second", parentID: categoryID)
        var cyclicFirst = first
        cyclicFirst.parentID = second.id
        let cyclicData = FinanceData(
            accounts: [],
            categories: [cyclicFirst, second],
            transactions: []
        )

        XCTAssertEqual(
            FinanceDataValidator.validate(cyclicData),
            .categoryCycle("First")
        )

        let duplicate = LedgerCategory(id: categoryID, name: "Duplicate")
        let duplicateData = FinanceData(
            accounts: [],
            categories: [first, duplicate],
            transactions: []
        )
        XCTAssertEqual(
            FinanceDataValidator.validate(duplicateData),
            .duplicateIDs("categories")
        )
    }

    func testExpenseSpendingSubtractsReturnedMoney() {
        let category = LedgerCategory(name: "Food")
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 5_000)
        )
        let transaction = LedgerTransaction(
            note: "Lunch",
            kind: .expense,
            categoryID: category.id,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 2_000)
                )
            ],
            inflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 500)
                )
            ]
        )
        let data = FinanceData(
            accounts: [account],
            categories: [category],
            transactions: [transaction]
        )

        XCTAssertEqual(
            financeNetExpenseAmount(transaction, currency: .usd, in: data),
            1_500
        )
        let budget = LedgerBudget(
            categoryID: category.id,
            currency: .usd,
            monthlyLimit: Money(currency: .usd, minorUnits: 5_000)
        )
        XCTAssertEqual(financeBudgetSpent(budget, in: data).minorUnits, 1_500)
    }

    func testExcludedCategoryDoesNotCountInExpenseTotals() {
        let category = LedgerCategory(name: "Modified balance", includeInTotals: false)
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let transaction = LedgerTransaction(
            note: "Adjustment",
            kind: .expense,
            categoryID: category.id,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 1_000))],
            inflows: []
        )
        let data = FinanceData(accounts: [account], categories: [category], transactions: [transaction])

        XCTAssertEqual(financeNetExpenseAmount(transaction, currency: .usd, in: data), 0)
    }

    func testBackupBundleFileTypeMatchesExportedExtension() throws {
        let contentType = PocketLedgerBackupBundleDocument.contentType
        XCTAssertTrue(contentType.conforms(to: .data))
        XCTAssertEqual(contentType.preferredFilenameExtension, "pocketledger")
        XCTAssertEqual(try XCTUnwrap(UTType(filenameExtension: "pocketledger")), contentType)
        XCTAssertEqual(PocketLedgerBackupBundleDocument.readableContentTypes, [contentType])
    }

    func testPhysicalAssetTrackingSurvivesBackupRoundTripsAndRepeatMerge() throws {
        let date = Date(timeIntervalSince1970: 1_700_000_000)
        let sale = MetalSale(
            date: date, enteredAt: date, weightGrams: 5,
            proceeds: Money(currency: .usd, minorUnits: 40_000),
            cost: Money(currency: .usd, minorUnits: 25_000)
        )
        let purchase = MetalPurchase(
            metal: .gold, description: "Gold bars", date: date, enteredAt: date,
            quantity: 2, weightPerItem: 10, unit: .grams, purity: Decimal(string: "0.999")!,
            totalCost: Money(currency: .usd, minorUnits: 100_000), sales: [sale],
            previousOpeningBalance: Money(currency: .usd, minorUnits: 0)
        )
        let pricing = MetalPriceSetting(metal: .gold, mode: .manual, manualPricePerGram: 80, asOf: date)
        let tracking = AccountTracking(metalPurchases: [purchase], metalPricing: [pricing])
        let account = Account(
            name: "Gold", type: .physicalAsset, currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0), tracking: tracking
        )
        let quote = MetalQuote(
            metal: .gold, usdPricePerTroyOunce: 2_400, marketDate: date,
            fetchedAt: date, nextRefreshAt: date.addingTimeInterval(3600)
        )
        let ledger = FinanceData(accounts: [account], categories: [], transactions: [], metalQuotes: [quote])
        XCTAssertNil(FinanceDataValidator.validate(ledger))
        let json = try LedgerBackupCodec.encode(ledger)
        XCTAssertEqual(try LedgerBackupCodec.decode(json).data, ledger)
        let bundle = try LedgerBackupCodec.encodeBundle(ledger, attachmentData: [:])
        XCTAssertEqual(try LedgerBackupCodec.decodeBundle(bundle).data, ledger)

        var olderPurchase = purchase
        olderPurchase.sales = []
        var merged = AccountTracking(metalPurchases: [olderPurchase])
        merged.merge(tracking)
        XCTAssertEqual(merged, tracking)
        merged.merge(tracking)
        XCTAssertEqual(merged, tracking)

        var invalid = ledger
        invalid.accounts[0].tracking?.metalPurchases[0].sales.append(sale)
        XCTAssertEqual(FinanceDataValidator.validate(invalid), .invalidAssetTracking(account.name))

        var legacy = try XCTUnwrap(JSONSerialization.jsonObject(with: json) as? [String: Any])
        var legacyData = try XCTUnwrap(legacy["data"] as? [String: Any])
        var legacyAccount = try XCTUnwrap((legacyData["accounts"] as? [[String: Any]])?.first)
        legacyAccount.removeValue(forKey: "tracking")
        legacyData["accounts"] = [legacyAccount]
        legacyData.removeValue(forKey: "metalQuotes")
        legacy["data"] = legacyData
        let decodedLegacy = try LedgerBackupCodec.decode(JSONSerialization.data(withJSONObject: legacy))
        XCTAssertNil(decodedLegacy.data.accounts.first?.tracking)
        XCTAssertTrue(decodedLegacy.data.metalQuotes.isEmpty)
    }

    func testLegacyLoanContactsSurviveBackupRoundTrip() throws {
        let contact = LoanContact(name: "Saved contact")
        let loan = Loan(
            counterparty: contact.name, counterpartyContactID: contact.id,
            direction: .lent, currency: .usd,
            startingAmount: Money(currency: .usd, minorUnits: 10_000),
            startedAt: Date(timeIntervalSince1970: 1_700_000_000)
        )
        let ledger = FinanceData(accounts: [], categories: [], transactions: [], loans: [loan], loanContacts: [contact])
        let encoded = try LedgerBackupCodec.encodeBundle(ledger, attachmentData: [:])
        XCTAssertEqual(try LedgerBackupCodec.decodeBundle(encoded).data, ledger)
    }

    func testImportedMetalHoldingsRetainValueAndGainsAfterSale() throws {
        let date = Date(timeIntervalSince1970: 1_700_000_000)
        let asset = Account(name: "Gold", type: .physicalAsset, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 0))
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 0))
        let purchase = MetalPurchase(
            metal: .gold, description: "Imported gold", date: date,
            quantity: 2, weightPerItem: 10, unit: .grams, purity: Decimal(string: "0.75")!,
            totalCost: Money(currency: .usd, minorUnits: 100_000)
        )
        var ledger = try FinanceAssetTracking.addPurchase(
            in: FinanceData(accounts: [asset, cash], categories: [], transactions: []),
            accountID: asset.id, purchase: purchase, fundingAccountID: nil, reconcileOpeningBalance: false
        )
        ledger.accounts[0].tracking?.metalPricing = [
            MetalPriceSetting(metal: .gold, mode: .manual, manualPricePerGram: 80, asOf: date)
        ]
        let restored = try LedgerBackupCodec.decodeBundle(LedgerBackupCodec.encodeBundle(ledger, attachmentData: [:])).data
        let index = LedgerIndex(data: restored)
        XCTAssertNil(FinanceAssetTracking.validationError(in: restored))
        XCTAssertEqual(index.balance(for: restored.accounts[0]).minorUnits, 100_000)
        XCTAssertEqual(index.valuation(for: restored.accounts[0]).minorUnits, 120_000)
        XCTAssertEqual(index.availableBalance(for: .usd).minorUnits, 120_000)
        XCTAssertEqual(FinanceAssetTracking.gainLoss(account: restored.accounts[0], recordedBalance: index.balance(for: restored.accounts[0]), data: restored)?.minorUnits, 20_000)

        let sold = try FinanceAssetTracking.sell(
            in: restored, accountID: asset.id, purchaseID: purchase.id, weightGrams: 5,
            proceeds: Money(currency: .usd, minorUnits: 40_000), date: date, destinationAccountID: cash.id
        )
        let holding = try XCTUnwrap(sold.accounts[0].tracking?.metalPurchases.first)
        XCTAssertEqual(holding.remainingWeightGrams, 15)
        XCTAssertEqual(holding.remainingCost.minorUnits, 75_000)
        XCTAssertEqual(holding.sales.first?.gain.minorUnits, 15_000)
        XCTAssertEqual(LedgerIndex(data: sold).valuation(for: sold.accounts[0]).minorUnits, 90_000)
        XCTAssertEqual(LedgerIndex(data: sold).availableBalance(for: .usd).minorUnits, 130_000)
        XCTAssertNil(FinanceAssetTracking.validationError(in: sold))
        XCTAssertEqual(FinanceAssetTracking.gainLoss(account: sold.accounts[0], recordedBalance: LedgerIndex(data: sold).balance(for: sold.accounts[0]), data: sold)?.minorUnits, 30_000)
        var unpriced = sold
        unpriced.accounts[0].tracking?.metalPricing = []
        XCTAssertNil(FinanceAssetTracking.gainLoss(account: unpriced.accounts[0], recordedBalance: LedgerIndex(data: unpriced).balance(for: unpriced.accounts[0]), data: unpriced))
        let undone = try FinanceAssetTracking.undoLatest(in: sold, accountID: asset.id)
        XCTAssertEqual(LedgerIndex(data: undone).availableBalance(for: .usd).minorUnits, 120_000)
    }

    func testFundedMetalPurchaseMovesPrincipalWithoutRecordingExpense() throws {
        let date = Date(timeIntervalSince1970: 1_700_000_000)
        let asset = Account(name: "Gold", type: .physicalAsset, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 0))
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 100_000))
        let purchase = MetalPurchase(metal: .gold, description: "Purchase", date: date, quantity: 1, weightPerItem: 10, unit: .grams, purity: 1, totalCost: Money(currency: .usd, minorUnits: 40_000))
        let funded = try FinanceAssetTracking.addPurchase(in: FinanceData(accounts: [asset, cash], categories: [], transactions: []), accountID: asset.id, purchase: purchase, fundingAccountID: cash.id, reconcileOpeningBalance: false)
        XCTAssertEqual(funded.transactions.map(\.kind), [.transfer])
        XCTAssertEqual(LedgerIndex(data: funded).balance(for: funded.accounts[0]).minorUnits, 40_000)
        XCTAssertEqual(LedgerIndex(data: funded).balance(for: funded.accounts[1]).minorUnits, 60_000)
        XCTAssertEqual(LedgerIndex(data: funded).availableBalance(for: .usd).minorUnits, 100_000)
        XCTAssertNil(FinanceAssetTracking.validationError(in: funded))
    }

    func testInvestmentTotalGainIncludesRealizedAndUnrealizedAmounts() throws {
        let date = Date(timeIntervalSince1970: 1_700_000_000)
        let account = Account(name: "Investment", type: .investment, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 100_000))
        let valued = try FinanceAssetTracking.updateInvestment(in: FinanceData(accounts: [account], categories: [], transactions: []), accountID: account.id, amount: Money(currency: .usd, minorUnits: 20_000), date: date, confirmRecordedBalance: true)
        let realized = try FinanceAssetTracking.realizeInvestment(in: valued, accountID: account.id, amount: Money(currency: .usd, minorUnits: 5_000), date: date)
        XCTAssertEqual(realized.accounts[0].tracking?.unrealizedMinorUnits, 15_000)
        XCTAssertEqual(FinanceAssetTracking.gainLoss(account: realized.accounts[0], recordedBalance: LedgerIndex(data: realized).balance(for: realized.accounts[0]), data: realized)?.minorUnits, 20_000)
    }

    func testProtectedBackupsDecryptBeforeLedgerDecoding() throws {
        let key = SymmetricKey(size: .bits256)
        let ledger = FinanceData(accounts: [], categories: [], transactions: [])
        for contentType in [ProtectedBackupContentType.bundle, .json] {
            let plaintext = try contentType == .bundle
                ? LedgerBackupCodec.encodeBundle(ledger, attachmentData: [:])
                : LedgerBackupCodec.encode(ledger)
            let sealedData = try XCTUnwrap(AES.GCM.seal(plaintext, using: key).combined)
            let envelope: [String: Any] = [
                "format": "pocket-ledger-protected-backup",
                "version": 1,
                "algorithm": "AES-GCM",
                "keyIdentifier": "aes-gcm-key-v1",
                "contentType": contentType.rawValue,
                "sealedData": sealedData.base64EncodedString()
            ]
            let bytes = try JSONSerialization.data(withJSONObject: envelope)
            let decoded = try XCTUnwrap(ProtectedLedgerBackupCodec.decodeIfProtected(bytes, using: key))
            XCTAssertEqual(decoded.contentType, contentType)
            XCTAssertEqual(decoded.data, plaintext)
            switch contentType {
            case .bundle:
                XCTAssertEqual(try LedgerBackupCodec.decodeBundle(decoded.data).data, ledger)
            case .json:
                XCTAssertEqual(try LedgerBackupCodec.decode(decoded.data).data, ledger)
            }
            XCTAssertThrowsError(try ProtectedLedgerBackupCodec.decodeIfProtected(bytes, using: SymmetricKey(size: .bits256)))
            var unsupported = envelope
            unsupported["version"] = 99
            XCTAssertThrowsError(try ProtectedLedgerBackupCodec.decodeIfProtected(
                JSONSerialization.data(withJSONObject: unsupported), using: key
            ))
        }
        XCTAssertNil(try ProtectedLedgerBackupCodec.decodeIfProtected(LedgerBackupCodec.encode(ledger), using: key))
        XCTAssertThrowsError(try ProtectedLedgerBackupCodec.decodeIfProtected(
            Data("{\"format\":\"pocket-ledger-protected-backup\"}".utf8), using: key
        ))
    }

    func testBackupBundleRoundTripsAttachmentBytes() throws {
        let attachment = LedgerAttachment(
            fileName: "receipt.jpg",
            contentType: "image/jpeg",
            relativePath: "receipt-id.jpg"
        )
        let data = FinanceData(
            accounts: [],
            categories: [],
            transactions: [],
            attachments: [attachment]
        )
        let bytes = Data([0x01, 0x02, 0x03])

        let encoded = try LedgerBackupCodec.encodeBundle(
            data,
            attachmentData: [attachment.id: bytes]
        )
        let decoded = try LedgerBackupCodec.decodeBundle(encoded)

        let decodedAttachment = try XCTUnwrap(decoded.data.attachments.first)
        XCTAssertEqual(decodedAttachment.id, attachment.id)
        XCTAssertEqual(decodedAttachment.fileName, attachment.fileName)
        XCTAssertEqual(decodedAttachment.contentType, attachment.contentType)
        XCTAssertEqual(decodedAttachment.relativePath, attachment.relativePath)
        XCTAssertEqual(decoded.attachments.first?.data, bytes)
    }

    func testUnsupportedBackupBundleVersionIsRejected() throws {
        let encoded = try LedgerBackupCodec.encodeBundle(
            FinanceData(accounts: [], categories: [], transactions: []),
            attachmentData: [:]
        )
        var object = try XCTUnwrap(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
        object["version"] = 99
        let unsupported = try JSONSerialization.data(withJSONObject: object)

        XCTAssertThrowsError(try LedgerBackupCodec.decodeBundle(unsupported))
        XCTAssertThrowsError(try LedgerBackupCodec.decodeBundle(Data("not a backup".utf8)))
    }

    func testMoneyParsingUsesCurrencyMinorUnits() {
        XCTAssertEqual(
            Money.parse("12.50", currency: .usd, locale: Locale(identifier: "en_US_POSIX")),
            .some(Money(currency: .usd, minorUnits: 1_250))
        )
        XCTAssertEqual(
            Money.parse("125000", currency: .lbp, locale: Locale(identifier: "en_US_POSIX")),
            .some(Money(currency: .lbp, minorUnits: 125_000))
        )
    }

    func testExchangeRateInputUsesTheActiveLocaleAndRejectsInvalidGrouping() {
        let french = Locale(identifier: "fr_FR")
        let english = Locale(identifier: "en_US")
        let rate = Decimal(5) / Decimal(4)
        XCTAssertEqual(ExchangeRate.parseInput("1,25", locale: french), rate)
        XCTAssertEqual(ExchangeRate.parseInput("1.25", locale: english), rate)
        XCTAssertEqual(ExchangeRate.parseInput("1,250.5", locale: english), Decimal(2501) / Decimal(2))
        XCTAssertNil(ExchangeRate.parseInput("1,25", locale: english))
        XCTAssertNil(ExchangeRate.parseInput("1,25 EUR", locale: french))
        XCTAssertNil(ExchangeRate.parseInput("0", locale: french))

        let reciprocal = Decimal(11) / Decimal(1_000_000)
        XCTAssertEqual(ExchangeRate.parseInput(ExchangeRate.formattedInput(reciprocal, locale: french), locale: french), reciprocal)
    }

    func testMoneyDisplayFormattingIsLocaleAwareAndExportsRemainStable() {
        let money = Money(currency: .usd, minorUnits: 1_250)

        XCTAssertTrue(
            money.formatted(locale: Locale(identifier: "en_US_POSIX")).contains("12.50")
        )
        XCTAssertTrue(
            money.formatted(locale: Locale(identifier: "de_DE")).contains(",50")
        )
        XCTAssertEqual(money.stableFormatted, "$12.50")
        XCTAssertEqual(
            Money.parse("1.234,50", currency: .usd, locale: Locale(identifier: "de_DE")),
            Money(currency: .usd, minorUnits: 123_450)
        )
    }

    func testCurrencyInputFormattingUsesGroupingAndCurrencyFractionDigits() {
        let locale = Locale(identifier: "en_US_POSIX")

        XCTAssertEqual(
            LedgerCurrency.usd.formattedInput("858464886", locale: locale),
            "858,464,886.00"
        )
        XCTAssertEqual(
            LedgerCurrency.lbp.formattedInput("858464886", locale: locale),
            "858,464,886"
        )
        XCTAssertEqual(
            LedgerCurrency.eur.formattedInput("12.5", locale: locale),
            "12.50"
        )
        XCTAssertEqual(LedgerCurrency.usd.formattedInput("", locale: locale), "")
    }

    func testMoneyRecastPreservesDisplayedNumericAmount() {
        XCTAssertEqual(
            Money(currency: .usd, minorUnits: 1_000).recast(to: .lbp),
            Money(currency: .lbp, minorUnits: 10)
        )
        XCTAssertEqual(
            Money(currency: .lbp, minorUnits: 10).recast(to: .usd),
            Money(currency: .usd, minorUnits: 1_000)
        )
    }

    func testSkippedCSVRowKeepsItsSourceLineAfterBlankAndMultilineRows() throws {
        let csv = "Date,Amount,Account,Note\r\n2026-09-06,10,Cash,\"First\r\nSecond\"\r\n\r\n2026-09-07,invalid,Cash,Skipped"
        let document = try FinanceImportParser.parse(url: URL(fileURLWithPath: "import.csv"), data: Data(csv.utf8))
        let table = try XCTUnwrap(document.preferredTable)
        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: nil,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: .empty
        )

        XCTAssertEqual(result.importedRows, 1)
        XCTAssertEqual(result.skippedRows, 1)
        let skipped = try XCTUnwrap(result.skippedRowDetails.first)
        XCTAssertEqual(skipped.sourceRow, 5)
        XCTAssertFalse(skipped.reason.isEmpty)
    }

    func testImportInfersCurrencyAndAccountTypeFromAccountName() throws {
        let table = ImportedTable(
            id: "accounts",
            name: "Accounts",
            columns: ["Date", "Amount", "Account"],
            rows: [["2026-09-06", "10", "EUR Savings"]]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: nil,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: FinanceData(accounts: [], categories: [], transactions: [])
        )

        let account = try XCTUnwrap(result.data.accounts.first)
        XCTAssertEqual(account.currency, .eur)
        XCTAssertEqual(account.type, .bankAccount)
    }

    func testImportInfersPreciousMetalAccountsAsPhysicalAssets() throws {
        let table = ImportedTable(
            id: "assets",
            name: "Assets",
            columns: ["Date", "Amount", "Account", "Account Type"],
            rows: [
                ["2026-09-06", "10", "Gold", "Good"],
                ["2026-09-07", "20", "Silver coins", "Silver"]
            ]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: nil,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true,
                accountSuggestions: [
                    ImportAccountCandidate.key(for: "Gold"): ImportAccountSuggestion(
                        type: .investment,
                        currency: .usd
                    ),
                    ImportAccountCandidate.key(for: "Silver coins"): ImportAccountSuggestion(
                        type: .bankAccount,
                        currency: .usd
                    )
                ]
            ),
            existing: FinanceData(accounts: [], categories: [], transactions: [])
        )

        let accountTypes = Dictionary(uniqueKeysWithValues: result.data.accounts.map { ($0.name, $0.type) })
        XCTAssertEqual(accountTypes["Gold"], .physicalAsset)
        XCTAssertEqual(accountTypes["Silver coins"], .physicalAsset)
    }

    func testImportUsesAccountSuggestionWhenMappedValuesAreMissing() throws {
        let table = ImportedTable(
            id: "accounts",
            name: "Accounts",
            columns: ["Date", "Amount", "Account"],
            rows: [["2026-09-06", "10", "Emergency Reserve"]]
        )
        let accountName = "Emergency Reserve"

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: nil,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true,
                accountSuggestions: [
                    ImportAccountCandidate.key(for: accountName): ImportAccountSuggestion(
                        type: .bankAccount,
                        currency: .eur
                    )
                ]
            ),
            existing: FinanceData(accounts: [], categories: [], transactions: [])
        )

        let account = try XCTUnwrap(result.data.accounts.first)
        XCTAssertEqual(account.name, accountName)
        XCTAssertEqual(account.type, .bankAccount)
        XCTAssertEqual(account.currency, .eur)
        XCTAssertEqual(
            result.data.transactions.first?.outflows.first?.money,
            Money(currency: .eur, minorUnits: 1_000)
        )
    }

    func testImportExplicitAccountValuesOverrideAccountSuggestion() throws {
        let table = ImportedTable(
            id: "accounts",
            name: "Accounts",
            columns: ["Date", "Amount", "Account", "Currency", "Account Type"],
            rows: [["2026-09-06", "10", "Emergency Reserve", "LBP", "Cash"]]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: nil,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true,
                accountSuggestions: [
                    ImportAccountCandidate.key(for: "Emergency Reserve"): ImportAccountSuggestion(
                        type: .loan,
                        currency: .eur
                    )
                ]
            ),
            existing: FinanceData(accounts: [], categories: [], transactions: [])
        )

        let account = try XCTUnwrap(result.data.accounts.first)
        XCTAssertEqual(account.type, .cash)
        XCTAssertEqual(account.currency, .lbp)
    }

    func testImportAccountCandidatesCombineSourceAndDestinationAccountsForOneBatch() {
        let table = ImportedTable(
            id: "transfers",
            name: "Transfers",
            columns: [
                "Date", "Amount", "Account", "Destination Account",
                "Currency", "Destination Currency", "Account Type", "Destination Account Type"
            ],
            rows: [
                ["2026-09-06", "10", "Wallet", "Savings", "USD", "EUR", "Cash", "Bank account"],
                ["2026-09-07", "15", "wallet", "Savings", "USD", "EUR", "Cash", "Bank account"]
            ]
        )
        let mapping: [ImportField: String?] = [
            .account: "Account",
            .destinationAccount: "Destination Account",
            .currency: "Currency",
            .destinationCurrency: "Destination Currency",
            .accountType: "Account Type",
            .destinationAccountType: "Destination Account Type"
        ]

        let candidates = FinanceImportBuilder.accountImportCandidates(
            table: table,
            mapping: mapping
        )

        XCTAssertEqual(candidates.map(\.name), ["Savings", "Wallet"])
        XCTAssertEqual(candidates.first { ImportAccountCandidate.key(for: $0.name) == "wallet" }?.observedCurrencies, ["USD"])
        XCTAssertEqual(candidates.first { ImportAccountCandidate.key(for: $0.name) == "savings" }?.observedCurrencies, ["EUR"])
    }

    func testImportReusesMatchingAccountNameBeforeCreatingDuplicate() throws {
        let account = Account(
            name: "Wallet",
            type: .cash,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 0)
        )
        let table = ImportedTable(
            id: "accounts",
            name: "Accounts",
            columns: ["Date", "Amount", "Account"],
            rows: [["2026-09-06", "10", "Wallet"]]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: nil,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: FinanceData(accounts: [account], categories: [], transactions: [])
        )

        XCTAssertTrue(result.data.accounts.isEmpty)
        XCTAssertEqual(result.data.transactions.first?.outflows.first?.accountID, account.id)
        XCTAssertEqual(result.data.transactions.first?.outflows.first?.money, Money(currency: .lbp, minorUnits: 10))
    }

    func testAccountCurrencyMigrationUpdatesOpeningBalanceAndTransactions() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 1_000)
        )
        let transaction = LedgerTransaction(
            note: "Lunch",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 1_000)
                )
            ],
            inflows: []
        )

        let migrated = FinanceAccountCurrencyMigration.migrating(
            FinanceData(accounts: [account], categories: [], transactions: [transaction]),
            accountID: account.id,
            from: .usd,
            to: .lbp
        )

        XCTAssertEqual(migrated.accounts.first?.currency, .lbp)
        XCTAssertEqual(migrated.accounts.first?.openingBalance, Money(currency: .lbp, minorUnits: 10))
        XCTAssertEqual(
            migrated.transactions.first?.outflows.first?.money,
            Money(currency: .lbp, minorUnits: 10)
        )
        XCTAssertNil(FinanceDataValidator.validate(migrated))
    }

    func testAccountCurrencyMigrationUsesTransactionExchangeRate() throws {
        let account = Account(
            name: "LBP Cash",
            type: .cash,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 0)
        )
        let rate = ExchangeRate(
            baseCurrency: .lbp,
            quoteCurrency: .usd,
            quoteUnitsPerBaseUnit: try XCTUnwrap(Decimal(string: "0.000073059"))
        )
        let transaction = LedgerTransaction(
            note: "January 3 expense",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .lbp, minorUnits: 273_750)
                )
            ],
            inflows: [],
            exchangeRate: rate
        )

        let migrated = FinanceAccountCurrencyMigration.migrating(
            FinanceData(accounts: [account], categories: [], transactions: [transaction]),
            accountID: account.id,
            from: .lbp,
            to: .usd
        )

        XCTAssertEqual(
            migrated.transactions.first?.outflows.first?.money,
            Money(currency: .usd, minorUnits: 2_000)
        )
        XCTAssertNil(migrated.transactions.first?.exchangeRate)
        XCTAssertEqual(
            financeNetExpenseAmount(
                try XCTUnwrap(migrated.transactions.first),
                currency: .usd,
                in: migrated
            ),
            2_000
        )
        XCTAssertNil(FinanceDataValidator.validate(migrated))
    }

    func testAccountCurrencyMigrationRepairsNegativeImportedMovement() throws {
        let account = Account(
            name: "LBP Cash",
            type: .cash,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 0)
        )
        let rate = ExchangeRate(
            baseCurrency: .lbp,
            quoteCurrency: .usd,
            quoteUnitsPerBaseUnit: try XCTUnwrap(Decimal(string: "0.000073059"))
        )
        let transaction = LedgerTransaction(
            note: "Imported LBP expense",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .lbp, minorUnits: -273_750)
                )
            ],
            inflows: [],
            exchangeRate: rate
        )

        let migrated = FinanceAccountCurrencyMigration.migrating(
            FinanceData(accounts: [account], categories: [], transactions: [transaction]),
            accountID: account.id,
            from: .lbp,
            to: .usd
        )

        XCTAssertEqual(
            migrated.transactions.first?.outflows.first?.money,
            Money(currency: .usd, minorUnits: 2_000)
        )
        XCTAssertNil(FinanceDataValidator.validate(migrated))
    }

    func testAccountCurrencyMigrationPreservesForeignCurrencyMovements() throws {
        let account = Account(
            name: "USD Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let rate = ExchangeRate(
            baseCurrency: .lbp,
            quoteCurrency: .eur,
            quoteUnitsPerBaseUnit: try XCTUnwrap(Decimal(string: "0.0000105"))
        )
        let transaction = LedgerTransaction(
            note: "Foreign payment",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .lbp, minorUnits: 273_750)
                )
            ],
            inflows: [],
            exchangeRate: rate
        )

        let migrated = FinanceAccountCurrencyMigration.migrating(
            FinanceData(accounts: [account], categories: [], transactions: [transaction]),
            accountID: account.id,
            from: .usd,
            to: .eur
        )

        XCTAssertEqual(migrated.transactions.first?.outflows.first?.money, transaction.outflows.first?.money)
        XCTAssertEqual(migrated.transactions.first?.exchangeRate, rate)
        XCTAssertNil(FinanceDataValidator.validate(migrated))
    }

    func testImportReviewDropsUnusedCreatedRecordsAndKeepsCategoryAncestors() {
        let usedAccount = Account(
            name: "Imported cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let unusedAccount = Account(
            name: "Unused account",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let root = LedgerCategory(name: "Living")
        let child = LedgerCategory(name: "Food", parentID: root.id)
        let unusedCategory = LedgerCategory(name: "Unused")
        let transaction = LedgerTransaction(
            note: "Lunch",
            kind: .expense,
            categoryID: child.id,
            outflows: [
                MoneyMovement(
                    accountID: usedAccount.id,
                    money: Money(currency: .usd, minorUnits: 500)
                )
            ],
            inflows: []
        )

        let prepared = FinanceImportReview.removingUnusedCreatedRecords(
            from: FinanceData(
                accounts: [usedAccount, unusedAccount],
                categories: [root, child, unusedCategory],
                transactions: [transaction]
            )
        )

        XCTAssertEqual(prepared.accounts.map(\.id), [usedAccount.id])
        XCTAssertEqual(Set(prepared.categories.map(\.id)), Set([root.id, child.id]))
    }

    func testImportReviewKeepsExplicitlyArchivedUnreferencedAccounts() {
        let archivedAccount = Account(
            name: "Old gold account",
            type: .physicalAsset,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0),
            isArchived: true
        )
        let prepared = FinanceImportReview.removingUnusedCreatedRecords(
            from: FinanceData(accounts: [archivedAccount], categories: [], transactions: [])
        )

        XCTAssertEqual(prepared.accounts.map(\.id), [archivedAccount.id])
    }

    func testArchivedHistoricalAccountRemainsValidAndIsExcludedFromActiveChoices() {
        let archivedAccount = Account(
            name: "Historical silver",
            type: .physicalAsset,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0),
            isArchived: true
        )
        let transaction = LedgerTransaction(
            note: "Historical sale",
            kind: .income,
            categoryID: nil,
            outflows: [],
            inflows: [MoneyMovement(accountID: archivedAccount.id, money: Money(currency: .usd, minorUnits: 1_000))]
        )
        let data = FinanceData(accounts: [archivedAccount], categories: [], transactions: [transaction])

        XCTAssertNil(FinanceDataValidator.validate(data))
        XCTAssertNil(FinanceTransactionValidator.validate(transaction, in: data, allowArchivedReferences: true))
        XCTAssertTrue(data.accounts.filter { !$0.isArchived }.isEmpty)
    }

    func testImportWizardDraftPreservesStateAcrossStepsAndDiscardsStagedData() {
        let document = ImportedDocument(
            fileName: "ledger.csv",
            format: .delimited,
            tables: [
                ImportedTable(
                    id: "rows",
                    name: "Rows",
                    columns: ["Date", "Amount"],
                    rows: [["2026-09-01", "10"]]
                )
            ]
        )
        var draft = ImportDraft(
            document: document,
            existing: FinanceData(accounts: [], categories: [], transactions: []),
            rememberedRules: ImportStoredRules()
        )
        draft.setMapping(.date, to: "Date")
        draft.setMapping(.amount, to: "Amount")
        let mappingBeforeNavigation = draft.mapping
        draft.step = .defaults
        draft.step = .organize
        draft.step = .defaults

        XCTAssertEqual(draft.mapping, mappingBeforeNavigation)
        XCTAssertEqual(draft.step, .defaults)

        draft.importedData = FinanceData(accounts: [], categories: [], transactions: [])
        draft.discard()
        XCTAssertEqual(draft.step, .source)
        XCTAssertNil(draft.importedData)
        XCTAssertNil(draft.result)
    }

    func testImportWizardBulkAccountOperationsRecastArchiveAndMap() throws {
        let imported = Account(
            name: "Imported gold",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 1_000)
        )
        let target = Account(
            name: "Physical assets",
            type: .physicalAsset,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let transaction = LedgerTransaction(
            note: "Gold purchase",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: imported.id,
                    money: Money(currency: .usd, minorUnits: 500)
                )
            ],
            inflows: []
        )
        let document = ImportedDocument(
            fileName: "rows.csv",
            format: .delimited,
            tables: [ImportedTable(id: "rows", name: "Rows", columns: ["Date", "Amount"], rows: [])]
        )
        var draft = ImportDraft(
            document: document,
            existing: FinanceData(accounts: [target], categories: [], transactions: []),
            rememberedRules: ImportStoredRules()
        )
        draft.importedData = FinanceData(accounts: [imported], categories: [], transactions: [transaction])
        draft.selectedAccountIDs = [imported.id]

        _ = try draft.apply(.setType(.physicalAsset), existingAccounts: [target])
        _ = try draft.apply(.setCurrency(.eur), existingAccounts: [target])
        _ = try draft.apply(.setIncludeInTotals(false), existingAccounts: [target])
        _ = try draft.apply(.setArchived(true), existingAccounts: [target])

        let edited = try XCTUnwrap(draft.importedData?.accounts.first)
        XCTAssertEqual(edited.type, .physicalAsset)
        XCTAssertEqual(edited.currency, .eur)
        XCTAssertFalse(edited.includeInTotals)
        XCTAssertTrue(edited.isArchived)
        XCTAssertEqual(draft.importedData?.transactions.first?.outflows.first?.money.currency, .eur)

        var mappingDraft = draft
        mappingDraft.selectedAccountIDs = [imported.id]
        let usdImported = Account(
            id: imported.id,
            name: imported.name,
            type: imported.type,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 1_000)
        )
        mappingDraft.importedData = FinanceData(
            accounts: [usdImported],
            categories: [],
            transactions: [
                LedgerTransaction(
                    note: "Mapped",
                    kind: .expense,
                    categoryID: nil,
                    outflows: [MoneyMovement(accountID: imported.id, money: Money(currency: .usd, minorUnits: 500))],
                    inflows: []
                )
            ]
        )
        _ = try mappingDraft.apply(.mapToExisting(target.id), existingAccounts: [target])
        XCTAssertTrue(mappingDraft.importedData?.accounts.isEmpty == true)
        XCTAssertEqual(mappingDraft.importedData?.transactions.first?.outflows.first?.accountID, target.id)
        XCTAssertEqual(mappingDraft.remappedAccountCount, 1)

        let lbpImported = Account(
            name: "LBP account",
            type: .cash,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 0)
        )
        mappingDraft.importedData?.accounts = [usdImported, lbpImported]
        mappingDraft.selectedAccountIDs = [lbpImported.id, usdImported.id]
        XCTAssertThrowsError(try mappingDraft.apply(.mapToExisting(target.id), existingAccounts: [target])) { error in
            XCTAssertEqual(error as? ImportBulkMutationError, .mixedCurrencies)
        }
    }

    func testImportWizardBulkCategoryOperationsAndCreationToggleException() throws {
        let provisional = LedgerCategory(name: "Eating out")
        let unused = LedgerCategory(name: "Unused")
        let existing = LedgerCategory(name: "Food")
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let transaction = LedgerTransaction(
            note: "Lunch",
            kind: .expense,
            categoryID: provisional.id,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 500))],
            inflows: []
        )
        let document = ImportedDocument(
            fileName: "rows.csv",
            format: .delimited,
            tables: [ImportedTable(id: "rows", name: "Rows", columns: ["Date", "Amount"], rows: [])]
        )
        var draft = ImportDraft(
            document: document,
            existing: FinanceData(accounts: [account], categories: [existing], transactions: []),
            rememberedRules: ImportStoredRules()
        )
        draft.importedData = FinanceData(
            accounts: [account],
            categories: [provisional, unused],
            transactions: [transaction]
        )
        draft.selectedCategoryIDs = [provisional.id]
        _ = try draft.apply(.mapToExisting(existing.id), existingCategories: [existing])
        XCTAssertEqual(draft.importedData?.transactions.first?.categoryID, existing.id)
        XCTAssertFalse(draft.importedData?.categories.contains(where: { $0.id == provisional.id }) == true)

        draft.selectedCategoryIDs = [unused.id]
        _ = try draft.apply(.excludeUnused, existingCategories: [existing])
        XCTAssertFalse(draft.importedData?.categories.contains(where: { $0.id == unused.id }) == true)

        let archived = Account(
            name: "Historical gold",
            type: .physicalAsset,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0),
            isArchived: true
        )
        draft.importedData = FinanceData(accounts: [archived], categories: [], transactions: [])
        draft.createMissingAccounts = false
        XCTAssertNil(draft.creationPolicyError)
        XCTAssertEqual(draft.finalSummary?.archivedAccountCount, 1)

        let active = Account(
            name: "New cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        draft.importedData?.accounts.append(active)
        draft.importedData?.transactions.append(
            LedgerTransaction(
                note: "Active account",
                kind: .expense,
                categoryID: nil,
                outflows: [MoneyMovement(accountID: active.id, money: Money(currency: .usd, minorUnits: 100))],
                inflows: []
            )
        )
        XCTAssertNotNil(draft.creationPolicyError)
    }

    func testImportRuleStoreEncodesDecodesMatchesAndHandlesEmptyLegacyStorage() throws {
        let columns = ["When", "Value", "Wallet"]
        let mapping: [ImportField: String?] = [
            .date: "When",
            .amount: "Value",
            .account: "Wallet",
            .note: nil
        ]
        let rules = ImportRuleStore.remembering(
            mapping: mapping,
            explicitFields: [.date, .account, .note],
            columns: columns,
            accountRules: [
                ImportAccountRule(key: "gold", type: .physicalAsset, currency: .usd, isArchived: true)
            ],
            in: ImportStoredRules()
        )
        let decoded = ImportRuleStore.decoded(try ImportRuleStore.encoded(rules))
        XCTAssertEqual(decoded, rules)

        let applied = ImportRuleStore.applying(
            remembered: decoded,
            to: [:],
            columns: columns
        )
        XCTAssertEqual(applied[.date] ?? nil, "When")
        XCTAssertEqual(applied[.account] ?? nil, "Wallet")
        XCTAssertNil(applied[.amount] ?? nil)
        XCTAssertNil(
            ImportRuleStore.applying(
                remembered: decoded,
                to: [.note: "Notes"],
                columns: columns
            )[.note] ?? nil
        )
        XCTAssertEqual(ImportRuleStore.accountSuggestion(for: "Gold", in: decoded)?.type, .physicalAsset)
        XCTAssertTrue(ImportRuleStore.accountRule(for: "Gold", in: decoded)?.isArchived == true)

        let defaults = try XCTUnwrap(UserDefaults(suiteName: "ImportRuleStoreTests"))
        defaults.removePersistentDomain(forName: "ImportRuleStoreTests")
        XCTAssertEqual(ImportRuleStore.load(from: defaults), ImportStoredRules())
    }

    func testImportReviewDetectsLikelyDuplicateTransactions() {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let category = LedgerCategory(name: "Food")
        let transaction = LedgerTransaction(
            date: Date(timeIntervalSince1970: 1_700_000_000),
            note: "Lunch",
            kind: .expense,
            categoryID: category.id,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 1_250)
                )
            ],
            inflows: []
        )
        let existing = FinanceData(
            accounts: [account],
            categories: [category],
            transactions: [transaction]
        )
        let importedTransaction = LedgerTransaction(
            date: transaction.date,
            note: transaction.note,
            kind: transaction.kind,
            categoryID: category.id,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 1_250)
                )
            ],
            inflows: []
        )
        let imported = FinanceData(
            accounts: [account],
            categories: [category],
            transactions: [importedTransaction]
        )

        XCTAssertEqual(
            FinanceImportReview.duplicateTransactionIDs(in: imported, existing: existing),
            [importedTransaction.id]
        )
    }

    func testImportDefaultsUncategorizedExpensesToOther() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let table = ImportedTable(
            id: "expenses",
            name: "Expenses",
            columns: ["Date", "Type", "Amount", "Currency", "Account", "Category"],
            rows: [["2026-09-06", "Expense", "30", "USD", "Cash", ""]]
        )
        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: account.id,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: FinanceData(accounts: [account], categories: [], transactions: [])
        )

        let transaction = try XCTUnwrap(result.data.transactions.first)
        let category = try XCTUnwrap(result.data.categories.first)
        XCTAssertEqual(category.name, "Other")
        XCTAssertEqual(transaction.categoryID, category.id)
    }

    func testImportUsesReportingAmountToConvertLocalCurrencyMetrics() throws {
        let account = Account(
            name: "LBP Cash",
            type: .cash,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 0)
        )
        let table = ImportedTable(
            id: "money-manager-expense",
            name: "Money Manager",
            columns: [
                "Date", "Type", "Amount", "Currency", "Reporting amount",
                "Reporting currency", "Account", "Category"
            ],
            rows: [[
                "2026-09-01", "Expense", "200000", "LBP", "2.24", "USD",
                "LBP Cash", "Food"
            ]]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: account.id,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: FinanceData(accounts: [account], categories: [], transactions: [])
        )

        let transaction = try XCTUnwrap(result.data.transactions.first)
        let rate = try XCTUnwrap(transaction.exchangeRate)
        XCTAssertEqual(transaction.outflows.first?.money, Money(currency: .lbp, minorUnits: 200_000))
        XCTAssertEqual(rate.baseCurrency, .lbp)
        XCTAssertEqual(rate.quoteCurrency, .usd)
        XCTAssertEqual(
            rate.quoteUnitsPerBaseUnit,
            try XCTUnwrap(Decimal(string: "0.0000112"))
        )
        let mergedData = FinanceData(
            accounts: [account] + result.data.accounts,
            categories: result.data.categories,
            transactions: result.data.transactions,
            exchangeRates: result.data.exchangeRates
        )
        XCTAssertEqual(financeNetExpenseAmount(transaction, currency: .lbp, in: mergedData), 200_000)
        XCTAssertEqual(financeNetExpenseAmount(transaction, currency: .usd, in: mergedData), 224)
    }

    func testImportPreservesExplicitPaymentCurrencyWhenAccountUsesAnotherCurrency() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 10_000)
        )
        let table = ImportedTable(
            id: "cross-currency-expense",
            name: "Expenses",
            columns: [
                "Date", "Type", "Amount", "Currency", "Reporting amount",
                "Reporting currency", "Account", "Category"
            ],
            rows: [[
                "2026-09-01", "Expense", "9000000", "LBP", "100", "USD",
                "Cash", "Food"
            ]]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: account.id,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: FinanceData(accounts: [account], categories: [], transactions: [])
        )

        let transaction = try XCTUnwrap(result.data.transactions.first)
        let movement = try XCTUnwrap(transaction.outflows.first)
        let rate = try XCTUnwrap(transaction.exchangeRate)
        XCTAssertEqual(movement.money, Money(currency: .lbp, minorUnits: 9_000_000))
        XCTAssertEqual(rate.baseCurrency, .lbp)
        XCTAssertEqual(rate.quoteCurrency, .usd)
        XCTAssertEqual(
            financeConvertedMinorUnits(
                movement.money,
                to: account.currency,
                using: rate
            ),
            10_000
        )

        let mergedData = FinanceData(
            accounts: [account],
            categories: result.data.categories,
            transactions: [transaction],
            exchangeRates: result.data.exchangeRates
        )
        XCTAssertNil(FinanceDataValidator.validate(mergedData))
        XCTAssertEqual(LedgerIndex(data: mergedData).balance(for: account).minorUnits, 0)
    }

    func testImportReviewFlagsAmountsOverOneThousandUSD() throws {
        let exactThreshold = LedgerTransaction(
            note: "Exactly one thousand",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: UUID(),
                    money: Money(currency: .usd, minorUnits: FinanceImportReview.suspiciousUSDMinorUnits)
                )
            ],
            inflows: []
        )
        let largeUSD = LedgerTransaction(
            note: "Large USD",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: UUID(),
                    money: Money(currency: .usd, minorUnits: 100_001)
                )
            ],
            inflows: []
        )
        let largeLBP = LedgerTransaction(
            note: "Large LBP",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: UUID(),
                    money: Money(currency: .lbp, minorUnits: 100_000_000)
                )
            ],
            inflows: [],
            exchangeRate: ExchangeRate(
                baseCurrency: .lbp,
                quoteCurrency: .usd,
                quoteUnitsPerBaseUnit: try XCTUnwrap(Decimal(string: "0.0000112"))
            )
        )

        let flagged = FinanceImportReview.suspiciousLargeAmountTransactionIDs(
            in: FinanceData(
                accounts: [],
                categories: [],
                transactions: [exactThreshold, largeUSD, largeLBP]
            )
        )

        XCTAssertFalse(flagged.contains(exactThreshold.id))
        XCTAssertTrue(flagged.contains(largeUSD.id))
        XCTAssertTrue(flagged.contains(largeLBP.id))
    }

    func testImportExcludesModifiedBalanceFromMetrics() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let table = ImportedTable(
            id: "money-manager-balance",
            name: "Money Manager",
            columns: ["Date", "Type", "Amount", "Currency", "Account", "Category"],
            rows: [["2026-09-03", "Expense Balance", "658.83", "USD", "Cash", "Modified Bal."]]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: account.id,
                defaultDestinationAccountID: nil,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: FinanceData(accounts: [account], categories: [], transactions: [])
        )

        let transaction = try XCTUnwrap(result.data.transactions.first)
        let category = try XCTUnwrap(result.data.categories.first)
        XCTAssertFalse(category.includeInTotals)
        let legacyCategory = LedgerCategory(name: "Modified Bal.")
        XCTAssertFalse(financeCategoryIncludedInTotals(legacyCategory.id, in: [legacyCategory]))
        let mergedData = FinanceData(
            accounts: [account] + result.data.accounts,
            categories: result.data.categories,
            transactions: result.data.transactions,
            exchangeRates: result.data.exchangeRates
        )
        XCTAssertEqual(financeNetExpenseAmount(transaction, currency: .usd, in: mergedData), 0)
    }

    func testImportAddsRateToCrossCurrencyTransfer() throws {
        let source = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let destination = Account(
            name: "Reserve",
            type: .bankAccount,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 0)
        )
        let table = ImportedTable(
            id: "transfers",
            name: "Transfers",
            columns: [
                "Date", "Type", "Amount", "Currency", "Account",
                "Destination Account", "Destination Amount", "Destination Currency"
            ],
            rows: [["2026-09-06", "Transfer", "100", "USD", "Cash", "Reserve", "9000000", "LBP"]]
        )
        let existing = FinanceData(accounts: [source, destination], categories: [], transactions: [])
        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: source.id,
                defaultDestinationAccountID: destination.id,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: existing
        )

        let transaction = try XCTUnwrap(result.data.transactions.first)
        let rate = try XCTUnwrap(transaction.exchangeRate)
        XCTAssertEqual(rate.baseCurrency, .usd)
        XCTAssertEqual(rate.quoteCurrency, .lbp)
        XCTAssertEqual(rate.quoteUnitsPerBaseUnit, 90_000)
        XCTAssertEqual(result.data.exchangeRates, [rate])
        XCTAssertNil(
            FinanceDataValidator.validate(
                FinanceData(
                    accounts: existing.accounts,
                    categories: [],
                    transactions: [transaction],
                    exchangeRates: result.data.exchangeRates
                )
            )
        )
    }

    func testImportConvertsDestinationCurrencyAmountForKnownSourceAccount() throws {
        let source = Account(
            name: "Whish",
            type: .bankAccount,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let destination = Account(
            name: "LBP Cash",
            type: .cash,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 0)
        )
        let rate = ExchangeRate(
            baseCurrency: .usd,
            quoteCurrency: .lbp,
            quoteUnitsPerBaseUnit: 90_000
        )
        let table = ImportedTable(
            id: "transfers",
            name: "Transfers",
            columns: [
                "Date", "Type", "Amount", "Currency", "Account",
                "Destination Account", "Destination Amount", "Destination Currency"
            ],
            rows: [[
                "2026-09-06", "Transfer", "9000000", "LBP", "Whish",
                "LBP Cash", "9000000", "LBP"
            ]]
        )
        let existing = FinanceData(
            accounts: [source, destination],
            categories: [],
            transactions: [],
            exchangeRates: [rate]
        )

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: source.id,
                defaultDestinationAccountID: destination.id,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: existing
        )

        let transaction = try XCTUnwrap(result.data.transactions.first)
        XCTAssertEqual(
            transaction.outflows.first?.money,
            Money(currency: .usd, minorUnits: 10_000)
        )
        XCTAssertEqual(
            transaction.inflows.first?.money,
            Money(currency: .lbp, minorUnits: 9_000_000)
        )
        XCTAssertEqual(transaction.exchangeRate, rate)
        XCTAssertNil(
            FinanceDataValidator.validate(
                FinanceData(
                    accounts: existing.accounts,
                    categories: [],
                    transactions: [transaction],
                    exchangeRates: existing.exchangeRates
                )
            )
        )
    }

    func testImportRecastsDestinationMovementToResolvedAccountCurrency() throws {
        let source = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let destination = Account(
            name: "Reserve",
            type: .bankAccount,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let table = ImportedTable(
            id: "transfers",
            name: "Transfers",
            columns: [
                "Date", "Type", "Amount", "Currency", "Account",
                "Destination Account", "Destination Amount", "Destination Currency"
            ],
            rows: [["2026-09-06", "Transfer", "10", "USD", "Cash", "Reserve", "10", "LBP"]]
        )
        let existing = FinanceData(accounts: [source, destination], categories: [], transactions: [])

        let result = try FinanceImportBuilder.build(
            table: table,
            mapping: FinanceImportParser.suggestedMapping(columns: table.columns),
            options: ImportOptions(
                defaultKind: .expense,
                defaultCurrency: .usd,
                defaultAccountID: source.id,
                defaultDestinationAccountID: destination.id,
                createMissingAccounts: true,
                createMissingCategories: true
            ),
            existing: existing
        )

        let transaction = try XCTUnwrap(result.data.transactions.first)
        XCTAssertEqual(
            transaction.inflows.first?.money,
            Money(currency: .usd, minorUnits: 1_000)
        )
        XCTAssertNil(
            FinanceDataValidator.validate(
                FinanceData(
                    accounts: existing.accounts,
                    categories: [],
                    transactions: [transaction],
                    exchangeRates: result.data.exchangeRates
                )
            )
        )
    }

    func testRolloverCarriesUnusedPriorMonthAllowance() {
        let calendar = Calendar(identifier: .gregorian)
        let currentMonth = calendar.dateInterval(of: .month, for: .now)!
        let previousMonth = calendar.date(byAdding: .month, value: -1, to: currentMonth.start)!
        let category = LedgerCategory(name: "Food")
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .lbp,
            openingBalance: Money(currency: .lbp, minorUnits: 10_000)
        )
        let transaction = LedgerTransaction(
            date: calendar.date(byAdding: .day, value: 5, to: previousMonth)!,
            note: "Lunch",
            kind: .expense,
            categoryID: category.id,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .lbp, minorUnits: 300)
                )
            ],
            inflows: []
        )
        let data = FinanceData(
            accounts: [account],
            categories: [category],
            transactions: [transaction]
        )
        let budget = LedgerBudget(
            categoryID: category.id,
            currency: .lbp,
            monthlyLimit: Money(currency: .lbp, minorUnits: 1_000),
            rollover: true,
            startedAt: previousMonth
        )

        XCTAssertEqual(
            financeBudgetSpent(budget, in: data, interval: currentMonth).minorUnits,
            0
        )
        XCTAssertEqual(
            financeBudgetAllowance(budget, in: data, interval: currentMonth).minorUnits,
            1_700
        )
    }

    func testBudgetHistoryPreservesClosedMonthsAcrossEditsAndDeletion() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(secondsFromGMT: 0))
        let january = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 1, day: 5)))
        let januaryMonth = try XCTUnwrap(calendar.dateInterval(of: .month, for: january))
        let februaryMonth = try XCTUnwrap(calendar.dateInterval(of: .month, for: januaryMonth.end))
        let marchMonth = try XCTUnwrap(calendar.dateInterval(of: .month, for: februaryMonth.end))
        let category = LedgerCategory(name: "Food")
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 0))
        let budget = LedgerBudget(
            categoryID: category.id,
            currency: .usd,
            monthlyLimit: Money(currency: .usd, minorUnits: 5_000),
            rollover: true,
            startedAt: january
        )
        var data = FinanceData(
            accounts: [cash],
            categories: [category],
            transactions: [LedgerTransaction(
                date: january,
                note: "Groceries",
                kind: .expense,
                categoryID: category.id,
                outflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: 1_200))],
                inflows: []
            )],
            budgets: [budget]
        )
        let index = LedgerIndex(data: data, calendar: calendar)

        let encoded = try JSONEncoder().encode(data)
        var legacyFields = try XCTUnwrap(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
        legacyFields.removeValue(forKey: "budgetHistory")
        let legacy = try JSONDecoder().decode(FinanceData.self, from: JSONSerialization.data(withJSONObject: legacyFields))
        let januaryHistory = legacy.budgetMonths(for: januaryMonth, using: index, calendar: calendar)
        XCTAssertEqual(januaryHistory.first?.spent.minorUnits, 1_200)
        XCTAssertEqual(januaryHistory.first?.allowance.minorUnits, 5_000)
        XCTAssertEqual(legacy.budgetMonths(for: februaryMonth, using: index, calendar: calendar).first?.allowance.minorUnits, 8_800)

        data.archiveBudgetMonths(for: budget, before: februaryMonth.start, using: index, calendar: calendar)
        data.budgets[0].setLimit(Money(currency: .usd, minorUnits: 7_000), for: februaryMonth.start, calendar: calendar)
        XCTAssertEqual(data.budgetHistory, januaryHistory)
        XCTAssertEqual(data.budgetMonths(for: januaryMonth, using: index, calendar: calendar), januaryHistory)

        let februaryHistory = data.budgetMonths(for: februaryMonth, using: index, calendar: calendar)
        XCTAssertEqual(februaryHistory.first?.monthlyLimit?.minorUnits, 7_000)
        XCTAssertEqual(februaryHistory.first?.allowance.minorUnits, 10_800)
        let editedBudget = data.budgets[0]
        data.archiveBudgetMonths(for: editedBudget, before: marchMonth.start, using: index, calendar: calendar)
        data.budgets.removeAll()
        let restored = try JSONDecoder().decode(FinanceData.self, from: JSONEncoder().encode(data))
        XCTAssertEqual(restored.budgetHistory, januaryHistory + februaryHistory)
        XCTAssertEqual(restored.budgetMonths(for: februaryMonth, using: index, calendar: calendar), februaryHistory)
        XCTAssertTrue(restored.budgetMonths(for: marchMonth, using: index, calendar: calendar).isEmpty)
    }

    func testBudgetLimitChangesCarryForwardUntilTheNextEditedMonth() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(secondsFromGMT: 0))
        let december = try XCTUnwrap(calendar.date(from: DateComponents(year: 2025, month: 12, day: 1)))
        let january = try XCTUnwrap(calendar.date(byAdding: .month, value: 1, to: december))
        let february = try XCTUnwrap(calendar.date(byAdding: .month, value: 1, to: january))
        let march = try XCTUnwrap(calendar.date(byAdding: .month, value: 1, to: february))
        let april = try XCTUnwrap(calendar.date(byAdding: .month, value: 1, to: march))
        var budget = LedgerBudget(categoryID: UUID(), currency: .usd, monthlyLimit: Money(currency: .usd, minorUnits: 5_000))

        budget.setLimit(Money(currency: .usd, minorUnits: 8_000), for: march, calendar: calendar)
        budget.setLimit(Money(currency: .usd, minorUnits: 7_000), for: january, calendar: calendar)
        budget.setLimit(Money(currency: .usd, minorUnits: 6_500), for: january, calendar: calendar)

        let restored = try JSONDecoder().decode(LedgerBudget.self, from: JSONEncoder().encode(budget))
        let limits = [december, january, february, march, april].map { restored.limit(for: $0, calendar: calendar).minorUnits }
        XCTAssertEqual(limits, [5_000, 6_500, 6_500, 8_000, 8_000])
    }

    func testNonRolloverBudgetKeepsMonthlyLimit() {
        let category = LedgerCategory(name: "Food")
        let budget = LedgerBudget(
            categoryID: category.id,
            currency: .usd,
            monthlyLimit: Money(currency: .usd, minorUnits: 500),
            rollover: false
        )
        let data = FinanceData(
            accounts: [],
            categories: [category],
            transactions: []
        )

        XCTAssertEqual(
            financeBudgetAllowance(budget, in: data).minorUnits,
            500
        )
    }

    func testRolloverCarryIsConsumedByLaterOverspending() {
        let calendar = Calendar(identifier: .gregorian)
        let currentMonth = calendar.dateInterval(of: .month, for: .now)!
        let january = calendar.date(byAdding: .month, value: -2, to: currentMonth.start)!
        let february = calendar.date(byAdding: .month, value: -1, to: currentMonth.start)!
        let category = LedgerCategory(name: "Food")
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 10_000)
        )
        let transactions = [
            LedgerTransaction(
                date: calendar.date(byAdding: .day, value: 5, to: january)!,
                note: "January lunch",
                kind: .expense,
                categoryID: category.id,
                outflows: [
                    MoneyMovement(
                        accountID: account.id,
                        money: Money(currency: .usd, minorUnits: 500)
                    )
                ],
                inflows: []
            ),
            LedgerTransaction(
                date: calendar.date(byAdding: .day, value: 5, to: february)!,
                note: "February lunch",
                kind: .expense,
                categoryID: category.id,
                outflows: [
                    MoneyMovement(
                        accountID: account.id,
                        money: Money(currency: .usd, minorUnits: 1_300)
                    )
                ],
                inflows: []
            )
        ]
        let data = FinanceData(
            accounts: [account],
            categories: [category],
            transactions: transactions
        )
        let budget = LedgerBudget(
            categoryID: category.id,
            currency: .usd,
            monthlyLimit: Money(currency: .usd, minorUnits: 1_000),
            rollover: true,
            startedAt: january
        )

        XCTAssertEqual(financeBudgetAllowance(budget, in: data, interval: currentMonth).minorUnits, 1_200)
    }

    func testMonthlyScheduleAdvancesByOneMonth() {
        let date = Date(timeIntervalSince1970: 1_700_000_000)
        let next = ScheduleFrequency.monthly.nextDate(
            after: date,
            calendar: Calendar(identifier: .gregorian)
        )

        XCTAssertEqual(
            next,
            Calendar(identifier: .gregorian).date(byAdding: .month, value: 1, to: date)
        )
    }

    func testMonthlySchedulePreservesDayAnchorAcrossShortMonth() {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        let january31 = calendar.date(
            from: DateComponents(year: 2025, month: 1, day: 31, hour: 9)
        )!

        let february = ScheduleFrequency.monthly.nextDate(
            after: january31,
            calendar: calendar,
            monthlyDay: 31
        )!
        XCTAssertEqual(calendar.component(.day, from: february), 28)

        let march = ScheduleFrequency.monthly.nextDate(
            after: february,
            calendar: calendar,
            monthlyDay: 31
        )!
        XCTAssertEqual(calendar.component(.day, from: march), 31)

        let lastDayFebruary = ScheduleFrequency.monthly.nextDate(
            after: january31,
            calendar: calendar,
            monthlyRule: .lastDayOfMonth
        )!
        XCTAssertEqual(calendar.component(.day, from: lastDayFebruary), 28)
    }

    func testBudgetTotalsExcludeNestedBudgetsAndSeparateCurrencies() throws {
        let food = LedgerCategory(name: "Food")
        let lunch = LedgerCategory(name: "Lunch", parentID: food.id)
        let travel = LedgerCategory(name: "Travel")
        let index = LedgerIndex(data: FinanceData(accounts: [], categories: [food, lunch, travel], transactions: []))
        func usd(_ amount: Int64) -> Money { Money(currency: .usd, minorUnits: amount) }
        let eur = Money(currency: .eur, minorUnits: 500)
        let totals = BudgetTotal.totals([
            (food.id, "Food", usd(700), usd(900)),
            (lunch.id, "Food / Lunch", usd(200), usd(300)),
            (travel.id, "Travel", usd(50), usd(100)),
            (travel.id, "Travel", usd(50), usd(200)),
            (lunch.id, "Food / Lunch", eur, eur)
        ], index: index)
        XCTAssertEqual(totals.count, 2)
        let dollars = try XCTUnwrap(totals.first { $0.id == .usd })
        XCTAssertEqual(dollars.spent, usd(750))
        XCTAssertEqual(dollars.allowance, usd(1_200))
        XCTAssertTrue(dollars.includesSubcategories)
        XCTAssertEqual(totals.first { $0.id == .eur }?.spent, eur)
    }

    func testDashboardForecastCountsEveryScheduledOccurrenceInTheNextThirtyDays() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(secondsFromGMT: 0))
        let today = Date(timeIntervalSince1970: 1_700_000_000)
        let firstRun = try XCTUnwrap(calendar.date(byAdding: .day, value: 3, to: today))
        let account = Account(
            name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let weekly = ScheduledTransaction(
            nextRunDate: firstRun,
            frequency: .weekly,
            note: "Weekly groceries",
            kind: .expense,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 5_000))],
            inflows: []
        )
        let overdue = ScheduledTransaction(
            nextRunDate: today.addingTimeInterval(-60),
            frequency: .once,
            note: "Overdue",
            kind: .expense,
            categoryID: nil,
            outflows: weekly.outflows,
            inflows: []
        )
        let payday = ScheduledTransaction(
            nextRunDate: try XCTUnwrap(calendar.date(byAdding: .day, value: 2, to: firstRun)),
            frequency: .once,
            note: "Payday",
            kind: .income,
            categoryID: nil,
            outflows: [],
            inflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 25_000))]
        )
        let data = FinanceData(
            accounts: [account], categories: [], transactions: [], scheduledTransactions: [weekly, overdue, payday]
        )
        let snapshot = DashboardSnapshot.make(
            data: data, index: LedgerIndex(data: data), attentionItems: [], date: today, calendar: calendar
        )

        XCTAssertEqual(snapshot.scheduledEntryCounts, [.usd: 5])
        XCTAssertEqual(snapshot.scheduledChanges, [.usd: 5_000])
        XCTAssertEqual(snapshot.firstProjectedShortfalls, [.usd: firstRun])
    }

    func testLegacyScheduledTransactionDecodesMonthlyDefaults() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let schedule = ScheduledTransaction(
            nextRunDate: Date(timeIntervalSince1970: 1_700_000_000),
            frequency: .monthly,
            note: "Rent",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 1_000)
                )
            ],
            inflows: []
        )
        let encoded = try JSONEncoder().encode(schedule)
        var object = try XCTUnwrap(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
        object.removeValue(forKey: "monthlyRule")
        object.removeValue(forKey: "recurrenceDay")
        object.removeValue(forKey: "lastSkippedDate")
        let legacyData = try JSONSerialization.data(withJSONObject: object)

        let decoded = try JSONDecoder().decode(ScheduledTransaction.self, from: legacyData)
        XCTAssertEqual(decoded.monthlyRule, .dayOfMonth)
        XCTAssertEqual(
            decoded.recurrenceDay,
            Calendar.current.component(.day, from: schedule.nextRunDate)
        )
        XCTAssertNil(decoded.reminderTiming)
        XCTAssertNil(decoded.lastSkippedDate)
    }

    func testTemplateCreatesFreshTransactionAndMovementIDs() {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let transaction = LedgerTransaction(
            note: "Coffee",
            kind: .expense,
            categoryID: nil,
            outflows: [
                MoneyMovement(
                    accountID: account.id,
                    money: Money(currency: .usd, minorUnits: 500)
                )
            ],
            inflows: []
        )
        let template = LedgerTemplate(name: "Coffee", transaction: transaction)
        let copy = template.transactionTemplate

        XCTAssertNotEqual(copy.id, transaction.id)
        XCTAssertNotEqual(copy.outflows.first?.id, transaction.outflows.first?.id)
        XCTAssertEqual(copy.outflows.first?.accountID, account.id)
        XCTAssertEqual(copy.outflows.first?.money, transaction.outflows.first?.money)
    }

    func testTransactionDefaultsUseRememberedAccountAndPreserveUncategorizedEdits() throws {
        let firstAccount = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let rememberedAccount = Account(
            name: "Travel card",
            type: .bankAccount,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let rememberedCategory = LedgerCategory(name: "Food")
        let account = try XCTUnwrap(FinanceTransactionDefaults.primaryAccount(
            in: [firstAccount, rememberedAccount],
            sourceAccountID: nil,
            scheduledAccountID: nil,
            rememberedAccountID: rememberedAccount.id,
            preferredCurrency: .usd
        ))

        XCTAssertEqual(account.id, rememberedAccount.id)
        let uncategorized = LedgerTransaction(
            note: "Uncategorized purchase",
            kind: .expense,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: firstAccount.id, money: Money(currency: .usd, minorUnits: 250))],
            inflows: []
        )
        XCTAssertNil(FinanceTransactionDefaults.categoryID(
            sourceTransaction: uncategorized,
            scheduledTransaction: nil,
            rememberedCategoryID: rememberedCategory.id,
            activeCategories: [rememberedCategory]
        ))
        XCTAssertEqual(FinanceTransactionDefaults.categoryID(
            sourceTransaction: nil,
            scheduledTransaction: nil,
            rememberedCategoryID: rememberedCategory.id,
            activeCategories: [rememberedCategory]
        ), rememberedCategory.id)
    }

    func testTransactionListTotalsFollowFilterAndKeepValidPage() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let expense = LedgerTransaction(
            date: Date(timeIntervalSince1970: 1_700_000_001),
            note: "Lunch",
            kind: .expense,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 1_500))],
            inflows: []
        )
        let income = LedgerTransaction(
            date: Date(timeIntervalSince1970: 1_700_000_002),
            note: "Pay",
            kind: .income,
            categoryID: nil,
            outflows: [],
            inflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 2_500))],
            exchangeRate: ExchangeRate(
                baseCurrency: .usd,
                quoteCurrency: .lbp,
                quoteUnitsPerBaseUnit: Decimal(90_000)
            )
        )
        let transfer = LedgerTransaction(
            date: Date(timeIntervalSince1970: 1_700_000_003),
            note: "Move money",
            kind: .transfer,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 500))],
            inflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 500))]
        )
        let data = FinanceData(accounts: [account], categories: [], transactions: [expense, income, transfer])
        let index = LedgerIndex(data: data)
        let incomeSnapshot = TransactionListSnapshot.make(
            index: index,
            filter: .income,
            period: .all,
            quickFilter: .none,
            searchText: "",
            customStartDate: .distantPast,
            customEndDate: .distantFuture,
            page: 0,
            pageSize: 10
        )
        XCTAssertEqual(incomeSnapshot.incomeTotals[.usd], 2_500)
        XCTAssertEqual(
            incomeSnapshot.incomeTotals[.lbp],
            financeConvertedMinorUnits(
                income.inflows[0].money,
                to: .lbp,
                using: income.exchangeRate
            )
        )
        XCTAssertEqual(incomeSnapshot.expenseTotals[.usd], nil)

        let allSnapshot = TransactionListSnapshot.make(
            index: index,
            filter: .all,
            period: .all,
            quickFilter: .none,
            searchText: "",
            customStartDate: .distantPast,
            customEndDate: .distantFuture,
            page: 1,
            pageSize: 1
        )
        XCTAssertEqual(allSnapshot.expenseTotals[.usd], 1_500)
        XCTAssertEqual(allSnapshot.incomeTotals[.usd], 2_500)
        XCTAssertEqual(allSnapshot.displayedPage, 1)
        XCTAssertEqual(allSnapshot.pageTransactions.count, 1)

        let dashboard = DashboardSnapshot.make(
            data: data, index: index, attentionItems: [], date: income.date
        )
        XCTAssertEqual(dashboard.monthIncome, allSnapshot.incomeTotals)
        XCTAssertEqual(dashboard.monthExpenses, allSnapshot.expenseTotals)
        let expanded = allSnapshot.showingPage(0, pageSize: 3)
        let selection: Set<UUID> = [expense.id, income.id]
        XCTAssertEqual(incomeSnapshot.hiddenSelection(in: selection), [expense.id])
        XCTAssertEqual(allSnapshot.hiddenSelection(in: selection), [expense.id])
        XCTAssertTrue(expanded.hiddenSelection(in: selection).isEmpty)
        XCTAssertEqual(expanded.pageTransactions.map(\.id), [transfer.id, income.id, expense.id])
        XCTAssertEqual(expanded.expenseTotals, allSnapshot.expenseTotals)
        XCTAssertEqual(expanded.incomeTotals, allSnapshot.incomeTotals)

        let afterDelete = LedgerIndex(data: FinanceData(
            accounts: [account],
            categories: [],
            transactions: [expense, transfer]
        ))
        let retainedPage = TransactionListSnapshot.make(
            index: afterDelete,
            filter: .all,
            period: .all,
            quickFilter: .none,
            searchText: "",
            customStartDate: .distantPast,
            customEndDate: .distantFuture,
            page: 1,
            pageSize: 1
        )
        XCTAssertEqual(retainedPage.displayedPage, 1)
        XCTAssertEqual(retainedPage.pageTransactions.count, 1)
    }

    func testScheduleRecordUndoRestoresOnlyUnchangedRecords() throws {
        let account = Account(
            name: "Cash",
            type: .cash,
            currency: .usd,
            openingBalance: Money(currency: .usd, minorUnits: 0)
        )
        let previousSchedule = ScheduledTransaction(
            nextRunDate: Date(timeIntervalSince1970: 1_700_000_000),
            frequency: .once,
            note: "Rent",
            kind: .expense,
            categoryID: nil,
            outflows: [MoneyMovement(accountID: account.id, money: Money(currency: .usd, minorUnits: 50_000))],
            inflows: []
        )
        let now = Date(timeIntervalSince1970: 1_700_100_000)
        var recordedSchedule = previousSchedule
        recordedSchedule.isEnabled = false
        recordedSchedule.lastRunDate = now
        let transaction = previousSchedule.materializedTransaction(on: now)
        let receipt = ScheduleRecordUndoReceipt(
            transaction: transaction,
            previousSchedule: previousSchedule,
            recordedSchedule: recordedSchedule
        )
        let data = FinanceData(
            accounts: [account],
            categories: [],
            transactions: [transaction],
            scheduledTransactions: [recordedSchedule]
        )

        let restored = try XCTUnwrap(financeUndoScheduleRecord(receipt, in: data))
        XCTAssertTrue(restored.transactions.isEmpty)
        XCTAssertEqual(restored.scheduledTransactions, [previousSchedule])

        var changedSince = data
        changedSince.scheduledTransactions[0].note = "Updated rent"
        XCTAssertNil(financeUndoScheduleRecord(receipt, in: changedSince))

        changedSince = data
        changedSince.transactions[0].note = "Updated recorded rent"
        XCTAssertNil(financeUndoScheduleRecord(receipt, in: changedSince))
    }

    func testImportPreparationRejectsStaleInputsAndDropsStagedResults() {
        let table = ImportedTable(id: "transactions", name: "Transactions", columns: [], rows: [])
        let document = ImportedDocument(fileName: "ledger.csv", format: .delimited, tables: [table])
        var draft = ImportDraft(document: document, existing: .empty, rememberedRules: ImportStoredRules())
        let inputs = ImportPreparationInputs(draft: draft, ledgerRevision: 4)
        XCTAssertTrue(inputs.matches(draft, ledgerRevision: 4))
        var changedDraft = draft
        changedDraft.defaultKind = .income
        XCTAssertFalse(inputs.matches(changedDraft, ledgerRevision: 4))
        XCTAssertFalse(inputs.matches(draft, ledgerRevision: 5))

        draft.step = .organize
        draft.result = FinanceImportResult(data: .empty, importedRows: 1, skippedRowDetails: [], warnings: [])
        draft.importedData = .empty
        draft.duplicateTransactionIDs = [UUID()]

        draft.discardPreparedResults()

        XCTAssertNil(draft.result)
        XCTAssertNil(draft.importedData)
        XCTAssertTrue(draft.duplicateTransactionIDs.isEmpty)
    }

}
