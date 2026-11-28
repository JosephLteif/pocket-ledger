import Foundation
import SwiftUI

private enum ExchangeRateSheet: Identifiable {
    case new
    case edit(ExchangeRate)

    var id: String {
        switch self {
        case .new:
            return "new"
        case .edit(let rate):
            return "edit-\(rate.id)"
        }
    }

    var rate: ExchangeRate? {
        switch self {
        case .new:
            return nil
        case .edit(let rate):
            return rate
        }
    }
}

@MainActor
struct ExchangeRatesView: View {
    @ObservedObject var store: LedgerStore
    @State private var sheet: ExchangeRateSheet?

    var body: some View {
        Form {
            Section {
                if store.data.exchangeRates.isEmpty {
                    ContentUnavailableView(
                        "No custom rates",
                        systemImage: "arrow.left.arrow.right",
                        description: Text("Add a rate to reuse it as the starting value for mixed-currency transactions.")
                    )
                } else {
                    ForEach(store.data.exchangeRates) { rate in
                        Button {
                            sheet = .edit(rate)
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: "arrow.left.arrow.right")
                                    .foregroundStyle(PocketLedgerTheme.accent)

                                VStack(alignment: .leading, spacing: 3) {
                                    Text(rate.displaySummary)
                                        .font(.subheadline.weight(.semibold))
                                        .accessibilityLabel(rate.summary)
                                    Text("Custom saved rate")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }

                                Spacer()

                                Image(systemName: "chevron.right")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.tertiary)
                            }
                            .foregroundStyle(PocketLedgerTheme.textPrimary)
                            .frame(minHeight: 68)
                        }
                        .buttonStyle(.plain)
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            PocketCircularSwipeAction(
                                title: "Delete",
                                systemImage: "trash",
                                tint: .red,
                                role: .destructive
                            ) {
                                store.deleteExchangeRate(rate)
                            }
                        }
                    }
                }
            } header: {
                Text("Saved rates")
            } footer: {
                Text("A rate means how many quote-currency units equal one base-currency unit. Saving a reverse pair replaces the existing pair.")
            }

            Section {
                Button {
                    sheet = .new
                } label: {
                    Label("Add exchange rate", systemImage: "plus.circle.fill")
                }
            }
        }
        .pocketListSurface()
        .navigationTitle("Exchange rates")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $sheet) { sheet in
            ExchangeRateEditor(store: store, existingRate: sheet.rate)
        }
    }
}

@MainActor
private struct ExchangeRateEditor: View {
    @ObservedObject var store: LedgerStore
    let existingRate: ExchangeRate?

    @Environment(\.dismiss) private var dismiss
    @State private var baseCurrency: LedgerCurrency
    @State private var quoteCurrency: LedgerCurrency
    @State private var rateText: String
    @State private var errorMessage: String?
    @State private var rateToReplace: ExchangeRate?

    init(store: LedgerStore, existingRate: ExchangeRate?) {
        _store = ObservedObject(wrappedValue: store)
        self.existingRate = existingRate
        _baseCurrency = State(initialValue: existingRate?.baseCurrency ?? .usd)
        _quoteCurrency = State(initialValue: existingRate?.quoteCurrency ?? .lbp)
        _rateText = State(
            initialValue: existingRate.map { ExchangeRate.formattedInput($0.quoteUnitsPerBaseUnit) } ?? ""
        )
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Rate") {
                    if existingRate != nil {
                        LabeledContent("Base currency", value: baseCurrency.rawValue)
                        LabeledContent("Quote currency", value: quoteCurrency.rawValue)
                    } else {
                        Picker("Base currency", selection: clearingRateWhenChanging($baseCurrency)) {
                            ForEach(LedgerCurrency.allCases) { currency in
                                Text("\(currency.rawValue) · \(currency.displayName)").tag(currency)
                            }
                        }

                        Picker("Quote currency", selection: clearingRateWhenChanging($quoteCurrency)) {
                            ForEach(LedgerCurrency.allCases) { currency in
                                Text("\(currency.rawValue) · \(currency.displayName)").tag(currency)
                            }
                        }

                        Button(action: swapCurrencies) {
                            Label("Swap currencies", systemImage: "arrow.up.arrow.down")
                        }
                    }

                    TextField("Quote units per base unit", text: $rateText)
                        .keyboardType(.decimalPad)

                    if let rate = parsedRate, rate > 0, baseCurrency != quoteCurrency {
                        VStack(spacing: 8) {
                            exchangeMapping(
                                from: baseCurrency,
                                to: quoteCurrency,
                                amount: rate
                            )
                            Divider()
                            exchangeMapping(
                                from: quoteCurrency,
                                to: baseCurrency,
                                amount: reciprocal(of: rate)
                            )
                        }
                        .padding(12)
                        .pocketGroupedSurface(cornerRadius: 14)
                    }
                }

