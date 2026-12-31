import Foundation
import LedgerShared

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

    private static func validateBackupEnvelope(_ data: Data, format: String, version: Int) throws {
        let isValid = autoreleasepool {
            LedgerShared.LedgerBackupCodec.shared.validateBackupEnvelope(
                format: format,
                version: Int32(version),
                payloadJson: String(decoding: data, as: UTF8.self)
            )
        }
        guard isValid else {
            throw BackupError(message: "This Pocket Ledger backup version is not supported.")
        }
    }

    private static func validateBundleEnvelope(_ data: Data, backup: PocketLedgerBackupBundle) throws {
        let attachmentIDs = backup.attachments.map { $0.id.uuidString }
        let referencedAttachmentIDs = backup.data.attachments.map { $0.id.uuidString }
        let isValid = autoreleasepool {
            LedgerShared.LedgerBackupCodec.shared.validateBundleEnvelope(
                format: backup.format,
                version: Int32(backup.version),
                payloadJson: String(decoding: data, as: UTF8.self),
                attachmentIds: attachmentIDs,
                referencedAttachmentIds: referencedAttachmentIDs
            )
        }
        guard isValid else {
            throw BackupError(message: "This backup contains unsupported or unrecognized receipt files.")
        }
    }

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
        try validateBackupEnvelope(data, format: backup.format, version: backup.version)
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
        try validateBundleEnvelope(data, backup: backup)
        return backup
    }
}
