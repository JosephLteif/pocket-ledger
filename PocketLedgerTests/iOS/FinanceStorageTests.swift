import Foundation
import XCTest
@testable import PocketLedger

final class FinanceStorageTests: XCTestCase {
    private func temporaryDirectory() throws -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        addTeardownBlock { try FileManager.default.removeItem(at: url) }
        return url
    }

    func testUnavailableGroupDoesNotOpenOrCreateLocalLedger() throws {
        let local = try temporaryDirectory()
        let storage = FinanceStorage(groupDirectory: nil, localDirectory: local)
        XCTAssertEqual(storage.load(), .empty)
        XCTAssertEqual(storage.loadStatus, .unavailable)
        XCTAssertFalse(storage.save(.empty, allowingCorruptedReplacement: true))
        XCTAssertTrue(try FileManager.default.contentsOfDirectory(atPath: local.path).isEmpty)
    }

    func testUnprovisionedAppGroupFallsBackToLocalLedgerWhenExplicitlyAllowed() throws {
        let local = try temporaryDirectory()
        let storage = FinanceStorage(
            groupDirectory: nil,
            localDirectory: local,
            allowLocalFallbackWithoutGroup: true
        )
        XCTAssertTrue(storage.isPersistent)
        XCTAssertTrue(storage.isLocalFallback)
        XCTAssertEqual(storage.load(), .empty)
        XCTAssertEqual(storage.loadStatus, .empty)
        XCTAssertTrue(storage.save(.empty))
        let reopened = FinanceStorage(
            groupDirectory: nil,
            localDirectory: local,
            allowLocalFallbackWithoutGroup: true
        )
        _ = reopened.load()
        XCTAssertEqual(reopened.loadStatus, .loaded)
    }

    func testReopensExistingLocalLedgerOnlyWhenSharedDatabaseIsAbsent() throws {
        let group = try temporaryDirectory()
        let local = try temporaryDirectory()
        let original = FinanceStorage(groupDirectory: local, localDirectory: nil)
        XCTAssertTrue(original.save(.empty))
        let reopened = FinanceStorage(groupDirectory: group, localDirectory: local)
        XCTAssertTrue(reopened.isLocalFallback)
        _ = reopened.load()
        XCTAssertEqual(reopened.loadStatus, .loaded)
        XCTAssertFalse(FileManager.default.fileExists(atPath: group.appendingPathComponent("PocketLedger.sqlite").path))

        let blocked = FinanceStorage(groupDirectory: nil, localDirectory: local)
        XCTAssertFalse(blocked.isPersistent)
        let shared = FinanceStorage(groupDirectory: group, localDirectory: nil)
        XCTAssertTrue(shared.save(.empty))
        XCTAssertTrue(FinanceStorage(groupDirectory: group, localDirectory: local).isAppGroupAvailable)
    }

    func testSharedOpenFailureDoesNotSwitchToExistingLocalLedger() throws {
        let group = try temporaryDirectory()
        let local = try temporaryDirectory()
        let original = FinanceStorage(groupDirectory: local, localDirectory: nil)
        XCTAssertTrue(original.save(.empty))
        try FileManager.default.createDirectory(
            at: group.appendingPathComponent("PocketLedger.sqlite"),
            withIntermediateDirectories: false
        )
        let storage = FinanceStorage(groupDirectory: group, localDirectory: local)
        _ = storage.load()
        XCTAssertEqual(storage.loadStatus, .unavailable)
        XCTAssertFalse(storage.isPersistent)
    }

    func testReopenAndFailedSnapshotPreserveOriginalReceipt() throws {
        let group = try temporaryDirectory()
        let storage = FinanceStorage(groupDirectory: group, localDirectory: nil)
        _ = storage.load()
        XCTAssertEqual(storage.loadStatus, .empty)
        let bytes = Data([1, 2, 3])
        let path = try storage.storeAttachment(bytes, fileExtension: "jpg")
        let receipt = LedgerAttachment(fileName: "a.jpg", contentType: "image/jpeg", relativePath: path)
        var ledger = FinanceData.empty
        ledger.attachments = [receipt]
        XCTAssertTrue(storage.save(ledger))
        XCTAssertTrue(storage.writeRecoverySnapshot(ledger))

        let reopened = FinanceStorage(groupDirectory: group, localDirectory: nil)
        XCTAssertEqual(reopened.load(), ledger)
        XCTAssertEqual(reopened.attachmentData(relativePath: path), bytes)
        reopened.deleteAttachment(relativePath: path)
        XCTAssertFalse(reopened.writeRecoverySnapshot(ledger))
        let recovery = try XCTUnwrap(reopened.loadRecoverySnapshot())
        XCTAssertEqual(recovery.data, ledger)
        XCTAssertEqual(recovery.attachmentData[receipt.id], bytes)

        let url = group.appendingPathComponent("PocketLedger-last-good.json")
        var json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let files = try XCTUnwrap(json["attachments"] as? [[String: Any]])
        for invalid in [files + files, []] {
            json["attachments"] = invalid
            try JSONSerialization.data(withJSONObject: json).write(to: url)
            XCTAssertNil(reopened.loadRecoverySnapshot())
        }
    }

    @MainActor
    func testFailedReceiptWriteStopsReplaceAndMerge() throws {
        let group = try temporaryDirectory()
        let storage = FinanceStorage(groupDirectory: group, localDirectory: nil)
        let store = LedgerStore(storage: storage)
        let directory = try XCTUnwrap(storage.attachmentURL(relativePath: "a.jpg")).deletingLastPathComponent()
        try FileManager.default.removeItem(at: directory)
        let receipt = LedgerAttachment(fileName: "a.jpg", contentType: "image/jpeg", relativePath: "a.jpg")
        var ledger = FinanceData.empty
        ledger.attachments = [receipt]
        let files = [receipt.id: Data([1])]
        XCTAssertFalse(store.replaceData(ledger, attachmentFiles: files))
        XCTAssertFalse(store.mergeData(ledger, attachmentFiles: files))
        XCTAssertEqual(store.data, .empty)
        XCTAssertEqual(storage.load(), .empty)
        XCTAssertEqual(storage.loadStatus, .empty)
    }

    @MainActor
    func testUpgradeCheckpointRestoresIntoIndependentLedgerAndPreservesUserSnapshot() throws {
        let group = try temporaryDirectory()
        let original = FinanceStorage(groupDirectory: group, localDirectory: nil)
        let bytes = Data([4, 5, 6])
        let path = try original.storeAttachment(bytes, fileExtension: "jpg")
        let receipt = LedgerAttachment(fileName: "a.jpg", contentType: "image/jpeg", relativePath: path)
        var ledger = FinanceData.empty
        ledger.attachments = [receipt]
        XCTAssertTrue(original.save(ledger))
        XCTAssertTrue(original.writeRecoverySnapshot(.empty))
        let checkpoint = LedgerMigrationCheckpoint(
            databaseURL: group.appendingPathComponent("PocketLedger.sqlite"), sourceVersion: 1
        )
        let upgrade = FinanceStorage(groupDirectory: group, localDirectory: nil, payloadVersion: 2)
        XCTAssertEqual(upgrade.load(), ledger)
        XCTAssertFalse(FileManager.default.fileExists(atPath: checkpoint.directory.path))
        XCTAssertTrue(upgrade.save(.empty, expected: ledger))
        upgrade.deleteAttachment(relativePath: path)
        XCTAssertEqual(upgrade.loadRecoverySnapshot()?.data, .empty)
        XCTAssertTrue(upgrade.save(.empty))
        XCTAssertFalse(original.save(ledger, allowingCorruptedReplacement: true))
        _ = original.load()
        XCTAssertEqual(original.loadStatus, .unavailable)

        let recovered = try checkpoint.readForRecovery()
        XCTAssertEqual(recovered.ledger, ledger)
        let copy = FinanceStorage(groupDirectory: try temporaryDirectory(), localDirectory: nil)
        let store = LedgerStore(storage: copy)
        XCTAssertTrue(store.replaceData(recovered.ledger, attachmentFiles: recovered.receipts))
        XCTAssertEqual(copy.load().attachments.first?.id, receipt.id)
        XCTAssertEqual(store.attachmentData(for: receipt.id), bytes)
        XCTAssertEqual(upgrade.load(), .empty)
    }

    func testMissingReceiptBlocksBothUpgradeWritersUntilRetry() throws {
        let group = try temporaryDirectory()
        let original = FinanceStorage(groupDirectory: group, localDirectory: nil)
        let money = Money(currency: .usd, minorUnits: 100)
        let account = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: money)
        let receipt = LedgerAttachment(fileName: "a.jpg", contentType: "image/jpeg", relativePath: "a.jpg")
        let ledger = FinanceData(accounts: [account], categories: [], transactions: [], attachments: [receipt])
        XCTAssertTrue(original.save(ledger))
        let upgrade = FinanceStorage(groupDirectory: group, localDirectory: nil, payloadVersion: 2)
        let income = LedgerTransaction(
            note: "Deposit", kind: .income, categoryID: nil, outflows: [],
            inflows: [MoneyMovement(accountID: account.id, money: money)]
        )
        XCTAssertFalse(upgrade.save(.empty, expected: ledger))
        XCTAssertTrue(upgrade.checkpointFailed)
        XCTAssertFalse(upgrade.appendTransaction(income))
        XCTAssertTrue(upgrade.checkpointFailed)
        XCTAssertEqual(original.load(), ledger)
        let file = try XCTUnwrap(original.attachmentURL(relativePath: receipt.relativePath))
        try Data([1]).write(to: file)
        XCTAssertTrue(upgrade.appendTransaction(income))
        XCTAssertFalse(upgrade.checkpointFailed)
        XCTAssertEqual(upgrade.load().transactions, [income])
        let checkpoint = LedgerMigrationCheckpoint(
            databaseURL: group.appendingPathComponent("PocketLedger.sqlite"), sourceVersion: 1
        )
        XCTAssertEqual(try checkpoint.readForRecovery().ledger, ledger)
    }

    func testDuplicateReceiptFilesAreRejectedBeforeImport() throws {
        let receipt = LedgerAttachment(fileName: "a.jpg", contentType: "image/jpeg", relativePath: "a.jpg")
        var ledger = FinanceData.empty
        ledger.attachments = [receipt]
        let bytes = try LedgerBackupCodec.encodeBundle(ledger, attachmentData: [receipt.id: Data([1])])
        var json = try XCTUnwrap(JSONSerialization.jsonObject(with: bytes) as? [String: Any])
        let files = try XCTUnwrap(json["attachments"] as? [[String: Any]])
        json["attachments"] = files + files
        let malformed = try JSONSerialization.data(withJSONObject: json)
        XCTAssertThrowsError(try LedgerBackupCodec.decodeBundle(malformed))
    }

    @MainActor
    func testProposedEditIsNotPublishedOnConflictAndRetryWritesOnce() throws {
        let group = try temporaryDirectory()
        let storage = FinanceStorage(groupDirectory: group, localDirectory: nil)
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 100))
        XCTAssertTrue(storage.save(FinanceData(accounts: [cash], categories: [], transactions: [])))
        let store = LedgerStore(storage: storage)
        func deposit(_ amount: Int64) -> LedgerTransaction {
            LedgerTransaction(
                note: "Deposit", kind: .income, categoryID: nil, outflows: [],
                inflows: [MoneyMovement(accountID: cash.id, money: Money(currency: .usd, minorUnits: amount))]
            )
        }
        let shortcut = deposit(50)
        let proposed = deposit(25)
        XCTAssertTrue(storage.appendTransaction(shortcut))
        XCTAssertFalse(store.addTransaction(proposed))
        XCTAssertEqual(store.data.transactions.map(\.id), [shortcut.id])
        XCTAssertEqual(store.ledgerIndex.availableBalance(for: .usd).minorUnits, 150)

        XCTAssertTrue(store.addTransaction(proposed))
        XCTAssertEqual(store.ledgerIndex.availableBalance(for: .usd).minorUnits, 175)
        let reopened = FinanceStorage(groupDirectory: group, localDirectory: nil).load()
        XCTAssertEqual(reopened.transactions.map(\.id), [shortcut.id, proposed.id])
    }
}
