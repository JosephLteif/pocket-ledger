import Foundation
import LedgerShared

struct AssetTrackingError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}

enum FinanceAssetTracking {
    static func money(_ amount: Decimal, currency: LedgerCurrency) throws -> Money {
        guard !amount.isNaN else { throw AssetTrackingError(message: "Enter a valid amount.") }
        guard let minor = LedgerAssets.shared.roundMajorToMinorUnits(
            major: decimalText(amount),
            currency: currency.rawValue
        )?.int64Value else {
            throw AssetTrackingError(message: "Amount is too large.")
        }
        return Money(currency: currency, minorUnits: minor)
    }

    static func pricePerGram(account: Account, metal: PreciousMetal, data: FinanceData) -> Decimal? {
        guard let price = LedgerAssets.shared.pricePerGram(
            accountId: account.id.uuidString,
            accountCurrency: account.currency.rawValue,
            metal: metal.rawValue,
            snapshot: sharedSnapshot(account: account, data: data)
        ) else { return nil }
        return Decimal(price.doubleValue)
    }

    static func lotValuation(account: Account, purchase: MetalPurchase, data: FinanceData) -> Money? {
        let snapshot = sharedSnapshot(account: account, data: data)
        let lot = sharedMetalPurchases([purchase], accountID: account.id.uuidString)[0]
        guard let minor = LedgerAssets.shared.lotEstimatedValueMinor(
            purchase: lot,
            snapshot: snapshot
        )?.int64Value else { return nil }
        return Money(currency: account.currency, minorUnits: minor)
    }

    static func valuation(account: Account, recordedBalance: Money, data: FinanceData) -> Money {
        return Money(
            currency: account.currency,
            minorUnits: LedgerAssets.shared.accountEstimatedValueMinor(
                account: sharedAccount(account),
                recordedMinor: recordedBalance.minorUnits,
                snapshot: sharedSnapshot(account: account, data: data)
            )
        )
    }

    static func gainLoss(account: Account, recordedBalance: Money, data: FinanceData) -> Money? {
        guard let gain = LedgerAssets.shared.accountGainLossMinor(
            account: sharedAccount(account),
            recordedMinor: recordedBalance.minorUnits,
            snapshot: sharedSnapshot(account: account, data: data)
        ) else { return nil }
        return Money(currency: account.currency, minorUnits: gain.int64Value)
    }

    static func gainLoss(account: Account, metal: PreciousMetal, data: FinanceData) -> Money? {
        guard let gain = LedgerAssets.shared.metalGainLossMinor(
            account: sharedAccount(account),
            metal: metal.rawValue,
            snapshot: sharedSnapshot(account: account, data: data)
        ) else { return nil }
        return Money(currency: account.currency, minorUnits: gain.int64Value)
    }

    private static func sharedAccount(_ account: Account) -> LedgerShared.LedgerAssetAccount {
        LedgerShared.LedgerAssetAccount(
            id: account.id.uuidString,
            type: account.type.rawValue,
            currency: account.currency.rawValue,
            physicalAssetSubtype: account.tracking?.physicalAssetSubtype?.rawValue,
            metalType: nil,
            metalQuantity: nil,
            metalSpotMinor: nil
        )
    }

    private static func sharedSnapshot(account: Account, data: FinanceData) -> LedgerShared.LedgerAssetSnapshot {
        let tracking = account.tracking
        return LedgerShared.LedgerAssetSnapshot(
            metalPurchases: sharedMetalPurchases(tracking?.metalPurchases ?? [], accountID: account.id.uuidString),
            metalSales: sharedMetalSales(tracking?.metalPurchases ?? []),
            metalPrices: sharedMetalPrices(tracking?.metalPricing ?? [], accountID: account.id.uuidString),
            metalQuotes: data.metalQuotes.map(sharedMetalQuote),
            exchangeRates: data.exchangeRates.map(sharedExchangeRate),
            investmentEntries: (tracking?.investmentEntries ?? []).map {
                sharedInvestmentEntry($0, accountID: account.id.uuidString)
            }
        )
    }

    private static func sharedMetalPurchases(
        _ purchases: [MetalPurchase], accountID: String
    ) -> [LedgerShared.LedgerMetalLot] {
        purchases.map { purchase in
            LedgerShared.LedgerMetalLot(
                id: purchase.id.uuidString,
                accountId: accountID,
                metal: purchase.metal.rawValue,
                quantity: decimalText(purchase.quantity),
                weightPerItem: decimalText(purchase.weightPerItem),
                unit: purchase.unit.rawValue,
                purity: decimalText(purchase.purity),
                totalCostMinor: purchase.totalCost.minorUnits,
                currency: purchase.totalCost.currency.rawValue
            )
        }
    }

