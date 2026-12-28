import Foundation

/// A byte-for-byte copy of the old payload and its receipts, separate from user recovery snapshots.
struct LedgerMigrationCheckpoint {
    let directory: URL

    init(databaseURL: URL, sourceVersion: Int) {
        directory = databaseURL.deletingLastPathComponent()
            .appendingPathComponent("PocketLedger-before-upgrade-v\(sourceVersion)", isDirectory: true)
    }

    func prepare(payload: Data, readReceipt: (String) -> Data?) throws {
        let ledger = try JSONDecoder().decode(FinanceData.self, from: payload)
        let files = FileManager.default
        let existing = files.fileExists(atPath: directory.path)
        // A retry after publication but before the database commit must verify the same original.
        let destination = existing ? directory : try files.url(
            for: .itemReplacementDirectory, in: .userDomainMask,
            appropriateFor: directory.deletingLastPathComponent(), create: true
        )
        defer {
            if !existing { try? files.removeItem(at: destination) }
        }

        func verify(_ bytes: Data, name: String) throws {
            let url = destination.appendingPathComponent(name)
            if !existing {
                try bytes.write(to: url, options: [.withoutOverwriting, .completeFileProtection])
            }
            guard try Data(contentsOf: url) == bytes else { throw CocoaError(.fileReadCorruptFile) }
        }

        try verify(payload, name: "ledger.json")
        for receipt in ledger.attachments {
            guard let bytes = readReceipt(receipt.relativePath) else { throw CocoaError(.fileReadNoSuchFile) }
            try verify(bytes, name: receipt.id.uuidString)
        }
        if !existing { try files.moveItem(at: destination, to: directory) }
    }

    func readForRecovery() throws -> (ledger: FinanceData, receipts: [UUID: Data]) {
        let payload = try Data(contentsOf: directory.appendingPathComponent("ledger.json"))
        let ledger = try JSONDecoder().decode(FinanceData.self, from: payload)
        var receipts: [UUID: Data] = [:]
        for receipt in ledger.attachments {
            guard receipts[receipt.id] == nil else { throw CocoaError(.fileReadCorruptFile) }
            receipts[receipt.id] = try Data(contentsOf: directory.appendingPathComponent(receipt.id.uuidString))
        }
        return (ledger, receipts)
    }
}
