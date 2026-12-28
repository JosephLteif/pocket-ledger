import Foundation

enum FinanceTransactionDefaults {
    static func primaryAccount(
        in accounts: [Account],
        sourceAccountID: UUID?,
        scheduledAccountID: UUID?,
        rememberedAccountID: UUID?,
        preferredCurrency: LedgerCurrency?
    ) -> Account? {
        if let id = sourceAccountID ?? scheduledAccountID,
           let account = accounts.first(where: { $0.id == id }) {
            return account
        }
        if let rememberedAccountID,
           let account = accounts.first(where: {
               $0.id == rememberedAccountID
                   && !$0.isArchived
                   && (preferredCurrency == nil || $0.currency == preferredCurrency)
           }) {
            return account
        }
        return accounts.first { account in
            !account.isArchived && (preferredCurrency == nil || account.currency == preferredCurrency)
        }
    }

    static func categoryID(
        sourceTransaction: LedgerTransaction?,
        scheduledTransaction: ScheduledTransaction?,
        rememberedCategoryID: UUID?,
        activeCategories: [LedgerCategory]
    ) -> UUID? {
        if let sourceTransaction { return sourceTransaction.categoryID }
        if let scheduledTransaction { return scheduledTransaction.categoryID }
        return rememberedCategoryID.flatMap { id in activeCategories.first(where: { $0.id == id })?.id }
            ?? activeCategories.first(where: { $0.parentID != nil })?.id
            ?? activeCategories.first?.id
    }
}
