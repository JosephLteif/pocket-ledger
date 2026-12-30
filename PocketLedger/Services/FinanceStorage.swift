import Foundation
import SwiftData

final class FinanceStorage {
    static var appGroupIdentifier: String {
        Bundle.main.object(forInfoDictionaryKey: "PocketLedgerAppGroupIdentifier") as? String
            ?? Bundle.main.bundleIdentifier.map { "group.\($0)" }
            ?? "group.com.josephlteif.pocketledger"
    }

    static var urlScheme: String {
        Bundle.main.object(forInfoDictionaryKey: "PocketLedgerURLScheme") as? String ?? "pocketledger"
    }

    private enum StorageLocation: Equatable {
        case appGroup
        case local
        case unavailable
    }

    enum LoadStatus {
        case notLoaded
        case unavailable
        case empty
        case loaded
        case corrupted
    }

    private let modelContainer: ModelContainer?
    private let databaseURL: URL?
    private let payloadVersion: Int
    private let storageLocation: StorageLocation
    private let attachmentDirectory: URL?
    private let recoverySnapshotURL: URL?
    private(set) var loadStatus: LoadStatus = .notLoaded
    private(set) var saveConflict = false
    private(set) var checkpointFailed = false
    private var loadedSnapshot: (data: FinanceData, payload: Data)?

    private struct RecoveryAttachment: Codable {
        let id: UUID
        let data: Data
    }

    private struct RecoverySnapshot: Codable {
        let data: FinanceData
        let attachments: [RecoveryAttachment]
    }

    private static let usedAppGroupKey = "pocketLedger.hasUsedAppGroupStorage"

    convenience init(context _: String) {
        let files = FileManager.default
        let hasUsedAppGroup = UserDefaults.standard.bool(forKey: Self.usedAppGroupKey)
        self.init(
            groupDirectory: files.containerURL(forSecurityApplicationGroupIdentifier: Self.appGroupIdentifier),
            localDirectory: files.urls(for: .applicationSupportDirectory, in: .userDomainMask)
                .first?.appendingPathComponent("PocketLedger", isDirectory: true),
            allowLocalFallbackWithoutGroup: !hasUsedAppGroup
        )
        if isAppGroupAvailable {
            UserDefaults.standard.set(true, forKey: Self.usedAppGroupKey)
        }
    }

    init(
        groupDirectory: URL?,
        localDirectory: URL?,
        payloadVersion: Int = 1,
        allowLocalFallbackWithoutGroup: Bool = false
    ) {
        self.payloadVersion = payloadVersion
        let shared = groupDirectory?.appendingPathComponent("PocketLedger.sqlite")
        let local = localDirectory?.appendingPathComponent("PocketLedger.sqlite")
        // Only reopen a legacy local store after confirming the shared store is absent.
        // For installs that have never had an App Group container (such as sideloaded
        // builds without App Group provisioning), fall back to local Application Support.
        let selected: URL?
        do {
            if let shared, try !Self.databaseExists(at: shared),
               let local, try Self.databaseExists(at: local) {
                selected = local
            } else if let shared {
                selected = shared
            } else if allowLocalFallbackWithoutGroup, let local {
                selected = local
            } else {
                selected = nil
            }
        } catch {
            selected = nil
        }

        guard let selected, let container = Self.makeModelContainer(at: selected) else {
            modelContainer = nil
            databaseURL = nil
            storageLocation = .unavailable
            attachmentDirectory = nil
            recoverySnapshotURL = nil
            return
        }

        let directory = selected.deletingLastPathComponent()
        modelContainer = container
        databaseURL = selected
        storageLocation = selected == shared ? .appGroup : .local
        attachmentDirectory = Self.makeAttachmentDirectory(
            at: directory.appendingPathComponent(
                selected == shared ? "PocketLedgerAttachments" : "Attachments", isDirectory: true
            )
        )
        recoverySnapshotURL = directory.appendingPathComponent("PocketLedger-last-good.json")
    }

    private static func databaseExists(at url: URL) throws -> Bool {
        do {
            _ = try FileManager.default.attributesOfItem(atPath: url.path)
            return true
        } catch CocoaError.fileReadNoSuchFile {
            return false
        }
    }

    var isPersistent: Bool {
        modelContainer != nil
    }

