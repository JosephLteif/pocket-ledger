import Foundation
import SwiftUI

enum TransactionFilter: String, CaseIterable, Identifiable, Hashable {
    case all = "All"
    case expense = "Expenses"
    case income = "Income"
    case transfer = "Transfers"
    case uncategorized = "Uncategorized"

    var id: String { rawValue }

    var kind: TransactionKind? {
        switch self {
        case .all:
            return nil
        case .expense:
            return .expense
        case .income:
            return .income
        case .transfer:
            return .transfer
        case .uncategorized:
            return .expense
        }
    }
}

enum TransactionPeriod: String, CaseIterable, Identifiable, Hashable {
    case all = "All time"
    case thisMonth = "This month"
    case lastMonth = "Last month"
    case thisYear = "This year"
    case custom = "Custom range"

    var id: String { rawValue }

    func includes(_ date: Date, calendar: Calendar = .current) -> Bool {
        switch self {
        case .all:
            return true
        case .thisMonth:
            guard let month = calendar.dateInterval(of: .month, for: .now) else { return true }
            return date >= month.start && date < month.end
        case .lastMonth:
            guard let lastMonth = calendar.date(byAdding: .month, value: -1, to: .now) else {
                return true
            }
            return calendar.dateInterval(of: .month, for: lastMonth)?.contains(date) ?? true
        case .thisYear:
            return calendar.dateInterval(of: .year, for: .now)?.contains(date) ?? true
        case .custom:
            return true
        }
    }
}

enum TransactionQuickFilter: String, CaseIterable, Identifiable {
    case none
    case thisMonth
    case uncategorized
    case needsReceipt
    case cash

    var id: String { rawValue }

    var title: String {
        switch self {
        case .none:
            return "All transactions"
        case .thisMonth:
            return "This month"
        case .uncategorized:
            return "Uncategorized"
        case .needsReceipt:
            return "Needs receipt"
        case .cash:
            return "Cash"
        }
    }
}

struct TransactionDay: Identifiable {
    let date: Date
    let transactions: [LedgerTransaction]

    var id: Date { date }
}

struct TransactionListSnapshot {
    let filteredTransactions: [LedgerTransaction]
    let pageTransactions: [LedgerTransaction]
    let groupedTransactions: [TransactionDay]
    let pageCount: Int
    let displayedPage: Int
    let expenseTotals: [LedgerCurrency: Int64]
    let incomeTotals: [LedgerCurrency: Int64]

    static var empty: TransactionListSnapshot {
        TransactionListSnapshot(
            filteredTransactions: [],
            pageTransactions: [],
            groupedTransactions: [],
            pageCount: 1,
            displayedPage: 0,
            expenseTotals: [:],
            incomeTotals: [:]
        )
    }

    static func make(
        index: LedgerIndex,
        filter: TransactionFilter,
        period: TransactionPeriod,
        quickFilter: TransactionQuickFilter,
        searchText: String,
        customStartDate: Date,
        customEndDate: Date,
        page: Int,
        pageSize: Int,
        categoryID: UUID? = nil,
        includesCategoryDescendants: Bool = true,
        accountID: UUID? = nil,
        reportingCurrency: LedgerCurrency? = nil,
        includeAmountsInSearch: Bool = true,
        calendar: Calendar = .current
    ) -> TransactionListSnapshot {
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let filteredTransactions = index.sortedTransactions.filter { transaction in
            let matchesKind: Bool
            if filter == .uncategorized {
                matchesKind = transaction.kind == .expense && index.categoryIDs(for: transaction).contains(nil)
            } else {
                matchesKind = filter.kind.map { transaction.kind == $0 } ?? true
            }
            guard matchesKind else { return false }

            let matchesPeriod: Bool
            if period == .custom {
                let start = calendar.startOfDay(for: customStartDate)
                let end = calendar.date(
                    byAdding: DateComponents(day: 1),
                    to: calendar.startOfDay(for: customEndDate)
                ) ?? customEndDate
                matchesPeriod = transaction.date >= start && transaction.date < end
            } else {
                matchesPeriod = period.includes(transaction.date, calendar: calendar)
            }
            guard matchesPeriod else { return false }

            if let categoryID {
                guard index.transactionMatchesCategory(
                    transaction,
                    selectedCategoryID: categoryID,
                    includesDescendants: includesCategoryDescendants
                ) else { return false }
            }

            if let accountID {
                let movements = transaction.outflows + transaction.inflows
                guard movements.contains(where: { $0.accountID == accountID }) else { return false }

                if let reportingCurrency {
                    let accountOutflows = transaction.outflows.filter { $0.accountID == accountID }
                    let accountInflows = transaction.inflows.filter { $0.accountID == accountID }
                    let accountNet = index.movementTotal(
                        accountOutflows,
                        currency: reportingCurrency,
                        exchangeRate: transaction.exchangeRate
                    ) - index.movementTotal(
                        accountInflows,
                        currency: reportingCurrency,
                        exchangeRate: transaction.exchangeRate
                    )
                    guard accountNet > 0 else { return false }
                }
            }

            if let reportingCurrency, transaction.kind == .expense {
                guard index.netExpenseAmount(transaction, currency: reportingCurrency) > 0 else { return false }
            }

            switch quickFilter {
            case .none, .thisMonth, .uncategorized:
                break
            case .needsReceipt:
                guard transaction.attachmentIDs.isEmpty else { return false }
            case .cash:
                guard (transaction.outflows + transaction.inflows).contains(where: {
                    index.account(with: $0.accountID)?.type == .cash
                }) else { return false }
            }

            guard !query.isEmpty else { return true }
            return FinanceSearch.matches(transaction, query: query, index: index, includeAmounts: includeAmountsInSearch)
        }

        var expenseTotals: [LedgerCurrency: Int64] = [:]
        for transaction in filteredTransactions where transaction.kind == .expense {
            for currency in reportingCurrency.map({ [$0] }) ?? LedgerCurrency.allCases {
                let amounts = index.expenseAmountsByCategory(transaction, currency: currency)
                expenseTotals[currency, default: 0] += max(amounts.filter {
                    guard let categoryID else { return true }
                    return includesCategoryDescendants
                        ? index.categoryMatches($0.key, selectedCategoryID: categoryID)
                        : $0.key == categoryID
                }.values.reduce(0, +), 0)
            }
        }

        var incomeTotals: [LedgerCurrency: Int64] = [:]
        for transaction in filteredTransactions where transaction.kind == .income {
            for currency in LedgerCurrency.allCases {
                incomeTotals[currency, default: 0] += index.movementTotal(
                    transaction.inflows,
                    currency: currency,
                    exchangeRate: transaction.exchangeRate
                )
            }
        }

        return TransactionListSnapshot(
            filteredTransactions: filteredTransactions,
            pageTransactions: [],
            groupedTransactions: [],
            pageCount: 1,
            displayedPage: 0,
            expenseTotals: expenseTotals,
            incomeTotals: incomeTotals
        ).showingPage(page, pageSize: pageSize, calendar: calendar)
    }

