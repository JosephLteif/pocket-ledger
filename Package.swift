// swift-tools-version: 6.0
import Foundation
import PackageDescription

var dependencies: [Package.Dependency] = []
var targetDependencies: [Target.Dependency] = []
var sources = [
    "Models",
    "App/BillScannerParser.swift",
    "App/LedgerSnapshots.swift",
    "Services/LedgerMigrationCheckpoint.swift"
]

// FileDocument, CryptoKit, Security and SQLite are available on the macOS host.
#if os(macOS)
dependencies.append(.package(url: "https://github.com/weichsel/ZIPFoundation.git", from: "0.9.19"))
targetDependencies.append(.product(name: "ZIPFoundation", package: "ZIPFoundation"))
sources += ["App/ImportExport.swift", "App/ImportWizardModels.swift", "App/DashboardPreferences.swift"]
#endif

let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("PocketLedger")
let appOnly = try ["App", "Services"].flatMap { folder in
    try FileManager.default.contentsOfDirectory(atPath: root.appendingPathComponent(folder).path)
        .map { "\(folder)/\($0)" }
        .filter { !sources.contains($0) }
}

let package = Package(
    name: "PocketLedgerLogic",
    platforms: [.macOS(.v15)],
    dependencies: dependencies,
    targets: [
        .target(
            name: "PocketLedger",
            dependencies: targetDependencies,
            path: "PocketLedger",
            exclude: ["Config", "Resources", "Shared", "Models/FinanceDatabase.swift"] + appOnly,
            sources: sources
        ),
        .testTarget(
            name: "PocketLedgerLogicTests",
            dependencies: ["PocketLedger"],
            path: "PocketLedgerTests",
            exclude: ["iOS"]
        )
    ]
)
