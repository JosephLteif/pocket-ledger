import Foundation
import AppIntents
import SwiftUI
import UniformTypeIdentifiers
import UIKit

private struct MovementDraft: Identifiable, Equatable {
    let id = UUID()
    var accountID: UUID
    var currency: LedgerCurrency
    var amount: String
    var categoryID: UUID? = nil

    var positiveAmount: Money? {
        guard let money = Money.parse(amount, currency: currency), money.minorUnits > 0 else { return nil }
        return money
    }
}

private struct ExpenseLoanDraft: Identifiable, Equatable {
    let id = UUID()
    var amount: String = ""
    var counterparty: String = ""
    var selectedCounterparty: String?
}

private enum TransactionValidationField: Hashable {
    case amount(UUID)
    case exchangeRate
}

private struct TransactionFieldCorrection: Equatable {
    let id = UUID()
    let field: TransactionValidationField
}

enum FinanceTransactionDefaults {
    static func primaryAccount(
        in accounts: [Account],
        sourceAccountID: UUID?,
        scheduledAccountID: UUID?,
        rememberedAccountID: UUID?,
        preferredCurrency: LedgerCurrency?
    ) -> Account? {
        if let id = sourceAccountID ?? scheduledAccountID,
           let account = accounts.first(where: { $0.id == id }) {
            return account
        }
        if let rememberedAccountID,
           let account = accounts.first(where: {
               $0.id == rememberedAccountID
                   && !$0.isArchived
                   && (preferredCurrency == nil || $0.currency == preferredCurrency)
           }) {
            return account
        }
        return accounts.first { account in
            !account.isArchived && (preferredCurrency == nil || account.currency == preferredCurrency)
        }
    }

    static func categoryID(
        sourceTransaction: LedgerTransaction?,
        scheduledTransaction: ScheduledTransaction?,
        rememberedCategoryID: UUID?,
        activeCategories: [LedgerCategory]
    ) -> UUID? {
        if let sourceTransaction { return sourceTransaction.categoryID }
        if let scheduledTransaction { return scheduledTransaction.categoryID }
        return rememberedCategoryID.flatMap { id in activeCategories.first(where: { $0.id == id })?.id }
            ?? activeCategories.first(where: { $0.parentID != nil })?.id
            ?? activeCategories.first?.id
    }
}

private struct PendingAttachment: Equatable, Identifiable {
    let id = UUID()
    let data: Data
    let fileName: String
    let contentType: String
}

private struct TransactionEditorSnapshot: Equatable {
    let templateName: String
    let note: String
    let date: Date
    let kind: TransactionKind
    let timing: TransactionTiming
    let scheduleFrequency: ScheduleFrequency
    let monthlyRule: ScheduleMonthlyRule
    let scheduleEnabled: Bool
    let categoryID: UUID?
    let dueCurrency: LedgerCurrency
    let amountDue: String
    let outflows: [MovementDraft]
    let inflows: [MovementDraft]
    let expenseLoanDrafts: [ExpenseLoanDraft]
    let legacyRequestedChange: Money?
    let useCustomRate: Bool
    let rateBase: LedgerCurrency
    let rateQuote: LedgerCurrency
    let rateText: String
    let attachmentIDs: [UUID]
    let deletedAttachmentIDs: Set<UUID>
    let attachmentReplacements: [UUID: PendingAttachment]
    let addedAttachments: [PendingAttachment]
}

@MainActor
private struct MovementLineEditor: View {
    @ObservedObject var store: LedgerStore
    @Binding var line: MovementDraft
    let amountPlaceholder: String
    let allowsArchivedAccount: Bool
    var focusAmountOnAppear = false
    var focusRequest: UUID?

    var body: some View {
        let availableCurrencies = LedgerCurrency.allCases.filter { currency in
            store.activeAccounts.contains { $0.currency == currency }
                || (allowsArchivedAccount && store.account(with: line.accountID)?.currency == currency)
        }

        return VStack(alignment: .leading, spacing: 8) {
            CurrencyInputField(
                amountPlaceholder,
                text: $line.amount,
                currency: Binding(
                    get: { line.currency },
                    set: { currency in
                        line.currency = currency
                        if let account = store.activeAccounts.first(where: { $0.currency == currency }) {
                            line.accountID = account.id
                        }
                    }
                ),
                selectableCurrencies: availableCurrencies,
                focusOnAppear: focusAmountOnAppear,
                focusRequest: focusRequest
            )
            if focusRequest != nil, line.amount.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Label("Enter an amount.", systemImage: "exclamationmark.circle")
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.warning)
            } else if !line.amount.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
               let amount = Money.parse(line.amount, currency: line.currency), amount.minorUnits <= 0 {
                Label("Enter an amount greater than zero.", systemImage: "exclamationmark.circle")
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.warning)
            } else if !line.amount.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                      Money.parse(line.amount, currency: line.currency) == nil {
                Label("Enter a valid amount in \(line.currency.rawValue).", systemImage: "exclamationmark.circle")
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.warning)
            }

            Picker("Account", selection: $line.accountID) {
                ForEach(store.data.accounts.filter { account in
                    account.currency == line.currency
                        && (!account.isArchived || (allowsArchivedAccount && account.id == line.accountID))
                }) { account in
                    Text("\(account.name) (\(account.currency.rawValue))")
                        .tag(account.id)
                }
            }
            .pickerStyle(.menu)
            if !store.data.accounts.contains(where: { $0.id == line.accountID && $0.currency == line.currency }) {
                Label("Choose an account that uses \(line.currency.rawValue).", systemImage: "exclamationmark.circle")
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.warning)
            }
        }
    }
}

private enum TransactionEditorType: String, CaseIterable, Identifiable, Hashable {
    case expense
    case income
    case transfer
    case loan
    case physicalAsset
    case investment

    var id: String { rawValue }

    var displayName: String {
        if self == .physicalAsset { return "Physical asset" }
        if self == .investment { return "Investment" }
        guard let transactionKind else { return "Loan" }
        return transactionKind.displayName
    }

    var transactionKind: TransactionKind? {
        switch self {
        case .expense: return .expense
        case .income: return .income
        case .transfer: return .transfer
        case .loan, .physicalAsset, .investment: return nil
        }
    }

    init(_ kind: TransactionKind) {
        switch kind {
        case .expense: self = .expense
        case .income: self = .income
        case .transfer: self = .transfer
        }
    }
}

@MainActor
struct TransactionEditor: View {
    private static let lastAccountKey = "pocketLedger.lastTransactionAccount"
    private static let lastCategoryKey = "pocketLedger.lastExpenseCategory"

    @ObservedObject var store: LedgerStore
    @ObservedObject private var proAccess = ProEntitlementStore.shared
    @Environment(\.dismiss) private var dismiss
    @State private var note = ""
    @State private var templateName = ""
    @State private var date = Date.now
    @State private var kind: TransactionKind = .expense
    @State private var specialEditorPath: [TransactionEditorType] = []
    @State private var dismissAfterSpecialEditorSave = false
    @State private var assetCreatedNotice = false
    @State private var loanCreatedNotice = false
    @State private var timing: TransactionTiming = .now
    @State private var scheduleFrequency: ScheduleFrequency = .once
    @State private var monthlyRule: ScheduleMonthlyRule = .dayOfMonth
    @State private var scheduleEnabled = true
    @State private var categoryID: UUID?
    @State private var isSelectingCategory = false
    @State private var categorySelectionPaymentID: UUID?
    @State private var dueCurrency: LedgerCurrency = .usd
    @State private var amountDue = ""
    @State private var outflows: [MovementDraft]
    @State private var inflows: [MovementDraft] = []
    @State private var expenseLoanDrafts: [ExpenseLoanDraft] = []
    @State private var legacyRequestedChange: Money?
    @State private var useCustomRate = true
    @State private var automaticTransferDestinationAmount: String?
    @State private var rateBase: LedgerCurrency = .usd
    @State private var rateQuote: LedgerCurrency = .lbp
    @State private var rateText = ""
    @State private var attachmentIDs: [UUID]
    @State private var previewAttachment: LedgerAttachment?
    @State private var previewDraftAttachment: PendingAttachment?
    @State private var isAddingTransferAccount = false
    @State private var isShowingAttachmentImporter = false
    @State private var replacingAttachmentID: UUID?
    @State private var isReadingAttachment = false
    @State private var attachmentIDsPendingDeletion: Set<UUID> = []
    @State private var attachmentReplacements: [UUID: PendingAttachment] = [:]
    @State private var addedAttachments: [PendingAttachment] = []
    @State private var originalEditorSnapshot: TransactionEditorSnapshot?
    @State private var isShowingDiscardConfirmation = false
    @State private var isShowingProUpgrade = false
    @State private var errorMessage: String?
    @State private var fieldCorrection: TransactionFieldCorrection?
    @FocusState private var isRateFocused: Bool
    @State private var showsExpenseOptions = false
    @State private var isShowingMoreDetails = false
    @State private var saveFeedbackTrigger = 0
    private let editingScheduleID: UUID?
    private let editingScheduleLastRunDate: Date?
    private let editingScheduleNextRunDate: Date?
    private let editingScheduleFrequency: ScheduleFrequency?
    private let editingScheduleRecurrenceDay: Int?
    private let editingScheduleReminderTiming: ScheduledReminderTiming?
    private let editingTransactionID: UUID?
    private let editingTemplateID: UUID?
    private let isCreatingTemplate: Bool
    private let hasPrefilledTransactionContent: Bool
    private let scannedAttachment: PendingAttachment?
    private let initialReceiptItems: [LedgerReceiptLineItem]