    private static func sharedMetalSales(_ purchases: [MetalPurchase]) -> [LedgerShared.LedgerMetalSale] {
        purchases.flatMap { purchase in
            purchase.sales.map { sale in
                LedgerShared.LedgerMetalSale(
                    purchaseId: purchase.id.uuidString,
                    weightGrams: decimalText(sale.weightGrams),
                    proceedsMinor: sale.proceeds.minorUnits,
                    costMinor: sale.cost.minorUnits
                )
            }
        }
    }

    private static func sharedMetalPrices(
        _ prices: [MetalPriceSetting], accountID: String
    ) -> [LedgerShared.LedgerMetalPrice] {
        prices.map { price in
            LedgerShared.LedgerMetalPrice(
                accountId: accountID,
                metal: price.metal.rawValue,
                mode: price.mode.rawValue,
                manualPricePerGram: price.manualPricePerGram.map { decimalText($0) },
                automaticEnabled: price.isAutomaticEnabled
            )
        }
    }

    private static func sharedMetalQuote(_ quote: MetalQuote) -> LedgerShared.LedgerMetalQuote {
        LedgerShared.LedgerMetalQuote(
            metal: quote.metal.rawValue,
            usdPricePerTroyOunce: decimalText(quote.usdPricePerTroyOunce)
        )
    }

    private static func sharedExchangeRate(_ rate: ExchangeRate) -> LedgerShared.ExchangeRateSpec {
        LedgerShared.ExchangeRateSpec(
            baseCurrency: rate.baseCurrency.rawValue,
            quoteCurrency: rate.quoteCurrency.rawValue,
            quoteUnitsPerBaseUnit: decimalText(rate.quoteUnitsPerBaseUnit)
        )
    }

    private static func sharedInvestmentEntry(
        _ entry: InvestmentEntry, accountID: String
    ) -> LedgerShared.LedgerInvestmentEntry {
        LedgerShared.LedgerInvestmentEntry(
            accountId: accountID,
            kind: entry.kind.rawValue,
            amountMinor: entry.amount.minorUnits,
            previousUnrealizedMinor: entry.previousUnrealizedMinorUnits,
            unrealizedReductionMinor: entry.unrealizedReductionMinorUnits.map { KotlinLong(longLong: $0) }
        )
    }

    private static func decimalText(_ value: Decimal) -> String {
        NSDecimalNumber(decimal: value).stringValue
    }

    private static func accountIndex(_ id: UUID, type: AccountType, in data: FinanceData) throws -> Int {
        guard let index = data.accounts.firstIndex(where: { $0.id == id && $0.type == type && !$0.isArchived }) else {
            throw AssetTrackingError(message: "Choose an active \(type.displayName.lowercased()) account.")
        }
        return index
    }

    private static func checkDate(_ date: Date) throws {
        guard date.timeIntervalSince1970.isFinite, Calendar.current.startOfDay(for: date) <= Calendar.current.startOfDay(for: .now) else {
            throw AssetTrackingError(message: "Choose a date that is not in the future.")
        }
    }

    private static func cashAccount(_ id: UUID, currency: LedgerCurrency, data: FinanceData) throws -> Account {
        guard let account = data.accounts.first(where: { $0.id == id }), !account.isArchived,
              account.currency == currency, account.type == .cash || account.type == .bankAccount else {
            throw AssetTrackingError(message: "Choose an active cash or bank account in \(currency.rawValue).")
        }
        return account
    }

    private static func transfer(from: UUID, to: UUID, amount: Money, date: Date, note: String) -> LedgerTransaction {
        LedgerTransaction(date: date, note: note, kind: .transfer, categoryID: nil,
            outflows: [MoneyMovement(accountID: from, money: amount)], inflows: [MoneyMovement(accountID: to, money: amount)])
    }

