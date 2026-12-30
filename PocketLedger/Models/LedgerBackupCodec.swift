import Foundation
#if canImport(LedgerShared)
import LedgerShared
#endif

struct PocketLedgerBackup: Codable {
    static let format = "pocket-ledger-backup"
    static let currentVersion = 1

    let format: String
    let version: Int
    let exportedAt: Date
    let data: FinanceData

    init(data: FinanceData, exportedAt: Date = .now) {
        format = Self.format
        version = Self.currentVersion
        self.exportedAt = exportedAt
        self.data = data
    }
}

struct PocketLedgerBackupAttachment: Codable {
    let id: UUID
    let data: Data
}

struct PocketLedgerBackupBundle: Codable {
    static let format = "pocket-ledger-backup-bundle"
    static let currentVersion = 1

    let format: String
    let version: Int
    let exportedAt: Date
    let data: FinanceData
    let attachments: [PocketLedgerBackupAttachment]

    init(data: FinanceData, attachmentData: [UUID: Data], exportedAt: Date = .now) {
        format = Self.format
        version = Self.currentVersion
        self.exportedAt = exportedAt
        self.data = data
        attachments = data.attachments.compactMap { attachment in
            attachmentData[attachment.id].map {
                PocketLedgerBackupAttachment(id: attachment.id, data: $0)
            }
        }
    }
}

enum LedgerBackupCodec {
    private struct BackupError: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }

    #if canImport(LedgerShared)
    private static func validateSharedSchema(_ data: Data, version: Int) throws {
        let inspection = LedgerBackupSchema.shared.inspectPayloadJson(json: String(decoding: data, as: UTF8.self))
        guard inspection.error == nil, inspection.payloadVersion?.intValue == version else {
            throw BackupError(message: "This Pocket Ledger backup version is not supported.")
        }
    }
    #endif

    static func encode(_ data: FinanceData) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        encoder.dateEncodingStrategy = .iso8601
        return try encoder.encode(PocketLedgerBackup(data: data))
    }

    static func decode(_ data: Data) throws -> PocketLedgerBackup {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let backup = try decoder.decode(PocketLedgerBackup.self, from: data)
        guard backup.format == PocketLedgerBackup.format,
              (1...PocketLedgerBackup.currentVersion).contains(backup.version) else {
            throw BackupError(message: "This Pocket Ledger backup version is not supported.")
        }
        #if canImport(LedgerShared)
        try validateSharedSchema(data, version: backup.version)
        #endif
        return backup
    }

    static func encodeBundle(_ data: FinanceData, attachmentData: [UUID: Data]) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        encoder.dateEncodingStrategy = .iso8601
        return try encoder.encode(
            PocketLedgerBackupBundle(data: data, attachmentData: attachmentData)
        )
    }

    static func decodeBundle(_ data: Data) throws -> PocketLedgerBackupBundle {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let backup = try decoder.decode(PocketLedgerBackupBundle.self, from: data)
        let receiptIDs = Set(backup.attachments.map(\.id))
        guard receiptIDs.count == backup.attachments.count,
              receiptIDs.isSubset(of: Set(backup.data.attachments.map(\.id))) else {
            throw BackupError(message: "This backup contains duplicate or unrecognized receipt files.")
        }
        guard backup.format == PocketLedgerBackupBundle.format,
              (1...PocketLedgerBackupBundle.currentVersion).contains(backup.version) else {
            throw BackupError(message: "This Pocket Ledger backup bundle version is not supported.")
        }
        #if canImport(LedgerShared)
        try validateSharedSchema(data, version: backup.version)
        #endif
        return backup
    }
}
