import Foundation
import LedgerShared

enum PreciousMetal: String, Codable, CaseIterable, Identifiable, Sendable {
    case gold, silver
    var id: String { rawValue }
    var displayName: String { rawValue.capitalized }
    var apiSymbol: String { LedgerMetalQuotes.shared.symbolForMetal(metal: rawValue) ?? rawValue.uppercased() }
}

enum PhysicalAssetSubtype: String, Codable, CaseIterable, Identifiable, Sendable {
    case gold, silver, other, mixed

    var id: String { rawValue }
    var displayName: String { self == .mixed ? "Mixed metals" : rawValue.capitalized }
    var metal: PreciousMetal? {
        switch self {
        case .gold: return .gold
        case .silver: return .silver
        case .other, .mixed: return nil
        }
    }

    static let selectable: [PhysicalAssetSubtype] = [.gold, .silver, .other]
}

enum MetalWeightUnit: String, Codable, CaseIterable, Identifiable, Sendable {
    case grams, troyOunces
    var id: String { rawValue }
    var displayName: String { self == .grams ? "Grams" : "Troy ounces" }
    var gramsPerUnit: Decimal {
        Decimal(string: "\(LedgerAssets.shared.unitGramsPerUnit(unit: rawValue))") ?? 1
    }
}

enum MetalPricingMode: String, Codable, CaseIterable, Identifiable {
    case automatic, manual
    var id: String { rawValue }
}

struct MetalPriceSetting: Codable, Equatable {
    var metal: PreciousMetal
    var mode: MetalPricingMode = .manual
    var manualPricePerGram: Decimal?
    var asOf: Date?
    var automaticPricingConsent: Bool? = nil

    var isAutomaticEnabled: Bool {
        mode == .automatic && automaticPricingConsent == true
    }
}

struct MetalQuote: Codable, Equatable, Sendable {
    var metal: PreciousMetal
    var usdPricePerTroyOunce: Decimal
    var marketDate: Date
    var fetchedAt: Date
    var nextRefreshAt: Date
}

struct MetalSale: Identifiable, Codable, Equatable {
    var id = UUID()
    var date: Date
    var enteredAt: Date = .now
    var weightGrams: Decimal
    var proceeds: Money
    var cost: Money
    var transactionIDs: [UUID] = []
    var gain: Money { Money(currency: cost.currency, minorUnits: proceeds.minorUnits - cost.minorUnits) }
}

struct MetalPurchase: Identifiable, Codable, Equatable {
    var id = UUID()
    var metal: PreciousMetal
    var description: String
    var date: Date
    var enteredAt: Date = .now
    var quantity: Decimal
    var weightPerItem: Decimal
    var unit: MetalWeightUnit
    var purity: Decimal
    var totalCost: Money
    var sales: [MetalSale] = []
    var transactionIDs: [UUID] = []
    var previousOpeningBalance: Money?
    var weightGrams: Decimal { quantity * weightPerItem * unit.gramsPerUnit }
    var remainingWeightGrams: Decimal { weightGrams - sales.reduce(0) { $0 + $1.weightGrams } }
    var remainingQuantity: Decimal { remainingWeightGrams / (weightPerItem * unit.gramsPerUnit) }
    var pureWeightGrams: Decimal { remainingWeightGrams * purity }
    var remainingCost: Money {
        let lot = LedgerShared.LedgerMetalLot(
            id: id.uuidString,
            accountId: "",
            metal: metal.rawValue,
            quantity: NSDecimalNumber(decimal: quantity).stringValue,
            weightPerItem: NSDecimalNumber(decimal: weightPerItem).stringValue,
            unit: unit.rawValue,
            purity: NSDecimalNumber(decimal: purity).stringValue,
            totalCostMinor: totalCost.minorUnits,
            currency: totalCost.currency.rawValue
        )
        let sharedSales = sales.map { sale in
            LedgerShared.LedgerMetalSale(
                purchaseId: id.uuidString,
                weightGrams: NSDecimalNumber(decimal: sale.weightGrams).stringValue,
                proceedsMinor: sale.proceeds.minorUnits,
                costMinor: sale.cost.minorUnits
            )
        }
        let snapshot = LedgerShared.LedgerAssetSnapshot(
            metalPurchases: [lot],
            metalSales: sharedSales,
            metalPrices: [],
            metalQuotes: [],
            exchangeRates: [],
            investmentEntries: []
        )
        return Money(
            currency: totalCost.currency,
            minorUnits: LedgerAssets.shared.remainingCostMinor(purchase: lot, snapshot: snapshot)
        )
    }
}