    private static func realization(accountID: UUID, amount: Money, date: Date, data: inout FinanceData) -> LedgerTransaction {
        let categoryID = UUID(uuidString: "D813760A-098C-4534-BEC3-5A723A3B9901")!
        if !data.categories.contains(where: { $0.id == categoryID }) {
            data.categories.append(LedgerCategory(id: categoryID, name: "Investment gains and losses", systemImage: "chart.line.uptrend.xyaxis"))
        }
        if let index = data.categories.firstIndex(where: { $0.id == categoryID }) { data.categories[index].isArchived = false }
        let movement = MoneyMovement(accountID: accountID, money: Money(currency: amount.currency, minorUnits: abs(amount.minorUnits)))
        return LedgerTransaction(date: date, note: amount.minorUnits > 0 ? "Realized investment gain" : "Realized investment loss",
            kind: amount.minorUnits > 0 ? .income : .expense, categoryID: categoryID,
            outflows: amount.minorUnits < 0 ? [movement] : [], inflows: amount.minorUnits > 0 ? [movement] : [])
    }

    static func addPurchase(in data: FinanceData, accountID: UUID, purchase: MetalPurchase, fundingAccountID: UUID?, reconcileOpeningBalance: Bool) throws -> FinanceData {
        let index = try accountIndex(accountID, type: .physicalAsset, in: data)
        let account = data.accounts[index]
        try checkDate(purchase.date)
        guard !purchase.quantity.isNaN, !purchase.weightPerItem.isNaN, !purchase.purity.isNaN,
              purchase.quantity > 0, purchase.weightPerItem > 0, purchase.purity > 0, purchase.purity <= 1,
              !purchase.weightGrams.isNaN, purchase.weightGrams <= Decimal(1_000_000_000),
              purchase.totalCost.currency == account.currency, purchase.totalCost.minorUnits > 0,
              purchase.sales.isEmpty, purchase.transactionIDs.isEmpty,
              !data.accounts.flatMap({ $0.tracking?.metalPurchases ?? [] }).contains(where: { $0.id == purchase.id }) else {
            throw AssetTrackingError(message: "Enter positive quantity, weight, cost, and a purity up to 100%.")
        }
        if let subtype = account.tracking?.physicalAssetSubtype {
            guard subtype == .mixed || subtype.metal == purchase.metal else {
                throw AssetTrackingError(message: "This account tracks \(subtype.displayName.lowercased()) assets.")
            }
        }
        let balance = LedgerIndex(data: data).balance(for: account)
        let isFirstPurchase = account.tracking?.metalPurchases.isEmpty != false
        if isFirstPurchase && balance.minorUnits != 0 && !reconcileOpeningBalance {
            throw AssetTrackingError(message: "Confirm that holdings replace this account's recorded balance with their purchase cost.")
        }
        var updated = data
        var purchase = purchase
        purchase.enteredAt = .now
        purchase.previousOpeningBalance = account.openingBalance
        if isFirstPurchase {
            updated.accounts[index].openingBalance = try money((Decimal(account.openingBalance.minorUnits) - Decimal(balance.minorUnits)) / Decimal(account.currency.minorUnitScale), currency: account.currency)
            if updated.accounts[index].tracking == nil { updated.accounts[index].tracking = AccountTracking() }
        }
        if let fundingAccountID {
            _ = try cashAccount(fundingAccountID, currency: account.currency, data: data)
            let transaction = transfer(from: fundingAccountID, to: accountID, amount: purchase.totalCost, date: purchase.date, note: "Metal purchase: \(purchase.description)")
            purchase.transactionIDs = [transaction.id]
            updated.transactions.append(transaction)
        } else {
            updated.accounts[index].openingBalance = try money((Decimal(updated.accounts[index].openingBalance.minorUnits) + Decimal(purchase.totalCost.minorUnits)) / Decimal(account.currency.minorUnitScale), currency: account.currency)
        }
        updated.accounts[index].tracking?.metalPurchases.append(purchase)
        return updated
    }