    var isAppGroupAvailable: Bool {
        storageLocation == .appGroup
    }

    var isLocalFallback: Bool {
        storageLocation == .local
    }

    var isCorrupted: Bool {
        loadStatus == .corrupted
    }

    var canStoreAttachments: Bool {
        attachmentDirectory != nil
    }

    @discardableResult
    func storeAttachment(_ data: Data, fileExtension: String) throws -> String {
        guard let attachmentDirectory else {
            throw CocoaError(.fileNoSuchFile)
        }

        let normalizedExtension = fileExtension
            .lowercased()
            .filter { $0.isLetter || $0.isNumber }
        let relativePath = UUID().uuidString + (normalizedExtension.isEmpty ? "" : ".\(normalizedExtension)")
        let url = attachmentDirectory.appendingPathComponent(relativePath, isDirectory: false)
        try data.write(to: url, options: [.atomic, .completeFileProtection])
        return relativePath
    }

    func attachmentData(relativePath: String) -> Data? {
        guard let url = attachmentURL(relativePath: relativePath) else { return nil }
        try? FileManager.default.setAttributes(
            [.protectionKey: FileProtectionType.complete],
            ofItemAtPath: url.path
        )
        return try? Data(contentsOf: url)
    }

    func deleteAttachment(relativePath: String) {
        guard let url = attachmentURL(relativePath: relativePath) else { return }
        try? FileManager.default.removeItem(at: url)
    }

    func deleteAllAttachments() {
        guard let attachmentDirectory else { return }
        try? FileManager.default.removeItem(at: attachmentDirectory)
        _ = Self.makeAttachmentDirectory(at: attachmentDirectory)
    }

    var hasRecoverySnapshot: Bool {
        guard let recoverySnapshotURL else { return false }
        return FileManager.default.fileExists(atPath: recoverySnapshotURL.path)
    }

    @discardableResult
    func writeRecoverySnapshot(_ value: FinanceData) -> Bool {
        guard loadStatus != .unavailable, let recoverySnapshotURL else { return false }

        var attachments: [RecoveryAttachment] = []
        for attachment in value.attachments {
            if attachment.relativePath == "missing-\(attachment.id.uuidString)" { continue }
            guard let data = attachmentData(relativePath: attachment.relativePath) else { return false }
            attachments.append(RecoveryAttachment(id: attachment.id, data: data))
        }

        let snapshot = RecoverySnapshot(data: value, attachments: attachments)
        guard let encoded = try? JSONEncoder().encode(snapshot) else { return false }

        do {
            try encoded.write(to: recoverySnapshotURL, options: [.atomic, .completeFileProtection])
            return true
        } catch {
            return false
        }
    }

    @discardableResult
    func deleteRecoverySnapshot() -> Bool {
        guard let recoverySnapshotURL else { return false }
        guard FileManager.default.fileExists(atPath: recoverySnapshotURL.path) else { return true }

        do {
            try FileManager.default.removeItem(at: recoverySnapshotURL)
            return true
        } catch {
            return false
        }
    }

    func loadRecoverySnapshot() -> (data: FinanceData, attachmentData: [UUID: Data])? {
        guard let recoverySnapshotURL,
              FileManager.default.fileExists(atPath: recoverySnapshotURL.path) else {
            return nil
        }
        try? FileManager.default.setAttributes(
            [.protectionKey: FileProtectionType.complete],
            ofItemAtPath: recoverySnapshotURL.path
        )
        guard let encoded = try? Data(contentsOf: recoverySnapshotURL),
              let snapshot = try? JSONDecoder().decode(RecoverySnapshot.self, from: encoded) else {
            return nil
        }
        var attachmentData: [UUID: Data] = [:]
        for file in snapshot.attachments {
            guard attachmentData.updateValue(file.data, forKey: file.id) == nil else { return nil }
        }
        for attachment in snapshot.data.attachments {
            guard attachmentData[attachment.id] != nil ||
                attachment.relativePath == "missing-\(attachment.id.uuidString)" else { return nil }
        }
        return (snapshot.data, attachmentData)
    }