enum InvestmentEntryKind: String, Codable { case valuation, realization, sale }

struct InvestmentEntry: Identifiable, Codable, Equatable {
    var id = UUID()
    var date: Date
    var enteredAt: Date = .now
    var kind: InvestmentEntryKind
    var amount: Money
    var previousUnrealizedMinorUnits: Int64
    var transactionIDs: [UUID] = []
    var unrealizedReductionMinorUnits: Int64? = nil
    var saleCostBasis: Money? = nil
    var saleProceeds: Money? = nil
    var saleDestinationAccountID: UUID? = nil
}

struct PhysicalAssetGainSnapshot: Codable, Equatable {
    var date: Date
    var gainLoss: Money?
    var gainLossByMetal: [PreciousMetal: Money]? = nil
}

struct AccountTracking: Codable, Equatable {
    var metalPurchases: [MetalPurchase] = []
    var metalPricing: [MetalPriceSetting] = []
    var investmentEntries: [InvestmentEntry] = []
    var physicalAssetSubtype: PhysicalAssetSubtype? = nil
    var physicalAssetGainHistory: [PhysicalAssetGainSnapshot]? = nil
    var unrealizedMinorUnits: Int64 {
        let entries = investmentEntries.map { entry in
            LedgerShared.LedgerInvestmentEntry(
                accountId: "",
                kind: entry.kind.rawValue,
                amountMinor: entry.amount.minorUnits,
                previousUnrealizedMinor: entry.previousUnrealizedMinorUnits,
                unrealizedReductionMinor: entry.unrealizedReductionMinorUnits.map { KotlinLong(longLong: $0) }
            )
        }
        return LedgerAssets.shared.currentUnrealizedMinor(accountId: "", entries: entries)
    }
    var lastValuation: InvestmentEntry? { investmentEntries.last { $0.kind == .valuation } }
    var transactionIDs: Set<UUID> {
        Set(metalPurchases.flatMap { $0.transactionIDs + $0.sales.flatMap(\.transactionIDs) }
            + investmentEntries.flatMap(\.transactionIDs))
    }
    var hasHistory: Bool { !metalPurchases.isEmpty || !investmentEntries.isEmpty }

    mutating func merge(_ imported: AccountTracking) {
        if physicalAssetSubtype == nil { physicalAssetSubtype = imported.physicalAssetSubtype }
        for purchase in imported.metalPurchases {
            if let index = metalPurchases.firstIndex(where: { $0.id == purchase.id }) {
                let saleIDs = Set(metalPurchases[index].sales.map(\.id))
                metalPurchases[index].sales.append(contentsOf: purchase.sales.filter { !saleIDs.contains($0.id) })
                metalPurchases[index].sales.sort { $0.enteredAt < $1.enteredAt }
            } else {
                metalPurchases.append(purchase)
            }
        }
        let pricedMetals = Set(metalPricing.map(\.metal))
        metalPricing.append(contentsOf: imported.metalPricing.filter { !pricedMetals.contains($0.metal) })
        let entryIDs = Set(investmentEntries.map(\.id))
        investmentEntries.append(contentsOf: imported.investmentEntries.filter { !entryIDs.contains($0.id) })
        investmentEntries.sort { $0.enteredAt < $1.enteredAt }

        guard physicalAssetGainHistory != nil || imported.physicalAssetGainHistory != nil else { return }

        var gainHistory = physicalAssetGainHistory ?? []
        for snapshot in imported.physicalAssetGainHistory ?? [] {
            guard let index = gainHistory.firstIndex(where: {
                Calendar.current.isDate($0.date, inSameDayAs: snapshot.date)
            }) else {
                gainHistory.append(snapshot)
                continue
            }
            if snapshot.date > gainHistory[index].date { gainHistory[index] = snapshot }
        }
        physicalAssetGainHistory = gainHistory.sorted { $0.date < $1.date }
    }
}