    static func sell(in data: FinanceData, accountID: UUID, purchaseID: UUID, weightGrams: Decimal, proceeds: Money, date: Date, destinationAccountID: UUID) throws -> FinanceData {
        let index = try accountIndex(accountID, type: .physicalAsset, in: data)
        let account = data.accounts[index]
        guard let purchaseIndex = account.tracking?.metalPurchases.firstIndex(where: { $0.id == purchaseID }), let purchase = account.tracking?.metalPurchases[purchaseIndex] else {
            throw AssetTrackingError(message: "Purchase not found.")
        }
        try checkDate(date)
        guard Calendar.current.startOfDay(for: date) >= Calendar.current.startOfDay(for: purchase.date), !weightGrams.isNaN, weightGrams > 0, weightGrams <= purchase.remainingWeightGrams,
              proceeds.currency == account.currency, proceeds.minorUnits >= 0 else {
            throw AssetTrackingError(message: "Check the sale date, remaining weight, and net proceeds.")
        }
        _ = try cashAccount(destinationAccountID, currency: account.currency, data: data)
        let snapshot = sharedSnapshot(account: account, data: data)
        let lot = sharedMetalPurchases([purchase], accountID: account.id.uuidString)[0]
        let costMinor = LedgerAssets.shared.computeMetalSaleCostMinor(
            purchase: lot,
            snapshot: snapshot,
            soldWeightGrams: decimalText(weightGrams)
        )
        let cost = Money(currency: account.currency, minorUnits: costMinor)
        var updated = data
        var sale = MetalSale(date: date, weightGrams: weightGrams, proceeds: proceeds, cost: cost)
        // Realize the difference inside the asset, then transfer the actual proceeds.
        if sale.gain.minorUnits != 0 {
            let transaction = realization(accountID: accountID, amount: sale.gain, date: date, data: &updated)
            sale.transactionIDs.append(transaction.id)
            updated.transactions.append(transaction)
        }
        if proceeds.minorUnits > 0 {
            let transaction = transfer(from: accountID, to: destinationAccountID, amount: proceeds, date: date, note: "Metal sale: \(purchase.description)")
            sale.transactionIDs.append(transaction.id)
            updated.transactions.append(transaction)
        }
        updated.accounts[index].tracking?.metalPurchases[purchaseIndex].sales.append(sale)
        return updated
    }

    static func sellOtherAsset(in data: FinanceData, accountID: UUID, sharePercent: Decimal, proceeds: Money, date: Date, destinationAccountID: UUID) throws -> FinanceData {
        let index = try accountIndex(accountID, type: .physicalAsset, in: data)
        let account = data.accounts[index]
        let tracking = account.tracking
        let balance = LedgerIndex(data: data).balance(for: account)
        let previousUnrealized = tracking?.unrealizedMinorUnits ?? 0
        let latestEntryDate = tracking?.investmentEntries.last?.date ?? .distantPast

        try checkDate(date)
        guard tracking?.physicalAssetSubtype == .other, tracking?.metalPurchases.isEmpty == true,
              !sharePercent.isNaN, sharePercent > 0, sharePercent <= 100,
              proceeds.currency == account.currency, proceeds.minorUnits > 0,
              Calendar.current.startOfDay(for: date) >= Calendar.current.startOfDay(for: latestEntryDate),
              balance.minorUnits >= 0,
              Decimal(balance.minorUnits) + Decimal(previousUnrealized) > 0 else {
            throw AssetTrackingError(message: "Enter a valid share, sale amount, and date for this other asset.")
        }
        _ = try cashAccount(destinationAccountID, currency: account.currency, data: data)

        let scale = Decimal(account.currency.minorUnitScale)
        let cost: Money
        if sharePercent == 100 {
            cost = balance
        } else {
            cost = try money(Decimal(balance.minorUnits) / scale * sharePercent / 100, currency: account.currency)
        }
        guard cost.minorUnits >= 0, cost.minorUnits <= balance.minorUnits else {
            throw AssetTrackingError(message: "The selected share is smaller than the account currency can track.")
        }
        let unrealizedReduction: Int64
        if sharePercent == 100 {
            unrealizedReduction = previousUnrealized
        } else {
            unrealizedReduction = try money(Decimal(previousUnrealized) / scale * sharePercent / 100, currency: account.currency).minorUnits
        }
        let gain = proceeds.minorUnits.subtractingReportingOverflow(cost.minorUnits)
        guard !gain.overflow else { throw AssetTrackingError(message: "Sale amount is too large.") }
        let remainingValue = try money(
            (Decimal(balance.minorUnits) - Decimal(cost.minorUnits)
                + Decimal(previousUnrealized) - Decimal(unrealizedReduction)) / scale,
            currency: account.currency
        )
        guard remainingValue.minorUnits >= 0 else {
            throw AssetTrackingError(message: "The selected sale share would leave a negative estimated value.")
        }

        var updated = data
        var transactionIDs: [UUID] = []
        let realizedGain = Money(currency: account.currency, minorUnits: gain.partialValue)
        if realizedGain.minorUnits != 0 {
            let transaction = realization(accountID: accountID, amount: realizedGain, date: date, data: &updated)
            transactionIDs.append(transaction.id)
            updated.transactions.append(transaction)
        }
        let transaction = transfer(from: accountID, to: destinationAccountID, amount: proceeds, date: date, note: "Asset sale: \(account.name)")
        transactionIDs.append(transaction.id)
        updated.transactions.append(transaction)
        updated.accounts[index].tracking?.investmentEntries.append(InvestmentEntry(
            date: date,
            kind: .sale,
            amount: realizedGain,
            previousUnrealizedMinorUnits: previousUnrealized,
            transactionIDs: transactionIDs,
            unrealizedReductionMinorUnits: unrealizedReduction,
            saleCostBasis: cost,
            saleProceeds: proceeds,
            saleDestinationAccountID: destinationAccountID
        ))
        return updated
    }

