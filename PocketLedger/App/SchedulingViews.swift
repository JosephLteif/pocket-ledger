import SwiftUI

private enum ScheduledEditorRoute: Identifiable {
    case new
    case edit(ScheduledTransaction)

    var id: String {
        switch self {
        case .new:
            return "new"
        case .edit(let schedule):
            return "edit-\(schedule.id)"
        }
    }

    var schedule: ScheduledTransaction? {
        guard case .edit(let schedule) = self else { return nil }
        return schedule
    }
}

@MainActor
struct ScheduledTransactionsView: View {
    @ObservedObject var store: LedgerStore
    @ObservedObject var security: AppSecurityService
    @ObservedObject private var proAccess = ProEntitlementStore.shared

    @State private var editorRoute: ScheduledEditorRoute?
    @State private var scheduleToDelete: ScheduledTransaction?
    @State private var scheduleToResume: ScheduledTransaction?
    @State private var resumeCutoff = Date.now
    @State private var isConfirmingResume = false
    @State private var isShowingDeleteConfirmation = false
    @State private var showsNotificationSettings = false
    @State private var reminderStatus: String?
    @State private var recordStatus: String?
    @State private var recordUndoReceipt: ScheduleRecordUndoReceipt?
    @State private var isRequestingReminderPermission = false
    @State private var isShowingProUpgrade = false
    @State private var recurringCostIsYearly = false
    @AppStorage(NotificationService.globalReminderKey)
    private var globalReminderRawValue = ScheduledReminderTiming.oneDayBefore.rawValue
    @AppStorage(PocketLedgerTheme.balanceVisibilityKey) private var areBalancesRevealed = false

