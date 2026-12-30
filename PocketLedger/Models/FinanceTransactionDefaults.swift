import Foundation
import LedgerShared

enum FinanceTransactionDefaults {
    static func primaryAccount(
        in accounts: [Account],
        sourceAccountID: UUID?,
        scheduledAccountID: UUID?,
        rememberedAccountID: UUID?,
        preferredCurrency: LedgerCurrency?
    ) -> Account? {
        let candidates = sharedAccounts(accounts)
        guard let accountID = LedgerStoreReducers.shared.defaultAccountId(
            sourceAccountId: sourceAccountID?.uuidString,
            scheduledAccountId: scheduledAccountID?.uuidString,
            rememberedAccountId: rememberedAccountID?.uuidString,
            preferredCurrency: preferredCurrency?.rawValue,
            accounts: candidates
        ) else { return nil }
        let resolvedCurrency = defaultCurrency(
            accountID: UUID(uuidString: accountID),
            fallbackCurrency: preferredCurrency,
            in: accounts
        )
        return accounts.first { $0.id.uuidString == accountID && $0.currency == resolvedCurrency }
    }

    static func defaultCurrency(
        accountID: UUID?,
        fallbackCurrency: LedgerCurrency?,
        in accounts: [Account]
    ) -> LedgerCurrency? {
        let rawCurrency = LedgerStoreReducers.shared.defaultCurrency(
            accountId: accountID?.uuidString,
            fallbackCurrency: fallbackCurrency?.rawValue,
            accounts: sharedAccounts(accounts)
        )
        return rawCurrency.flatMap(LedgerCurrency.init(rawValue:))
    }

    static func categoryID(
        sourceTransaction: LedgerTransaction?,
        scheduledTransaction: ScheduledTransaction?,
        rememberedCategoryID: UUID?,
        activeCategories: [LedgerCategory]
    ) -> UUID? {
        let categories = activeCategories.map {
            CategoryNode(
                id: $0.id.uuidString,
                name: $0.name,
                parentId: $0.parentID?.uuidString,
                includeInTotals: $0.includeInTotals,
                isArchived: $0.isArchived
            )
        }
        return LedgerStoreReducers.shared.defaultCategoryId(
            sourceTransactionPresent: sourceTransaction != nil,
            sourceCategoryId: sourceTransaction?.categoryID?.uuidString,
            scheduledTransactionPresent: scheduledTransaction != nil,
            scheduledCategoryId: scheduledTransaction?.categoryID?.uuidString,
            rememberedCategoryId: rememberedCategoryID?.uuidString,
            activeCategories: categories
        ).flatMap(UUID.init(uuidString:))
    }

    private static func sharedAccounts(_ accounts: [Account]) -> [TransactionDefaultAccount] {
        accounts.map {
            TransactionDefaultAccount(id: $0.id.uuidString, currency: $0.currency.rawValue, isArchived: $0.isArchived)
        }
    }
}