    func hiddenSelection(in selectedIDs: Set<UUID>) -> Set<UUID> {
        selectedIDs.subtracting(pageTransactions.lazy.map(\.id))
    }

    func showingPage(
        _ page: Int,
        pageSize: Int,
        calendar: Calendar = .current
    ) -> TransactionListSnapshot {
        let pageCount = max(1, (filteredTransactions.count + pageSize - 1) / pageSize)
        let displayedPage = min(page, pageCount - 1)
        let pageStart = displayedPage * pageSize
        let pageTransactions = Array(filteredTransactions.dropFirst(pageStart).prefix(pageSize))
        let grouped = Dictionary(grouping: pageTransactions) {
            calendar.startOfDay(for: $0.date)
        }
        let groupedTransactions = grouped.keys.sorted(by: >).map { date in
            TransactionDay(date: date, transactions: grouped[date] ?? [])
        }

        return TransactionListSnapshot(
            filteredTransactions: filteredTransactions,
            pageTransactions: pageTransactions,
            groupedTransactions: groupedTransactions,
            pageCount: pageCount,
            displayedPage: displayedPage,
            expenseTotals: expenseTotals,
            incomeTotals: incomeTotals
        )
    }
}

@MainActor
struct TransactionsView: View {

    @ObservedObject var store: LedgerStore
    let onAddExpense: () -> Void
    private let onAddAction: ((AddAction) -> Void)?
    private let security: AppSecurityService
    @State private var selectedFilter: TransactionFilter
    @State private var selectedPeriod: TransactionPeriod
    @State private var selectedQuickFilter: TransactionQuickFilter
    @State private var searchText: String
    @State private var customStartDate: Date
    @State private var customEndDate: Date
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var visibleLimit = Self.batchSize
    @State private var isReviewingSelection = false
    @State private var showsAllTotals = false
    @State private var editingTransaction: LedgerTransaction?
    @State private var transactionToTemplate: LedgerTransaction?
    @State private var isPresentingBillScanner = false
    @State private var isShowingFilters = false
    @State private var isSelectingTransactions = false
    @State private var selectedTransactionIDs: Set<UUID> = []
    @State private var isChoosingBulkCategory = false
    @State private var didChooseBulkCategory = false
    @State private var pendingBulkCategoryID: UUID?
    @State private var isConfirmingSplitCategoryReplacement = false
    @State private var bulkUpdateStatus: String?
    @State private var isShowingBulkDeleteConfirmation = false
    @State private var deletedTransactionsForUndo: [LedgerTransaction] = []
    @State private var transactionDeletionError: String?
    @State private var listSnapshot = TransactionListSnapshot.empty
    @State private var drilldownCategoryID: UUID?
    @State private var drilldownIncludesCategoryDescendants = true
    @State private var drilldownAccountID: UUID?
    @State private var drilldownReportingCurrency: LedgerCurrency?
    @AppStorage(PocketLedgerTheme.balanceVisibilityKey) private var areBalancesRevealed = false

    private static let batchSize = 25

    init(
        store: LedgerStore,
        onAddExpense: @escaping () -> Void = {},
        onAddAction: ((AddAction) -> Void)? = nil,
        security: AppSecurityService,
        initialFilter: TransactionFilter = .all,
        initialPeriod: TransactionPeriod = .thisMonth,
        initialSearch: String = "",
        initialCategoryID: UUID? = nil,
        initialCategoryIncludesDescendants: Bool = true,
        initialAccountID: UUID? = nil,
        initialReportingCurrency: LedgerCurrency? = nil,
        initialCustomStartDate: Date? = nil,
        initialCustomEndDate: Date? = nil
    ) {
        _store = ObservedObject(wrappedValue: store)
        self.onAddExpense = onAddExpense
        self.onAddAction = onAddAction
        self.security = security
        _drilldownCategoryID = State(initialValue: initialCategoryID)
        _drilldownIncludesCategoryDescendants = State(initialValue: initialCategoryIncludesDescendants)
        _drilldownAccountID = State(initialValue: initialAccountID)
        _drilldownReportingCurrency = State(initialValue: initialReportingCurrency)
        _selectedQuickFilter = State(initialValue: initialPeriod == .thisMonth && initialFilter == .all ? .thisMonth : .none)
        _selectedFilter = State(initialValue: initialFilter)
        _selectedPeriod = State(initialValue: initialPeriod)
        _searchText = State(initialValue: initialSearch)
        let calendar = Calendar.current
        let start = initialCustomStartDate ?? calendar.date(byAdding: .day, value: -30, to: .now) ?? .now
        _customStartDate = State(initialValue: start)
        _customEndDate = State(initialValue: initialCustomEndDate ?? .now)
    }

