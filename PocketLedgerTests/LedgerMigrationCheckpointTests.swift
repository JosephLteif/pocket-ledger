import Foundation
import XCTest
@testable import PocketLedger

final class LedgerMigrationCheckpointTests: XCTestCase {
    private func makeCheckpoint() throws -> LedgerMigrationCheckpoint {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        addTeardownBlock { try FileManager.default.removeItem(at: root) }
        return LedgerMigrationCheckpoint(databaseURL: root.appendingPathComponent("PocketLedger.sqlite"), sourceVersion: 1)
    }

    func testInterruptedCopyCanRetryWithoutPublishingPartialReceipts() throws {
        let checkpoint = try makeCheckpoint()
        var ledger = FinanceData.empty
        ledger.attachments = ["a.jpg", "b.jpg"].map {
            LedgerAttachment(fileName: $0, contentType: "image/jpeg", relativePath: $0)
        }
        let payload = try JSONEncoder().encode(ledger)
        XCTAssertThrowsError(try checkpoint.prepare(payload: payload) { $0 == "a.jpg" ? Data([1]) : nil })
        XCTAssertFalse(FileManager.default.fileExists(atPath: checkpoint.directory.path))

        try checkpoint.prepare(payload: payload) { Data($0.utf8) }
        let recovered = try checkpoint.readForRecovery()
        XCTAssertEqual(recovered.ledger, ledger)
        for receipt in ledger.attachments {
            XCTAssertEqual(recovered.receipts[receipt.id], Data(receipt.relativePath.utf8))
        }
    }

    func testRetryAfterPublicationRequiresIdenticalOriginalBytes() throws {
        let checkpoint = try makeCheckpoint()
        var ledger = FinanceData.empty
        let receipt = LedgerAttachment(fileName: "a.jpg", contentType: "image/jpeg", relativePath: "a.jpg")
        ledger.attachments = [receipt]
        var payload = try JSONEncoder().encode(ledger)
        payload.append(0x0a)
        try checkpoint.prepare(payload: payload) { _ in Data([1]) }
        try checkpoint.prepare(payload: payload) { _ in Data([1]) }
        XCTAssertThrowsError(try checkpoint.prepare(payload: payload) { _ in Data([2]) })
        XCTAssertThrowsError(try checkpoint.prepare(payload: Data(payload.dropLast())) { _ in Data([1]) })
        XCTAssertEqual(try Data(contentsOf: checkpoint.directory.appendingPathComponent("ledger.json")), payload)
        XCTAssertEqual(try checkpoint.readForRecovery().receipts[receipt.id], Data([1]))

        try FileManager.default.removeItem(at: checkpoint.directory.appendingPathComponent(receipt.id.uuidString))
        XCTAssertThrowsError(try checkpoint.readForRecovery())
        XCTAssertThrowsError(try checkpoint.prepare(payload: payload) { _ in Data([1]) })
    }

    func testInvalidPayloadOrBlockedDestinationDoesNotReplaceExistingFiles() throws {
        let checkpoint = try makeCheckpoint()
        XCTAssertThrowsError(try checkpoint.prepare(payload: Data()) { _ in nil })
        let blocked = URL(fileURLWithPath: checkpoint.directory.path, isDirectory: false)
        try Data([1]).write(to: blocked)
        let payload = try JSONEncoder().encode(FinanceData.empty)
        XCTAssertThrowsError(try checkpoint.prepare(payload: payload) { _ in nil })
        XCTAssertEqual(try Data(contentsOf: blocked), Data([1]))
    }
}