    static func updateInvestment(in data: FinanceData, accountID: UUID, amount: Money, date: Date, confirmRecordedBalance: Bool) throws -> FinanceData {
        guard let index = data.accounts.firstIndex(where: {
            $0.id == accountID && !$0.isArchived
                && ($0.type == .investment || ($0.type == .physicalAsset && $0.tracking?.physicalAssetSubtype == .other))
        }) else {
            throw AssetTrackingError(message: "Choose an active investment or other physical asset account.")
        }
        let account = data.accounts[index]
        try checkDate(date)
        guard amount.currency == account.currency, amount.minorUnits != Int64.min else { throw AssetTrackingError(message: "Currency mismatch or invalid amount.") }
        if account.type == .physicalAsset,
           Calendar.current.startOfDay(for: date) < Calendar.current.startOfDay(for: account.tracking?.investmentEntries.last?.date ?? .distantPast) {
            throw AssetTrackingError(message: "Update the asset value on or after its latest tracking entry.")
        }
        let hasTrackedOtherAssetActivity = account.type == .physicalAsset && account.tracking?.investmentEntries.isEmpty == false
        guard account.tracking?.lastValuation != nil || hasTrackedOtherAssetActivity || confirmRecordedBalance else {
            throw AssetTrackingError(message: "Confirm that the recorded balance excludes this unrealized gain or loss.")
        }
        var updated = data
        if updated.accounts[index].tracking == nil { updated.accounts[index].tracking = AccountTracking() }
        let previous = account.tracking?.unrealizedMinorUnits ?? 0
        let estimatedValue = try money((Decimal(LedgerIndex(data: data).balance(for: account).minorUnits) + Decimal(amount.minorUnits)) / Decimal(account.currency.minorUnitScale), currency: account.currency)
        if account.type == .physicalAsset, estimatedValue.minorUnits < 0 {
            throw AssetTrackingError(message: "An other asset cannot have a negative estimated value.")
        }
        updated.accounts[index].tracking?.investmentEntries.append(InvestmentEntry(date: date, kind: .valuation, amount: amount, previousUnrealizedMinorUnits: previous))
        return updated
    }

    static func realizeInvestment(in data: FinanceData, accountID: UUID, amount: Money, date: Date) throws -> FinanceData {
        let index = try accountIndex(accountID, type: .investment, in: data)
        let account = data.accounts[index]
        try checkDate(date)
        let unrealized = account.tracking?.unrealizedMinorUnits ?? 0
        guard amount.currency == account.currency, amount.minorUnits != 0, amount.minorUnits != Int64.min,
              (amount.minorUnits > 0 && unrealized > 0 && amount.minorUnits <= unrealized)
                || (amount.minorUnits < 0 && unrealized < 0 && amount.minorUnits >= unrealized),
              Calendar.current.startOfDay(for: date) >= Calendar.current.startOfDay(for: account.tracking?.investmentEntries.last?.date ?? .distantPast) else {
            throw AssetTrackingError(message: "Realize part or all of the current gain or loss, on or after the latest entry.")
        }
        _ = try money((Decimal(LedgerIndex(data: data).balance(for: account).minorUnits) + Decimal(amount.minorUnits)) / Decimal(account.currency.minorUnitScale), currency: account.currency)
        var updated = data
        let transaction = realization(accountID: accountID, amount: amount, date: date, data: &updated)
        updated.transactions.append(transaction)
        updated.accounts[index].tracking?.investmentEntries.append(InvestmentEntry(date: date, kind: .realization, amount: amount, previousUnrealizedMinorUnits: unrealized, transactionIDs: [transaction.id]))
        return updated
    }