    var body: some View {
        List {
            screenSubtitle
                .font(.subheadline)
                .foregroundStyle(PocketLedgerTheme.textSecondary)
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            if let bulkUpdateStatus {
                HStack {
                    Text(bulkUpdateStatus)
                        .font(.footnote)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button {
                        self.bulkUpdateStatus = nil
                    } label: {
                        Image(systemName: "xmark")
                            .frame(width: 44, height: 44)
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Dismiss update status")
                }
                .listRowSeparator(.hidden)
            }

            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass")
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
                TextField("Search transactions", text: $searchText)
                    .submitLabel(.search)
                if !searchText.isEmpty {
                    Button {
                        searchText = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundStyle(.secondary)
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Clear search")
                }
            }
            .padding(.leading, 12)
            .padding(.trailing, searchText.isEmpty ? 12 : 0)
            .frame(minHeight: 44)
            .pocketGroupedSurface()
            .listRowInsets(EdgeInsets(top: 2, leading: 16, bottom: 2, trailing: 16))
            .listRowBackground(Color.clear)
            .listRowSeparator(.hidden)

            filtersButton
                .listRowInsets(EdgeInsets(top: 2, leading: 16, bottom: 2, trailing: 16))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)

            if !listSnapshot.filteredTransactions.isEmpty {
                transactionsSummary
                    .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 6, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }

            if listSnapshot.filteredTransactions.isEmpty {
                VStack(spacing: 8) {
                    Image(systemName: "list.bullet.rectangle.portrait")
                        .font(.title2)
                        .foregroundStyle(PocketLedgerTheme.textTertiary)
                    Text(store.data.transactions.isEmpty ? "No transactions yet" : "No matching transactions")
                        .font(.headline)
                    Text(store.data.transactions.isEmpty
                        ? "Start with a quick expense from the plus button."
                        : "Try changing your filters or search.")
                        .font(.subheadline)
                        .foregroundStyle(PocketLedgerTheme.textSecondary)
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 38)
                .listRowInsets(EdgeInsets(top: 0, leading: 16, bottom: 0, trailing: 16))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)

                if store.data.transactions.isEmpty {
                    Button("Add expense", systemImage: "plus", action: onAddExpense)
                        .buttonStyle(.glassProminent)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .listRowInsets(EdgeInsets(top: 0, leading: 16, bottom: 0, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                } else {
                    Button("Clear filters and search", systemImage: "xmark.circle") {
                        clearFiltersAndSearch()
                    }
                    .buttonStyle(.bordered)
                    .listRowInsets(EdgeInsets(top: 0, leading: 16, bottom: 0, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                }
            } else {
                ForEach(listSnapshot.groupedTransactions) { day in
                    Section {
                        ForEach(Array(day.transactions.enumerated()), id: \.element.id) { entry in
                            transactionListRow(
                                for: entry.element,
                                index: entry.offset,
                                count: day.transactions.count
                            )
                        }
                    } header: {
                        dayHeader(day)
                    }
                    .textCase(nil)
                    .listSectionSeparator(.hidden)
                }

                transactionPagination
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 24, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }
        }
        .listStyle(.plain)
        .listSectionSpacing(20)
        .scrollContentBackground(.hidden)
        .scrollIndicators(.hidden)
        .pocketScreen()
        .transactionActionAlert(message: $transactionDeletionError)
        .sheet(isPresented: $isChoosingBulkCategory, onDismiss: finishChoosingBulkCategory) {
            CategorySelectionSheet(
                categories: store.activeCategories,
                selectedCategoryID: Binding(
                    get: { pendingBulkCategoryID },
                    set: {
                        pendingBulkCategoryID = $0
                        didChooseBulkCategory = true
                    }
                ),
                includeUncategorized: true,
                allowsParentSelection: false,
                showsCurrentSelection: false
            )
        }
        .confirmationDialog(
            "Replace split-payment categories?",
            isPresented: $isConfirmingSplitCategoryReplacement,
            titleVisibility: .visible
        ) {
            Button("Keep split categories") {
                applyBulkCategory(pendingBulkCategoryID, replaceSplitCategories: false)
            }
            Button("Replace split categories", role: .destructive) {
                applyBulkCategory(pendingBulkCategoryID, replaceSplitCategories: true)
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Some selected expenses have more than one category. Replacing them assigns the chosen category to every payment in those expenses.")
        }
        .navigationTitle("Transactions")
        .navigationBarTitleDisplayMode(.large)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            PocketLedgerToolbar(security: security) {
                ToolbarItemGroup(placement: .primaryAction) {
                    if isSelectingTransactions {
                        Button("Done") {
                            isSelectingTransactions = false
                            selectedTransactionIDs.removeAll()
                        }
                    } else {
                        Button {
                            isSelectingTransactions = true
                        } label: {
                            Image(systemName: "checklist")
                        }
                        .accessibilityLabel("Select transactions")
                        .accessibilityIdentifier("select-transactions")
                    }
                }
                if let onAddAction {
                    AddTransactionToolbar(store: store, onAction: onAddAction)
                } else {
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            isPresentingBillScanner = true
                        } label: {
                            Image(systemName: "doc.viewfinder")
                        }
                        .accessibilityLabel("Scan bill")
                    }
                }
            }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: 6) {
                if !deletedTransactionsForUndo.isEmpty {
                    undoBanner(for: deletedTransactionsForUndo)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
                if isSelectingTransactions {
                    selectionToolbar
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                }
            }
        }
        .onAppear(perform: refreshListSnapshot)
        .onChange(of: selectedFilter) { _, _ in
            visibleLimit = Self.batchSize
            refreshListSnapshot()
        }
        .onChange(of: selectedPeriod) { _, _ in
            visibleLimit = Self.batchSize
            refreshListSnapshot()
        }
        .onChange(of: customStartDate) { _, _ in
            if customStartDate > customEndDate {
                customEndDate = customStartDate
            }
            visibleLimit = Self.batchSize
            refreshListSnapshot()
        }
        .onChange(of: customEndDate) { _, _ in
            if customEndDate < customStartDate {
                customStartDate = customEndDate
            }
            visibleLimit = Self.batchSize
            refreshListSnapshot()
        }
        .onChange(of: selectedQuickFilter) { _, _ in
            visibleLimit = Self.batchSize
            refreshListSnapshot()
        }
        .onChange(of: searchText) { _, _ in
            visibleLimit = Self.batchSize
            refreshListSnapshot()
        }
        .onChange(of: areBalancesRevealed) { _, _ in refreshListSnapshot() }
        .onChange(of: store.ledgerRevision) { _, _ in
            refreshListSnapshot()
            if !selectedTransactionIDs.isEmpty {
                selectedTransactionIDs.formIntersection(store.data.transactions.lazy.map(\.id))
            }
        }
        .sheet(isPresented: $isPresentingBillScanner) {
            BillScannerView(store: store)
        }
        .sheet(item: $editingTransaction) { transaction in
            TransactionEditor(store: store, transaction: transaction)
                .modifier(FinancialAmountEditorCover(security: security))
        }
        .sheet(item: $transactionToTemplate) { transaction in
            TemplateNameEditor(store: store, transaction: transaction)
        }
    }

    private var filtersButton: some View {
        VStack(alignment: .leading, spacing: 6) {
            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading))
                : AnyLayout(HStackLayout(spacing: 12))
            layout {
                Menu {
                    ForEach(TransactionPeriod.allCases) { period in
                        Button(period.rawValue) {
                            selectedPeriod = period
                            selectedQuickFilter = .none
                            if period == .custom { isShowingFilters = true }
                        }
                    }
                } label: {
                    Label(selectedPeriod.rawValue, systemImage: "calendar")
                }
                Menu {
                    ForEach(TransactionFilter.allCases) { filter in
                        Button(filter.rawValue) {
                            selectedFilter = filter
                            selectedQuickFilter = .none
                        }
                    }
                } label: {
                    Label(selectedFilter == .all ? "All types" : selectedFilter.rawValue, systemImage: "chevron.down")
                }
                Button("Filters", systemImage: "line.3.horizontal.decrease.circle") {
                    isShowingFilters = true
                }
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
                .accessibilityIdentifier("transaction-filters")
            }
            .buttonStyle(.borderless)
            .font(.subheadline.weight(.medium))
            if selectedPeriod == .custom {
                Text("\(customStartDate.formatted(date: .abbreviated, time: .omitted)) – \(customEndDate.formatted(date: .abbreviated, time: .omitted))")
                    .font(.caption)
            }
            if selectedQuickFilter == .needsReceipt || selectedQuickFilter == .cash {
                Text(selectedQuickFilter.title).font(.caption)
            }
        }
        .sheet(isPresented: $isShowingFilters) {
            NavigationStack {
                Form {
                    Section("Filter preset") {
                        Menu {
                            ForEach(TransactionQuickFilter.allCases) { filter in
                                Button {
                                    applyQuickFilter(filter)
                                } label: {
                                    if selectedQuickFilter == filter {
                                        Label(filter.title, systemImage: "checkmark")
                                    } else {
                                        Text(filter.title)
                                    }
                                }
                            }
                        } label: {
                            Label(
                                selectedQuickFilter == .none ? "Choose a preset" : "Preset: \(selectedQuickFilter.title)",
                                systemImage: "line.3.horizontal.decrease.circle"
                            )
                        }
                        .accessibilityIdentifier("transaction-saved-filter")
                    }

                    Section("Type") {
                        Picker("Transactions", selection: Binding(
                            get: { selectedFilter },
                            set: {
                                selectedFilter = $0
                                selectedQuickFilter = .none
                            }
                        )) {
                            ForEach(TransactionFilter.allCases) { filter in
                                Text(filter.rawValue).tag(filter)
                            }
                        }
                        .pickerStyle(.menu)
                    }

                    Section("Date range") {
                        Picker("Period", selection: Binding(
                            get: { selectedPeriod },
                            set: {
                                selectedPeriod = $0
                                selectedQuickFilter = .none
                            }
                        )) {
                            ForEach(TransactionPeriod.allCases) { period in
                                Text(period.rawValue).tag(period)
                            }
                        }

                        if selectedPeriod == .custom {
                            DatePicker("From", selection: $customStartDate, displayedComponents: .date)
                            DatePicker("To", selection: $customEndDate, displayedComponents: .date)
                        }
                    }

                    Button("Clear filters and search", action: clearFiltersAndSearch)
                }
                .pocketListSurface()
                .navigationTitle("Filters")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Done") { isShowingFilters = false }
                    }
                }
            }
            .presentationDetents(selectedPeriod == .custom ? [.large] : [.medium, .large])
            .presentationDragIndicator(.visible)
        }
    }

    private func transactionListRow(
        for transaction: LedgerTransaction,
        index: Int,
        count: Int
    ) -> some View {
        transactionRow(for: transaction)
            .listRowInsets(
                EdgeInsets(
                    top: 0,
                    leading: PocketLedgerTheme.screenHorizontalPadding * 2,
                    bottom: 0,
                    trailing: PocketLedgerTheme.screenHorizontalPadding * 2
                )
            )
            .listRowBackground(
                ledgerGroupedRowBackground(isFirst: index == 0, isLast: index == count - 1)
            )
            .listRowSeparatorTint(PocketLedgerTheme.divider)
            .listRowSeparator(index == count - 1 ? .hidden : .visible, edges: .bottom)
    }

    private func transactionRow(for transaction: LedgerTransaction) -> some View {
        TransactionRow(
            transaction: transaction,
            store: store,
            onEdit: {
                if isSelectingTransactions {
                    toggleSelection(for: transaction)
                } else {
                    editingTransaction = transaction
                }
            },
            onDuplicate: { _ = store.duplicateTransaction(id: transaction.id) },
            onDelete: {
                if store.deleteTransaction(id: transaction.id) {
                    deletedTransactionsForUndo = [transaction]
                } else {
                    transactionDeletionError = store.lastActionStatus ?? "The transaction could not be deleted."
                }
            },
            onSaveTemplate: { transactionToTemplate = transaction },
            allowsActions: !isSelectingTransactions,
            isSelectionMode: isSelectingTransactions,
            isSelected: selectedTransactionIDs.contains(transaction.id),
            onToggleSelection: { toggleSelection(for: transaction) },
            reportingCurrency: drilldownReportingCurrency
        )
    }

    private var selectionToolbar: some View {
        let hidden = listSnapshot.hiddenSelection(in: selectedTransactionIDs)
        return VStack(spacing: 6) {
            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading))
                : AnyLayout(HStackLayout())
            layout {
                Text("\(selectedTransactionIDs.count) selected")
                    .monospacedDigit()
                if !hidden.isEmpty {
                    Text("\(hidden.count) hidden")
                        .foregroundStyle(PocketLedgerTheme.warning)
                }
                if !dynamicTypeSize.isAccessibilitySize { Spacer() }
                Button("Review selected") { isReviewingSelection = true }
                    .disabled(selectedTransactionIDs.isEmpty)
            }
            .font(.subheadline.weight(.semibold))

            HStack {
                Spacer()
                Button {
                    pendingBulkCategoryID = nil
                    didChooseBulkCategory = false
                    isChoosingBulkCategory = true
                } label: {
                    Label("Category", systemImage: "tag")
                }
                .buttonStyle(.borderless)
                .disabled(selectedTransactionIDs.isEmpty)

                Spacer()
                Menu {
                    ForEach(store.activeAccounts) { account in
                        Button("\(account.name) · \(account.currency.rawValue)", systemImage: account.type.systemImage) {
                            applyBulkAccount(account.id)
                        }
                    }
                } label: {
                    Label("Account", systemImage: "wallet.pass")
                }
                .disabled(selectedTransactionIDs.isEmpty)

                Spacer()
                Button {
                    isShowingBulkDeleteConfirmation = true
                } label: {
                    Image(systemName: "trash")
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.glass)
                .tint(PocketLedgerTheme.warning)
                .disabled(selectedTransactionIDs.isEmpty)
                .accessibilityLabel("Delete selected transactions")
                Spacer()
            }
        }
        .padding(12)
        .pocketGlassSurface(cornerRadius: 16, tint: PocketLedgerTheme.accent.opacity(0.08))
        .confirmationDialog(
            hidden.isEmpty ? "Delete selected transactions?" : "Delete all selected transactions, including \(hidden.count) hidden?",
            isPresented: $isShowingBulkDeleteConfirmation,
            titleVisibility: .visible
        ) {
            Button("Delete \(selectedTransactionIDs.count) transactions", role: .destructive) {
                let selected = store.data.transactions.filter {
                    selectedTransactionIDs.contains($0.id)
                }
                if store.deleteTransactions(ids: selectedTransactionIDs) {
                    deletedTransactionsForUndo = selected
                    selectedTransactionIDs.removeAll()
                    isSelectingTransactions = false
                } else {
                    transactionDeletionError = store.lastActionStatus ?? "The selected transactions could not be deleted."
                }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This can be undone from the message at the bottom of the screen.")
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Transaction selection tools")
        .accessibilityIdentifier("transaction-selection-toolbar")
        .sheet(isPresented: $isReviewingSelection) {
            NavigationStack {
                List {
                    if !hidden.isEmpty {
                        Button("Deselect \(hidden.count) hidden") {
                            selectedTransactionIDs.subtract(hidden)
                        }
                    }
                    ForEach(store.ledgerIndex.sortedTransactions.filter { selectedTransactionIDs.contains($0.id) }) { transaction in
                        transactionRow(for: transaction)
                    }
                }
                .navigationTitle("Selected transactions")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Done") { isReviewingSelection = false }
                    }
                }
                .onChange(of: selectedTransactionIDs) { _, ids in
                    if ids.isEmpty { isReviewingSelection = false }
                }
            }
        }
    }

    private func undoBanner(for transactions: [LedgerTransaction]) -> some View {
        TransactionUndoBanner(
            transactions: transactions,
            onUndo: {
                if store.restoreTransactions(transactions) {
                    deletedTransactionsForUndo.removeAll()
                } else {
                    transactionDeletionError = store.lastActionStatus ?? "The transaction could not be restored."
                }
            },
            onDismiss: { deletedTransactionsForUndo.removeAll() }
        )
    }

    @ViewBuilder
    private var screenSubtitle: some View {
        if let drilldownCategoryID {
            let currency = drilldownReportingCurrency.map { " · \($0.rawValue)" } ?? ""
            Text("Category · \(store.categoryPath(for: drilldownCategoryID))\(currency)")
        } else if let drilldownAccountID {
            let accountName = store.account(with: drilldownAccountID)?.name ?? "Account"
            let currency = drilldownReportingCurrency.map { " · \($0.rawValue)" } ?? ""
            Text("Account · \(accountName)\(currency)")
        }
    }

    private func toggleSelection(for transaction: LedgerTransaction) {
        if selectedTransactionIDs.contains(transaction.id) {
            selectedTransactionIDs.remove(transaction.id)
        } else {
            selectedTransactionIDs.insert(transaction.id)
        }
    }

    private func finishChoosingBulkCategory() {
        guard didChooseBulkCategory else { return }
        if store.data.transactions.contains(where: {
            selectedTransactionIDs.contains($0.id) && store.hasDistinctPaymentCategories($0)
        }) {
            isConfirmingSplitCategoryReplacement = true
        } else {
            applyBulkCategory(pendingBulkCategoryID, replaceSplitCategories: false)
        }
    }

    private func applyBulkCategory(_ categoryID: UUID?, replaceSplitCategories: Bool) {
        guard !selectedTransactionIDs.isEmpty else { return }
        let updatedIDs = store.updateTransactionCategories(
            ids: selectedTransactionIDs,
            categoryID: categoryID,
            replaceSplitCategories: replaceSplitCategories
        )
        finishBulkUpdate(updatedIDs, skippedReason: "Split categories or linked activity were kept.")
    }

    private func applyBulkAccount(_ accountID: UUID) {
        guard !selectedTransactionIDs.isEmpty else { return }
        let updatedIDs = store.updateSingleAccountTransactions(ids: selectedTransactionIDs, accountID: accountID)
        finishBulkUpdate(updatedIDs, skippedReason: "Only single-account transactions in the same currency can be reassigned.")
    }

    private func finishBulkUpdate(_ updatedIDs: Set<UUID>?, skippedReason: String) {
        guard let updatedIDs else {
            transactionDeletionError = store.lastActionStatus ?? "Couldn't update the selected transactions."
            return
        }
        selectedTransactionIDs.subtract(updatedIDs)
        let skipped = selectedTransactionIDs.count
        bulkUpdateStatus = skipped == 0
            ? "\(updatedIDs.count) updated."
            : "\(updatedIDs.count) updated, \(skipped) skipped. \(skippedReason)"
        if selectedTransactionIDs.isEmpty {
            isSelectingTransactions = false
        }
    }

    private func applyQuickFilter(_ filter: TransactionQuickFilter) {
        selectedQuickFilter = filter
        selectedFilter = filter == .uncategorized ? .uncategorized : .all
        selectedPeriod = filter == .thisMonth ? .thisMonth : .all
        visibleLimit = Self.batchSize
    }

    private func refreshListSnapshot() {
        listSnapshot = TransactionListSnapshot.make(
            index: store.ledgerIndex,
            filter: selectedFilter,
            period: selectedPeriod,
            quickFilter: selectedQuickFilter,
            searchText: searchText,
            customStartDate: customStartDate,
            customEndDate: customEndDate,
            page: 0,
            pageSize: visibleLimit,
            categoryID: drilldownCategoryID,
            includesCategoryDescendants: drilldownIncludesCategoryDescendants,
            accountID: drilldownAccountID,
            reportingCurrency: drilldownReportingCurrency,
            includeAmountsInSearch: areBalancesRevealed
        )
    }

    private func clearFiltersAndSearch() {
        selectedFilter = .all
        selectedPeriod = .all
        selectedQuickFilter = .none
        searchText = ""
        drilldownCategoryID = nil
        drilldownIncludesCategoryDescendants = true
        drilldownAccountID = nil
        drilldownReportingCurrency = nil
        customStartDate = Calendar.current.date(byAdding: .day, value: -30, to: .now) ?? .now
        customEndDate = .now
        visibleLimit = Self.batchSize
        refreshListSnapshot()
    }

    @ViewBuilder
    private var transactionPagination: some View {
        if listSnapshot.pageTransactions.count < listSnapshot.filteredTransactions.count {
            Button("Show more transactions", action: loadMoreTransactions)
                .frame(maxWidth: .infinity, minHeight: 44)
                .onScrollVisibilityChange { visible in
                    if visible { loadMoreTransactions() }
                }
        }
    }

    private func loadMoreTransactions() {
        guard visibleLimit < listSnapshot.filteredTransactions.count else { return }
        visibleLimit += Self.batchSize
        listSnapshot = listSnapshot.showingPage(0, pageSize: visibleLimit)
    }

    private var transactionsSummary: some View {
        let totals: [(String, [LedgerCurrency: Int64], Color)]
        switch selectedFilter {
        case .income:
            totals = [("received", listSnapshot.incomeTotals, PocketLedgerTheme.income)]
        case .transfer:
            totals = []
        case .all:
            totals = [
                ("spent", listSnapshot.expenseTotals, PocketLedgerTheme.warning),
                ("received", listSnapshot.incomeTotals, PocketLedgerTheme.income)
            ]
        case .expense, .uncategorized:
            totals = [("spent", listSnapshot.expenseTotals, PocketLedgerTheme.warning)]
        }

        let currencies = drilldownReportingCurrency.map { [$0] } ?? LedgerCurrency.allCases
        let used = currencies.filter { currency in
            totals.contains { $0.1[currency, default: 0] != 0 }
        }
        let canCollapse = areBalancesRevealed && !used.isEmpty && used.count < currencies.count
        let count = listSnapshot.filteredTransactions.count
        return VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("\(count) \(count == 1 ? "transaction" : "transactions")")
                    .foregroundStyle(PocketLedgerTheme.textSecondary)
                Spacer()
                if canCollapse {
                    Button(showsAllTotals ? "Show used" : "All currencies") {
                        showsAllTotals.toggle()
                    }
                    .buttonStyle(.borderless)
                }
            }
            .font(.caption)
            if selectedFilter == .transfer {
                Text("Transfers are excluded from income and spending.")
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.textSecondary)
            } else {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: dynamicTypeSize.isAccessibilitySize ? 260 : 138), spacing: 10)], spacing: 6) {
                    ForEach(canCollapse && !showsAllTotals ? used : currencies) { currency in
                        ForEach(totals.indices, id: \.self) { totalIndex in
                            let total = totals[totalIndex]
                            transactionSummaryMetric(
                                title: "\(currency.rawValue) \(total.0)",
                                value: Money(currency: currency, minorUnits: total.1[currency] ?? 0).formatted,
                                tint: total.2
                            )
                        }
                    }
                }
            }
        }
    }

    private func transactionSummaryMetric(title: String, value: String, tint: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundStyle(PocketLedgerTheme.textTertiary)
            ProtectedAmountText(value: value, isRevealed: areBalancesRevealed)
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .foregroundStyle(tint)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func dayHeader(_ day: TransactionDay) -> some View {
        let totals = dayTotals(for: day)

        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading))
            : AnyLayout(HStackLayout(spacing: 11))
        return layout {
            VStack(alignment: .leading, spacing: 2) {
                Text(day.date.formatted(.dateTime.weekday(.abbreviated).month().day().year()))
                    .font(.subheadline.weight(.semibold))
                Text("\(day.transactions.count) \(day.transactions.count == 1 ? "transaction" : "transactions")")
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.textTertiary)
            }

            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: 8) }

            VStack(alignment: dynamicTypeSize.isAccessibilitySize ? .leading : .trailing, spacing: 2) {
                ForEach(totals, id: \.currency) { total in
                    ProtectedAmountText(
                        value: total.minorUnits > 0 ? "+ \(total.formatted)" : total.formatted,
                        isRevealed: areBalancesRevealed
                    )
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .foregroundStyle(PocketLedgerTheme.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                }
            }
            .accessibilityElement(children: .combine)
            .accessibilityLabel("Daily total")
        }
        .padding(.top, 4)
        .padding(.bottom, 8)
    }

    private func dayTotals(for day: TransactionDay) -> [Money] {
        var totals: [LedgerCurrency: Int64] = [:]

        for transaction in day.transactions {
            for movement in transaction.inflows {
                let currency = drilldownReportingCurrency ?? movement.money.currency
                let converted = financeConvertedMinorUnits(
                    movement.money,
                    to: currency,
                    using: transaction.exchangeRate
                )
                let totalCurrency = converted == nil ? movement.money.currency : currency
                totals[totalCurrency, default: 0] += converted ?? movement.money.minorUnits
            }

            for movement in transaction.outflows {
                let currency = drilldownReportingCurrency ?? movement.money.currency
                let converted = financeConvertedMinorUnits(
                    movement.money,
                    to: currency,
                    using: transaction.exchangeRate
                )
                let totalCurrency = converted == nil ? movement.money.currency : currency
                totals[totalCurrency, default: 0] -= converted ?? movement.money.minorUnits
            }
        }

        return LedgerCurrency.allCases.compactMap { currency in
            guard let total = totals[currency] else { return nil }
            return Money(currency: currency, minorUnits: total)
        }
    }
}