    func load() -> FinanceData {
        loadedSnapshot = nil
        guard let context = makeContext() else {
            loadStatus = .unavailable
            return .empty
        }

        guard let records = try? context.fetch(FetchDescriptor<FinanceDatabaseRecord>()) else {
            loadStatus = .unavailable
            return .empty
        }

        guard let record = records.first else {
            loadStatus = .empty
            return .empty
        }

        guard records.count == 1, (1...payloadVersion).contains(record.schemaVersion) else {
            loadStatus = .unavailable
            return .empty
        }
        guard let decoded = try? JSONDecoder().decode(FinanceData.self, from: record.payload) else {
            loadStatus = .corrupted
            return .empty
        }

        loadedSnapshot = (decoded, record.payload)
        loadStatus = .loaded
        return decoded
    }

    private func writePayload(_ payload: Data, to record: FinanceDatabaseRecord) throws {
        guard (1...payloadVersion).contains(record.schemaVersion) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        if record.schemaVersion < payloadVersion {
            do {
                guard let databaseURL else { throw CocoaError(.fileNoSuchFile) }
                let checkpoint = LedgerMigrationCheckpoint(databaseURL: databaseURL, sourceVersion: record.schemaVersion)
                try checkpoint.prepare(payload: record.payload, readReceipt: attachmentData(relativePath:))
            } catch {
                checkpointFailed = true
                throw error
            }
            record.schemaVersion = payloadVersion
        }
        record.payload = payload
    }

    @discardableResult
    func save(
        _ value: FinanceData,
        expected: FinanceData? = nil,
        allowingCorruptedReplacement: Bool = false
    ) -> Bool {
        saveConflict = false
        checkpointFailed = false
        guard loadStatus != .unavailable,
              allowingCorruptedReplacement || !isCorrupted,
              let modelContainer,
              let encoded = try? JSONEncoder().encode(value) else {
            return false
        }

        let context = ModelContext(modelContainer)

        do {
            let records = try context.fetch(FetchDescriptor<FinanceDatabaseRecord>())
            guard records.count <= 1 else { return false }
            if let record = records.first {
                if let expected {
                    let matchesLoadedSnapshot = loadedSnapshot.map {
                        $0.payload == record.payload && $0.data == expected
                    } ?? false
                    if !matchesLoadedSnapshot {
                        if let current = try? JSONDecoder().decode(FinanceData.self, from: record.payload) {
                            if current != expected {
                                saveConflict = true
                                return false
                            }
                        } else if !allowingCorruptedReplacement {
                            loadStatus = .corrupted
                            return false
                        }
                    }
                }
                try writePayload(encoded, to: record)
            } else {
                if let expected, expected != .empty {
                    saveConflict = true
                    return false
                }
                context.insert(FinanceDatabaseRecord(payload: encoded, schemaVersion: payloadVersion))
            }

            try context.save()
            if let databaseURL {
                Self.applyDatabaseFileProtection(at: databaseURL)
            }
            loadedSnapshot = (value, encoded)
            loadStatus = .loaded
            return true
        } catch {
            return false
        }
    }

    @discardableResult
    func appendTransaction(_ transaction: LedgerTransaction) -> Bool {
        saveConflict = false
        checkpointFailed = false
        guard let modelContainer, loadStatus != .unavailable, !isCorrupted else {
            return false
        }

        let context = ModelContext(modelContainer)
        do {
            let records = try context.fetch(FetchDescriptor<FinanceDatabaseRecord>())
            guard records.count <= 1 else { return false }
            let value: FinanceData
            if let record = records.first {
                guard let decoded = try? JSONDecoder().decode(FinanceData.self, from: record.payload) else {
                    loadStatus = .corrupted
                    return false
                }
                value = decoded
            } else {
                value = .empty
            }

            guard FinanceTransactionValidator.validate(
                transaction,
                in: value,
                allowArchivedReferences: true
            ) == nil else {
                return false
            }

            var updated = value
            updated.transactions.append(transaction)
            let encoded = try JSONEncoder().encode(updated)
            if let record = records.first {
                try writePayload(encoded, to: record)
            } else {
                context.insert(FinanceDatabaseRecord(payload: encoded, schemaVersion: payloadVersion))
            }
            try context.save()
            if let databaseURL {
                Self.applyDatabaseFileProtection(at: databaseURL)
            }
            loadedSnapshot = (updated, encoded)
            loadStatus = .loaded
            return true
        } catch {
            return false
        }
    }