    var body: some View {
        let entries = schedules
        return List {
            if !recurringExpenseAnnualTotals.isEmpty {
                recurringExpenseSummary
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }

            Text(proAccess.hasProAccess
                 ? "\(enabledScheduleCount) enabled schedules"
                 : "\(enabledScheduleCount) of \(PocketLedgerTierPolicy.freeEnabledScheduleLimit) enabled schedules")
                .font(.caption)
                .foregroundStyle(PocketLedgerTheme.textTertiary)
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)

            if !proAccess.hasProAccess,
               enabledScheduleCount >= PocketLedgerTierPolicy.freeEnabledScheduleLimit {
                ProUpgradePrompt(
                    title: "Need more schedules?",
                    detail: "Pro removes the limit on enabled scheduled transactions.",
                    feature: .schedules
                )
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }

            if entries.isEmpty {
                emptyState
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            } else {
                let active = entries.filter(\.isEnabled)
                let inactive = entries.filter { !$0.isEnabled }
                if !active.isEmpty {
                    Section("Upcoming") {
                        ForEach(active) { scheduleCard($0) }
                    }
                }
                if !inactive.isEmpty {
                    Section("Paused and completed") {
                        ForEach(inactive) { scheduleCard($0) }
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .scrollIndicators(.hidden)
        .pocketScreen()
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if let recordStatus {
                HStack(spacing: 12) {
                    Text(recordStatus)
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(PocketLedgerTheme.textPrimary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if recordUndoReceipt != nil {
                        Button("Undo", action: undoRecordedSchedule)
                            .font(.footnote.weight(.semibold))
                    }
                    Button {
                        self.recordStatus = nil
                        recordUndoReceipt = nil
                    } label: {
                        Image(systemName: "xmark")
                            .font(.caption.weight(.bold))
                    }
                    .accessibilityLabel("Dismiss schedule status")
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16))
                .padding(.horizontal, 12)
                .padding(.bottom, 8)
            }
        }
        .navigationTitle("Scheduled")
        .navigationBarTitleDisplayMode(.large)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            PocketLedgerToolbar(security: security) {
                ToolbarItemGroup(placement: .primaryAction) {
                    Button("Notifications", systemImage: "bell") {
                        showsNotificationSettings = true
                    }
                    .labelStyle(.iconOnly)
                    Button(action: presentNewSchedule) {
                        Image(systemName: "plus")
                    }
                    .accessibilityLabel("Add scheduled transaction")
                }
            }
        }
        .background {
            Color.clear.sheet(isPresented: $isShowingProUpgrade) {
                ProUpgradeView(access: proAccess)
            }
        }
        .sheet(isPresented: $showsNotificationSettings) {
            NavigationStack {
                reminderSettings
                    .navigationTitle("Schedule notifications")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Done") { showsNotificationSettings = false }
                        }
                    }
            }
            .presentationDetents([.medium, .large])
        }
        .sheet(item: $editorRoute) { route in
            if let schedule = route.schedule {
                TransactionEditor(store: store, initialTiming: .scheduled, scheduledTransaction: schedule)
                    .modifier(FinancialAmountEditorCover(security: security))
            } else {
                TransactionEditor(store: store, initialTiming: .scheduled)
            }
        }
        .confirmationDialog(
            "Resume overdue schedule?",
            isPresented: $isConfirmingResume,
            titleVisibility: .visible,
            presenting: scheduleToResume
        ) { schedule in
            Button("Record missed entries") {
                resume(schedule, skipsMissedOccurrences: false)
            }
            Button(schedule.frequency == .once ? "Skip this entry" : "Skip missed and resume") {
                resume(schedule, skipsMissedOccurrences: true)
            }
            Button("Cancel", role: .cancel) {}
        } message: { schedule in
            let dates = schedule.occurrences(through: resumeCutoff)
            if let first = dates.first, let last = dates.last {
                let firstDate = first.formatted(date: .abbreviated, time: .omitted)
                let lastDate = last.formatted(date: .abbreviated, time: .omitted)
                Text(dates.count == 1
                     ? "One entry was due on \(firstDate)."
                     : "\(dates.count) entries were due from \(firstDate) to \(lastDate).")
            }
        }
        .confirmationDialog(
            "Delete scheduled transaction?",
            isPresented: $isShowingDeleteConfirmation,
            titleVisibility: .visible,
            presenting: scheduleToDelete
        ) { schedule in
            Button("Delete", role: .destructive) {
                _ = store.deleteScheduledTransaction(id: schedule.id)
            }
            Button("Cancel", role: .cancel) {}
        } message: { _ in
            Text("This scheduled transaction will be removed.")
        }
        .onChange(of: isShowingDeleteConfirmation) { _, isPresented in
            if !isPresented {
                scheduleToDelete = nil
            }
        }
        .onChange(of: globalReminderRawValue) { _, _ in
            Task {
                await NotificationService.refreshScheduledTransactionNotifications(
                    schedules: schedules
                )
                await NotificationService.refreshLoanNotifications(loans: store.data.loans)
            }
        }
    }

    private var globalReminderTiming: ScheduledReminderTiming {
        ScheduledReminderTiming(rawValue: globalReminderRawValue) ?? .oneDayBefore
    }

    private var enabledScheduleCount: Int {
        store.data.scheduledTransactions.filter(\.isEnabled).count
    }

    private var reminderSettings: some View {
        Form {
            Section {
                Picker("Default reminder", selection: $globalReminderRawValue) {
                    ForEach(ScheduledReminderTiming.allCases) { timing in
                        Text(timing.title).tag(timing.rawValue)
                    }
                }
                Button {
                    Task {
                        isRequestingReminderPermission = true
                        defer { isRequestingReminderPermission = false }
                        reminderStatus = await NotificationService.requestScheduledTransactionNotifications(schedules: schedules)
                    }
                } label: {
                    if isRequestingReminderPermission {
                        ProgressView()
                    } else {
                        Label("Enable notifications", systemImage: "bell.badge")
                    }
                }
                .disabled(isRequestingReminderPermission)
            } footer: {
                Text("Reminders come before an entry is due. You will also get a confirmation when Pocket Ledger records it, even if reminders are off. Entries are recorded while the app is active or the next time you open it.")
            }
            if let reminderStatus {
                Text(reminderStatus).font(.footnote)
            }
        }
    }

    private var schedules: [ScheduledTransaction] {
        store.data.scheduledTransactions.sorted { lhs, rhs in
            if lhs.isEnabled != rhs.isEnabled {
                return lhs.isEnabled && !rhs.isEnabled
            }
            return lhs.nextRunDate < rhs.nextRunDate
        }
    }

    private var recurringExpenses: [ScheduledTransaction] {
        store.data.scheduledTransactions.filter { isRecurringExpense($0) }
    }

    private var recurringExpenseAnnualTotals: [LedgerCurrency: Decimal] {
        var totals: [LedgerCurrency: Decimal] = [:]
        for schedule in recurringExpenses {
            let annualMultiplier = annualMultiplier(for: schedule.frequency)
            for charge in chargeAmounts(for: schedule) {
                totals[charge.currency, default: .zero] += Decimal(charge.minorUnits) * annualMultiplier
            }
        }
        return totals
    }

    private var recurringExpenseSummary: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Recurring expenses").font(.headline)
                Spacer()
                Picker("Estimate period", selection: $recurringCostIsYearly) {
                    Text("Monthly").tag(false)
                    Text("Yearly").tag(true)
                }
                .labelsHidden()
                .pickerStyle(.menu)
            }
            .buttonStyle(.borderless)

            ForEach(LedgerCurrency.allCases.filter { recurringExpenseAnnualTotals[$0] != nil }) { currency in
                LabeledContent(currency.rawValue) {
                    ProtectedAmountText(value: formatted(
                        (recurringExpenseAnnualTotals[currency] ?? .zero) / (recurringCostIsYearly ? 1 : 12),
                        currency: currency
                    ), isRevealed: areBalancesRevealed)
                }
                .font(.subheadline.weight(.semibold).monospacedDigit())
            }
            Text("Estimated from active schedules.")
                .font(.footnote)
                .foregroundStyle(PocketLedgerTheme.textTertiary)
        }
    }

    private var emptyState: some View {
        VStack(spacing: 10) {
            Image(systemName: "calendar.badge.clock")
                .font(.system(size: 30, weight: .semibold))
                .foregroundStyle(PocketLedgerTheme.textTertiary)
            Text("Nothing scheduled yet")
                .font(.headline)
            Text("Create a future or recurring transaction and it will be recorded automatically when the app is active.")
                .font(.subheadline)
                .foregroundStyle(PocketLedgerTheme.textSecondary)
                .multilineTextAlignment(.center)
            Button("Create schedule", action: presentNewSchedule)
                .buttonStyle(.glassProminent)
                .tint(PocketLedgerTheme.accent)
                .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 44)
        .padding(.horizontal, 20)
        .pocketGroupedSurface(cornerRadius: 20)
    }

    private func scheduleCard(_ schedule: ScheduledTransaction) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(schedule.note.isEmpty ? schedule.kind.displayName : schedule.note)
                    .font(.headline)
                Spacer(minLength: 4)
                ProtectedAmountText(
                    value: store.transactionSummary(schedule.transactionTemplate),
                    isRevealed: areBalancesRevealed
                )
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .multilineTextAlignment(.trailing)
            }

            VStack(alignment: .leading, spacing: 4) {
                Text(timingText(for: schedule))
                    .foregroundStyle(schedule.isEnabled ? PocketLedgerTheme.accent : PocketLedgerTheme.textSecondary)
                Text("\(schedule.kind.displayName) · \(scheduleAccountSummary(for: schedule))")
                if schedule.kind == .expense {
                    Text(store.categoryPath(for: schedule.categoryID))
                }
            }
            .font(.subheadline)
            .foregroundStyle(PocketLedgerTheme.textSecondary)

            if isRecurringExpense(schedule), !chargeAmounts(for: schedule).isEmpty {
                DisclosureGroup("Cost details") {
                    recurringExpenseDetails(schedule)
                    Text("Price changes use the same transaction name and currency.")
                        .foregroundStyle(PocketLedgerTheme.textSecondary)
                }
                .font(.footnote)
            }

            HStack(spacing: 16) {
                if schedule.isEnabled {
                    Button("Record now") { recordNow(id: schedule.id) }
                } else if !isCompletedOneTime(schedule) {
                    Button("Resume") { toggleSchedule(schedule) }
                }
                Spacer(minLength: 4)
                Button("Edit") { editorRoute = .edit(schedule) }
                    .accessibilityLabel("Edit scheduled transaction")
                Menu {
                    if schedule.isEnabled {
                        Button("Pause schedule", systemImage: "pause.circle") {
                            toggleSchedule(schedule)
                        }
                    }
                    Menu("Reminder · \(reminderLabel(for: schedule))", systemImage: "bell") {
                        Button {
                            updateReminder(for: schedule, timing: nil)
                        } label: {
                            if schedule.reminderTiming == nil {
                                Label("Default · \(globalReminderTiming.title)", systemImage: "checkmark")
                            } else {
                                Text("Default · \(globalReminderTiming.title)")
                            }
                        }

                        ForEach(ScheduledReminderTiming.allCases) { timing in
                            Button {
                                updateReminder(for: schedule, timing: timing)
                            } label: {
                                if schedule.reminderTiming == timing {
                                    Label(timing.title, systemImage: "checkmark")
                                } else {
                                    Text(timing.title)
                                }
                            }
                        }
                    }

                    if schedule.isEnabled {
                        Button("Skip next", systemImage: "forward.end") {
                            _ = store.skipNextScheduledTransaction(id: schedule.id)
                        }
                    }
                    Button(role: .destructive) {
                        scheduleToDelete = schedule
                        isShowingDeleteConfirmation = true
                    } label: {
                        Label("Delete schedule", systemImage: "trash")
                            .foregroundStyle(.red)
                    }
                    .tint(.red)
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .font(.title3)
                        .frame(minWidth: 44, minHeight: 44)
                }
                .accessibilityLabel("More scheduled transaction actions")
            }
            .buttonStyle(.borderless)
            .font(.subheadline.weight(.semibold))
            .tint(PocketLedgerTheme.accent)
        }
        .padding(.top, 6)
        .listRowBackground(PocketLedgerTheme.surface)
        .swipeActions(edge: .leading, allowsFullSwipe: false) {
            if schedule.isEnabled {
                PocketCircularSwipeAction(
                    title: "Record now",
                    systemImage: "checkmark.circle",
                    tint: PocketLedgerTheme.positive
                ) {
                    recordNow(id: schedule.id)
                }

                PocketCircularSwipeAction(
                    title: "Skip next",
                    systemImage: "forward.end",
                    tint: PocketLedgerTheme.textSecondary
                ) {
                    _ = store.skipNextScheduledTransaction(id: schedule.id)
                }
            } else if !isCompletedOneTime(schedule) {
                PocketCircularSwipeAction(
                    title: "Enable",
                    systemImage: "play.circle",
                    tint: PocketLedgerTheme.positive
                ) {
                    toggleSchedule(schedule)
                }
            }
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            PocketCircularSwipeAction(
                title: "Edit",
                systemImage: "pencil",
                tint: .yellow,
                iconColor: .black
            ) {
                editorRoute = .edit(schedule)
            }

            PocketCircularSwipeAction(
                title: "Delete",
                systemImage: "trash",
                tint: .red,
                role: .destructive
            ) {
                scheduleToDelete = schedule
                isShowingDeleteConfirmation = true
            }
        }
    }

    private func recurringExpenseDetails(_ schedule: ScheduledTransaction) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(chargeAmounts(for: schedule), id: \.currency) { charge in
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Label(
                            recurringCostIsYearly ? "Estimated yearly" : "Estimated monthly",
                            systemImage: "arrow.clockwise"
                        )
                            .font(.caption)
                            .foregroundStyle(PocketLedgerTheme.textSecondary)
                        Spacer(minLength: 8)
                        ProtectedAmountText(value: formatted(
                            Decimal(charge.minorUnits) * annualMultiplier(for: schedule.frequency)
                                / (recurringCostIsYearly ? 1 : 12),
                            currency: charge.currency
                        ), isRevealed: areBalancesRevealed)
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .foregroundStyle(PocketLedgerTheme.textPrimary)
                    }

                    if areBalancesRevealed, let change = priceChange(for: schedule, currency: charge.currency) {
                        Label("Changed from \(change.previous.formatted) to \(change.current.formatted)", systemImage: "arrow.left.arrow.right")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(PocketLedgerTheme.warning)
                    }
                }
            }
        }
    }

    private func isRecurringExpense(_ schedule: ScheduledTransaction) -> Bool {
        schedule.isEnabled && schedule.frequency != .once && schedule.kind == .expense
    }

    private func annualMultiplier(for frequency: ScheduleFrequency) -> Decimal {
        switch frequency {
        case .once: .zero
        case .daily: 365
        case .weekly: 52
        case .monthly: 12
        case .yearly: 1
        }
    }

    private func chargeAmounts(for schedule: ScheduledTransaction) -> [Money] {
        if let amountDue = schedule.amountDue, amountDue.minorUnits > 0 {
            return [amountDue]
        }

        let currencies = Set(schedule.outflows.map { $0.money.currency })
        return currencies.sorted { $0.rawValue < $1.rawValue }.compactMap { currency in
            let outflow = schedule.outflows
                .filter { $0.money.currency == currency }
                .reduce(Int64.zero) { $0 + $1.money.minorUnits }
            let inflow = schedule.inflows
                .filter { $0.money.currency == currency }
                .reduce(Int64.zero) { $0 + $1.money.minorUnits }
            let charge = max(outflow - inflow, 0)
            return charge > 0 ? Money(currency: currency, minorUnits: charge) : nil
        }
    }

    private func priceChange(
        for schedule: ScheduledTransaction,
        currency: LedgerCurrency
    ) -> (previous: Money, current: Money)? {
        let normalizedNote = schedule.note.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let matchingTransactions = store.data.transactions
            .filter {
                $0.kind == .expense
                    && $0.note.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == normalizedNote
                    && $0.date <= .now
            }
            .sorted { $0.date > $1.date }

        let amounts = matchingTransactions.compactMap { transaction -> Money? in
            if let due = transaction.amountDue, due.currency == currency, due.minorUnits > 0 {
                return due
            }
            let outflow = transaction.outflows
                .filter { $0.money.currency == currency }
                .reduce(Int64.zero) { $0 + $1.money.minorUnits }
            let inflow = transaction.inflows
                .filter { $0.money.currency == currency }
                .reduce(Int64.zero) { $0 + $1.money.minorUnits }
            let charge = max(outflow - inflow, 0)
            return charge > 0 ? Money(currency: currency, minorUnits: charge) : nil
        }
        if let scheduledAmount = chargeAmounts(for: schedule).first(where: { $0.currency == currency }),
           let latestAmount = amounts.first,
           scheduledAmount.minorUnits != latestAmount.minorUnits {
            return (latestAmount, scheduledAmount)
        }
        guard amounts.count >= 2, amounts[0].minorUnits != amounts[1].minorUnits else { return nil }
        return (amounts[1], amounts[0])
    }

    private func formatted(_ amount: Decimal, currency: LedgerCurrency) -> String {
        var rounded = Decimal()
        var annualAmount = amount
        NSDecimalRound(&rounded, &annualAmount, 0, .plain)
        return Money(currency: currency, minorUnits: NSDecimalNumber(decimal: rounded).int64Value).formatted
    }

    private func recordNow(id: UUID) {
        guard let receipt = store.recordScheduledTransactionNow(id: id) else {
            recordUndoReceipt = nil
            recordStatus = store.lastActionStatus ?? "The scheduled transaction could not be recorded."
            return
        }
        recordUndoReceipt = receipt
        recordStatus = store.lastActionStatus ?? "Scheduled transaction recorded."
    }

    private func undoRecordedSchedule() {
        guard let receipt = recordUndoReceipt else { return }
        let didUndo = store.undoScheduledTransactionRecord(receipt)
        recordUndoReceipt = nil
        recordStatus = store.lastActionStatus
            ?? (didUndo ? "Scheduled transaction undone." : "Undo is no longer available.")
    }

    private func scheduleAccountSummary(for schedule: ScheduledTransaction) -> String {
        let sourceAccounts = schedule.outflows.compactMap { store.account(with: $0.accountID)?.name }
        let destinationAccounts = schedule.inflows.compactMap { store.account(with: $0.accountID)?.name }
        let source = sourceAccounts.joined(separator: ", ")
        let destination = destinationAccounts.joined(separator: ", ")
        if !source.isEmpty, !destination.isEmpty {
            return "\(source) → \(destination)"
        }
        if !source.isEmpty { return source }
        return destination.isEmpty ? "Account unavailable" : destination
    }

    private func timingText(for schedule: ScheduledTransaction) -> String {
        let date = schedule.nextRunDate.formatted(date: .abbreviated, time: .shortened)
        if let skippedDate = schedule.lastSkippedDate,
           schedule.lastRunDate.map({ skippedDate > $0 }) ?? true {
            if schedule.frequency == .once {
                return "Skipped \(skippedDate.formatted(date: .abbreviated, time: .shortened))"
            }
            return "Skipped \(skippedDate.formatted(date: .abbreviated, time: .shortened)) · Next \(date)"
        }
        if schedule.isEnabled {
            if schedule.frequency == .once {
                return "Runs on \(date)"
            }
            if schedule.frequency == .monthly,
               schedule.monthlyRule == .lastDayOfMonth {
                return "Next \(date) · Last day of each month"
            }
            return "Next \(date) · \(schedule.frequency.displayName)"
        }

        if isCompletedOneTime(schedule), let lastRunDate = schedule.lastRunDate {
            return "Completed \(lastRunDate.formatted(date: .abbreviated, time: .shortened))"
        }
        return "Paused · Next \(date)"
    }

    private func isCompletedOneTime(_ schedule: ScheduledTransaction) -> Bool {
        schedule.frequency == .once && schedule.lastRunDate != nil
    }

    private func reminderLabel(for schedule: ScheduledTransaction) -> String {
        schedule.reminderTiming?.title ?? "Default · \(globalReminderTiming.title)"
    }

    private func updateReminder(
        for schedule: ScheduledTransaction,
        timing: ScheduledReminderTiming?
    ) {
        var updated = schedule
        updated.reminderTiming = timing
        _ = store.updateScheduledTransaction(updated)
    }

    private func presentNewSchedule() {
        editorRoute = .new
    }

    private func resume(_ schedule: ScheduledTransaction, skipsMissedOccurrences: Bool) {
        guard store.data.scheduledTransactions.first(where: { $0.id == schedule.id }) == schedule else {
            recordUndoReceipt = nil
            recordStatus = "This schedule changed. Review it before trying again."
            return
        }
        setScheduleEnabled(
            id: schedule.id, isEnabled: true, skipsMissedOccurrences: skipsMissedOccurrences, now: resumeCutoff
        )
    }

    private func toggleSchedule(_ schedule: ScheduledTransaction) {
        let now = Date.now
        if !schedule.isEnabled, schedule.nextRunDate <= now {
            scheduleToResume = schedule
            resumeCutoff = now
            isConfirmingResume = true
        } else {
            setScheduleEnabled(id: schedule.id, isEnabled: !schedule.isEnabled, now: now)
        }
    }

    private func setScheduleEnabled(
        id: UUID, isEnabled: Bool, skipsMissedOccurrences: Bool = false, now: Date
    ) {
        recordUndoReceipt = nil
        guard !store.setScheduledTransactionEnabled(
            id: id,
            isEnabled: isEnabled,
            skipsMissedOccurrences: skipsMissedOccurrences,
            now: now
        ) else {
            recordStatus = store.lastActionStatus
            return
        }
        if let feature = store.proAccessRequired {
            proAccess.requestUpgrade(for: feature)
            isShowingProUpgrade = true
        } else {
            recordStatus = store.lastActionStatus ?? "The schedule could not be updated."
        }
    }
}
