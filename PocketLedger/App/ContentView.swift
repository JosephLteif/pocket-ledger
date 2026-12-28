import Foundation
import SwiftUI
import UIKit

@MainActor
struct ContentView: View {
    @StateObject private var store = LedgerStore()
    @StateObject private var proAccess = ProEntitlementStore.shared
    @StateObject private var security = AppSecurityService()
    @StateObject private var intentSearchRouter = FinanceIntentSearchRouter.shared
    @StateObject private var visualBillScanRouter = VisualBillScanRouter.shared
    @StateObject private var reminderRouter = LedgerReminderRouter.shared
    @State private var addAction: AddAction?
    @State private var searchText = ""
    @State private var isSearchPresented = false
    @FocusState private var isSearchFieldFocused: Bool
    @State private var isShowingSetup = false
    @State private var isShowingImportWizardUITest = false
    @State private var isUnlocked = false
    @State private var isShowingUnavailableReminder = false
    @SceneStorage("pocketLedger.selectedTab") private var selectedTabRawValue = AppTab.overview.rawValue
    @AppStorage(SetupWizardView.completedKey) private var setupCompleted = false
    @AppStorage(PocketLedgerTheme.appearanceModeKey) private var selectedAppearanceMode = PocketLedgerAppearanceMode.system.rawValue
    @AppStorage(PocketLedgerTheme.balanceVisibilityKey) private var areBalancesRevealed = false
    @Environment(\.scenePhase) private var scenePhase

    private var nextScheduledDate: Date? {
        guard scenePhase == .active, store.storageAvailable else { return nil }
        return store.data.scheduledTransactions.lazy.filter(\.isEnabled).map(\.nextRunDate).min()
    }

