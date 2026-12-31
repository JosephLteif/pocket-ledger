import SwiftUI
import UniformTypeIdentifiers

private struct PreparedFileImport: @unchecked Sendable {
    let backup: BackupImportCandidate?
    let document: ImportedDocument?
}

private struct PreparedFileImportResult: @unchecked Sendable {
    let result: Result<PreparedFileImport, Error>
}

private struct BackupExportInput: @unchecked Sendable {
    let data: FinanceData
    let attachmentURLs: [(UUID, URL)]
}

private struct PreparedTransferData: @unchecked Sendable {
    let result: Result<Data, Error>
    var missingReceiptCount = 0
}

@MainActor
struct DataTransferView: View {
    @ObservedObject var store: LedgerStore
    @Environment(\.dismiss) private var dismiss
    let isImportOnly: Bool

    @State private var isShowingImporter = false
    @State private var isExportingBackup = false
    @State private var isExportingBackupBundle = false
    @State private var isExportingCSV = false
    @State private var backupDocument = PocketLedgerBackupDocument(data: Data())
    @State private var backupBundleDocument = PocketLedgerBackupBundleDocument(data: Data())
    @State private var csvDocument = LedgerCSVDocument(data: Data())
    @State private var pendingBackup: BackupImportCandidate?
    @State private var pendingDocument: ImportedDocument?
    @State private var isProcessingTransfer = false
    @State private var transferProgress = "Preparing file…"
    @State private var transferTask: Task<Void, Never>?
    @State private var transferToken = UUID()
    @State private var errorMessage: String?
    @State private var isShowingResetPreparation = false
    @State private var isShowingResetWarning = false
    @State private var isShowingFinalResetWarning = false
    @State private var isContinuingToResetAfterBackup = false
    @State private var isShowingIncompleteBackupWarning = false
    @State private var missingBackupReceiptCount = 0
    @State private var isShowingResetSuccess = false
    @State private var isShowingRecoveryConfirmation = false
    @State private var isShowingRecoveryDeletionConfirmation = false

