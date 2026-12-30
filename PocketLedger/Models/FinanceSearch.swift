import Foundation
import LedgerShared

enum FinanceSearch {
    static func matches(_ account: Account, query: String, balance: Money?) -> Bool {
        let searchable = [
            account.name,
            account.type.displayName,
            account.currency.rawValue,
            balance?.formatted ?? "",
            account.isArchived ? "Archived" : "Active"
        ].joined(separator: " ")
        return LedgerSearch.shared.matches(query: query, fields: [searchable])
    }

    static func matches(_ category: LedgerCategory, query: String, index: LedgerIndex) -> Bool {
        let searchable = index.categoryPath(for: category.id)
        return LedgerSearch.shared.matches(query: query, fields: [searchable])
    }

    static func matches(
        _ transaction: LedgerTransaction,
        query: String,
        index: LedgerIndex,
        includeAmounts: Bool = true
    ) -> Bool {
        let searchable = searchableText(for: transaction, index: index, includeAmounts: includeAmounts)
        return LedgerSearch.shared.matches(query: query, fields: [searchable])
    }

    static func searchableText(
        for transaction: LedgerTransaction,
        index: LedgerIndex,
        includeAmounts: Bool = true
    ) -> String {
        let movements = transaction.outflows + transaction.inflows
        var searchable = [
            transaction.note,
            index.categoryPath(for: transaction.categoryID),
            transaction.kind.displayName,
            transaction.date.formatted(.dateTime.year().month().day())
        ]

        if transaction.loanActivity == .payment, let id = transaction.loanID, let loan = index.loan(with: id) {
            searchable.append("Loan settlement \(loan.counterparty)")
            if includeAmounts, let amount = transaction.loanPrincipalAmount {
                searchable.append(amount.formatted)
            }
        }

        searchable.append(contentsOf: movements.flatMap { movement in
            var details = [movement.money.currency.rawValue,
                           index.categoryPath(for: transaction.categoryID(for: movement))]
            if includeAmounts { details.append(movement.money.formatted) }
            if let account = index.account(with: movement.accountID) {
                details.append("\(account.name) \(account.type.displayName) \(account.currency.rawValue)")
            }
            return details
        })

        if includeAmounts, let amountDue = transaction.amountDue {
            searchable.append(amountDue.formatted)
        }
        if includeAmounts, let exchangeRate = transaction.exchangeRate {
            searchable.append(exchangeRate.summary)
        }
        if includeAmounts, let change = transaction.changeAdjustment {
            searchable.append(change.requested.formatted)
            searchable.append(change.actual.formatted)
        }

        return searchable.joined(separator: " ")
    }
}