    var body: some View {
        ZStack {
            Group {
                if store.storageUnavailable {
                    ContentUnavailableView(
                        "Ledger unavailable",
                        systemImage: "lock.doc",
                        description: Text("Unlock your device and reopen Pocket Ledger. Do not delete the app.")
                    )
                } else {
                    unlockedContent
                }
            }
            .allowsHitTesting(!(security.isPasscodeEnabled && !isUnlocked))
            .accessibilityHidden(security.isPasscodeEnabled && !isUnlocked)

            if security.isPasscodeEnabled && !isUnlocked {
                AppLockView(security: security, isUnlocked: $isUnlocked)
                    .zIndex(1)
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                security.refresh()
                store.reload()
                Task { await proAccess.refreshEntitlements() }
                guard store.storageAvailable else { return }
                openPendingQuickExpense()
                store.processDueScheduledTransactions()
                openPendingReminder()
                let schedules = store.data.scheduledTransactions
                let loans = store.data.loans
                Task {
                    await NotificationService.refreshScheduledTransactionNotifications(
                        schedules: schedules
                    )
                    await NotificationService.refreshLoanNotifications(loans: loans)
                }
            } else if phase == .inactive {
                if security.isPasscodeEnabled && !security.isBiometricPromptActive {
                    isUnlocked = false
                }
            } else if phase == .background {
                areBalancesRevealed = false
                if security.isPasscodeEnabled {
                    isUnlocked = false
                }
            }
        }
        .task(id: nextScheduledDate) {
            guard let due = nextScheduledDate else { return }
            while due > .now {
                do {
                    try await Task.sleep(for: .seconds(due.timeIntervalSinceNow))
                } catch {
                    return
                }
            }
            guard !Task.isCancelled, scenePhase == .active else { return }
            store.processDueScheduledTransactions()
        }
        .onChange(of: security.isPasscodeEnabled) { _, enabled in
            isUnlocked = !enabled
        }
        .onChange(of: intentSearchRouter.pendingSearch?.id) { _, _ in
            openPendingIntentSearch()
        }
        .onChange(of: intentSearchRouter.pendingTransactionKind) { _, _ in
            openPendingIntentTransaction()
        }
        .onChange(of: intentSearchRouter.pendingTemplateID) { _, _ in
            openPendingIntentTemplate()
        }
        .onChange(of: visualBillScanRouter.pendingBillScan?.id) { _, _ in
            openPendingVisualBillScan()
        }
        .onChange(of: isUnlocked) { _, _ in
            openPendingVisualBillScan()
            openPendingReminder()
        }
        .onChange(of: reminderRouter.pendingDestination) { _, _ in
            openPendingReminder()
        }
        .task {
            await proAccess.refreshEntitlements()
            areBalancesRevealed = false
            guard store.storageAvailable else { return }
            openPendingIntentSearch()
            openPendingIntentTransaction()
            openPendingIntentTemplate()
            if ProcessInfo.processInfo.arguments.contains("-ImportWizardUITest") {
                isShowingImportWizardUITest = true
                return
            }
            openPendingQuickExpense()
            openPendingVisualBillScan()
            store.processDueScheduledTransactions()
            await NotificationService.refreshScheduledTransactionNotifications(
                schedules: store.data.scheduledTransactions
            )
            await NotificationService.refreshLoanNotifications(loans: store.data.loans)
            await FinanceIntentIndexing.shared.refresh()
            if !setupCompleted && store.data.accounts.isEmpty && store.data.categories.isEmpty {
                isShowingSetup = true
            }
            openPendingReminder()
        }
        .onOpenURL(perform: handleDeepLink)
        .sheet(isPresented: $isShowingSetup, onDismiss: openPendingReminder) {
            SetupWizardView(store: store)
        }
        .sheet(isPresented: $isShowingImportWizardUITest) {
            ImportWizardView(store: store, document: importWizardUITestDocument)
                .presentationDetents([.large])
        }
        .alert("Reminder item unavailable", isPresented: $isShowingUnavailableReminder) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("The loan or scheduled transaction is no longer in your ledger.")
        }
        .environmentObject(security)
    }

    private var selectedTabBinding: Binding<AppTab> {
        Binding(
            get: {
                let tab = AppTab(rawValue: selectedTabRawValue) ?? .overview
                return tab == .metrics ? .more : tab
            },
            set: { tab in
                guard selectedTabRawValue != tab.rawValue else { return }
                selectedTabRawValue = tab.rawValue
            }
        )
    }

    private func handleDeepLink(_ url: URL) {
        if url.scheme == FinanceStorage.urlScheme, url.host == "add", url.path == "/expense" {
            let queryItems = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
            let amountText = queryItems.first(where: { $0.name == "amount" })?.value ?? ""
            let currency = queryItems.first(where: { $0.name == "currency" })?.value
                .flatMap(LedgerCurrency.init(rawValue:)) ?? .usd
            guard let amount = Money.parse(amountText, currency: currency), amount.minorUnits > 0 else { return }
            let note = queryItems.first(where: { $0.name == "note" })?.value ?? "Quick expense"
            selectedTabBinding.wrappedValue = .transactions
            addAction = .prefilledExpense(id: UUID(), amount: amount, note: note)
            return
        }
        guard let tab = AppTab(url: url) else { return }
        selectedTabBinding.wrappedValue = tab
    }

    private func openPendingQuickExpense() {
        guard let request = FinanceIntentQuickExpenseRequest.consume() else { return }
        selectedTabBinding.wrappedValue = .transactions
        addAction = .prefilledExpense(id: UUID(), amount: request.amount, note: request.note)
    }

    private func openPendingIntentSearch() {
        guard let request = intentSearchRouter.consumePendingSearch() else { return }
        searchText = request.query
        selectedTabBinding.wrappedValue = .search
        isSearchPresented = true
        isSearchFieldFocused = true
    }

    private func openPendingIntentTransaction() {
        guard let kind = intentSearchRouter.consumePendingTransactionKind() else { return }
        selectedTabBinding.wrappedValue = .transactions
        switch kind {
        case .expense:
            addAction = .expense
        case .income:
            addAction = .income
        case .transfer:
            addAction = .transfer
        }
    }

    private func openPendingIntentTemplate() {
        guard let templateID = intentSearchRouter.consumePendingTemplateID() else { return }
        selectedTabBinding.wrappedValue = .transactions
        addAction = .template(templateID)
    }

    private func openPendingVisualBillScan() {
        guard !security.isPasscodeEnabled || isUnlocked,
              let request = visualBillScanRouter.consumePendingBillScan() else {
            return
        }
        selectedTabBinding.wrappedValue = .transactions
        addAction = .visualBillScan(id: request.id, imageData: request.imageData)
    }

    private func openPendingReminder() {
        guard scenePhase == .active,
              !security.isPasscodeEnabled || isUnlocked,
              !isShowingSetup, !isShowingImportWizardUITest,
              addAction == nil,
              let destination = reminderRouter.pendingDestination else { return }

        reminderRouter.pendingDestination = nil
        switch destination {
        case .dailyTransactions:
            selectedTabBinding.wrappedValue = .transactions
        case .loan(let id):
            selectedTabBinding.wrappedValue = .more
            if store.loan(with: id) != nil {
                addAction = .reminderLoan(id)
            } else {
                isShowingUnavailableReminder = true
            }
        case .scheduledTransaction(let id):
            selectedTabBinding.wrappedValue = .more
            if store.data.scheduledTransactions.contains(where: { $0.id == id }) {
                addAction = .reminderSchedule(id)
            } else {
                isShowingUnavailableReminder = true
            }
        }
    }

    private var unlockedContent: some View {
        TabView(selection: selectedTabBinding) {
            Tab(
                "Home",
                systemImage: AppTab.overview.systemImage,
                value: AppTab.overview
            ) {
                DashboardView(
                    store: store,
                    security: security,
                    onAddExpense: { addAction = .expense },
                    onShowTransactions: { selectedTabBinding.wrappedValue = .transactions },
                    onAddAction: { addAction = $0 }
                )
            }
            .accessibilityIdentifier("tab-overview")

            Tab(
                "Transactions",
                systemImage: AppTab.transactions.systemImage,
                value: AppTab.transactions
            ) {
                NavigationStack {
                    TransactionsView(
                        store: store,
                        onAddExpense: { addAction = .expense },
                        onAddAction: { addAction = $0 },
                        security: security
                    )
                }
            }
            .accessibilityIdentifier("tab-transactions")

            Tab(
                "Accounts",
                systemImage: AppTab.accounts.systemImage,
                value: AppTab.accounts
            ) {
                NavigationStack {
                    AccountsView(
                        store: store,
                        security: security,
                        onAddAction: { addAction = $0 }
                    )
                }
            }
            .accessibilityIdentifier("tab-accounts")

            Tab(
                "More",
                systemImage: AppTab.more.systemImage,
                value: AppTab.more
            ) {
                MoreView(
                    store: store,
                    security: security,
                    onAddExpense: { addAction = .expense },
                    onAddAction: { addAction = $0 }
                )
            }
            .accessibilityIdentifier("tab-more")

            Tab(value: AppTab.search, role: .search) {
                NavigationStack {
                    GlobalSearchView(store: store, security: security, searchText: $searchText)
                        .searchable(
                            text: $searchText,
                            isPresented: $isSearchPresented,
                            placement: .toolbar,
                            prompt: "Search accounts, transactions, descriptions…"
                        )
                        .searchFocused($isSearchFieldFocused)
                        .toolbar {
                            PocketLedgerToolbar(security: security) {
                                AddTransactionToolbar(store: store, onAction: { addAction = $0 })
                            }
                        }
                }
            }
            .accessibilityIdentifier("tab-search")
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .onChange(of: selectedTabRawValue) { _, rawValue in
            let searching = rawValue == AppTab.search.rawValue
            isSearchPresented = searching
            isSearchFieldFocused = searching
        }
        .tint(PocketLedgerTheme.accent)
        .preferredColorScheme(
            PocketLedgerAppearanceMode(rawValue: selectedAppearanceMode)?.preferredColorScheme
        )
        .sheet(item: $addAction, onDismiss: openPendingReminder) { action in
            switch action {
            case .scanBill(let source):
                BillScannerView(store: store, initialSource: source)
            case .visualBillScan(_, let imageData):
                BillScannerView(store: store, initialImageData: imageData)
            case .expense:
                TransactionEditor(store: store, initialKind: .expense)
            case .prefilledExpense(_, let amount, let note):
                TransactionEditor(
                    store: store,
                    initialKind: .expense,
                    initialAmount: amount,
                    initialNote: note
                )
            case .income:
                TransactionEditor(store: store, initialKind: .income)
            case .transfer:
                TransactionEditor(store: store, initialKind: .transfer)
            case .physicalAsset:
                AssetPurchaseEditor(store: store, accountType: .physicalAsset)
            case .investment:
                AssetPurchaseEditor(store: store, accountType: .investment)
            case .loan:
                LoanEditor(store: store)
            case .scheduled:
                TransactionEditor(store: store, initialKind: .expense, initialTiming: .scheduled)
            case .reminderLoan(let id):
                NavigationStack {
                    LoanDetailView(store: store, loanID: id, showsCloseButton: true)
                }
            case .reminderSchedule(let id):
                if let schedule = store.data.scheduledTransactions.first(where: { $0.id == id }) {
                    TransactionEditor(store: store, initialTiming: .scheduled, scheduledTransaction: schedule)
                        .modifier(FinancialAmountEditorCover(security: security))
                }
            case .template(let templateID):
                if let template = store.data.templates.first(where: { $0.id == templateID }) {
                    TransactionEditor(store: store, template: template)
                        .modifier(FinancialAmountEditorCover(security: security))
                } else {
                    EmptyView()
                }
            case .recent(let transactionID):
                if let transaction = store.data.transactions.first(where: { $0.id == transactionID }) {
                    TransactionEditor(store: store, prefilledTransaction: transaction)
                        .modifier(FinancialAmountEditorCover(security: security))
                } else {
                    EmptyView()
                }
            }
        }
    }

    private var importWizardUITestDocument: ImportedDocument {
        ImportedDocument(
            fileName: "import-wizard-ui-test.csv",
            format: .delimited,
            tables: [
                ImportedTable(
                    id: "ui-test-rows",
                    name: "Imported rows",
                    columns: ["Date", "Amount", "Account", "Account Type", "Category", "Note"],
                    rows: [
                        ["2026-09-01", "10", "Gold", "Good", "Food", "Gold purchase"],
                        ["2026-09-02", "20", "Silver", "Silver", "Food", "Silver purchase"]
                    ]
                )
            ]
        )
    }

}