    init(store: LedgerStore, isImportOnly: Bool = false) {
        _store = ObservedObject(wrappedValue: store)
        self.isImportOnly = isImportOnly
    }

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(alignment: .leading, spacing: 18) {
                introCard
                if isProcessingTransfer {
                    transferProgressCard
                }
                if isImportOnly {
                    importCard
                } else {
                    backupCard
                    if store.hasRecoverySnapshot {
                        recoveryCard
                    }
                    importCard
                    resetCard
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
            .padding(.bottom, 24)
        }
        .pocketScreen()
        .onDisappear(perform: cancelTransfer)
        .navigationTitle("Import & Backup")
        .navigationBarTitleDisplayMode(.large)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            if isImportOnly {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .fileImporter(
            isPresented: $isShowingImporter,
            allowedContentTypes: [PocketLedgerBackupBundleDocument.contentType, .data],
            allowsMultipleSelection: false,
            onCompletion: importFile
        )
        .fileExporter(
            isPresented: $isExportingBackup,
            document: backupDocument,
            contentType: .json,
            defaultFilename: "Pocket-Ledger-backup",
            onCompletion: exportCompleted
        )
        .fileExporter(
            isPresented: $isExportingBackupBundle,
            document: backupBundleDocument,
            contentType: PocketLedgerBackupBundleDocument.contentType,
            defaultFilename: "Pocket-Ledger-backup",
            onCompletion: exportCompleted
        )
        .fileExporter(
            isPresented: $isExportingCSV,
            document: csvDocument,
            contentType: .commaSeparatedText,
            defaultFilename: "Pocket-Ledger-transactions",
            onCompletion: exportCompleted
        )
        .sheet(item: $pendingBackup) { candidate in
            BackupRestoreView(store: store, candidate: candidate)
        }
        .sheet(item: $pendingDocument) { document in
            ImportWizardView(store: store, document: document)
                .presentationDetents([.large])
        }
        .alert("Some receipts are missing", isPresented: $isShowingIncompleteBackupWarning) {
            Button(isContinuingToResetAfterBackup ? "Export partial backup and continue" : "Export partial backup") {
                isExportingBackupBundle = true
            }
            Button("Cancel", role: .cancel) {
                isContinuingToResetAfterBackup = false
                backupBundleDocument = PocketLedgerBackupBundleDocument(data: Data())
            }
        } message: {
            Text("Receipt files unavailable: \(missingBackupReceiptCount). The backup will include your ledger and the receipts that could be read.")
        }
        .alert("Ledger erased", isPresented: $isShowingResetSuccess) {
            Button("OK") {}
        } message: {
            Text("Your active ledger is empty. Any last-good recovery snapshot is available in Import & Backup. App lock and appearance settings were kept.")
        }
        .confirmationDialog(
            "Restore the last-good ledger?",
            isPresented: $isShowingRecoveryConfirmation,
            titleVisibility: .visible
        ) {
            Button("Export current ledger first") { startBackupExport() }
            Button("Replace current ledger", role: .destructive, action: restoreLastGoodSnapshot)
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Restoring replaces your current ledger with the older snapshot. Export a backup first to keep changes made since then, then return here to restore.")
        }
        .confirmationDialog(
            "Delete the recovery snapshot?",
            isPresented: $isShowingRecoveryDeletionConfirmation,
            titleVisibility: .visible
        ) {
            Button("Delete recovery snapshot", role: .destructive, action: deleteRecoverySnapshot)
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This removes the local restore copy, including receipt files stored inside it. Your current ledger and exported backups are unchanged.")
        }
        .alert("Data transfer failed", isPresented: errorPresented) {
            Button("OK") { errorMessage = nil }
        } message: {
            Text(errorMessage ?? "")
        }
    }

    private var introCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Move your ledger safely", systemImage: "arrow.left.arrow.right")
                .font(.title3.weight(.bold))

            Text(isImportOnly
                 ? "Choose a file to bring your existing history into Pocket Ledger. You can review mapped rows before saving them. Files stay on this device."
                 : "Pocket Ledger can restore its own lossless backup or import rows from another app. Files are read on this device and are never uploaded.")
                .font(.subheadline)
                .foregroundStyle(PocketLedgerTheme.textSecondary)
        }
        .pocketCard()
    }

    private var backupCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("Pocket Ledger backup", systemImage: "externaldrive")
                .font(.title3.weight(.bold))

            Text("Full backups keep accounts, asset purchases and sales, metal prices, categories, transactions, schedules, and local receipt attachments so they can be restored later.")
                .font(.subheadline)
                .foregroundStyle(PocketLedgerTheme.textSecondary)

            Button {
                startBackupExport()
            } label: {
                Label("Export full backup", systemImage: "square.and.arrow.up")
                    .frame(maxWidth: .infinity)
            }
                .buttonStyle(.glassProminent)
                .disabled(isProcessingTransfer)

            Button {
                startJSONBackupExport()
            } label: {
                Label("Export JSON compatibility backup", systemImage: "doc.text")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .disabled(isProcessingTransfer)

            Button(action: exportCSV) {
                Label("Export transactions as CSV", systemImage: "tablecells")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .disabled(isProcessingTransfer)

            Text("The full backup includes local receipt files. JSON remains available for compatibility, while CSV is useful for spreadsheets and other finance apps.")
                .font(.footnote)
                .foregroundStyle(PocketLedgerTheme.textTertiary)
        }
        .pocketCard()
    }

    private var resetCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("Erase ledger data", systemImage: "trash")
                .font(.title3.weight(.bold))
                .foregroundStyle(PocketLedgerTheme.warning)

            Text("Reset replaces the active ledger with an empty one and normally keeps a local last-good recovery snapshot. Delete any snapshot from this screen if you also want to remove the recovery copy. Your app lock and appearance settings stay unchanged.")
                .font(.subheadline)
                .foregroundStyle(PocketLedgerTheme.textSecondary)

            Button("Review reset warnings", role: .destructive) {
                isShowingResetPreparation = true
            }
            .frame(maxWidth: .infinity)
            .buttonStyle(.glass)
            .tint(PocketLedgerTheme.warning)
            .disabled(isProcessingTransfer)
            .confirmationDialog(
                "Back up before erasing?",
                isPresented: $isShowingResetPreparation,
                titleVisibility: .visible
            ) {
                Button("Export backup, then continue") {
                    startBackupExport(continueToReset: true)
                }
                Button("Continue without backup", role: .destructive) {
                    isShowingResetWarning = true
                }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("A full Pocket Ledger backup is the safest way to restore if the on-device recovery snapshot is missing or deleted.")
            }
            .confirmationDialog(
                "Erase the active ledger?",
                isPresented: $isShowingResetWarning,
                titleVisibility: .visible
            ) {
                Button("Show final warning", role: .destructive) {
                    isShowingFinalResetWarning = true
                }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("This removes every account, category, transaction, scheduled transaction, and exchange rate from the active ledger. Any local recovery snapshot remains available until you delete it here.")
            }
            .confirmationDialog(
                "Final warning: erase the active ledger?",
                isPresented: $isShowingFinalResetWarning,
                titleVisibility: .visible
            ) {
                Button("Erase active ledger", role: .destructive, action: resetLedger)
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("This is the last confirmation. The active ledger will be replaced with an empty one immediately; any local recovery snapshot will remain.")
            }
        }
        .pocketCard()
    }

    private var recoveryCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("Last-good recovery snapshot", systemImage: "arrow.uturn.backward.circle")
                .font(.title3.weight(.bold))

            Text("Pocket Ledger keeps a local recovery copy before resetting or replacing the ledger. It can contain ledger details and available receipt files. Delete it here to remove the copy from app storage.")
                .font(.subheadline)
                .foregroundStyle(PocketLedgerTheme.textSecondary)

            Button {
                isShowingRecoveryConfirmation = true
            } label: {
                Label("Restore last-good snapshot", systemImage: "arrow.uturn.backward")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .tint(PocketLedgerTheme.accent)
            .disabled(isProcessingTransfer)

            Button(role: .destructive) {
                isShowingRecoveryDeletionConfirmation = true
            } label: {
                Label("Delete recovery snapshot", systemImage: "trash")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
            .tint(PocketLedgerTheme.warning)
            .disabled(isProcessingTransfer)
        }
        .pocketCard()
    }

    private var importCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("Import or restore a backup", systemImage: "arrow.down.doc")
                .font(.title3.weight(.bold))

            Text("Choose a Pocket Ledger full backup (.pocketledger) or JSON backup to review and restore your ledger. CSV, TSV, Excel, and SQLite files such as Money Manager's .mmbak open the column-mapping importer.")
                .font(.subheadline)
                .foregroundStyle(PocketLedgerTheme.textSecondary)

            Button {
                isShowingImporter = true
            } label: {
                Label("Choose import file", systemImage: "folder")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .disabled(isProcessingTransfer)

            Text("Supported spreadsheet input is .xlsx. Legacy binary .xls files should be exported as .xlsx, CSV, or TSV first.")
                .font(.footnote)
                .foregroundStyle(PocketLedgerTheme.textTertiary)
        }
        .pocketCard()
    }

    private var transferProgressCard: some View {
        HStack(spacing: 12) {
            ProgressView()
            Text(transferProgress)
                .font(.subheadline.weight(.medium))
                .foregroundStyle(PocketLedgerTheme.textSecondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .pocketGroupedSurface(cornerRadius: 14)
        .accessibilityElement(children: .combine)
    }

    private var errorPresented: Binding<Bool> {
        Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )
    }

    private func importFile(_ result: Result<[URL], Error>) {
        guard !isProcessingTransfer else { return }
        do {
            guard let url = try result.get().first else { return }
            let hasSecurityScope = url.startAccessingSecurityScopedResource()
            isProcessingTransfer = true
            transferProgress = "Reading and preparing import…"
            transferToken = UUID()
            let token = transferToken
            transferTask = Task { @MainActor in
                defer {
                    if hasSecurityScope { url.stopAccessingSecurityScopedResource() }
                    if transferToken == token {
                        isProcessingTransfer = false
                        transferTask = nil
                    }
                }
                let prepared = await Task.detached(priority: .userInitiated) {
                    do {
                        let bytes = try Data(contentsOf: url)
                        if let protected = try ProtectedLedgerBackupCodec.decodeIfProtected(bytes) {
                            switch protected.contentType {
                            case .bundle:
                                let bundle = try LedgerBackupCodec.decodeBundle(protected.data)
                                return PreparedFileImportResult(result: .success(PreparedFileImport(
                                    backup: BackupImportCandidate(
                                        fileName: url.lastPathComponent,
                                        backup: PocketLedgerBackup(data: bundle.data, exportedAt: bundle.exportedAt),
                                        attachmentFiles: Dictionary(uniqueKeysWithValues: bundle.attachments.map { ($0.id, $0.data) })
                                    ),
                                    document: nil
                                )))
                            case .json:
                                let backup = try LedgerBackupCodec.decode(protected.data)
                                return PreparedFileImportResult(result: .success(PreparedFileImport(
                                    backup: BackupImportCandidate(
                                        fileName: url.lastPathComponent,
                                        backup: backup,
                                        attachmentFiles: [:]
                                    ),
                                    document: nil
                                )))
                            }
                        }
                        if let bundle = try? LedgerBackupCodec.decodeBundle(bytes) {
                            return PreparedFileImportResult(result: .success(PreparedFileImport(
                                backup: BackupImportCandidate(
                                    fileName: url.lastPathComponent,
                                    backup: PocketLedgerBackup(data: bundle.data, exportedAt: bundle.exportedAt),
                                    attachmentFiles: Dictionary(uniqueKeysWithValues: bundle.attachments.map { ($0.id, $0.data) })
                                ),
                                document: nil
                            )))
                        }
                        if let backup = try? LedgerBackupCodec.decode(bytes) {
                            return PreparedFileImportResult(result: .success(PreparedFileImport(
                                backup: BackupImportCandidate(
                                    fileName: url.lastPathComponent,
                                    backup: backup,
                                    attachmentFiles: [:]
                                ),
                                document: nil
                            )))
                        }
                        return PreparedFileImportResult(result: .success(PreparedFileImport(
                            backup: nil,
                            document: try FinanceImportParser.parse(url: url, data: bytes)
                        )))
                    } catch {
                        return PreparedFileImportResult(result: .failure(error))
                    }
                }.value
                guard !Task.isCancelled else { return }
                do {
                    let payload = try prepared.result.get()
                    pendingBackup = payload.backup
                    pendingDocument = payload.document
                } catch {
                    errorMessage = error.localizedDescription
                }
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func restoreLastGoodSnapshot() {
        guard store.restoreLastGoodSnapshot() else {
            errorMessage = store.lastActionStatus ?? "The recovery snapshot could not be restored."
            return
        }
    }

    private func exportCompleted(_ result: Result<URL, Error>) {
        let shouldContinueToReset = isContinuingToResetAfterBackup
        isContinuingToResetAfterBackup = false

        switch result {
        case .success:
            if shouldContinueToReset {
                isShowingResetWarning = true
            }
        case .failure(let error):
            errorMessage = error.localizedDescription
        }
    }

    private func startBackupExport(continueToReset: Bool = false) {
        guard !isProcessingTransfer else { return }
        let exportInput = BackupExportInput(
            data: store.data,
            attachmentURLs: store.data.attachments.compactMap { attachment in
                store.attachmentURL(for: attachment.id).map { (attachment.id, $0) }
            }
        )
        isProcessingTransfer = true
        transferProgress = "Building full backup…"
        transferToken = UUID()
        let token = transferToken
        transferTask = Task { @MainActor in
            defer {
                if transferToken == token {
                    isProcessingTransfer = false
                    transferTask = nil
                }
            }
            let prepared = await Task.detached(priority: .userInitiated) {
                do {
                    var files: [UUID: Data] = [:]
                    for (id, url) in exportInput.attachmentURLs {
                        if let file = try? Data(contentsOf: url) { files[id] = file }
                    }
                    return PreparedTransferData(
                        result: .success(try LedgerBackupCodec.encodeBundle(exportInput.data, attachmentData: files)),
                        missingReceiptCount: max(0, exportInput.data.attachments.count - files.count)
                    )
                } catch {
                    return PreparedTransferData(result: .failure(error))
                }
            }.value
            guard !Task.isCancelled, transferToken == token else { return }
            do {
                backupBundleDocument = PocketLedgerBackupBundleDocument(data: try prepared.result.get())
                isContinuingToResetAfterBackup = continueToReset
                missingBackupReceiptCount = prepared.missingReceiptCount
                if missingBackupReceiptCount > 0 {
                    isShowingIncompleteBackupWarning = true
                } else {
                    isExportingBackupBundle = true
                }
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    private func startJSONBackupExport() {
        guard !isProcessingTransfer else { return }
        let exportInput = BackupExportInput(data: store.data, attachmentURLs: [])
        isProcessingTransfer = true
        transferProgress = "Preparing JSON backup…"
        transferToken = UUID()
        let token = transferToken
        transferTask = Task { @MainActor in
            defer {
                if transferToken == token {
                    isProcessingTransfer = false
                    transferTask = nil
                }
            }
            let prepared = await Task.detached(priority: .userInitiated) {
                do {
                    return PreparedTransferData(result: .success(try LedgerBackupCodec.encode(exportInput.data)))
                } catch {
                    return PreparedTransferData(result: .failure(error))
                }
            }.value
            guard !Task.isCancelled, transferToken == token else { return }
            do {
                backupDocument = PocketLedgerBackupDocument(data: try prepared.result.get())
                isExportingBackup = true
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    private func exportCSV() {
        guard !isProcessingTransfer else { return }
        let exportInput = BackupExportInput(data: store.data, attachmentURLs: [])
        isProcessingTransfer = true
        transferProgress = "Preparing CSV…"
        transferToken = UUID()
        let token = transferToken
        transferTask = Task { @MainActor in
            defer {
                if transferToken == token {
                    isProcessingTransfer = false
                    transferTask = nil
                }
            }
            let prepared = await Task.detached(priority: .userInitiated) {
                PreparedTransferData(result: .success(LedgerCSVExporter.data(for: exportInput.data)))
            }.value
            guard !Task.isCancelled, transferToken == token else { return }
            do {
                csvDocument = LedgerCSVDocument(data: try prepared.result.get())
                isExportingCSV = true
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    private func cancelTransfer() {
        transferToken = UUID()
        transferTask?.cancel()
        transferTask = nil
        isProcessingTransfer = false
    }

    private func resetLedger() {
        guard store.resetLedger() else {
            errorMessage = store.lastActionStatus ?? "The ledger could not be reset."
            return
        }
        isShowingResetSuccess = true
    }

    private func deleteRecoverySnapshot() {
        guard store.deleteRecoverySnapshot() else {
            errorMessage = store.lastActionStatus ?? "The recovery snapshot could not be deleted."
            return
        }
    }
}

private struct BackupImportCandidate: Identifiable {
    let id = UUID()
    let fileName: String
    let backup: PocketLedgerBackup
    let attachmentFiles: [UUID: Data]
}

private struct BackupValidationInput: @unchecked Sendable {
    let data: FinanceData
}

private struct BackupValidationOutput: @unchecked Sendable {
    let invalidTransactions: [FinanceDataValidator.InvalidTransactionIssue]
    let validationError: FinanceDataValidationError?
}

@MainActor
private struct BackupRestoreView: View {
    @ObservedObject var store: LedgerStore
    let candidate: BackupImportCandidate

    @Environment(\.dismiss) private var dismiss
    @State private var workingData: FinanceData
    @State private var invalidTransactions: [FinanceDataValidator.InvalidTransactionIssue] = []
    @State private var validationError: FinanceDataValidationError?
    @State private var isValidating = true
    @State private var isShowingReplaceConfirmation = false
    @State private var errorMessage: String?
    @State private var inspectingIssue: FinanceDataValidator.InvalidTransactionIssue?

    init(store: LedgerStore, candidate: BackupImportCandidate) {
        self.store = store
        self.candidate = candidate
        _workingData = State(initialValue: candidate.backup.data)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Backup") {
                    LabeledContent("File", value: candidate.fileName)
                    LabeledContent("Created", value: candidate.backup.exportedAt.formatted(.dateTime.month(.abbreviated).day().year().hour().minute()))
                    LabeledContent("Accounts", value: "\(workingData.accounts.count)")
                    LabeledContent("Categories", value: "\(workingData.categories.count)")
                    LabeledContent("Transactions", value: "\(workingData.transactions.count)")
                    LabeledContent("Scheduled transactions", value: "\(workingData.scheduledTransactions.count)")
                    LabeledContent("Savings goals", value: "\(workingData.savingsGoals.count)")
                    LabeledContent("Exchange rates", value: "\(workingData.exchangeRates.count)")
                    LabeledContent("Metal purchases", value: "\(workingData.accounts.reduce(0) { $0 + ($1.tracking?.metalPurchases.count ?? 0) })")
                    LabeledContent("Metal sales", value: "\(workingData.accounts.reduce(0) { $0 + ($1.tracking?.metalPurchases.reduce(0) { $0 + $1.sales.count } ?? 0) })")
                    if !workingData.attachments.isEmpty {
                        LabeledContent("Attachments", value: "\(workingData.attachments.count)")
                        if candidate.attachmentFiles.count < workingData.attachments.count {
                            Text("Some receipt files are missing from this backup. Those receipts will show as unavailable after restore.")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }
                    }
                }

                if isValidating {
                    Section {
                        HStack(spacing: 10) {
                            ProgressView()
                            Text("Checking backup…")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }
                    }
                } else if !invalidTransactions.isEmpty {
                    Section {
                        ForEach(invalidTransactions) { issue in
                            invalidTransactionRow(issue)
                        }
                    } header: {
                        Text("Invalid transactions (\(invalidTransactions.count))")
                    } footer: {
                        Text("Tap a transaction to inspect, edit, or remove it before restoring.")
                    }
                } else if let validationError {
                    Section("Validation issue") {
                        Text(validationError.localizedDescription)
                            .font(.footnote)
                            .foregroundStyle(PocketLedgerTheme.warning)
                    }
                }

                Section {
                    Button("Merge into current ledger", action: merge)
                        .disabled(isValidating)

                    Button("Replace current ledger", role: .destructive) {
                        isShowingReplaceConfirmation = true
                    }
                    .disabled(isValidating)
                } footer: {
                    Text("Merge keeps existing records and adds records with new IDs, including purchases and sales within existing asset accounts. Replace removes the current ledger and restores this backup exactly.")
                }
            }
            .pocketListSurface()
            .navigationTitle("Restore backup")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
            .sheet(item: $inspectingIssue) { issue in
                BackupTransactionRepairView(
                    transactionIndex: issue.index,
                    data: workingData,
                    onSave: { updated in
                        if let idx = workingData.transactions.firstIndex(where: { $0.id == updated.id }) {
                            workingData.transactions[idx] = updated
                        }
                    },
                    onDelete: { id in
                        workingData.transactions.removeAll { $0.id == id }
                    }
                )
            }
            .confirmationDialog(
                "Replace the current ledger?",
                isPresented: $isShowingReplaceConfirmation,
                titleVisibility: .visible
            ) {
                Button("Replace ledger", role: .destructive, action: replace)
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("The active ledger, including its savings goals, will be replaced by the backup.")
            }
            .alert("Restore failed", isPresented: errorPresented) {
                Button("OK") { errorMessage = nil }
            } message: {
                Text(errorMessage ?? "")
            }
            .task(id: workingData) {
                isValidating = true
                let input = BackupValidationInput(data: workingData)
                let output = await Task.detached(priority: .userInitiated) {
                    BackupValidationOutput(
                        invalidTransactions: FinanceDataValidator.invalidTransactions(in: input.data),
                        validationError: FinanceDataValidator.validate(input.data)
                    )
                }.value
                guard !Task.isCancelled else { return }
                invalidTransactions = output.invalidTransactions
                validationError = output.validationError
                isValidating = false
            }
        }
    }

    @ViewBuilder
    private func invalidTransactionRow(_ issue: FinanceDataValidator.InvalidTransactionIssue) -> some View {
        Button {
            inspectingIssue = issue
        } label: {
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Transaction #\(issue.index + 1)")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(PocketLedgerTheme.textPrimary)
                    Spacer()
                    Text(issue.transaction.date.formatted(date: .abbreviated, time: .omitted))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Text(issue.transaction.note.isEmpty ? issue.transaction.kind.displayName : issue.transaction.note)
                    .font(.subheadline)
                    .foregroundStyle(PocketLedgerTheme.textPrimary)
                    .lineLimit(1)
                Text(issue.error.localizedDescription)
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.warning)
            }
            .padding(.vertical, 2)
        }
    }

    private var errorPresented: Binding<Bool> {
        Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )
    }

    private func merge() {
        guard store.mergeData(
            workingData,
            attachmentFiles: candidate.attachmentFiles
        ) else {
            errorMessage = store.lastActionStatus ?? "The backup could not be saved."
            return
        }
        dismiss()
    }

    private func replace() {
        guard store.replaceData(
            workingData,
            attachmentFiles: candidate.attachmentFiles
        ) else {
            errorMessage = store.lastActionStatus ?? "The backup could not be saved."
            return
        }
        dismiss()
    }
}

@MainActor
private struct BackupTransactionRepairView: View {
    let transactionIndex: Int
    let data: FinanceData
    let onSave: (LedgerTransaction) -> Void
    let onDelete: (UUID) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var draft: LedgerTransaction
    @State private var rateText: String
    @State private var rateBase: LedgerCurrency
    @State private var rateQuote: LedgerCurrency
    @State private var hasExchangeRate: Bool
    @State private var isShowingDeleteConfirm = false

    init(
        transactionIndex: Int,
        data: FinanceData,
        onSave: @escaping (LedgerTransaction) -> Void,
        onDelete: @escaping (UUID) -> Void
    ) {
        self.transactionIndex = transactionIndex
        self.data = data
        self.onSave = onSave
        self.onDelete = onDelete
        let tx = data.transactions[transactionIndex]
        _draft = State(initialValue: tx)
        if let rate = tx.exchangeRate {
            _hasExchangeRate = State(initialValue: true)
            _rateBase = State(initialValue: rate.baseCurrency)
            _rateQuote = State(initialValue: rate.quoteCurrency)
            _rateText = State(initialValue: NSDecimalNumber(decimal: rate.quoteUnitsPerBaseUnit).stringValue)
        } else {
            _hasExchangeRate = State(initialValue: false)
            _rateBase = State(initialValue: .usd)
            _rateQuote = State(initialValue: .lbp)
            _rateText = State(initialValue: "89500")
        }
    }

    private var currentTransaction: LedgerTransaction {
        var tx = draft
        if hasExchangeRate,
           rateBase != rateQuote,
           let parsed = Decimal(string: rateText.trimmingCharacters(in: .whitespacesAndNewlines)),
           parsed > 0 {
            tx.exchangeRate = ExchangeRate(baseCurrency: rateBase, quoteCurrency: rateQuote, quoteUnitsPerBaseUnit: parsed)
        } else if !hasExchangeRate {
            tx.exchangeRate = nil
        }
        return tx
    }

    private var currentError: FinanceTransactionValidationError? {
        FinanceTransactionValidator.validate(
            currentTransaction,
            in: data,
            allowArchivedReferences: true
        )
    }

    private func accountLabel(for id: UUID) -> String {
        if let account = data.accounts.first(where: { $0.id == id }) {
            return "\(account.name) (\(account.currency.rawValue))"
        }
        return "Missing account"
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Status") {
                    if let currentError {
                        Label(currentError.localizedDescription, systemImage: "exclamationmark.triangle.fill")
                            .foregroundStyle(PocketLedgerTheme.warning)
                            .font(.footnote)
                    } else {
                        Label("Transaction is valid and ready to save.", systemImage: "checkmark.circle.fill")
                            .foregroundStyle(PocketLedgerTheme.positive)
                            .font(.footnote)
                    }
                }

                Section("Details") {
                    LabeledContent("Transaction #", value: "\(transactionIndex + 1)")
                    LabeledContent("Date", value: draft.date.formatted(.dateTime.month(.abbreviated).day().year().hour().minute()))
                    TextField("Note", text: $draft.note)
                    Picker("Type", selection: $draft.kind) {
                        ForEach(TransactionKind.allCases) { kind in
                            Text(kind.displayName).tag(kind)
                        }
                    }
                    Picker("Category", selection: $draft.categoryID) {
                        Text("Uncategorized").tag(Optional<UUID>.none)
                        ForEach(data.categories) { category in
                            Text(category.name).tag(Optional(category.id))
                        }
                    }
                }

                Section("Outflows (\(draft.outflows.count))") {
                    ForEach(draft.outflows.indices, id: \.self) { index in
                        movementEditor(for: $draft.outflows[index], onRemove: { draft.outflows.remove(at: index) })
                    }
                    if let firstAccount = data.accounts.first {
                        Button("Add outflow") {
                            draft.outflows.append(MoneyMovement(accountID: firstAccount.id, money: Money(currency: firstAccount.currency, minorUnits: 100)))
                        }
                    }
                }

                Section("Inflows (\(draft.inflows.count))") {
                    ForEach(draft.inflows.indices, id: \.self) { index in
                        movementEditor(for: $draft.inflows[index], onRemove: { draft.inflows.remove(at: index) })
                    }
                    if let firstAccount = data.accounts.first {
                        Button("Add inflow") {
                            draft.inflows.append(MoneyMovement(accountID: firstAccount.id, money: Money(currency: firstAccount.currency, minorUnits: 100)))
                        }
                    }
                }

                Section("Exchange rate") {
                    Toggle("Include exchange rate", isOn: $hasExchangeRate)
                    if hasExchangeRate {
                        Picker("Base currency", selection: $rateBase) {
                            ForEach(LedgerCurrency.allCases) { c in Text(c.rawValue).tag(c) }
                        }
                        Picker("Quote currency", selection: $rateQuote) {
                            ForEach(LedgerCurrency.allCases) { c in Text(c.rawValue).tag(c) }
                        }
                        TextField("1 \(rateBase.rawValue) in \(rateQuote.rawValue)", text: $rateText)
                            .keyboardType(.decimalPad)
                    }
                }

                if !draft.attachmentIDs.isEmpty {
                    let validAttachmentIDs = Set(data.attachments.map(\.id))
                    let missingCount = draft.attachmentIDs.filter { !validAttachmentIDs.contains($0) }.count
                    if missingCount > 0 {
                        Section("Attachments") {
                            Button("Remove \(missingCount) missing attachment reference(s)") {
                                draft.attachmentIDs.removeAll { !validAttachmentIDs.contains($0) }
                            }
                        }
                    }
                }

                Section {
                    Button("Remove transaction from backup", role: .destructive) {
                        isShowingDeleteConfirm = true
                    }
                }
            }
            .pocketListSurface()
            .navigationTitle("Inspect #\(transactionIndex + 1)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Apply") {
                        onSave(currentTransaction)
                        dismiss()
                    }
                }
            }
            .confirmationDialog(
                "Remove transaction #\(transactionIndex + 1) from this restore?",
                isPresented: $isShowingDeleteConfirm,
                titleVisibility: .visible
            ) {
                Button("Remove transaction", role: .destructive) {
                    onDelete(draft.id)
                    dismiss()
                }
                Button("Cancel", role: .cancel) {}
            }
        }
    }

    @ViewBuilder
    private func movementEditor(for movement: Binding<MoneyMovement>, onRemove: @escaping () -> Void) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Picker("Account", selection: movement.accountID) {
                if !data.accounts.contains(where: { $0.id == movement.wrappedValue.accountID }) {
                    Text(accountLabel(for: movement.wrappedValue.accountID)).tag(movement.wrappedValue.accountID)
                }
                ForEach(data.accounts) { account in
                    Text("\(account.name) (\(account.currency.rawValue))").tag(account.id)
                }
            }
            HStack {
                Picker("Currency", selection: Binding(
                    get: { movement.wrappedValue.money.currency },
                    set: { newCurrency in
                        movement.wrappedValue.money = Money(currency: newCurrency, minorUnits: movement.wrappedValue.money.minorUnits)
                    }
                )) {
                    ForEach(LedgerCurrency.allCases) { c in Text(c.rawValue).tag(c) }
                }
                .labelsHidden()
                TextField(
                    "Amount",
                    text: Binding(
                        get: {
                            let m = movement.wrappedValue.money
                            return NSDecimalNumber(decimal: Decimal(m.minorUnits) / Decimal(m.currency.minorUnitScale)).stringValue
                        },
                        set: { text in
                            if let parsed = Money.parse(text, currency: movement.wrappedValue.money.currency) {
                                movement.wrappedValue.money = parsed
                            }
                        }
                    )
                )
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                Button(role: .destructive, action: onRemove) {
                    Image(systemName: "trash")
                }
                .buttonStyle(.borderless)
            }
        }
        .padding(.vertical, 2)
    }
}
