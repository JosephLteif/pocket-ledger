import Foundation
import LedgerShared

struct BillLineItem: Identifiable, Equatable, Sendable {
    let id: UUID
    var name: String
    var quantity: Int
    var unitPriceText: String
    var lineTotalText: String
    var lineTotalOverrideText: String? = nil
    var isSelected: Bool
    private let initialQuantity: Int
    private let initialUnitPriceText: String

    init(
        id: UUID = UUID(),
        name: String,
        quantity: Int = 1,
        unitPriceText: String = "",
        lineTotalText: String = "",
        isSelected: Bool = true
    ) {
        let normalizedQuantity = max(quantity, 1)
        self.id = id
        self.name = name
        self.quantity = normalizedQuantity
        self.unitPriceText = unitPriceText
        self.lineTotalText = lineTotalText
        self.isSelected = isSelected
        self.initialQuantity = normalizedQuantity
        self.initialUnitPriceText = unitPriceText
    }

    func total(in currency: LedgerCurrency, locale: Locale = .current) -> Money? {
        let overrideMinor = lineTotalOverrideText.flatMap {
            Money.parse($0, currency: currency, locale: locale)?.minorUnits
        }
        let unitMinor = Money.parse(unitPriceText, currency: currency, locale: locale)?.minorUnits
        let lineMinor = Money.parse(lineTotalText, currency: currency, locale: locale)?.minorUnits
        let preferLineTotal = quantity == initialQuantity && unitPriceText == initialUnitPriceText
        return LedgerBillParser.shared.calculateLineTotal(
            quantity: Int32(clamping: quantity),
            unitPriceMinorUnits: unitMinor.map { KotlinLong(longLong: $0) },
            lineTotalMinorUnits: lineMinor.map { KotlinLong(longLong: $0) },
            lineTotalOverrideMinorUnits: overrideMinor.map { KotlinLong(longLong: $0) },
            preferLineTotal: preferLineTotal
        ).map { Money(currency: currency, minorUnits: $0.int64Value) }
    }
}

enum BillScannerParser {
    struct Payment: Sendable {
        let totals: [Money]
        let currencies: [LedgerCurrency]
        let hasPrintedTotal: Bool

        var currency: LedgerCurrency { currencies.first ?? .usd }
    }

    struct ItemSuggestion: Sendable {
        let name: String
        let lineTotal: String
    }


    static func orderedText(_ fragments: [(text: String, bounds: CGRect)]) -> String {
        let sharedFragments = fragments.map {
            BillTextFragment(
                text: $0.text,
                minX: Double($0.bounds.minX),
                midY: Double($0.bounds.midY),
                height: Double($0.bounds.height)
            )
        }
        return LedgerBillParser.shared.orderedText(fragments: sharedFragments)
    }

    static func payment(in text: String) -> Payment {
        let shared = LedgerBillParser.shared.parsePayment(text: text)
        return Payment(
            totals: shared.totals.compactMap { amount in
                LedgerCurrency(rawValue: amount.currency).map { Money(currency: $0, minorUnits: amount.minorUnits.int64Value) }
            },
            currencies: shared.currencies.compactMap(LedgerCurrency.init(rawValue:)),
            hasPrintedTotal: shared.hasPrintedTotal
        )
    }

    static func items(
        in text: String,
        currency: LedgerCurrency,
        suggestions: [ItemSuggestion] = [],
        locale: Locale = .current
    ) -> [BillLineItem] {
        let sharedSuggestions = suggestions.map { BillItemSuggestion(name: $0.name, lineTotal: $0.lineTotal) }
        return LedgerBillParser.shared.parseItems(
            text: text,
            currency: currency.rawValue,
            suggestions: sharedSuggestions
        ).map { item in
            BillLineItem(
                name: item.name,
                quantity: Int(item.quantity),
                unitPriceText: item.unitPriceMinorUnits.map {
                    currency.formattedInput(minorUnits: $0.int64Value, locale: locale)
                } ?? "",
                lineTotalText: currency.formattedInput(minorUnits: item.lineTotalMinorUnits.int64Value, locale: locale)
            )
        }
    }

    static func canRecoverWrappedItems(in text: String) -> Bool {
        return LedgerBillParser.shared.canRecoverWrappedItems(text: text)
    }

}