enum BillScanSource: String {
    case photoLibrary
    case camera
    case pdf
}

enum AddAction: Identifiable {
    case scanBill(BillScanSource)
    case visualBillScan(id: UUID, imageData: Data)
    case expense
    case prefilledExpense(id: UUID, amount: Money, note: String)
    case income
    case transfer
    case physicalAsset
    case investment
    case loan
    case scheduled
    case reminderLoan(UUID)
    case reminderSchedule(UUID)
    case template(UUID)
    case recent(UUID)

    var id: String {
        switch self {
        case .scanBill(let source):
            return "scanBill-\(source.rawValue)"
        case .visualBillScan(let id, _):
            return "visual-bill-scan-\(id.uuidString)"
        case .expense:
            return "expense"
        case .prefilledExpense(let id, _, _):
            return "prefilled-expense-\(id.uuidString)"
        case .income:
            return "income"
        case .transfer:
            return "transfer"
        case .physicalAsset:
            return "physical-asset"
        case .investment:
            return "investment"
        case .loan:
            return "loan"
        case .scheduled:
            return "scheduled"
        case .reminderLoan(let id):
            return "reminder-loan-\(id.uuidString)"
        case .reminderSchedule(let id):
            return "reminder-schedule-\(id.uuidString)"
        case .template(let id):
            return "template-\(id.uuidString)"
        case .recent(let id):
            return "recent-\(id.uuidString)"
        }
    }
}