                Section {
                    Text("This saved rate is used as a starting value when a transaction includes these currencies. You can still override the rate on an individual transaction.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .pocketListSurface()
            .navigationTitle(existingRate == nil ? "Add exchange rate" : "Edit exchange rate")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save", action: save)
                        .disabled(!canSave)
                }
            }
            .alert("Exchange rate not saved", isPresented: errorPresented) {
                Button("OK") { errorMessage = nil }
            } message: {
                Text(errorMessage ?? "")
            }
            .confirmationDialog(
                "Replace saved exchange rate?",
                isPresented: Binding(
                    get: { rateToReplace != nil },
                    set: { if !$0 { rateToReplace = nil } }
                ),
                titleVisibility: .visible,
                presenting: rateToReplace
            ) { rate in
                Button("Replace saved rate", role: .destructive) { save(rate) }
                Button("Cancel", role: .cancel) {}
            } message: { rate in
                Text("A rate for \(rate.baseCurrency.rawValue) and \(rate.quoteCurrency.rawValue) is already saved. This changes the default for new transactions using this pair.")
            }
        }
    }

    private var parsedRate: Decimal? {
        ExchangeRate.parseInput(rateText)
    }

    private var canSave: Bool {
        baseCurrency != quoteCurrency && (parsedRate ?? 0) > 0
    }

    private func exchangeMapping(
        from: LedgerCurrency,
        to: LedgerCurrency,
        amount: Decimal
    ) -> some View {
        HStack(spacing: 6) {
            Text("1 \(from.rawValue)")
                .foregroundStyle(PocketLedgerTheme.textSecondary)
            Spacer(minLength: 6)
            Text("= \(ExchangeRate.formattedValue(amount)) \(to.rawValue)")
                .fontWeight(.semibold)
                .monospacedDigit()
                .multilineTextAlignment(.trailing)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
        }
        .font(.footnote)
    }

    private func reciprocal(of value: Decimal) -> Decimal {
        NSDecimalNumber(decimal: 1)
            .dividing(by: NSDecimalNumber(decimal: value))
            .decimalValue
    }

    private func swapCurrencies() {
        let previousBase = baseCurrency
        baseCurrency = quoteCurrency
        quoteCurrency = previousBase
        if let rate = parsedRate, rate > 0 {
            rateText = ExchangeRate.formattedInput(reciprocal(of: rate))
        }
    }

    private func clearingRateWhenChanging(_ currency: Binding<LedgerCurrency>) -> Binding<LedgerCurrency> {
        Binding(
            get: { currency.wrappedValue },
            set: { selection in
                guard selection != currency.wrappedValue else { return }
                currency.wrappedValue = selection
                rateText = ""
            }
        )
    }

    private var errorPresented: Binding<Bool> {
        Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )
    }

    private func save() {
        guard let parsedRate, baseCurrency != quoteCurrency, parsedRate > 0 else {
            errorMessage = "Choose different currencies and enter a positive rate."
            return
        }

        let rate = ExchangeRate(
            baseCurrency: baseCurrency,
            quoteCurrency: quoteCurrency,
            quoteUnitsPerBaseUnit: parsedRate
        )
        if existingRate == nil, store.exchangeRate(base: baseCurrency, quote: quoteCurrency) != nil {
            rateToReplace = rate
        } else {
            save(rate)
        }
    }

    private func save(_ rate: ExchangeRate) {
        guard store.upsertExchangeRate(rate) else {
            errorMessage = store.lastActionStatus ?? "The exchange rate could not be saved."
            return
        }
        dismiss()
    }
}
