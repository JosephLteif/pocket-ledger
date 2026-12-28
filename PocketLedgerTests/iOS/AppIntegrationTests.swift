import XCTest
import UniformTypeIdentifiers
@testable import PocketLedger

final class AppIntegrationTests: XCTestCase {
    func testMetricsReportWritesExistingShareablePDF() throws {
        let report = MetricsReportData(
            periodTitle: "September 2026",
            dateRange: "Sep 1, 2026 – Sep 30, 2026",
            currency: .usd,
            categoryScope: "All categories",
            income: Money(currency: .usd, minorUnits: 0),
            expenses: Money(currency: .usd, minorUnits: 0),
            entryCount: 0,
            activityCounts: [:],
            categories: [],
            generatedAt: .now
        )

        let url = try MetricsReportPDF.writeShareableFile(for: report)
        defer { try? FileManager.default.removeItem(at: url) }

        var isDirectory: ObjCBool = false
        XCTAssertTrue(FileManager.default.fileExists(atPath: url.path, isDirectory: &isDirectory))
        XCTAssertFalse(isDirectory.boolValue)
        XCTAssertFalse(url.lastPathComponent.contains("/"))
        XCTAssertEqual(url.pathExtension, "pdf")
        XCTAssertGreaterThan(try Data(contentsOf: url).count, 0)
    }

    func testBackupBundleFileTypeMatchesExportedExtension() throws {
        let contentType = PocketLedgerBackupBundleDocument.contentType
        XCTAssertTrue(contentType.conforms(to: .data))
        XCTAssertEqual(contentType.preferredFilenameExtension, "pocketledger")
        XCTAssertEqual(try XCTUnwrap(UTType(filenameExtension: "pocketledger")), contentType)
        XCTAssertEqual(PocketLedgerBackupBundleDocument.readableContentTypes, [contentType])
    }

    func testAvailableBalanceMatchesSharedEngine() {
        let cash = Account(name: "Cash", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: 1250))
        let debt = Account(name: "Overdraft", type: .cash, currency: .usd, openingBalance: Money(currency: .usd, minorUnits: -350))
        let ledger = FinanceData(accounts: [cash, debt], categories: [], transactions: [])
        XCTAssertEqual(LedgerIndex(data: ledger).availableBalance(for: .usd).minorUnits, 900)
    }
}