@MainActor
struct AddTransactionToolbar: ToolbarContent {
    @ObservedObject var store: LedgerStore
    @AppStorage("pocketLedger.recentTemplateIDs") private var recentTemplateIDsValue = ""
    let onAction: (AddAction) -> Void
    var systemImage = "plus"

    private var recentTemplateIDs: [UUID] {
        recentTemplateIDsValue.split(separator: ",").compactMap { UUID(uuidString: String($0)) }
    }

    private var recentTemplates: [LedgerTemplate] {
        recentTemplateIDs.compactMap { id in store.data.templates.first { $0.id == id } }
    }

    private var otherTemplates: [LedgerTemplate] {
        store.data.templates.filter { !recentTemplateIDs.contains($0.id) }
    }

    var body: some ToolbarContent {
        ToolbarItem(placement: .primaryAction) {
            Button {
                onAction(.expense)
            } label: {
                Label("Expense", systemImage: systemImage)
                    .labelStyle(.titleAndIcon)
            }
            .accessibilityLabel("Add expense")
            .accessibilityHint("Opens a new expense")
            .accessibilityIdentifier("add-transaction-button")
        }

        ToolbarItem(placement: .primaryAction) {
            Menu {
                Section("Add transaction") {
                    Button("Income", systemImage: "arrow.down.left") { onAction(.income) }
                    Button("Transfer", systemImage: "arrow.left.arrow.right") { onAction(.transfer) }
                    Menu("Scan bill", systemImage: "doc.text.viewfinder") {
                        Button("Choose photo", systemImage: "photo") {
                            onAction(.scanBill(.photoLibrary))
                        }
                        if UIImagePickerController.isSourceTypeAvailable(.camera) {
                            Button("Take photo", systemImage: "camera") {
                                onAction(.scanBill(.camera))
                            }
                        }
                        Button("Attach PDF and enter total manually", systemImage: "doc.richtext") {
                            onAction(.scanBill(.pdf))
                        }
                    }
                }

                Section("More entries") {
                    Button("Loan", systemImage: "banknote") { onAction(.loan) }
                    Button("Physical asset purchase", systemImage: "shippingbox") { onAction(.physicalAsset) }
                    Button("Investment purchase", systemImage: "chart.line.uptrend.xyaxis") { onAction(.investment) }
                    Button("Scheduled", systemImage: "calendar.badge.clock") { onAction(.scheduled) }
                }

                if !recentTemplates.isEmpty {
                    Menu("Recent templates", systemImage: "clock.arrow.circlepath") {
                        ForEach(recentTemplates, id: \.id) { template in
                            Button(template.name, systemImage: "clock.arrow.circlepath") {
                                useTemplate(template.id)
                            }
                        }
                    }
                }

                if !otherTemplates.isEmpty {
                    Menu("Templates", systemImage: "rectangle.stack") {
                        ForEach(otherTemplates, id: \.id) { template in
                            Button(template.name, systemImage: "rectangle.stack") {
                                useTemplate(template.id)
                            }
                        }
                    }
                }

                if !store.recentTransactions.isEmpty {
                    Menu("Repeat recent", systemImage: "arrow.clockwise") {
                        ForEach(Array(store.recentTransactions.prefix(3)), id: \.id) { transaction in
                            Button(
                                transaction.note.isEmpty ? transaction.kind.displayName : transaction.note,
                                systemImage: "clock.arrow.circlepath"
                            ) {
                                onAction(.recent(transaction.id))
                            }
                        }
                    }
                }
            } label: {
                Image(systemName: "chevron.down.circle")
            }
            .accessibilityLabel("More transaction actions")
            .accessibilityIdentifier("more-transaction-actions")
        }
    }

