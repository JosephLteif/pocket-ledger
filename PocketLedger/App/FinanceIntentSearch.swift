import AppIntents
import Combine
import CoreTransferable
import Foundation
import LedgerShared
import UniformTypeIdentifiers

@MainActor
final class FinanceIntentSearchRouter: ObservableObject {
    static let shared = FinanceIntentSearchRouter()

    struct SearchRequest: Equatable {
        let id: UUID
        let query: String
    }

    @Published private(set) var pendingSearch: SearchRequest?
    @Published private(set) var pendingTransactionKind: TransactionKind?
    @Published private(set) var pendingTemplateID: UUID?

    func showSearch(for query: String) {
        pendingSearch = SearchRequest(id: UUID(), query: query)
    }

    func showNewTransaction(kind: TransactionKind) {
        pendingTransactionKind = kind
    }

    func showTransactionTemplate(id: UUID) {
        pendingTemplateID = id
    }

    func consumePendingSearch() -> SearchRequest? {
        defer { pendingSearch = nil }
        return pendingSearch
    }

    func consumePendingTransactionKind() -> TransactionKind? {
        defer { pendingTransactionKind = nil }
        return pendingTransactionKind
    }

    func consumePendingTemplateID() -> UUID? {
        defer { pendingTemplateID = nil }
        return pendingTemplateID
    }
}

private func financeIntentNewTransactionKind(for query: String) -> TransactionKind? {
    let words = query.lowercased().split(whereSeparator: \.isWhitespace)
    guard let verb = words.first,
          ["add", "record", "log", "create"].contains(String(verb)) else {
        return nil
    }

    var objectIndex = 1
    while objectIndex < words.count,
          ["a", "an", "new"].contains(String(words[objectIndex])) {
        objectIndex += 1
    }
    guard objectIndex < words.count else { return nil }

    switch words[objectIndex] {
    case "transaction", "expense": return .expense
    case "income": return .income
    case "transfer": return .transfer
    default: return nil
    }
}

struct FinanceTransactionIntentValueQuery: IntentValueQuery {
    func values(for input: StringSearchCriteria) async throws -> [FinanceTransactionEntity] {
        let query = input.term.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else { return [] }

        let storage = FinanceStorage(context: "app-intent")
        guard storage.isPersistent else { return [] }

        let data = storage.load()
        guard !storage.isCorrupted else { return [] }

        let entities = data.transactions
            .sorted { $0.date > $1.date }
            .map { FinanceTransactionEntity(transaction: $0, data: data) }
        let candidates = entities.map {
            IntentSearchCandidate(
                id: $0.id.uuidString,
                entityType: "transaction",
                fields: financeIntentSearchFields(for: $0)
            )
        }
        let ranked = LedgerIntentQueries.shared.rankSearchResults(query: query, candidates: candidates, limit: 25)
        let entitiesByID = Dictionary(uniqueKeysWithValues: entities.map { ($0.id.uuidString, $0) })
        return ranked.compactMap { entitiesByID[$0.id] }
    }
}

struct FinanceAccountIntentValueQuery: IntentValueQuery {
    func values(for input: StringSearchCriteria) async throws -> [FinanceAccountEntity] {
        let query = input.term.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else { return [] }

        let storage = FinanceStorage(context: "app-intent")
        guard storage.isPersistent else { return [] }

        let data = storage.load()
        guard !storage.isCorrupted else { return [] }

        let entities = data.accounts
            .filter { !$0.isArchived }
            .map { account in
                FinanceAccountEntity(
                    account: account,
                    balance: financeAccountBalance(for: account, in: data)
                )
            }
        let candidates = entities.map {
            IntentSearchCandidate(
                id: $0.id.uuidString,
                entityType: "account",
                fields: [$0.name, $0.currency, $0.accountType, $0.balance]
            )
        }
        let ranked = LedgerIntentQueries.shared.rankSearchResults(query: query, candidates: candidates, limit: 10)
        let entitiesByID = Dictionary(uniqueKeysWithValues: entities.map { ($0.id.uuidString, $0) })
        return ranked.compactMap { entitiesByID[$0.id] }
    }
}

#if compiler(>=6.4)
@available(iOS 27.0, *)
@AppIntent(schema: .system.searchInApp)
#else
@available(iOS 17.0, *)
#endif
struct SearchPocketLedgerIntent: ShowInAppSearchResultsIntent {
    static let title: LocalizedStringResource = "Search Pocket Ledger"
    static let description = IntentDescription("Search saved accounts, categories, and transactions in Pocket Ledger.")
    static let searchScopes: [StringSearchScope] = [.general]
    static let openAppWhenRun = true

#if compiler(>=6.4)
    var criteria: StringSearchCriteria
#else
    @Parameter var criteria: StringSearchCriteria
#endif

    func perform() async throws -> some IntentResult {
        await MainActor.run {
            if let kind = financeIntentNewTransactionKind(for: criteria.term) {
                FinanceIntentSearchRouter.shared.showNewTransaction(kind: kind)
            } else {
                FinanceIntentSearchRouter.shared.showSearch(for: criteria.term)
            }
        }
        return .result()
    }
}

extension FinanceTransactionEntity: Transferable {
    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .plainText) { entity in
            let details = [
                "Transaction: \(entity.note.isEmpty ? entity.kind : entity.note)",
                "Type: \(entity.kind)",
                "Date: \(entity.date.formatted(date: .abbreviated, time: .shortened))",
                "Amount: \(entity.amount)",
                "Category: \(entity.category)",
                "Accounts: \(entity.accountNames)"
            ]
            return Data(details.joined(separator: "\n").utf8)
        }
    }
}

extension FinanceAccountEntity: Transferable {
    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .plainText) { entity in
            Data(
                "Account: \(entity.name)\nType: \(entity.accountType)\nBalance: \(entity.balance)"
                    .utf8
            )
        }
    }
}