    @discardableResult
    func resetLedger() -> Bool {
        save(.empty)
    }

    func balanceSnapshot() -> FinanceBalanceSnapshot {
        let value = load()

        func balance(for account: Account) -> Int64 {
            var balance = account.openingBalance.minorUnits

            for transaction in value.transactions {
                for movement in transaction.outflows where movement.accountID == account.id {
                    guard let amount = financeConvertedMinorUnits(
                        movement.money,
                        to: account.currency,
                        using: transaction.exchangeRate
                    ) else { continue }
                    balance -= amount
                }
                for movement in transaction.inflows where movement.accountID == account.id {
                    guard let amount = financeConvertedMinorUnits(
                        movement.money,
                        to: account.currency,
                        using: transaction.exchangeRate
                    ) else { continue }
                    balance += amount
                }
            }

            return balance
        }

        func availableBalance(for currency: LedgerCurrency) -> Money {
            let minorUnits = value.accounts
                .filter { !$0.isArchived && $0.currency == currency && $0.type != .loan && $0.includeInTotals }
                .reduce(Int64.zero) { $0 + balance(for: $1) }
            return Money(currency: currency, minorUnits: minorUnits)
        }

        let latest = value.transactions.max { $0.date < $1.date }
        let attentionCount = value.transactions.filter {
            $0.kind == .expense && $0.categoryID == nil
        }.count
            + value.budgets.filter { budget in
                let spent = financeBudgetSpent(budget, in: value)
                let allowance = financeBudgetAllowance(budget, in: value)
                return spent.minorUnits > allowance.minorUnits
            }.count
        let upcomingScheduledCount = value.scheduledTransactions.filter {
            $0.isEnabled
                && $0.nextRunDate <= (Calendar.current.date(byAdding: .day, value: 30, to: .now) ?? .now)
        }.count

        return FinanceBalanceSnapshot(
            usdAvailable: availableBalance(for: .usd),
            lbpAvailable: availableBalance(for: .lbp),
            eurAvailable: availableBalance(for: .eur),
            latestTransactionDescription: latest?.note ?? "No transactions yet",
            lastUpdated: latest?.date ?? .now,
            appGroupAvailable: isAppGroupAvailable,
            attentionCount: attentionCount,
            upcomingScheduledCount: upcomingScheduledCount
        )
    }

    private func makeContext() -> ModelContext? {
        guard let modelContainer else { return nil }
        return ModelContext(modelContainer)
    }

    private static func makeModelContainer(at databaseURL: URL) -> ModelContainer? {
        let schema = Schema([FinanceDatabaseRecord.self])
        let configuration = ModelConfiguration(
            schema: schema,
            url: databaseURL,
            cloudKitDatabase: .none
        )
        guard let container = try? ModelContainer(for: schema, configurations: [configuration]) else {
            return nil
        }
        applyDatabaseFileProtection(at: databaseURL)
        return container
    }

    private static func applyDatabaseFileProtection(at databaseURL: URL) {
        let protection = FileProtectionType.completeUntilFirstUserAuthentication
        let fileURLs = [
            databaseURL,
            URL(fileURLWithPath: databaseURL.path + "-wal"),
            URL(fileURLWithPath: databaseURL.path + "-shm"),
            URL(fileURLWithPath: databaseURL.path + "-journal")
        ]

        for fileURL in fileURLs where FileManager.default.fileExists(atPath: fileURL.path) {
            try? FileManager.default.setAttributes(
                [.protectionKey: protection],
                ofItemAtPath: fileURL.path
            )
        }
    }

    private static func makeAttachmentDirectory(at url: URL) -> URL? {
        do {
            try FileManager.default.createDirectory(
                at: url,
                withIntermediateDirectories: true
            )
            try FileManager.default.setAttributes(
                [.protectionKey: FileProtectionType.complete],
                ofItemAtPath: url.path
            )
            return url
        } catch {
            return nil
        }
    }

    func attachmentURL(relativePath: String) -> URL? {
        guard let attachmentDirectory,
              !relativePath.isEmpty,
              relativePath != ".",
              relativePath != "..",
              !relativePath.contains("/"),
              !relativePath.contains("\\") else {
            return nil
        }
        return attachmentDirectory.appendingPathComponent(relativePath, isDirectory: false)
    }
}