    init(
        store: LedgerStore,
        initialKind: TransactionKind = .expense,
        initialAmount: Money? = nil,
        initialBillTotal: Money? = nil,
        initialNote: String? = nil,
        initialTiming: TransactionTiming = .now,
        initialFrequency: ScheduleFrequency = .once,
        scheduledTransaction: ScheduledTransaction? = nil,
        transaction: LedgerTransaction? = nil,
        prefilledTransaction: LedgerTransaction? = nil,
        template: LedgerTemplate? = nil,
        editingTemplate: LedgerTemplate? = nil,
        createTemplate: Bool = false,
        initialAttachmentData: Data? = nil,
        initialAttachmentFileName: String? = nil,
        initialAttachmentContentType: String? = nil,
        initialReceiptItems: [LedgerReceiptLineItem] = []
    ) {
        _store = ObservedObject(wrappedValue: store)
        let sourceTransaction = transaction ?? prefilledTransaction
            ?? editingTemplate?.transactionTemplate
            ?? template?.transactionTemplate
        let rememberedAccount = UserDefaults.standard.string(forKey: Self.lastAccountKey)
            .flatMap(UUID.init(uuidString:))
            .flatMap { id in store.activeAccounts.first(where: { $0.id == id }) }
        let preferredCurrency = sourceTransaction?.outflows.first?.money.currency
            ?? sourceTransaction?.inflows.first?.money.currency
            ?? scheduledTransaction?.outflows.first?.money.currency
            ?? scheduledTransaction?.inflows.first?.money.currency
            ?? initialAmount?.currency
            ?? rememberedAccount?.currency
        let existingAccountID = sourceTransaction?.outflows.first?.accountID
            ?? sourceTransaction?.inflows.first?.accountID
            ?? scheduledTransaction?.outflows.first?.accountID
            ?? scheduledTransaction?.inflows.first?.accountID
        let firstAccount = FinanceTransactionDefaults.primaryAccount(
            in: store.data.accounts,
            sourceAccountID: sourceTransaction == nil ? nil : existingAccountID,
            scheduledAccountID: scheduledTransaction == nil ? nil : existingAccountID,
            rememberedAccountID: rememberedAccount?.id,
            preferredCurrency: preferredCurrency
        )
        let firstAccountID = firstAccount?.id ?? UUID()
        let resolvedInitialKind = sourceTransaction?.kind ?? scheduledTransaction?.kind ?? initialKind
        let initialDestinationAccount = store.activeAccounts.first { account in
            account.id != firstAccountID
        } ?? firstAccount
        let initialDestinationAccountID = initialDestinationAccount?.id ?? firstAccountID
        let amountDue = sourceTransaction?.amountDue ?? scheduledTransaction?.amountDue ?? initialBillTotal
        let initialCurrencies = LedgerCurrency.allCases.filter { currency in
            let initialOutflows = sourceTransaction?.outflows ?? scheduledTransaction?.outflows ?? []
            let initialInflows = sourceTransaction?.inflows ?? scheduledTransaction?.inflows ?? []
            return initialOutflows.contains { $0.money.currency == currency }
                || initialInflows.contains { $0.money.currency == currency }
                || initialOutflows.contains { store.account(with: $0.accountID)?.currency == currency }
                || initialInflows.contains { store.account(with: $0.accountID)?.currency == currency }
                || (resolvedInitialKind == .transfer && [
                    firstAccount?.currency,
                    initialDestinationAccount?.currency
                ].compactMap { $0 }.contains(currency))
        }
        let initialRateBase = sourceTransaction?.exchangeRate?.baseCurrency
            ?? scheduledTransaction?.exchangeRate?.baseCurrency
            ?? initialCurrencies.first
            ?? .usd
        let initialRateQuote = sourceTransaction?.exchangeRate?.quoteCurrency
            ?? scheduledTransaction?.exchangeRate?.quoteCurrency
            ?? initialCurrencies.first(where: { $0 != initialRateBase })
            ?? (initialRateBase == .usd ? .lbp : .usd)
        let initialSavedRate = sourceTransaction?.exchangeRate
            ?? scheduledTransaction?.exchangeRate
            ?? store.exchangeRate(base: initialRateBase, quote: initialRateQuote)
        let rememberedCategoryID = UserDefaults.standard.string(forKey: Self.lastCategoryKey)
            .flatMap(UUID.init(uuidString:))
        let initialCategoryID = FinanceTransactionDefaults.categoryID(
            sourceTransaction: sourceTransaction,
            scheduledTransaction: scheduledTransaction,
            rememberedCategoryID: rememberedCategoryID,
            activeCategories: store.activeCategories
        )
        _note = State(initialValue: sourceTransaction?.note ?? scheduledTransaction?.note ?? initialNote ?? "")
        _templateName = State(initialValue: editingTemplate?.name ?? "")
        _date = State(initialValue: transaction?.date ?? scheduledTransaction?.nextRunDate ?? .now)
        _kind = State(initialValue: resolvedInitialKind)
        _timing = State(initialValue: transaction == nil && scheduledTransaction == nil ? initialTiming : transaction == nil ? .scheduled : .now)
        _scheduleFrequency = State(initialValue: scheduledTransaction?.frequency ?? initialFrequency)
        _monthlyRule = State(initialValue: scheduledTransaction?.monthlyRule ?? .dayOfMonth)
        _scheduleEnabled = State(initialValue: scheduledTransaction?.isEnabled ?? true)
        _dueCurrency = State(initialValue: amountDue?.currency ?? preferredCurrency ?? .usd)
        _amountDue = State(initialValue: amountDue.map { Self.inputText(for: $0) } ?? "")
        _outflows = State(
            initialValue: (sourceTransaction?.outflows ?? scheduledTransaction?.outflows)?.map {
                MovementDraft(
                    accountID: $0.accountID,
                    currency: $0.money.currency,
                    amount: Self.inputText(for: $0.money),
                    categoryID: $0.categoryID ?? (resolvedInitialKind == .expense ? initialCategoryID : nil)
                )
            } ?? [
                MovementDraft(
                    accountID: firstAccountID,
                    currency: initialAmount?.currency ?? firstAccount?.currency ?? preferredCurrency ?? .usd,
                    amount: initialAmount.map { Self.inputText(for: $0) } ?? "",
                    categoryID: resolvedInitialKind == .expense ? initialCategoryID : nil
                )
            ]
        )
        _inflows = State(
            initialValue: (sourceTransaction?.inflows ?? scheduledTransaction?.inflows)?.map {
                MovementDraft(
                    accountID: $0.accountID,
                    currency: $0.money.currency,
                    amount: Self.inputText(for: $0.money),
                    categoryID: $0.categoryID
                )
            } ?? (resolvedInitialKind == .transfer
                ? [
                    MovementDraft(
                        accountID: initialDestinationAccountID,
                        currency: initialDestinationAccount?.currency ?? .usd,
                        amount: ""
                    )
                ]
                : [])
        )
        _isShowingMoreDetails = State(initialValue:
            sourceTransaction?.exchangeRate != nil
                || scheduledTransaction?.exchangeRate != nil
                || initialCurrencies.count > 1
                || !initialReceiptItems.isEmpty
        )
        _legacyRequestedChange = State(
            initialValue: (sourceTransaction?.changeAdjustment ?? scheduledTransaction?.changeAdjustment)?.requested
        )
        _rateBase = State(initialValue: initialRateBase)
        _rateQuote = State(initialValue: initialRateQuote)
        _useCustomRate = State(
            initialValue: resolvedInitialKind == .transfer
                ? sourceTransaction?.exchangeRate != nil
                    || scheduledTransaction?.exchangeRate != nil
                : true
        )
        _rateText = State(
            initialValue: initialSavedRate.map {
                ExchangeRate.formattedInput($0.quoteUnitsPerBaseUnit)
            } ?? ""
        )
        _attachmentIDs = State(initialValue: transaction?.attachmentIDs ?? [])
        _categoryID = State(
            initialValue: initialCategoryID
        )
        editingScheduleID = scheduledTransaction?.id
        editingScheduleLastRunDate = scheduledTransaction?.lastRunDate
        editingScheduleNextRunDate = scheduledTransaction?.nextRunDate
        editingScheduleFrequency = scheduledTransaction?.frequency
        editingScheduleRecurrenceDay = scheduledTransaction?.recurrenceDay
        editingScheduleReminderTiming = scheduledTransaction?.reminderTiming
        editingTransactionID = transaction?.id
        editingTemplateID = editingTemplate?.id
        isCreatingTemplate = createTemplate
        hasPrefilledTransactionContent = sourceTransaction != nil
        if let initialAttachmentData, let initialAttachmentFileName, let initialAttachmentContentType {
            scannedAttachment = PendingAttachment(
                data: initialAttachmentData,
                fileName: initialAttachmentFileName,
                contentType: initialAttachmentContentType
            )
        } else {
            scannedAttachment = nil
        }
        self.initialReceiptItems = initialReceiptItems
    }