    static func undoLatest(in data: FinanceData, accountID: UUID) throws -> FinanceData {
        guard let index = data.accounts.firstIndex(where: { $0.id == accountID }), let tracking = data.accounts[index].tracking else {
            throw AssetTrackingError(message: "No tracking history to undo.")
        }
        var updated = data
        var ids: [UUID] = []
        if !tracking.investmentEntries.isEmpty {
            ids = updated.accounts[index].tracking!.investmentEntries.removeLast().transactionIDs
        } else {
            let lastPurchase = tracking.metalPurchases.enumerated().max { $0.element.enteredAt < $1.element.enteredAt }
            let lastSale = tracking.metalPurchases.enumerated().compactMap { pair -> (Int, MetalSale)? in
                guard let sale = pair.element.sales.last else { return nil }
                return (pair.offset, sale)
            }.max { $0.1.enteredAt < $1.1.enteredAt }
            if let lastSale, lastSale.1.enteredAt >= (lastPurchase?.element.enteredAt ?? .distantPast) {
                ids = updated.accounts[index].tracking!.metalPurchases[lastSale.0].sales.removeLast().transactionIDs
            } else if let lastPurchase, lastPurchase.element.sales.isEmpty {
                let purchase = updated.accounts[index].tracking!.metalPurchases.remove(at: lastPurchase.offset)
                ids = purchase.transactionIDs
                if let previous = purchase.previousOpeningBalance { updated.accounts[index].openingBalance = previous }
            } else { throw AssetTrackingError(message: "No tracking history to undo.") }
        }
        guard ids.allSatisfy({ id in data.transactions.contains { $0.id == id } }) else {
            throw AssetTrackingError(message: "Linked ledger entries are missing; restore a backup before correcting this activity.")
        }
        updated.transactions.removeAll { ids.contains($0.id) }
        return updated
    }