struct TransactionUndoBanner: View {
    let transactions: [LedgerTransaction]
    let onUndo: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "trash")
                .foregroundStyle(PocketLedgerTheme.warning)
            Text(transactions.count == 1
                 ? "Deleted \(transactions[0].note.isEmpty ? "transaction" : transactions[0].note)"
                 : "Deleted \(transactions.count) transactions")
                .font(.subheadline.weight(.semibold))
                .lineLimit(1)
            Spacer(minLength: 8)
            Button("Undo", action: onUndo)
                .font(.subheadline.weight(.bold))
            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.caption.weight(.bold))
                    .frame(width: 32, height: 32)
            }
            .buttonStyle(.glass)
            .accessibilityLabel("Dismiss undo message")
        }
        .padding(.leading, 14)
        .padding(.trailing, 6)
        .padding(.vertical, 7)
        .pocketGlassCapsule(tint: PocketLedgerTheme.warning.opacity(0.12))
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Transaction deleted")
    }
}

private struct TransactionActionAlert: ViewModifier {
    @Binding var message: String?

    func body(content: Content) -> some View {
        content.alert(
            "Couldn't update transaction",
            isPresented: Binding(
                get: { message != nil },
                set: { if !$0 { message = nil } }
            )
        ) {
            Button("OK", role: .cancel) { message = nil }
        } message: {
            Text(message ?? "The transaction could not be updated.")
        }
    }
}