    var body: some View {
        NavigationStack(path: $specialEditorPath) {
            ScrollViewReader { scroll in
                editorForm
                    .onChange(of: fieldCorrection) { _, correction in
                        guard let correction else { return }
                        scroll.scrollTo(correction.field, anchor: .center)
                    }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationDestination(for: TransactionEditorType.self) { editorType in
                switch editorType {
                case .loan:
                    LoanEditor(store: store, onSave: {
                        if hasUnsavedChanges {
                            loanCreatedNotice = true
                        } else {
                            dismissAfterSpecialEditorSave = true
                        }
                    }, wrapsInNavigationStack: false)
                case .physicalAsset, .investment:
                    AssetPurchaseEditor(
                        store: store,
                        accountType: editorType == .physicalAsset ? .physicalAsset : .investment,
                        onSave: {
                            if hasUnsavedChanges {
                                assetCreatedNotice = true
                            } else {
                                dismissAfterSpecialEditorSave = true
                            }
                        },
                        wrapsInNavigationStack: false
                    )
                case .expense, .income, .transfer:
                    EmptyView()
                }
            }
            .onAppear {
                if kind == .transfer && inflows.isEmpty {
                    inflows.append(newReceivingMovementDraft)
                }
                synchronizeRatePair()
                synchronizeAutomaticTransferAmount()
                if originalEditorSnapshot == nil {
                    originalEditorSnapshot = editorSnapshot
                }
            }
            .onChange(of: kind) { _, newKind in
                handleKindChange(newKind)
            }
            .onChange(of: selectedCurrencies) { _, _ in
                if kind == .expense && selectedCurrencies.count > 1 {
                    isShowingMoreDetails = true
                }
                synchronizeRatePair()
                synchronizeAutomaticTransferAmount()
            }
            .onChange(of: outflows) { _, _ in
                synchronizeAutomaticTransferAmount()
            }
            .onChange(of: inflows) { oldInflows, newInflows in
                let amountWasEdited = oldInflows.first?.amount != newInflows.first?.amount
                if amountWasEdited,
                   newInflows.first?.amount != automaticTransferDestinationAmount {
                    self.automaticTransferDestinationAmount = nil
                    synchronizeRatePair()
                    return
                }
                synchronizeRatePair()
                synchronizeAutomaticTransferAmount()
            }
            .onChange(of: useCustomRate) { _, _ in
                if useCustomRate {
                    prepareCustomRate()
                }
                synchronizeAutomaticTransferAmount()
            }
            .onChange(of: rateText) { _, _ in
                guard useCustomRate else { return }
                synchronizeAutomaticTransferAmount()
            }
            .interactiveDismissDisabled(hasUnsavedChanges || isReadingAttachment)
            .pocketListSurface()
            .navigationTitle(navigationTitle)
            .navigationBarTitleDisplayMode(.inline)
            .sensoryFeedback(.success, trigger: saveFeedbackTrigger)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel", action: cancel)
                        .disabled(isReadingAttachment)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(saveButtonTitle, action: save)
                         .disabled(isReadingAttachment || simpleTransferIssue != nil)
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Done", action: dismissKeyboard)
                }
            }
            .alert("Transaction not saved", isPresented: errorPresented) {
                Button("OK") { errorMessage = nil }
            } message: {
                Text(verbatim: errorMessage ?? "")
            }
            .confirmationDialog(
                "Discard changes?",
                isPresented: $isShowingDiscardConfirmation,
                titleVisibility: .visible
            ) {
                Button("Discard changes", role: .destructive) { dismiss() }
                Button("Keep editing", role: .cancel) {}
            } message: {
                Text("Your transaction and receipt changes have not been saved.")
            }
            .sheet(item: $previewAttachment) { attachment in
                NavigationStack {
                    AttachmentPreviewView(
                        fileName: attachment.fileName,
                        contentType: attachment.contentType,
                        url: store.attachmentURL(for: attachment.id)
                    )
                }
            }
            .sheet(item: $previewDraftAttachment) { attachment in
                NavigationStack {
                    AttachmentPreviewView(
                        fileName: attachment.fileName,
                        contentType: attachment.contentType,
                        data: attachment.data
                    )
                }
            }
            .sheet(isPresented: $isAddingTransferAccount) {
                AccountEditor(store: store, initialCurrency: outflows.first?.currency ?? .usd)
            }
            .sheet(isPresented: $isSelectingCategory, onDismiss: {
                categorySelectionPaymentID = nil
            }) {
                CategorySelectionSheet(
                    categories: selectableCategories,
                    selectedCategoryID: categorySelectionBinding,
                    includeUncategorized: allowsUncategorizedSelection,
                    allowsParentSelection: false
                )
            }
            .fileImporter(
                isPresented: $isShowingAttachmentImporter,
                allowedContentTypes: [.image, .pdf],
                allowsMultipleSelection: false,
                onCompletion: importAttachment
            )
        }
        .onChange(of: specialEditorPath) { _, path in
            guard path.isEmpty, dismissAfterSpecialEditorSave else { return }
            dismissAfterSpecialEditorSave = false
            dismiss()
        }
        .userActivity(
            "com.josephlteif.pocketledger.viewing-transaction",
            element: visibleTransactionEntity
        ) { entity, activity in
            activity.title = "Viewing \(entity.note.isEmpty ? entity.kind : entity.note)"
            activity.appEntityIdentifier = EntityIdentifier(for: entity)
        }
        .sheet(isPresented: $isShowingProUpgrade) {
            ProUpgradeView(access: proAccess)
        }
    }

    private var editorForm: some View {
        Form {
            Section {
                Picker("Type", selection: transactionEditorTypeBinding) {
                    ForEach(availableTransactionEditorTypes) { editorType in
                        Text(editorType.displayName).tag(editorType)
                    }
                }
                .pickerStyle(.menu)
            }

            if assetCreatedNotice {
                Section {
                    Label("Asset purchase saved. Your transaction draft is still open.", systemImage: "checkmark.circle.fill")
                        .font(.footnote)
                        .foregroundStyle(PocketLedgerTheme.positive)
                }
            }
            if loanCreatedNotice {
                Section {
                    Label("Loan created. Your transaction draft is still open.", systemImage: "checkmark.circle.fill")
                        .font(.footnote)
                        .foregroundStyle(PocketLedgerTheme.positive)
                }
            }

            if isTemplateEditor {
                Section("Template") {
                    TextField("Template name", text: $templateName)
                }
            }

            if kind == .expense {
                expensePaymentsSection
                moreDetailsSection
                Section {
                    if timing == .now {
                        DatePicker("Date", selection: $date, displayedComponents: .date)
                            .datePickerStyle(.compact)
                            .id(date)
                    }
                    TextField("What was this for?", text: $note, axis: .vertical)
                        .lineLimit(1...5)
                }
                attachmentSection
                if showsExpenseOptions || timing == .scheduled || !inflows.isEmpty || !expenseLoanDrafts.isEmpty {
                    timingSection
                    Section {
                        expenseReturnedMoneyDetails
                    }
                    if canAddExpenseLoan || !expenseLoanDrafts.isEmpty {
                        expenseLoanSection
                    }
                } else {
                    Section {
                        Button("More options", systemImage: "slider.horizontal.3") {
                            showsExpenseOptions = true
                        }
                    } footer: {
                        Text("Schedule, record returned money or track a loan.")
                    }
                }
            } else {
                timingSection
                detailsSection
                outgoingMovementSection
                receivingMovementSection
                exchangeRateSection
                if !expenseLoanDrafts.isEmpty {
                    expenseLoanSection
                }
                attachmentSection
            }
        }
    }

    private var visibleTransactionEntity: FinanceTransactionEntity? {
        guard let editingTransactionID,
              let transaction = store.data.transactions.first(where: { $0.id == editingTransactionID }) else {
            return nil
        }
        return FinanceTransactionEntity(transaction: transaction, data: store.data)
    }

    private var transactionEditorTypeBinding: Binding<TransactionEditorType> {
        Binding(
            get: { specialEditorPath.last ?? TransactionEditorType(kind) },
            set: { editorType in
                if let transactionKind = editorType.transactionKind {
                    specialEditorPath = []
                    kind = transactionKind
                } else {
                    specialEditorPath = [editorType]
                }
            }
        )
    }

    private var availableTransactionEditorTypes: [TransactionEditorType] {
        guard editingTransactionID == nil,
              !isEditingScheduledTransaction,
              !isTemplateEditor,
              !hasPrefilledTransactionContent else {
            return TransactionEditorType.allCases.filter { $0.transactionKind != nil }
        }
        return TransactionEditorType.allCases
    }

    private var isEditingScheduledTransaction: Bool {
        editingScheduleID != nil
    }

    @ViewBuilder
    private var timingSection: some View {
        Section("Timing") {
            Picker("When", selection: $timing) {
                ForEach(TransactionTiming.allCases) { option in
                    Text(option.displayName).tag(option)
                }
            }
            .pickerStyle(.segmented)
            .disabled(isEditingScheduledTransaction)

            if timing == .scheduled {
                DatePicker(isEditingScheduledTransaction ? "Next run" : "First run", selection: $date, displayedComponents: [.date, .hourAndMinute])
                    .datePickerStyle(.compact)

                Picker("Repeats", selection: $scheduleFrequency) {
                    ForEach(ScheduleFrequency.allCases) { frequency in
                        Text(frequency.displayName).tag(frequency)
                    }
                }

                if scheduleFrequency == .monthly {
                    Picker("Monthly rule", selection: $monthlyRule) {
                        ForEach(ScheduleMonthlyRule.allCases) { rule in
                            Text(rule.displayName).tag(rule)
                        }
                    }

                    Text(monthlyScheduleDescription)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }

                Toggle("Enabled", isOn: $scheduleEnabled)
                    .disabled(completedOneTimeSchedule)

                if completedOneTimeSchedule {
                    Text("This one-time schedule has already been added to transactions.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            } else if kind != .expense {
                DatePicker("Date", selection: $date, displayedComponents: .date)
                    .datePickerStyle(.compact)
                    .id(date)
            }
        }
    }

    private var expensePaymentsSection: some View {
        Section {
            if outflows.isEmpty {
                Button("Choose payment account") {
                    outflows.append(newMovementDraft)
                }
            } else {
                ForEach(Array(outflows.enumerated()), id: \.element.id) { entry in
                    let index = entry.offset
                    expenseMovementRow(
                        $outflows[index],
                        title: index == 0 ? "Main payment" : "Additional payment \(index + 1)",
                        amountPlaceholder: index == 0 ? "Amount" : "Amount for this payment",
                        focusAmountOnAppear: index == 0 && outflows[index].amount.isEmpty,
                        showsRemoveButton: outflows.count > 1,
                        removeAccessibilityLabel: "Remove payment \(index + 1)",
                        paymentIndex: index
                    ) {
                        outflows.remove(at: index)
                    }
                }
            }

            if !outflows.isEmpty {
                Button {
                    outflows.append(newSplitPaymentDraft)
                } label: {
                    Label(
                        outflows.count > 1 ? "Add another payment" : "Split this payment",
                        systemImage: "arrow.left.arrow.right"
                    )
                }
                .font(.subheadline.weight(.semibold))
                .buttonStyle(.borderless)
            }
        } header: {
            if outflows.count > 1 {
                Text("Payment breakdown")
            }
        } footer: {
            if outflows.count > 1 {
                Text("Each part can use a different account, category or currency.")
            }
        }
    }

    private func expenseMovementRow(
        _ line: Binding<MovementDraft>,
        title: String,
        amountPlaceholder: String,
        focusAmountOnAppear: Bool,
        showsRemoveButton: Bool,
        removeAccessibilityLabel: String,
        paymentIndex: Int?,
        onRemove: @escaping () -> Void
    ) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            if showsRemoveButton {
                HStack {
                    Text(title)
                        .font(.subheadline.weight(.semibold))
                    Spacer()
                    removeLineButton(
                        accessibilityLabel: removeAccessibilityLabel,
                        action: onRemove
                    )
                }
            }

            MovementLineEditor(
                store: store,
                line: line,
                amountPlaceholder: amountPlaceholder,
                allowsArchivedAccount: allowsArchivedMovementAccounts,
                focusAmountOnAppear: focusAmountOnAppear,
                focusRequest: amountFocusRequest(line.wrappedValue.id)
            )

            if let paymentIndex {
                if selectableCategories.isEmpty {
                    Text("No categories yet — this payment will be Uncategorized.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                } else {
                    categorySelectionButton(
                        for: effectiveCategoryID(for: line.wrappedValue),
                        accessibilityLabel: "Category for payment \(paymentIndex + 1)"
                    ) {
                        categorySelectionPaymentID = line.wrappedValue.id
                        isSelectingCategory = true
                    }
                    .accessibilityIdentifier("payment-category-picker-\(paymentIndex + 1)")
                }
            }
        }
        .padding(.vertical, 4)
        .id(TransactionValidationField.amount(line.wrappedValue.id))
    }

    @ViewBuilder
    private var moreDetailsSection: some View {
        if selectedCurrencies.count > 1 {
            Section {
                DisclosureGroup(isExpanded: $isShowingMoreDetails) {
                    exchangeRateDetails
                        .padding(.vertical, 6)
                } label: {
                    Label("Exchange rate", systemImage: "arrow.triangle.2.circlepath")
                }
                .id(TransactionValidationField.exchangeRate)
            }
        }
    }

    private var expenseReturnedMoneyDetails: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Returned money")
                .font(.subheadline.weight(.semibold))

            ForEach(Array(inflows.enumerated()), id: \.element.id) { entry in
                let index = entry.offset
                expenseMovementRow(
                    $inflows[index],
                    title: "Return \(index + 1)",
                    amountPlaceholder: "Amount returned",
                    focusAmountOnAppear: false,
                    showsRemoveButton: true,
                    removeAccessibilityLabel: "Remove returned money \(index + 1)",
                    paymentIndex: nil
                ) {
                    inflows.remove(at: index)
                    if inflows.isEmpty { legacyRequestedChange = nil }
                }
            }

            Button {
                inflows.append(newReceivingMovementDraft)
            } label: {
                Label(
                    inflows.isEmpty ? "Add returned money" : "Add another receiving account",
                    systemImage: "arrow.down.circle"
                )
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
            }
            .font(.subheadline.weight(.semibold))
            .buttonStyle(.plain)

            Text("Returned money may go to a different account and currency than the payment.")
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }

    private var canAddExpenseLoan: Bool {
        guard kind == .expense, timing == .now, !isTemplateEditor, !isEditingScheduledTransaction else {
            return false
        }
        guard let editingTransactionID else { return true }
        return !store.data.transactions.contains { $0.id == editingTransactionID && $0.hasLoanActivity }
    }

    private var expenseLoanSection: some View {
        Section {
            Toggle(
                "Part of this payment was lent out",
                isOn: Binding(
                    get: { !expenseLoanDrafts.isEmpty },
                    set: { includesLoan in
                        if includesLoan, expenseLoanDrafts.isEmpty {
                            expenseLoanDrafts.append(ExpenseLoanDraft())
                        } else if !includesLoan {
                            expenseLoanDrafts.removeAll()
                        }
                    }
                )
            )
            if !expenseLoanDrafts.isEmpty {
                let names = loanCounterpartyNames(in: store.data)
                ForEach($expenseLoanDrafts) { $draft in
                    VStack(alignment: .leading, spacing: 10) {
                        if !names.isEmpty {
                            Picker("Borrower", selection: $draft.selectedCounterparty) {
                                Text("New borrower").tag(nil as String?)
                                ForEach(names, id: \.self) { name in
                                    Text(name).tag(Optional(name))
                                }
                            }
                        }
                        if draft.selectedCounterparty == nil {
                            TextField("Borrower name", text: $draft.counterparty)
                                .textContentType(.name)
                        }
                        if let payment = outflows.first {
                            TextField("Loan amount (\(payment.currency.rawValue))", text: $draft.amount)
                                .keyboardType(.decimalPad)
                        }
                        if expenseLoanDrafts.count > 1 {
                            Button(role: .destructive) {
                                expenseLoanDrafts.removeAll { $0.id == draft.id }
                            } label: {
                                Label("Remove loan", systemImage: "minus.circle")
                            }
                        }
                    }
                }
                Button {
                    expenseLoanDrafts.append(ExpenseLoanDraft())
                } label: {
                    Label("Add another loan", systemImage: "plus.circle")
                }
                if let payment = outflows.first?.positiveAmount,
                   let principals = expenseLoanPrincipals,
                   let refunds = parsedInflows,
                   let expense = financeExpenseSplitRemainder(
                       payment: payment,
                       principals: principals,
                       refunds: refunds,
                       exchangeRate: appliedExchangeRate
                   ) {
                    LabeledContent("Expense portion", value: expense.formatted)
                }
            }
        } header: {
            Text("Loans")
        } footer: {
            if !expenseLoanDrafts.isEmpty {
                Text("Enter the full payment above. Each loan portion is tracked under Loans.")
            }
        }
    }

    private var expenseLoanPrincipals: [Money]? {
        guard let currency = outflows.first?.currency else { return nil }
        let principals = expenseLoanDrafts.compactMap {
            Money.parse($0.amount, currency: currency)
        }
        return principals.count == expenseLoanDrafts.count ? principals : nil
    }

    private func expenseLoanBorrower(for draft: ExpenseLoanDraft) -> String {
        (draft.selectedCounterparty ?? draft.counterparty)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func removeLineButton(
        accessibilityLabel: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(role: .destructive, action: action) {
            Label("Remove", systemImage: "trash")
                .font(.caption.weight(.semibold))
                .padding(.horizontal, 10)
                .frame(minHeight: 34)
                .background(Color.red.opacity(0.16), in: Capsule())
                .overlay(Capsule().stroke(Color.red.opacity(0.4), lineWidth: 1))
        }
        .buttonStyle(.plain)
        .foregroundStyle(Color.red)
        .frame(minHeight: 44)
        .accessibilityLabel(accessibilityLabel)
    }

    @ViewBuilder
    private var detailsSection: some View {
        Section("Details") {
            TextField("What was this for?", text: $note, axis: .vertical)
                .lineLimit(2...5)
        }
    }

    @ViewBuilder
    private var attachmentSection: some View {
        if !isTemplateEditor && (timing == .now || scannedAttachment != nil || !addedAttachments.isEmpty) {
            Section {
                TransactionAttachmentRows(
                    attachments: attachments,
                    onPreview: { attachment in
                        if let replacement = attachmentReplacements[attachment.id] {
                            previewDraftAttachment = replacement
                        } else {
                            previewAttachment = attachment
                        }
                    },
                    onReplace: { beginReplacingAttachment($0) },
                    onDelete: { deleteAttachment($0) }
                )
                if let scannedAttachment {
                    draftAttachmentButton(scannedAttachment)
                    Text("The scanned receipt will be attached when you save.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                ForEach(addedAttachments) { attachment in
                    HStack {
                        draftAttachmentButton(attachment)
                        Button("Remove \(attachment.fileName)", systemImage: "minus.circle", role: .destructive) {
                            addedAttachments.removeAll { $0.id == attachment.id }
                        }
                        .labelStyle(.iconOnly)
                        .buttonStyle(.borderless)
                    }
                }
                if isReadingAttachment {
                    ProgressView("Reading attachment…")
                } else if timing == .now {
                    Button("Add receipt", systemImage: "paperclip") {
                        replacingAttachmentID = nil
                        isShowingAttachmentImporter = true
                    }
                }
            }
            .disabled(isReadingAttachment)
        }
    }

    private func draftAttachmentButton(_ attachment: PendingAttachment) -> some View {
        Button {
            previewDraftAttachment = attachment
        } label: {
            Label(attachment.fileName, systemImage: attachment.contentType == "application/pdf" ? "doc.richtext" : "photo")
        }
        .buttonStyle(.borderless)
        .accessibilityHint("Opens receipt preview")
    }

    private var allowsArchivedMovementAccounts: Bool {
        editingTransactionID != nil || editingScheduleID != nil || editingTemplateID != nil
    }

    private var isTemplateEditor: Bool {
        editingTemplateID != nil || isCreatingTemplate
    }

    private var monthlyScheduleDescription: String {
        if monthlyRule == .lastDayOfMonth {
            return "This runs on the last calendar day of each month."
        }
        return "This keeps day \(Calendar.current.component(.day, from: date)) when the month has that day."
    }

    @ViewBuilder
    private var outgoingMovementSection: some View {
        if kind != .income {
            Section {
                ForEach($outflows) { $line in
                    MovementLineEditor(
                        store: store,
                        line: $line,
                        amountPlaceholder: kind == .transfer ? "Amount sent" : "Amount leaving account",
                        allowsArchivedAccount: allowsArchivedMovementAccounts,
                        focusRequest: amountFocusRequest(line.id)
                    )
                    .id(TransactionValidationField.amount(line.id))
                }
                .onDelete { outflows.remove(atOffsets: $0) }

                Button {
                    outflows.append(newMovementDraft)
                } label: {
                    Label("Add another account", systemImage: "plus.circle")
                }
            } header: {
                Text(kind == .transfer ? "From" : "Money leaving accounts")
            } footer: {
                Text(kind == .transfer
                     ? "Choose the account and amount sending the transfer."
                     : "Use one line for each currency or account used to pay.")
            }
        }
    }

    private var receivingMovementSection: some View {
        Section {
            if inflows.isEmpty {
                Button {
                    inflows.append(newMovementDraft)
                } label: {
                    Label(
                        kind == .expense ? "Add returned money" : "Add receiving account",
                        systemImage: "arrow.down.circle"
                    )
                }
            } else {
                ForEach($inflows) { $line in
                    MovementLineEditor(
                        store: store,
                        line: $line,
                        amountPlaceholder: kind == .transfer ? "Amount received" : "Amount entering account",
                        allowsArchivedAccount: allowsArchivedMovementAccounts,
                        focusRequest: amountFocusRequest(line.id)
                    )
                    .id(TransactionValidationField.amount(line.id))
                }
                .onDelete { inflows.remove(atOffsets: $0) }

                Button {
                    inflows.append(newMovementDraft)
                } label: {
                    Label("Add another receiving account", systemImage: "plus.circle")
                }

            }
            if simpleTransferIssue != nil, store.activeAccounts.count < 2 {
                Button("Add account", systemImage: "plus.circle") { isAddingTransferAccount = true }
            }
        } header: {
            Text(kind == .transfer
                 ? "To"
                 : kind == .expense ? "Change / money returned" : "Money entering accounts")
        } footer: {
            if let simpleTransferIssue {
                Text(simpleTransferIssue)
                    .foregroundStyle(PocketLedgerTheme.warning)
            } else {
                Text(kind == .transfer
                     ? "The amount is filled from the sending amount when possible. You can edit it for a specific transfer."
                     : kind == .expense
                        ? "Returned money may go to a different account and currency than the payment."
                        : "Choose the account and currency receiving the money.")
            }
        }
    }

    @ViewBuilder
    private var exchangeRateSection: some View {
        if selectedCurrencies.count > 1 {
            Section("Exchange rate") {
                LabeledContent("Applied rate") {
                    Text(appliedExchangeRate?.summary ?? "Rate required")
                        .font(.subheadline.weight(.semibold).monospacedDigit())
                        .foregroundStyle(appliedExchangeRate == nil
                            ? PocketLedgerTheme.warning
                            : PocketLedgerTheme.textPrimary)
                        .multilineTextAlignment(.trailing)
                }

                Toggle(
                    kind == .transfer ? "Override for this transaction" : "Use a custom rate",
                    isOn: $useCustomRate
                )

                if !useCustomRate {
                    Text("The rate is calculated from the entered amounts, or uses the saved pair rate until both amounts are entered.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }

                if useCustomRate {
                    rateCurrencyPicker("Base", selection: $rateBase)
                    rateCurrencyPicker("Quote", selection: $rateQuote)
                    exchangeRateInput

                    if let savedRate {
                        Button {
                            rateText = ExchangeRate.formattedInput(savedRate.quoteUnitsPerBaseUnit)
                        } label: {
                            Label("Use saved rate: \(savedRate.summary)", systemImage: "arrow.clockwise")
                        }
                    }

                    Text("Enter how many \(rateQuote.rawValue) equal 1 \(rateBase.rawValue).")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .id(TransactionValidationField.exchangeRate)
        }
    }

    private var exchangeRateDetails: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Exchange rate")
                .font(.subheadline.weight(.semibold))

            LabeledContent("Applied rate") {
                Text(appliedExchangeRate?.summary ?? "Rate required")
                    .font(.subheadline.weight(.semibold).monospacedDigit())
                    .foregroundStyle(appliedExchangeRate == nil
                        ? PocketLedgerTheme.warning
                        : PocketLedgerTheme.textPrimary)
                    .multilineTextAlignment(.trailing)
            }

            Toggle("Use a custom rate", isOn: $useCustomRate)

            if !useCustomRate {
                Text("The rate is calculated from the entered amounts, or uses the saved pair rate until both amounts are entered.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }

            if useCustomRate {
                rateCurrencyPicker("Base", selection: $rateBase)
                rateCurrencyPicker("Quote", selection: $rateQuote)
                exchangeRateInput

                if let savedRate {
                    Button {
                        rateText = ExchangeRate.formattedInput(savedRate.quoteUnitsPerBaseUnit)
                    } label: {
                        Label("Use saved rate: \(savedRate.summary)", systemImage: "arrow.clockwise")
                    }
                }

                Text("Enter how many \(rateQuote.rawValue) equal 1 \(rateBase.rawValue).")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private var exchangeRateInput: some View {
        VStack(alignment: .leading, spacing: 4) {
            TextField("Quote units per base unit", text: $rateText)
                .keyboardType(.decimalPad)
                .focused($isRateFocused)
            if fieldCorrection?.field == .exchangeRate, appliedExchangeRate == nil {
                Label("Enter a valid exchange rate for these currencies.", systemImage: "exclamationmark.circle")
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.warning)
            }
        }
        .onChange(of: fieldCorrection, initial: true) { _, correction in
            if correction?.field == .exchangeRate { isRateFocused = true }
        }
    }

    private func amountFocusRequest(_ id: UUID) -> UUID? {
        fieldCorrection?.field == .amount(id) ? fieldCorrection?.id : nil
    }

    private var completedOneTimeSchedule: Bool {
        isEditingScheduledTransaction
            && editingScheduleLastRunDate != nil
            && scheduleFrequency == .once
            && (editingScheduleNextRunDate.map { Calendar.current.isDate(date, inSameDayAs: $0) } ?? false)
    }

    private var navigationTitle: String {
        if isTemplateEditor {
            return editingTemplateID == nil ? "New template" : "Edit template"
        }
        if isEditingScheduledTransaction {
            return "Edit schedule"
        }
        if editingTransactionID != nil {
            return "Edit transaction"
        }
        return timing == .scheduled ? "Schedule transaction" : "New transaction"
    }

    private var saveButtonTitle: String {
        if isTemplateEditor {
            return "Save template"
        }
        if timing == .scheduled {
            return isEditingScheduledTransaction ? "Update" : "Schedule"
        }
        return editingTransactionID == nil ? "Save" : "Update"
    }

    private var attachments: [LedgerAttachment] {
        attachmentIDs.filter { !attachmentIDsPendingDeletion.contains($0) }.compactMap { id in
            store.data.attachments.first(where: { $0.id == id })
        }
    }

    private var selectedCategoryPath: String {
        categoryID.map { store.categoryPath(for: $0) } ?? "Uncategorized"
    }

    private func beginReplacingAttachment(_ attachment: LedgerAttachment) {
        replacingAttachmentID = attachment.id
        isShowingAttachmentImporter = true
    }

    private var selectableCategories: [LedgerCategory] {
        var categories = store.activeCategories
        let selectedIDs = Set(([categoryID] + (outflows + inflows).map(\.categoryID)).compactMap { $0 })
        for id in selectedIDs {
            if let category = store.ledgerIndex.categoriesByID[id],
               !categories.contains(where: { $0.id == category.id }) {
                categories.append(category)
            }
        }
        return categories
    }

    private var categoryIDForPicker: UUID? {
        outflows.count == 1 ? effectiveCategoryID(for: outflows[0]) : categoryID
    }

    private func effectiveCategoryID(for payment: MovementDraft) -> UUID? {
        payment.categoryID ?? categoryID
    }

    private var allowsUncategorizedSelection: Bool {
        guard let paymentID = categorySelectionPaymentID,
              outflows.contains(where: { $0.id == paymentID }) else {
            return true
        }
        return outflows.count <= 1
    }

    private var categorySelectionBinding: Binding<UUID?> {
        Binding(
            get: {
                guard let paymentID = categorySelectionPaymentID,
                      let payment = outflows.first(where: { $0.id == paymentID }) else {
                    return categoryIDForPicker
                }
                return effectiveCategoryID(for: payment)
            },
            set: { selectedID in
                guard let paymentID = categorySelectionPaymentID,
                      let index = outflows.firstIndex(where: { $0.id == paymentID }) else {
                    categoryID = selectedID
                    if outflows.count == 1 { outflows[0].categoryID = selectedID }
                    return
                }
                outflows[index].categoryID = selectedID
                if index == 0 { categoryID = selectedID }
            }
        )
    }

    private func categorySelectionButton(
        for selectedID: UUID?,
        accessibilityLabel: String = "Category",
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            LabeledContent("Category") {
                HStack(spacing: 6) {
                    Text(selectedID.map { store.categoryPath(for: $0) } ?? "Uncategorized")
                        .lineLimit(1)
                        .foregroundStyle(PocketLedgerTheme.textSecondary)
                    Image(systemName: "chevron.up.chevron.down")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(PocketLedgerTheme.textTertiary)
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityValue(selectedID.map { store.categoryPath(for: $0) } ?? "Uncategorized")
        .accessibilityHint("Search categories or browse the category hierarchy")
    }

    private func importAttachment(_ result: Result<[URL], Error>) {
        let attachmentID = replacingAttachmentID
        replacingAttachmentID = nil
        do {
            guard let url = try result.get().first else { return }
            let hasSecurityScope = url.startAccessingSecurityScopedResource()
            let contentType = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType
                ?? "application/octet-stream"
            isReadingAttachment = true
            Task {
                defer {
                    if hasSecurityScope { url.stopAccessingSecurityScopedResource() }
                    isReadingAttachment = false
                }
                do {
                    let data = try await Task.detached(priority: .userInitiated) {
                        try Data(contentsOf: url)
                    }.value
                    let attachment = PendingAttachment(
                        data: data,
                        fileName: url.lastPathComponent,
                        contentType: contentType
                    )
                    if let attachmentID {
                        attachmentReplacements[attachmentID] = attachment
                    } else {
                        addedAttachments.append(attachment)
                    }
                } catch {
                    errorMessage = error.localizedDescription
                }
            }
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private var newMovementDraft: MovementDraft {
        let account = store.activeAccounts.first
        return MovementDraft(
            accountID: account?.id ?? UUID(),
            currency: account?.currency ?? .usd,
            amount: "",
            categoryID: kind == .expense ? categoryID : nil
        )
    }

    private var newSplitPaymentDraft: MovementDraft {
        let usedAccountIDs = Set(outflows.map(\.accountID))
        let account = store.activeAccounts.first(where: { !usedAccountIDs.contains($0.id) })
            ?? store.activeAccounts.first
        return MovementDraft(
            accountID: account?.id ?? UUID(),
            currency: account?.currency ?? .usd,
            amount: "",
            categoryID: categoryID
        )
    }

    private var newReceivingMovementDraft: MovementDraft {
        let sourceAccountIDs = Set(outflows.map(\.accountID))
        let account = store.activeAccounts.first(where: { !sourceAccountIDs.contains($0.id) })
            ?? store.activeAccounts.first
        return MovementDraft(
            accountID: account?.id ?? UUID(),
            currency: account?.currency ?? .usd,
            amount: ""
        )
    }

    private static func inputText(for money: Money) -> String {
        money.currency.formattedInput(minorUnits: money.minorUnits)
    }

    private var selectedCurrencies: [LedgerCurrency] {
        let drafts = (kind == .income ? [] : outflows) + inflows
        let currencies = Set(
            drafts.flatMap { draft in
                [
                    draft.currency,
                    store.account(with: draft.accountID)?.currency
                ].compactMap { $0 }
            }
        )
        return LedgerCurrency.allCases.filter { currencies.contains($0) }
    }

    private var savedRate: ExchangeRate? {
        store.exchangeRate(base: rateBase, quote: rateQuote)
    }

    private func rateCurrencyPicker(_ title: LocalizedStringKey, selection: Binding<LedgerCurrency>) -> some View {
        Picker(title, selection: Binding(
            get: { selection.wrappedValue },
            set: { currency in
                guard currency != selection.wrappedValue else { return }
                selection.wrappedValue = currency
                rateText = savedRate.map { ExchangeRate.formattedInput($0.quoteUnitsPerBaseUnit) } ?? ""
            }
        )) {
            ForEach(selectedCurrencies) { currency in
                Text(currency.rawValue).tag(currency)
            }
        }
    }

    private var rateCurrencyPair: (base: LedgerCurrency, quote: LedgerCurrency)? {
        if kind == .transfer,
           let sourceCurrency = outflows.first?.currency,
           let destinationCurrency = inflows.first?.currency,
           sourceCurrency != destinationCurrency {
            return (base: sourceCurrency, quote: destinationCurrency)
        }

        let drafts = (kind == .income ? [] : outflows) + inflows
        for draft in drafts {
            guard let accountCurrency = store.account(with: draft.accountID)?.currency,
                  accountCurrency != draft.currency else {
                continue
            }
            return (base: accountCurrency, quote: draft.currency)
        }

        let currencies = selectedCurrencies
        if currencies.count > 1 {
            return (base: currencies[0], quote: currencies[1])
        }
        return nil
    }

    private var parsedRateValue: Decimal? {
        ExchangeRate.parseInput(rateText)
    }

    private var customExchangeRate: ExchangeRate? {
        guard rateBase != rateQuote,
              selectedCurrencies.contains(rateBase),
              selectedCurrencies.contains(rateQuote),
              let rate = parsedRateValue,
              rate > 0 else {
            return nil
        }
        return ExchangeRate(
            baseCurrency: rateBase,
            quoteCurrency: rateQuote,
            quoteUnitsPerBaseUnit: rate
        )
    }

    private var calculatedExchangeRate: ExchangeRate? {
        guard let pair = rateCurrencyPair,
              let parsedOutflows,
              let parsedInflows else {
            return nil
        }

        let parsedMovements = parsedOutflows + parsedInflows
        let sourceUnits = parsedMovements
            .filter { $0.money.currency == pair.base }
            .reduce(Decimal.zero) { total, movement in
                total + Decimal(movement.money.minorUnits) / Decimal(pair.base.minorUnitScale)
            }
        let destinationUnits = parsedMovements
            .filter { $0.money.currency == pair.quote }
            .reduce(Decimal.zero) { total, movement in
                total + Decimal(movement.money.minorUnits) / Decimal(pair.quote.minorUnitScale)
            }
        guard sourceUnits > 0, destinationUnits > 0 else { return nil }

        return ExchangeRate(
            baseCurrency: pair.base,
            quoteCurrency: pair.quote,
            quoteUnitsPerBaseUnit: destinationUnits / sourceUnits
        )
    }

    private var appliedExchangeRate: ExchangeRate? {
        guard let pair = rateCurrencyPair else { return nil }

        if useCustomRate {
            guard let customExchangeRate,
                  let rate = directedRate(
                      customExchangeRate.quoteUnitsPerBaseUnit,
                      from: customExchangeRate.baseCurrency,
                      to: customExchangeRate.quoteCurrency,
                      base: pair.base,
                      quote: pair.quote
                  ) else {
                return nil
            }
            return ExchangeRate(
                baseCurrency: pair.base,
                quoteCurrency: pair.quote,
                quoteUnitsPerBaseUnit: rate
            )
        }

        return calculatedExchangeRate
            ?? store.exchangeRate(base: pair.base, quote: pair.quote)
    }

    private func directedRate(
        _ value: Decimal,
        from sourceBase: LedgerCurrency,
        to sourceQuote: LedgerCurrency,
        base targetBase: LedgerCurrency,
        quote targetQuote: LedgerCurrency
    ) -> Decimal? {
        guard value > 0, sourceBase != sourceQuote, targetBase != targetQuote else {
            return nil
        }
        if sourceBase == targetBase && sourceQuote == targetQuote {
            return value
        }
        if sourceBase == targetQuote && sourceQuote == targetBase {
            return Decimal(1) / value
        }
        return nil
    }

    private static func money(
        units: Decimal,
        currency: LedgerCurrency
    ) -> Money? {
        guard units > 0 else { return nil }
        var scaled = units * Decimal(currency.minorUnitScale)
        var rounded = Decimal()
        NSDecimalRound(&rounded, &scaled, 0, .plain)
        let minorUnits = NSDecimalNumber(decimal: rounded).int64Value
        guard minorUnits > 0 else { return nil }
        return Money(currency: currency, minorUnits: minorUnits)
    }

    private func synchronizeRatePair() {
        let currencies = selectedCurrencies
        guard currencies.count > 1,
              !currencies.contains(rateBase) || !currencies.contains(rateQuote) || rateBase == rateQuote else {
            return
        }

        rateBase = currencies[0]
        rateQuote = currencies[1]
        rateText = savedRate.map { ExchangeRate.formattedInput($0.quoteUnitsPerBaseUnit) } ?? ""
    }

    private func handleKindChange(_ newKind: TransactionKind) {
        if newKind == .transfer && inflows.isEmpty {
            inflows.append(newReceivingMovementDraft)
        }
        if newKind != .transfer {
            automaticTransferDestinationAmount = nil
        }
        synchronizeRatePair()
        synchronizeAutomaticTransferAmount()
    }

    private func prepareCustomRate() {
        guard let pair = rateCurrencyPair else { return }
        let pairChanged = rateBase != pair.base || rateQuote != pair.quote
        rateBase = pair.base
        rateQuote = pair.quote
        if let rate = calculatedExchangeRate
            ?? store.exchangeRate(base: pair.base, quote: pair.quote) {
            rateText = ExchangeRate.formattedInput(rate.quoteUnitsPerBaseUnit)
        } else if pairChanged {
            rateText = ""
        }
    }

    private func synchronizeAutomaticTransferAmount() {
        guard kind == .transfer else { return }

        guard outflows.count == 1,
              inflows.count == 1 else {
            clearAutomaticTransferAmount()
            return
        }

        guard let sourceAccount = store.account(with: outflows[0].accountID),
              let destinationAccount = store.account(with: inflows[0].accountID) else {
            clearAutomaticTransferAmount()
            return
        }

        let currentDestinationAmount = inflows[0].amount
        let canUpdate = currentDestinationAmount.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || currentDestinationAmount == automaticTransferDestinationAmount
        guard canUpdate,
              let sourceMoney = Money.parse(outflows[0].amount, currency: outflows[0].currency),
              sourceMoney.minorUnits > 0 else {
            clearAutomaticTransferAmount()
            return
        }

        let destinationMoney: Money?
        if outflows[0].currency == inflows[0].currency {
            destinationMoney = sourceMoney
        } else {
            guard let rate = automaticTransferRate else {
                clearAutomaticTransferAmount()
                return
            }
            let sourceUnits = Decimal(sourceMoney.minorUnits) / Decimal(sourceMoney.currency.minorUnitScale)
            destinationMoney = Self.money(
                units: sourceUnits * rate,
                currency: inflows[0].currency
            )
        }

        guard let destinationMoney else {
            clearAutomaticTransferAmount()
            return
        }

        let amount = Self.inputText(for: destinationMoney)
        automaticTransferDestinationAmount = amount
        inflows[0].amount = amount
    }

    private func clearAutomaticTransferAmount() {
        if let automaticTransferDestinationAmount,
           inflows.count == 1,
           inflows[0].amount == automaticTransferDestinationAmount {
            inflows[0].amount = ""
        }
        automaticTransferDestinationAmount = nil
    }

    private var automaticTransferRate: Decimal? {
        guard let pair = rateCurrencyPair else { return nil }
        if useCustomRate {
            guard let customExchangeRate else { return nil }
            return directedRate(
                customExchangeRate.quoteUnitsPerBaseUnit,
                from: customExchangeRate.baseCurrency,
                to: customExchangeRate.quoteCurrency,
                base: pair.base,
                quote: pair.quote
            )
        }
        return store.exchangeRate(base: pair.base, quote: pair.quote)?.quoteUnitsPerBaseUnit
    }

    private var parsedOutflows: [MoneyMovement]? {
        guard kind != .income else { return [] }
        return parseMovements(outflows)
    }

    private var parsedInflows: [MoneyMovement]? {
        parseMovements(inflows)
    }

    private var simpleTransferIssue: String? {
        guard kind == .transfer, outflows.count == 1, inflows.count == 1,
              let outgoing = outflows.first, let incoming = inflows.first else { return nil }
        if outgoing.accountID == incoming.accountID {
            return store.activeAccounts.count < 2
                ? "Add another account to transfer between accounts."
                : "Choose different sending and receiving accounts."
        }
        if selectedCurrencies.count == 1,
           let sent = Money.parse(outgoing.amount, currency: outgoing.currency), sent.minorUnits > 0,
           let received = Money.parse(incoming.amount, currency: incoming.currency), received.minorUnits > 0,
           sent != received {
            return "Sending and receiving amounts must match for a same-currency transfer."
        }
        return nil
    }

    private var saveValidationIssue: (message: String, field: TransactionValidationField?)? {
        if let simpleTransferIssue { return (simpleTransferIssue, nil) }
        if isTemplateEditor,
           templateName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return ("Enter a name for this template.", nil)
        }
        let movementDrafts = kind == .income ? inflows : outflows + inflows
        if let invalidAmount = movementDrafts.first(where: { $0.positiveAmount == nil }) {
            return ("Enter a valid positive amount.", .amount(invalidAmount.id))
        }
        guard let parsedOutflows, let parsedInflows else {
            return ("Choose a valid account for every account line.", nil)
        }

        switch kind {
        case .expense:
            guard !parsedOutflows.isEmpty else { return ("Add a payment amount to save this expense.", nil) }
        case .income:
            guard !parsedInflows.isEmpty else { return ("Add an amount and receiving account to save this income.", nil) }
        case .transfer:
            guard !parsedOutflows.isEmpty, !parsedInflows.isEmpty else {
                return ("Add valid sending and receiving amounts to save this transfer.", nil)
            }
        }

        if kind == .expense,
           parsedOutflows.count > 1,
           !selectableCategories.isEmpty,
           outflows.contains(where: { effectiveCategoryID(for: $0) == nil }) {
            return ("Choose a category for each payment to save this split expense.", nil)
        }

        if !amountDue.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            guard kind == .expense,
                  let due = Money.parse(amountDue, currency: dueCurrency),
                  due.minorUnits > 0 else {
                return ("Enter a bill total greater than zero.", nil)
            }
        }

        if selectedCurrencies.count > 1 {
            guard appliedExchangeRate != nil else {
                return ("Enter a valid exchange rate for these currencies.", .exchangeRate)
            }
        }

        if !expenseLoanDrafts.isEmpty {
            guard canAddExpenseLoan else {
                return ("Switch to an expense recorded now or turn off the loan.", nil)
            }
            guard date <= .now else {
                return ("Use an expense dated today or earlier to add a loan.", nil)
            }
            guard parsedOutflows.count == 1, let payment = parsedOutflows.first,
                  let account = store.account(with: payment.accountID),
                  account.type == .cash || account.type == .bankAccount else {
                return ("Use one cash or bank payment to add a loan to this expense.", nil)
            }
            guard expenseLoanDrafts.allSatisfy({ !expenseLoanBorrower(for: $0).isEmpty }) else {
                return ("Choose or enter a borrower for each loan.", nil)
            }
            guard let principals = expenseLoanPrincipals,
                  principals.allSatisfy({ $0.minorUnits > 0 }) else {
                return ("Enter a positive amount for each loan.", nil)
            }
            guard financeExpenseSplitRemainder(
                payment: payment.money,
                principals: principals,
                refunds: parsedInflows,
                exchangeRate: appliedExchangeRate
            ) != nil else {
                return ("The loans must total less than the payment after returned money.", nil)
            }
        }

        return nil
    }

    private var editorSnapshot: TransactionEditorSnapshot {
        TransactionEditorSnapshot(
            templateName: templateName,
            note: note,
            date: date,
            kind: kind,
            timing: timing,
            scheduleFrequency: scheduleFrequency,
            monthlyRule: monthlyRule,
            scheduleEnabled: scheduleEnabled,
            categoryID: categoryID,
            dueCurrency: dueCurrency,
            amountDue: amountDue,
            outflows: outflows,
            inflows: inflows,
            expenseLoanDrafts: expenseLoanDrafts,
            legacyRequestedChange: legacyRequestedChange,
            useCustomRate: useCustomRate,
            rateBase: rateBase,
            rateQuote: rateQuote,
            rateText: rateText,
            attachmentIDs: attachmentIDs,
            deletedAttachmentIDs: attachmentIDsPendingDeletion,
            attachmentReplacements: attachmentReplacements,
            addedAttachments: addedAttachments
        )
    }

    private var hasUnsavedChanges: Bool {
        guard let originalEditorSnapshot else { return false }
        return editorSnapshot != originalEditorSnapshot
    }

    private func cancel() {
        if hasUnsavedChanges {
            isShowingDiscardConfirmation = true
        } else {
            dismiss()
        }
    }

    private func dismissKeyboard() {
        UIApplication.shared.sendAction(
            #selector(UIResponder.resignFirstResponder),
            to: nil,
            from: nil,
            for: nil
        )
    }

    private var errorPresented: Binding<Bool> {
        Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )
    }

    private func parseMovements(_ drafts: [MovementDraft]) -> [MoneyMovement]? {
        let movements = drafts.compactMap { draft -> MoneyMovement? in
            guard let account = store.account(with: draft.accountID),
                  let money = draft.positiveAmount else {
                return nil
            }
            return MoneyMovement(
                accountID: account.id,
                money: money,
                categoryID: kind == .expense ? draft.categoryID : nil
            )
        }
        return movements.count == drafts.count ? movements : nil
    }

    private func save() {
        if let issue = saveValidationIssue {
            if let field = issue.field {
                if field == .exchangeRate {
                    isShowingMoreDetails = true
                    useCustomRate = true
                }
                fieldCorrection = TransactionFieldCorrection(field: field)
            } else {
                fieldCorrection = nil
                errorMessage = issue.message
            }
            return
        }
        fieldCorrection = nil

        guard let parsedOutflows, let parsedInflows else {
            errorMessage = "Enter a valid amount for every account line."
            return
        }

        var exchangeRate: ExchangeRate?
        if selectedCurrencies.count > 1 {
            guard let appliedExchangeRate else {
                errorMessage = kind == .transfer
                    ? "Enter both transfer amounts or set a positive rate override."
                    : "Set a positive exchange rate for the different movement and account currencies."
                return
            }
            exchangeRate = appliedExchangeRate
        }

        var changeAdjustment: ChangeAdjustment?
        if kind == .expense,
           parsedInflows.count == 1,
           let legacyRequestedChange {
            changeAdjustment = ChangeAdjustment(
                requested: legacyRequestedChange,
                actual: parsedInflows[0].money
            )
        }

        var parsedAmountDue: Money?
        if !amountDue.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            guard kind == .expense,
                  let value = Money.parse(amountDue, currency: dueCurrency),
                  value.minorUnits > 0 else {
                errorMessage = "Enter a valid bill total."
                return
            }
            parsedAmountDue = value
        }

        if timing == .scheduled,
           scannedAttachment != nil || !addedAttachments.isEmpty
            || !attachmentReplacements.isEmpty || !attachmentIDsPendingDeletion.isEmpty {
            errorMessage = "Switch When to Now to save your receipt changes."
            return
        }

        var createdAttachments: [LedgerAttachment] = []
        var savedAttachmentIDs = attachmentIDs.filter { !attachmentIDsPendingDeletion.contains($0) }
        if editingTransactionID == nil, let scannedAttachment {
            guard let attachment = store.addAttachment(
                data: scannedAttachment.data,
                fileName: scannedAttachment.fileName,
                contentType: scannedAttachment.contentType,
                receiptItems: initialReceiptItems,
                extractedTotal: parsedAmountDue
            ) else {
                errorMessage = store.lastActionStatus ?? "The receipt could not be attached."
                return
            }
            createdAttachments.append(attachment)
            savedAttachmentIDs.append(attachment.id)
        }

        for pending in addedAttachments {
            guard let attachment = store.addAttachment(
                data: pending.data,
                fileName: pending.fileName,
                contentType: pending.contentType
            ) else {
                errorMessage = store.lastActionStatus ?? "The receipt could not be attached."
                createdAttachments.forEach { _ = store.deleteAttachment(id: $0.id) }
                return
            }
            createdAttachments.append(attachment)
            savedAttachmentIDs.append(attachment.id)
        }

        for (replacedID, replacement) in attachmentReplacements {
            guard let idIndex = savedAttachmentIDs.firstIndex(of: replacedID),
                  let attachment = store.addAttachment(
                    data: replacement.data,
                    fileName: replacement.fileName,
                    contentType: replacement.contentType
                  ) else {
                errorMessage = store.lastActionStatus ?? "The receipt replacement could not be saved."
                createdAttachments.forEach { _ = store.deleteAttachment(id: $0.id) }
                return
            }
            createdAttachments.append(attachment)
            savedAttachmentIDs[idIndex] = attachment.id
        }

        let trimmedNote = note.trimmingCharacters(in: .whitespacesAndNewlines)
        var transaction = LedgerTransaction(
            id: editingTransactionID ?? UUID(),
            date: date,
            note: trimmedNote.isEmpty ? kind.displayName : trimmedNote,
            kind: kind,
            categoryID: kind == .expense ? categoryID : nil,
            amountDue: parsedAmountDue,
            outflows: parsedOutflows,
            inflows: parsedInflows,
            exchangeRate: exchangeRate,
            changeAdjustment: changeAdjustment,
            attachmentIDs: savedAttachmentIDs
        )

        if isTemplateEditor {
            let saved: Bool
            if let editingTemplateID {
                guard var template = store.data.templates.first(where: { $0.id == editingTemplateID }) else {
                    errorMessage = "Template not found."
                    return
                }
                template.name = templateName.trimmingCharacters(in: .whitespacesAndNewlines)
                template.note = transaction.note
                template.kind = transaction.kind
                template.categoryID = transaction.categoryID
                template.amountDue = transaction.amountDue
                template.outflows = transaction.outflows
                template.inflows = transaction.inflows
                template.exchangeRate = transaction.exchangeRate
                template.changeAdjustment = transaction.changeAdjustment
                saved = store.updateTemplate(template)
            } else {
                saved = store.addTemplate(
                    LedgerTemplate(
                        name: templateName.trimmingCharacters(in: .whitespacesAndNewlines),
                        transaction: transaction
                    )
                )
            }
            guard saved else {
                errorMessage = store.lastActionStatus ?? "The template could not be saved."
                return
            }
        } else if timing == .scheduled {
            let dateChanged = editingScheduleNextRunDate.map {
                !Calendar.current.isDate(date, inSameDayAs: $0)
            } ?? false
            let frequencyChanged = editingScheduleFrequency.map { $0 != scheduleFrequency } ?? false
            let recurrenceDay = dateChanged || editingScheduleRecurrenceDay == nil
                ? Calendar.current.component(.day, from: date)
                : editingScheduleRecurrenceDay!
            let lastRunDate = dateChanged || frequencyChanged ? nil : editingScheduleLastRunDate
            let enabled = lastRunDate != nil && scheduleFrequency == .once
                ? false
                : scheduleEnabled
            let scheduledTransaction = ScheduledTransaction(
                id: editingScheduleID ?? UUID(),
                nextRunDate: date,
                frequency: scheduleFrequency,
                monthlyRule: monthlyRule,
                recurrenceDay: recurrenceDay,
                isEnabled: enabled,
                reminderTiming: editingScheduleReminderTiming,
                lastRunDate: lastRunDate,
                note: transaction.note,
                kind: transaction.kind,
                categoryID: transaction.categoryID,
                amountDue: transaction.amountDue,
                outflows: transaction.outflows,
                inflows: transaction.inflows,
                exchangeRate: transaction.exchangeRate,
                changeAdjustment: transaction.changeAdjustment
            )

            let saved = editingScheduleID != nil
                ? store.updateScheduledTransaction(scheduledTransaction)
                : store.addScheduledTransaction(scheduledTransaction)
            guard saved else {
                if let feature = store.proAccessRequired {
                    proAccess.requestUpgrade(for: feature)
                    isShowingProUpgrade = true
                } else {
                    errorMessage = store.lastActionStatus ?? "The schedule could not be saved."
                }
                return
            }
        } else {
            let saved: Bool
            if !expenseLoanDrafts.isEmpty,
               let principals = expenseLoanPrincipals,
               let payment = parsedOutflows.first {
                let loans = zip(expenseLoanDrafts, principals).map { draft, principal in
                    let borrower = expenseLoanBorrower(for: draft)
                    return Loan(
                        counterparty: borrower,
                        counterpartyContactID: loanContactID(for: borrower, in: store.data),
                        description: trimmedNote.isEmpty ? nil : trimmedNote,
                        direction: .lent,
                        currency: principal.currency,
                        startingAmount: principal,
                        startedAt: date,
                        settlementAccountID: payment.accountID,
                        fundingTransactionID: transaction.id
                    )
                }
                transaction.loanActivity = .funding
                transaction.loanFundingMethod = .expenseSplit
                transaction.loanFundingAllocations = loans.map {
                    LoanFundingAllocation(loanID: $0.id, amount: $0.startingAmount)
                }
                saved = store.addLoans(
                    loans,
                    fundingTransaction: transaction,
                    replacingExistingExpense: editingTransactionID != nil
                )
            } else if editingTransactionID == nil {
                saved = store.addTransaction(transaction)
            } else {
                saved = store.updateTransaction(transaction)
            }
            guard saved else {
                errorMessage = store.lastActionStatus ?? "The transaction could not be saved."
                createdAttachments.forEach { _ = store.deleteAttachment(id: $0.id) }
                return
            }
        }

        let replacedAttachmentIDs = Set(attachmentReplacements.keys)
        for id in attachmentIDsPendingDeletion.union(replacedAttachmentIDs) {
            _ = store.deleteAttachment(id: id)
        }

        if !isTemplateEditor {
            if let accountID = (parsedOutflows.first ?? parsedInflows.first)?.accountID {
                UserDefaults.standard.set(accountID.uuidString, forKey: Self.lastAccountKey)
            }
            if let categoryID, kind == .expense {
                UserDefaults.standard.set(categoryID.uuidString, forKey: Self.lastCategoryKey)
            }
        }
        saveFeedbackTrigger += 1
        dismiss()
    }

    private func deleteAttachment(_ attachment: LedgerAttachment) {
        attachmentIDsPendingDeletion.insert(attachment.id)
        attachmentReplacements.removeValue(forKey: attachment.id)
    }
}