    static func validationError(in data: FinanceData) -> String? {
        guard data.accounts.contains(where: { $0.tracking != nil }) || !data.metalQuotes.isEmpty else { return nil }
        guard Set(data.transactions.map(\.id)).count == data.transactions.count else { return "Duplicate ledger transaction IDs." }
        let transactions = Dictionary(uniqueKeysWithValues: data.transactions.map { ($0.id, $0) })
        func matchesRealization(_ transaction: LedgerTransaction, accountID: UUID, amount: Money) -> Bool {
            let movements = amount.minorUnits > 0 ? transaction.inflows : transaction.outflows
            guard amount.minorUnits != Int64.min, movements.count == 1, let movement = movements.first else { return false }
            return transaction.kind == (amount.minorUnits > 0 ? .income : .expense)
                && (amount.minorUnits > 0 ? transaction.outflows : transaction.inflows).isEmpty
                && movement.accountID == accountID && movement.money.currency == amount.currency
                && movement.money.minorUnits == abs(amount.minorUnits)
        }
        func matchesTransfer(_ transaction: LedgerTransaction, from: UUID, to: UUID?, amount: Money) -> Bool {
            guard transaction.kind == .transfer, transaction.outflows.count == 1, transaction.inflows.count == 1,
                  let outflow = transaction.outflows.first, let inflow = transaction.inflows.first else { return false }
            return outflow.accountID == from && (to == nil || inflow.accountID == to)
                && outflow.money == amount && inflow.money == amount
               
        }
        var recordIDs: Set<UUID> = []
        var linkedIDs: Set<UUID> = []
        for account in data.accounts {
            guard let tracking = account.tracking else { continue }
            let isOtherPhysicalAsset = account.type == .physicalAsset && tracking.physicalAssetSubtype == .other
            let subtypeMatchesPurchases = tracking.physicalAssetSubtype?.metal.map { metal in
                tracking.metalPurchases.allSatisfy { $0.metal == metal }
            } ?? true
            guard ((account.type == .physicalAsset && isOtherPhysicalAsset
                    && tracking.metalPurchases.isEmpty && tracking.metalPricing.isEmpty)
                    || (account.type == .physicalAsset && !isOtherPhysicalAsset
                        && tracking.investmentEntries.isEmpty && subtypeMatchesPurchases)
                    || (account.type == .investment && tracking.physicalAssetSubtype == nil
                        && tracking.metalPurchases.isEmpty)) else {
                return "Tracking does not match the account type."
            }
            let gainHistory = tracking.physicalAssetGainHistory ?? []
            let historyDays = Set(gainHistory.map { Calendar.current.startOfDay(for: $0.date) })
            guard (account.type == .physicalAsset || gainHistory.isEmpty),
                  historyDays.count == gainHistory.count,
                  gainHistory.allSatisfy({
                      $0.date.timeIntervalSince1970.isFinite
                          && ($0.gainLoss.map { $0.currency == account.currency } ?? true)
                          && ($0.gainLossByMetal?.values.allSatisfy { $0.currency == account.currency } ?? true)
                          && ($0.gainLoss != nil || $0.gainLossByMetal?.isEmpty == false)
                  }) else {
                return "Invalid physical asset gain history."
            }
            for setting in tracking.metalPricing where setting.mode == .manual {
                guard let price = setting.manualPricePerGram, !price.isNaN, price > 0, price < 1_000_000_000,
                      let date = setting.asOf, date.timeIntervalSince1970.isFinite else { return "Invalid manual metal price." }
            }
            guard Set(tracking.metalPricing.map(\.metal)).count == tracking.metalPricing.count else { return "Duplicate metal pricing settings." }
            for purchase in tracking.metalPurchases {
                guard recordIDs.insert(purchase.id).inserted, !purchase.quantity.isNaN, !purchase.weightPerItem.isNaN,
                      !purchase.purity.isNaN, purchase.quantity > 0, purchase.weightPerItem > 0,
                      purchase.purity > 0, purchase.purity <= 1,
                      !purchase.weightGrams.isNaN, purchase.weightGrams <= 1_000_000_000,
                      purchase.totalCost.currency == account.currency, purchase.totalCost.minorUnits > 0,
                      (purchase.previousOpeningBalance == nil || purchase.previousOpeningBalance?.currency == account.currency),
                      purchase.date.timeIntervalSince1970.isFinite, purchase.enteredAt.timeIntervalSince1970.isFinite else {
                    return "Invalid metal purchase."
                }
                guard purchase.transactionIDs.count <= 1 else { return "Invalid purchase funding entries." }
                if let id = purchase.transactionIDs.first {
                    guard let transaction = transactions[id], let source = transaction.outflows.first?.accountID,
                          source != account.id, matchesTransfer(transaction, from: source, to: account.id, amount: purchase.totalCost) else {
                        return "Purchase does not match its funding transfer."
                    }
                }
                var weightLeft = purchase.weightGrams
                var costLeft = purchase.totalCost.minorUnits
                for sale in purchase.sales {
                    guard recordIDs.insert(sale.id).inserted, !sale.weightGrams.isNaN, sale.weightGrams > 0,
                          sale.weightGrams <= weightLeft, Calendar.current.startOfDay(for: sale.date) >= Calendar.current.startOfDay(for: purchase.date),
                          sale.enteredAt.timeIntervalSince1970.isFinite,
                          sale.proceeds.currency == account.currency, sale.proceeds.minorUnits >= 0,
                          sale.cost.currency == account.currency, sale.cost.minorUnits >= 0, sale.cost.minorUnits <= costLeft else {
                        return "Invalid metal sale."
                    }
                    let expected = sale.weightGrams == weightLeft ? costLeft : (try? money(
                        Decimal(costLeft) / Decimal(account.currency.minorUnitScale) * sale.weightGrams / weightLeft, currency: account.currency))?.minorUnits
                    guard sale.cost.minorUnits == expected else { return "Sale cost allocation does not match remaining weight." }
                    let expectedCount = (sale.gain.minorUnits == 0 ? 0 : 1) + (sale.proceeds.minorUnits == 0 ? 0 : 1)
                    guard sale.transactionIDs.count == expectedCount else { return "Sale ledger entries are missing." }
                    var transactionIndex = 0
                    if sale.gain.minorUnits != 0 {
                        guard let transaction = transactions[sale.transactionIDs[transactionIndex]],
                              matchesRealization(transaction, accountID: account.id, amount: sale.gain) else {
                            return "Sale gain or loss does not match its ledger entry."
                        }
                        transactionIndex += 1
                    }
                    if sale.proceeds.minorUnits > 0 {
                        guard let transaction = transactions[sale.transactionIDs[transactionIndex]],
                              transaction.inflows.first?.accountID != account.id,
                              matchesTransfer(transaction, from: account.id, to: nil, amount: sale.proceeds) else {
                            return "Sale proceeds do not match their transfer."
                        }
                    }
                    weightLeft -= sale.weightGrams
                    costLeft -= sale.cost.minorUnits
                }
            }
            var unrealized: Int64 = 0
            for entry in tracking.investmentEntries {
                guard recordIDs.insert(entry.id).inserted, entry.amount.currency == account.currency,
                      entry.amount.minorUnits != Int64.min, entry.previousUnrealizedMinorUnits == unrealized,
                      entry.date.timeIntervalSince1970.isFinite, entry.enteredAt.timeIntervalSince1970.isFinite else {
                    return "Invalid investment history."
                }
                switch entry.kind {
                case .valuation:
                    guard entry.transactionIDs.isEmpty, entry.unrealizedReductionMinorUnits == nil,
                          entry.saleCostBasis == nil, entry.saleProceeds == nil,
                          entry.saleDestinationAccountID == nil else { return "Unrealized valuations cannot move money." }
                    unrealized = entry.amount.minorUnits
                case .realization:
                    let amount = entry.amount.minorUnits
                    guard account.type == .investment,
                          (amount > 0 && unrealized > 0 && amount <= unrealized)
                        || (amount < 0 && unrealized < 0 && amount >= unrealized),
                          entry.unrealizedReductionMinorUnits == nil, entry.saleCostBasis == nil,
                          entry.saleProceeds == nil, entry.saleDestinationAccountID == nil,
                          entry.transactionIDs.count == 1,
                          let transaction = transactions[entry.transactionIDs[0]],
                          matchesRealization(transaction, accountID: account.id, amount: entry.amount) else {
                        return "Realization does not match its linked ledger entry."
                    }
                    unrealized -= amount
                case .sale:
                    guard isOtherPhysicalAsset,
                          let reduction = entry.unrealizedReductionMinorUnits,
                          let cost = entry.saleCostBasis, cost.currency == account.currency, cost.minorUnits >= 0,
                          let proceeds = entry.saleProceeds, proceeds.currency == account.currency, proceeds.minorUnits > 0,
                          let destinationID = entry.saleDestinationAccountID,
                          let destination = data.accounts.first(where: { $0.id == destinationID }),
                          destination.currency == account.currency,
                          destination.type == .cash || destination.type == .bankAccount,
                          (unrealized > 0 && reduction >= 0 && reduction <= unrealized)
                            || (unrealized < 0 && reduction <= 0 && reduction >= unrealized)
                            || (unrealized == 0 && reduction == 0) else {
                        return "Invalid other asset sale."
                    }
                    let expectedGain = proceeds.minorUnits.subtractingReportingOverflow(cost.minorUnits)
                    let remainingUnrealized = unrealized.subtractingReportingOverflow(reduction)
                    guard !expectedGain.overflow, expectedGain.partialValue == entry.amount.minorUnits,
                          !remainingUnrealized.overflow,
                          entry.transactionIDs.count == (entry.amount.minorUnits == 0 ? 1 : 2) else {
                        return "Other asset sale amounts do not reconcile."
                    }
                    var transactionIndex = 0
                    if entry.amount.minorUnits != 0 {
                        guard let transaction = transactions[entry.transactionIDs[transactionIndex]],
                              matchesRealization(transaction, accountID: account.id, amount: entry.amount) else {
                            return "Other asset sale gain or loss does not match its ledger entry."
                        }
                        transactionIndex += 1
                    }
                    guard let transaction = transactions[entry.transactionIDs[transactionIndex]],
                          matchesTransfer(transaction, from: account.id, to: destinationID, amount: proceeds) else {
                        return "Other asset sale proceeds do not match their transfer."
                    }
                    unrealized = remainingUnrealized.partialValue
                }
            }
            let references = tracking.metalPurchases.flatMap { $0.transactionIDs + $0.sales.flatMap(\.transactionIDs) }
                + tracking.investmentEntries.flatMap(\.transactionIDs)
            for id in references {
                guard linkedIDs.insert(id).inserted, let transaction = transactions[id],
                      (transaction.outflows + transaction.inflows).contains(where: { $0.accountID == account.id }) else {
                    return "Asset activity has a missing or reused ledger entry."
                }
            }
            if account.type == .physicalAsset && !tracking.metalPurchases.isEmpty {
                let cost = tracking.metalPurchases.reduce(Decimal.zero) { $0 + Decimal($1.remainingCost.minorUnits) }
                guard cost <= Decimal(Int64.max), cost >= 0,
                      LedgerIndex(data: data).balance(for: account).minorUnits == NSDecimalNumber(decimal: cost).int64Value else {
                    return "Recorded metal balance must match remaining purchase cost. Use the tracking controls to move metal principal."
                }
            }
        }
        guard Set(data.metalQuotes.map(\.metal)).count == data.metalQuotes.count,
              data.metalQuotes.allSatisfy({ !$0.usdPricePerTroyOunce.isNaN && $0.usdPricePerTroyOunce > 0
                  && $0.usdPricePerTroyOunce < 1_000_000 && $0.marketDate.timeIntervalSince1970.isFinite
                  && $0.fetchedAt.timeIntervalSince1970.isFinite && $0.nextRefreshAt.timeIntervalSince1970.isFinite }) else {
            return "Invalid cached metal quote."
        }
        return nil
    }
}