extension View {
    func transactionActionAlert(message: Binding<String?>) -> some View {
        modifier(TransactionActionAlert(message: message))
    }
}

@MainActor
struct TransactionRow: View {
    let transaction: LedgerTransaction
    @ObservedObject var store: LedgerStore
    @AppStorage(PocketLedgerTheme.balanceVisibilityKey) private var areBalancesRevealed = false
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var isShowingDeleteConfirmation = false
    @State private var isShowingLoanDetails = false
    @State private var swipeOffset: CGFloat = 0
    @State private var swipeStartOffset: CGFloat = 0
    @State private var isTrackingHorizontalSwipe = false
    let onEdit: () -> Void
    let onDuplicate: () -> Void
    let onDelete: () -> Void
    let onSaveTemplate: () -> Void
    let onOpen: (() -> Void)?
    let subtitleOverride: String?
    let amountOverride: String?
    let amountColorOverride: Color?
    let usesScrollSwipeActions: Bool
    let allowsActions: Bool
    let isSelectionMode: Bool
    let isSelected: Bool
    let onToggleSelection: () -> Void
    let reportingCurrency: LedgerCurrency?
    let accountContext: Account?

    init(
        transaction: LedgerTransaction,
        store: LedgerStore,
        onEdit: @escaping () -> Void,
        onDuplicate: @escaping () -> Void,
        onDelete: @escaping () -> Void,
        onSaveTemplate: @escaping () -> Void,
        allowsActions: Bool,
        isSelectionMode: Bool = false,
        isSelected: Bool = false,
        onToggleSelection: @escaping () -> Void = {},
        onOpen: (() -> Void)? = nil,
        subtitleOverride: String? = nil,
        amountOverride: String? = nil,
        amountColorOverride: Color? = nil,
        usesScrollSwipeActions: Bool = false,
        reportingCurrency: LedgerCurrency? = nil,
        accountContext: Account? = nil
    ) {
        self.transaction = transaction
        self.store = store
        self.onEdit = onEdit
        self.onDuplicate = onDuplicate
        self.onDelete = onDelete
        self.onSaveTemplate = onSaveTemplate
        self.onOpen = onOpen
        self.subtitleOverride = subtitleOverride
        self.amountOverride = amountOverride
        self.amountColorOverride = amountColorOverride
        self.usesScrollSwipeActions = usesScrollSwipeActions
        self.reportingCurrency = reportingCurrency
        self.accountContext = accountContext
        self.allowsActions = allowsActions
        self.isSelectionMode = isSelectionMode
        self.isSelected = isSelected
        self.onToggleSelection = onToggleSelection
    }