    private func useTemplate(_ id: UUID) {
        let recent = ([id] + recentTemplateIDs.filter { $0 != id }).prefix(5)
        recentTemplateIDsValue = recent.map(\.uuidString).joined(separator: ",")
        onAction(.template(id))
    }
}

enum AppTab: String, Hashable {
    case overview
    case search
    case accounts
    case transactions
    case metrics
    case more

    static let tabBarOrder: [AppTab] = [.overview, .transactions, .accounts, .more, .search]

    var title: String {
        switch self {
        case .overview:
            return "Home"
        case .search:
            return "Search"
        case .accounts:
            return "Accounts"
        case .transactions:
            return "Transactions"
        case .metrics:
            return "Metrics"
        case .more:
            return "More"
        }
    }

    var systemImage: String {
        switch self {
        case .overview:
            return "house.fill"
        case .search:
            return "magnifyingglass"
        case .accounts:
            return "wallet.pass"
        case .transactions:
            return "list.bullet.rectangle"
        case .metrics:
            return "chart.xyaxis.line"
        case .more:
            return "ellipsis.circle"
        }
    }

    init?(url: URL) {
        guard url.scheme == FinanceStorage.urlScheme else { return nil }
        let destination = url.host ?? url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard destination == Self.overview.rawValue
            || destination == Self.accounts.rawValue
            || destination == Self.transactions.rawValue else {
            return nil
        }
        self.init(rawValue: destination)
    }
}