    var body: some View {
        renderedRow
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
            .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                if canEditTransaction {
                    PocketSwipeActionButton(
                        title: "Delete",
                        systemImage: "trash",
                        tint: .red,
                        role: .destructive
                    ) {
                        isShowingDeleteConfirmation = true
                    }

                    PocketSwipeActionButton(
                        title: "Edit",
                        systemImage: "pencil",
                        tint: PocketLedgerTheme.warning,
                        action: onEdit
                    )
                }
            }
            .swipeActions(edge: .leading, allowsFullSwipe: false) {
                if canEditTransaction {
                    PocketSwipeActionButton(
                        title: "Duplicate",
                        systemImage: "plus.square.on.square",
                        tint: PocketLedgerTheme.accent,
                        action: onDuplicate
                    )

                    PocketSwipeActionButton(
                        title: "Template",
                        systemImage: "rectangle.stack.badge.plus",
                        tint: PocketLedgerTheme.positive,
                        action: onSaveTemplate
                    )
                }
            }
            .confirmationDialog(
                "Delete transaction?",
                isPresented: $isShowingDeleteConfirmation,
                titleVisibility: .visible
            ) {
                Button("Delete", role: .destructive, action: onDelete)
                Button("Cancel", role: .cancel) {}
            } message: {
                Text(transaction.note)
            }
    }

    @ViewBuilder
    private var renderedRow: some View {
        if usesCustomScrollSwipeFallback {
            rowWithActions
                .simultaneousGesture(customSwipeGesture)
        } else {
            rowButton
        }
    }

    private var rowWithActions: some View {
        ZStack {
            scrollSwipeActions
            rowButton
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .clipped()
        .contentShape(Rectangle())
    }

    private var rowButton: some View {
        Button(action: activateRow) {
            rowContent
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(usesCustomScrollSwipeFallback ? PocketLedgerTheme.surface : .clear)
        .offset(x: usesCustomScrollSwipeFallback ? swipeOffset : 0)
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(
            "\(rowTitle), \(displaySubtitle), \(areBalancesRevealed ? displayAmountText : "Hidden amount")"
        )
        .accessibilityHint(isSelectionMode && canSelectTransaction
            ? "Toggles transaction selection"
            : transaction.hasLoanActivity
                ? "Opens loan details"
                : "Opens transaction details")
        .accessibilityAddTraits(isSelectionMode && isSelected ? [.isSelected] : [])
        .contextMenu {
            if canEditTransaction {
                Button("Edit", systemImage: "pencil", action: onEdit)
                Button("Duplicate", systemImage: "plus.square.on.square", action: onDuplicate)
                Button("Save as template", systemImage: "rectangle.stack.badge.plus", action: onSaveTemplate)
                Button("Delete", systemImage: "trash", role: .destructive) {
                    isShowingDeleteConfirmation = true
                }
            }
        }
        .sheet(isPresented: $isShowingLoanDetails) {
            if let loanID = linkedLoanID {
                NavigationStack {
                    LoanDetailView(store: store, loanID: loanID, showsCloseButton: true)
                }
            }
        }
    }

    private var usesCustomScrollSwipeFallback: Bool {
        guard usesScrollSwipeActions && canEditTransaction else { return false }
        if #available(iOS 27, *) { return false }
        return true
    }

    private var scrollSwipeActions: some View {
        HStack(spacing: 0) {
            if isLeadingSwipeActive {
                scrollSwipeAction("Duplicate", systemImage: "plus.square.on.square", tint: PocketLedgerTheme.accent, action: onDuplicate)
                scrollSwipeAction("Template", systemImage: "rectangle.stack.badge.plus", tint: PocketLedgerTheme.positive, action: onSaveTemplate)
            }

            Spacer(minLength: 0)

            if isTrailingSwipeActive {
                scrollSwipeAction("Delete", systemImage: "trash", tint: .red) {
                    isShowingDeleteConfirmation = true
                }
                scrollSwipeAction(
                    "Edit",
                    systemImage: "pencil",
                    tint: PocketLedgerTheme.warning,
                    action: onEdit
                )
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityHidden(swipeOffset == 0)
    }

    private var isLeadingSwipeActive: Bool {
        layoutDirection == .leftToRight ? swipeOffset > 0 : swipeOffset < 0
    }

    private var isTrailingSwipeActive: Bool {
        layoutDirection == .leftToRight ? swipeOffset < 0 : swipeOffset > 0
    }

    private func scrollSwipeAction(
        _ title: String,
        systemImage: String,
        tint: Color,
        iconColor: Color = .white,
        action: @escaping () -> Void
    ) -> some View {
        PocketCircularSwipeAction(
            title: title,
            systemImage: systemImage,
            tint: tint,
            iconColor: iconColor,
            titleColor: .white
        ) {
            closeSwipeActions()
            action()
        }
        .frame(maxHeight: .infinity)
        .background(tint)
    }

    private var customSwipeGesture: some Gesture {
        DragGesture(minimumDistance: 12)
            .onChanged { value in
                guard abs(value.translation.width) > abs(value.translation.height) else { return }
                if !isTrackingHorizontalSwipe {
                    isTrackingHorizontalSwipe = true
                    swipeStartOffset = swipeOffset
                }
                swipeOffset = min(144, max(-144, swipeStartOffset + value.translation.width))
            }
            .onEnded { value in
                guard isTrackingHorizontalSwipe else { return }
                isTrackingHorizontalSwipe = false
                let finalOffset = min(144, max(-144, swipeStartOffset + value.translation.width))
                withAnimation(.snappy) {
                    swipeOffset = abs(finalOffset) >= 72 ? (finalOffset < 0 ? -144 : 144) : 0
                }
                swipeStartOffset = swipeOffset
            }
    }

    private func activateRow() {
        if usesCustomScrollSwipeFallback && swipeOffset != 0 {
            closeSwipeActions()
            return
        }
        if isSelectionMode && canSelectTransaction {
            onToggleSelection()
        } else if !isSelectionMode, transaction.hasLoanActivity {
            isShowingLoanDetails = true
        } else if !isSelectionMode {
            (onOpen ?? onEdit)()
        }
    }

    private var linkedLoanID: UUID? {
        transaction.loanID ?? transaction.expenseLoanAllocations.first?.loanID
    }

    private func closeSwipeActions() {
        withAnimation(.snappy) {
            swipeOffset = 0
        }
        swipeStartOffset = 0
        isTrackingHorizontalSwipe = false
    }

    private var rowContent: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6))
            : AnyLayout(HStackLayout(spacing: 12))
        return layout {
            if isSelectionMode && canSelectTransaction {
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.title3)
                    .foregroundStyle(isSelected ? PocketLedgerTheme.accent : PocketLedgerTheme.textTertiary)
                    .accessibilityHidden(true)
            }

            Image(systemName: iconName)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(accentColor)
                .frame(width: 38, height: 38)
                .background(accentColor.opacity(0.12), in: Circle())

            VStack(alignment: .leading, spacing: 3) {
                Text(rowTitle)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 2)
                Text(displaySubtitle)
                    .font(.caption)
                    .foregroundStyle(PocketLedgerTheme.textSecondary)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 2)

                if let amountDue = transaction.amountDue {
                    ProtectedAmountText(
                        value: "Bill total · \(amountDue.formatted)",
                        isRevealed: areBalancesRevealed
                    )
                        .font(.caption2)
                        .foregroundStyle(PocketLedgerTheme.textTertiary)
                        .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 2)
                }

                if areBalancesRevealed, let exchangeRate = transaction.exchangeRate {
                    Text(exchangeRate.displaySummary)
                        .font(.caption2)
                        .foregroundStyle(PocketLedgerTheme.textTertiary)
                        .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 2)
                        .accessibilityLabel(exchangeRate.summary)
                }

                if let shortfall = transaction.changeAdjustment?.shortfall {
                    ProtectedAmountText(
                        value: shortfall.minorUnits > 0
                            ? "Change short · \(shortfall.formatted)"
                            : "Change adjusted · \(shortfall.formatted)",
                        isRevealed: areBalancesRevealed
                    )
                        .font(.caption2)
                        .foregroundStyle(PocketLedgerTheme.warning)
                        .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 2)
                }
            }

            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: 8) }

            ProtectedAmountText(value: displayAmountText, isRevealed: areBalancesRevealed)
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .foregroundStyle(displayAmountColor)
                .multilineTextAlignment(dynamicTypeSize.isAccessibilitySize ? .leading : .trailing)
                .fixedSize(horizontal: false, vertical: true)
                .layoutPriority(1)
        }
        .padding(.vertical, 11)
        .frame(minHeight: 72)
        .contentShape(Rectangle())
    }

    private var rowTitle: String {
        guard transaction.loanActivity == .payment,
              let id = transaction.loanID,
              let loan = store.ledgerIndex.loan(with: id) else { return transaction.note }
        return loan.counterparty
    }

    private var rowSubtitle: String {
        let detail: String
        if transaction.loanActivity == .payment {
            detail = transaction.outflows.isEmpty ? "Loan settlement received" : "Loan settlement paid"
        } else if transaction.loanFundingMethod == .expenseSplit {
            detail = "Expense with loan"
        } else if transaction.loanID != nil {
            detail = transaction.loanFundingMethod == .expensePaidForBorrower
                ? "Expense paid for you"
                : "Loan activity"
        } else {
            detail = transaction.kind == .expense
                ? store.categoryPath(for: transaction.categoryID)
                : transaction.kind.displayName
        }
        if accountContext != nil {
            return [detail, transaction.date.formatted(.dateTime.month(.abbreviated).day().year())]
                .filter { !$0.isEmpty }
                .joined(separator: " · ")
        }
        return "\(detail) · \(transaction.date.formatted(date: .omitted, time: .shortened))"
    }

    private var displaySubtitle: String {
        subtitleOverride ?? rowSubtitle
    }

    private var iconName: String {
        if transaction.loanID != nil && transaction.loanFundingMethod != .expenseSplit {
            return transaction.loanFundingMethod == .expensePaidForBorrower ? "receipt" : "banknote"
        }
        if transaction.categoryID != nil {
            return store.ledgerIndex.categorySystemImage(for: transaction.categoryID)
        }

        switch transaction.kind {
        case .expense:
            return "arrow.up.right"
        case .income:
            return "arrow.down.left"
        case .transfer:
            return "arrow.left.arrow.right"
        }
    }

    private var accentColor: Color {
        if transaction.loanFundingMethod == .expensePaidForBorrower {
            return PocketLedgerTheme.textSecondary
        }
        switch transaction.kind {
        case .expense:
            return PocketLedgerTheme.warning
        case .income:
            return PocketLedgerTheme.income
        case .transfer:
            return PocketLedgerTheme.positive
        }
    }

    private var amountText: String {
        if let accountContext {
            let outgoing = accountMovementTotal(transaction.outflows, for: accountContext)
            let incoming = accountMovementTotal(transaction.inflows, for: accountContext)
            return [
                outgoing > 0
                    ? "− " + Money(currency: accountContext.currency, minorUnits: outgoing).formatted
                    : nil,
                incoming > 0
                    ? "+ " + Money(currency: accountContext.currency, minorUnits: incoming).formatted
                    : nil
            ]
            .compactMap { $0 }
            .joined(separator: "\n")
        }
        if transaction.loanActivity == .payment, let amount = transaction.loanPrincipalAmount {
            let sign = transaction.outflows.isEmpty ? "+" : "−"
            let settled = "\(sign) \(amount.formatted)"
            if let movement = transaction.outflows.first ?? transaction.inflows.first,
               movement.money.currency != amount.currency {
                return "\(settled)\n\(movement.money.formatted)"
            }
            return settled
        }
        return store.transactionSummary(transaction, reportingCurrency: reportingCurrency)
    }

    private var displayAmountColor: Color {
        if let amountColorOverride { return amountColorOverride }
        guard let accountContext else { return accentColor }

        let outgoing = accountMovementTotal(transaction.outflows, for: accountContext)
        let incoming = accountMovementTotal(transaction.inflows, for: accountContext)
        if outgoing > 0 && incoming == 0 { return PocketLedgerTheme.warning }
        if incoming > 0 && outgoing == 0 { return PocketLedgerTheme.income }
        return PocketLedgerTheme.positive
    }

    private func accountMovementTotal(
        _ movements: [MoneyMovement],
        for account: Account
    ) -> Int64 {
        movements.reduce(Int64.zero) { total, movement in
            guard movement.accountID == account.id,
                  let converted = financeConvertedMinorUnits(
                      movement.money,
                      to: account.currency,
                      using: transaction.exchangeRate
                  ) else {
                return total
            }
            return total + converted
        }
    }

    private var displayAmountText: String {
        amountOverride ?? amountText
    }

    private var canEditTransaction: Bool {
        allowsActions && !transaction.hasLoanActivity
    }

    private var canSelectTransaction: Bool {
        !transaction.hasLoanActivity
    }
}
