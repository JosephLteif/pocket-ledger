package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.GRAMS_PER_TROY_OUNCE as SharedGramsPerTroyOunce
import com.josephlteif.pocketledger.shared.INVESTMENT_GAIN_LOSS_CATEGORY_ID as SharedInvestmentGainLossCategoryId
import com.josephlteif.pocketledger.shared.LedgerAssetAccount
import com.josephlteif.pocketledger.shared.LedgerAssetSnapshot
import com.josephlteif.pocketledger.shared.LedgerAssets
import com.josephlteif.pocketledger.shared.LedgerInvestmentEntry
import com.josephlteif.pocketledger.shared.LedgerMetalLot
import com.josephlteif.pocketledger.shared.LedgerMetalPrice
import com.josephlteif.pocketledger.shared.LedgerMetalQuote
import com.josephlteif.pocketledger.shared.LedgerMetalSale
import java.math.BigDecimal
import java.math.RoundingMode

val GRAMS_PER_TROY_OUNCE: BigDecimal = SharedGramsPerTroyOunce.toString().toBigDecimal()
const val INVESTMENT_GAIN_LOSS_CATEGORY_ID = SharedInvestmentGainLossCategoryId

data class PurityPreset(val label: String, val finenessText: String)

val GoldPurityPresets: List<PurityPreset> = LedgerAssets.goldPurityPresets.map { PurityPreset(it.label, it.finenessText) }
val SilverPurityPresets: List<PurityPreset> = LedgerAssets.silverPurityPresets.map { PurityPreset(it.label, it.finenessText) }

fun currencyMinorScale(currency: String): BigDecimal =
    LedgerAssets.currencyMinorScale(currency)?.asBigDecimal() ?: BigDecimal.ZERO

fun roundMajorToMinorUnits(major: BigDecimal, currency: String): Long =
    LedgerAssets.roundMajorToMinorUnits(major.toPlainString(), currency)
        ?: throw ArithmeticException("Amount cannot be represented in minor units.")

fun unitGramsPerUnit(unit: String): BigDecimal = LedgerAssets.unitGramsPerUnit(unit).asBigDecimal()

fun LedgerMetalPurchaseEntity.totalWeightGrams(): BigDecimal =
    LedgerAssets.totalWeightGrams(asAssetLot()).asBigDecimal()

fun LedgerMetalPurchaseEntity.remainingWeightGrams(sales: List<LedgerMetalSaleEntity>): BigDecimal =
    LedgerAssets.remainingWeightGrams(asAssetLot(), sales.asAssetSales().asSnapshot()).asBigDecimal()

fun LedgerMetalPurchaseEntity.remainingQuantity(sales: List<LedgerMetalSaleEntity>): BigDecimal =
    LedgerAssets.remainingQuantity(asAssetLot(), sales.asAssetSales().asSnapshot()).asBigDecimal()

fun LedgerMetalPurchaseEntity.pureWeightGrams(sales: List<LedgerMetalSaleEntity>): BigDecimal =
    LedgerAssets.pureWeightGrams(asAssetLot(), sales.asAssetSales().asSnapshot()).asBigDecimal()

fun LedgerMetalPurchaseEntity.remainingCostMinor(sales: List<LedgerMetalSaleEntity>): Long =
    LedgerAssets.remainingCostMinor(asAssetLot(), sales.asAssetSales().asSnapshot())

fun pricePerGramFor(accountId: String, metal: String, prices: List<LedgerMetalPriceEntity>): BigDecimal? =
    LedgerAssets.pricePerGram(accountId, "USD", metal, prices.asAssetSnapshot())?.asBigDecimal()

fun lotEstimatedValueMinor(
    purchase: LedgerMetalPurchaseEntity,
    sales: List<LedgerMetalSaleEntity>,
    prices: List<LedgerMetalPriceEntity>,
): Long? = LedgerAssets.lotEstimatedValueMinor(
    purchase.asAssetLot(),
    LedgerAssetSnapshot(
        metalPurchases = listOf(purchase.asAssetLot()),
        metalSales = sales.asAssetSales(),
        metalPrices = prices.map(LedgerMetalPriceEntity::asAssetPrice),
        metalQuotes = emptyList(),
        exchangeRates = emptyList(),
        investmentEntries = emptyList(),
    ),
)

fun computeMetalSaleCostMinor(
    purchase: LedgerMetalPurchaseEntity,
    sales: List<LedgerMetalSaleEntity>,
    soldWeightGrams: BigDecimal,
): Long = LedgerAssets.computeMetalSaleCostMinor(
    purchase.asAssetLot(), sales.asAssetSales().asSnapshot(), soldWeightGrams.toPlainString(),
)

fun currentUnrealizedMinor(accountId: String, investmentEntries: List<LedgerInvestmentEntryEntity>): Long =
    LedgerAssets.currentUnrealizedMinor(accountId, investmentEntries.map(LedgerInvestmentEntryEntity::asAssetEntry))

fun accountEstimatedValueMinor(account: LedgerAccount, recordedMinor: Long, snapshot: LedgerSnapshot): Long =
    LedgerAssets.accountEstimatedValueMinor(account.asAssetAccount(), recordedMinor, snapshot.asAssetSnapshot())

fun accountTotalGainLossMinor(
    account: LedgerAccount,
    recordedMinor: Long,
    snapshot: LedgerSnapshot,
): Long? = LedgerAssets.accountGainLossMinor(account.asAssetAccount(), recordedMinor, snapshot.asAssetSnapshot())

fun LedgerAccount.effectivePhysicalSubtype(snapshot: LedgerSnapshot): String =
    LedgerAssets.effectivePhysicalSubtype(asAssetAccount(), snapshot.asAssetSnapshot())

fun formatWeightGrams(grams: BigDecimal): String =
    grams.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

private fun Double.asBigDecimal(): BigDecimal = toString().toBigDecimal()

private fun LedgerMetalPurchaseEntity.asAssetLot() = LedgerMetalLot(
    id = id,
    accountId = accountId,
    metal = metal,
    quantity = quantity,
    weightPerItem = weightPerItem,
    unit = unit,
    purity = purity,
    totalCostMinor = totalCostMinor,
    currency = currency,
)

private fun LedgerMetalSaleEntity.asAssetSale() =
    LedgerMetalSale(purchaseId, weightGrams, proceedsMinor, costMinor)

private fun LedgerMetalPriceEntity.asAssetPrice() = LedgerMetalPrice(
    accountId = accountId,
    metal = metal,
    mode = mode,
    manualPricePerGram = manualPricePerGram,
    automaticEnabled = autoConsent,
)

private fun LedgerInvestmentEntryEntity.asAssetEntry() = LedgerInvestmentEntry(
    accountId = accountId,
    kind = kind,
    amountMinor = amountMinor,
    previousUnrealizedMinor = previousUnrealizedMinor,
    unrealizedReductionMinor = unrealizedReductionMinor,
)

private fun LedgerAccount.asAssetAccount() = LedgerAssetAccount(
    id = id,
    type = type,
    currency = currency,
    physicalAssetSubtype = physicalAssetSubtype,
    metalType = metalType,
    metalQuantity = metalQuantity,
    metalSpotMinor = metalSpotMinor,
)

private fun LedgerSnapshot.asAssetSnapshot() = LedgerAssetSnapshot(
    metalPurchases = metalPurchases.map(LedgerMetalPurchaseEntity::asAssetLot),
    metalSales = metalSales.map(LedgerMetalSaleEntity::asAssetSale),
    metalPrices = metalPrices.map(LedgerMetalPriceEntity::asAssetPrice),
    metalQuotes = metalQuotes.map { LedgerMetalQuote(it.metal, it.usdPricePerTroyOunce) },
    exchangeRates = exchangeRates.map { ExchangeRateSpec(it.baseCurrency, it.quoteCurrency, it.rateText) },
    investmentEntries = investmentEntries.map(LedgerInvestmentEntryEntity::asAssetEntry),
)

private fun List<LedgerMetalPriceEntity>.asAssetSnapshot() = LedgerAssetSnapshot(
    metalPurchases = emptyList(),
    metalSales = emptyList(),
    metalPrices = map(LedgerMetalPriceEntity::asAssetPrice),
    metalQuotes = emptyList(),
    exchangeRates = emptyList(),
    investmentEntries = emptyList(),
)

private fun List<LedgerMetalSale>.asSnapshot() = LedgerAssetSnapshot(
    metalPurchases = emptyList(),
    metalSales = this,
    metalPrices = emptyList(),
    metalQuotes = emptyList(),
    exchangeRates = emptyList(),
    investmentEntries = emptyList(),
)

private fun List<LedgerMetalSaleEntity>.asAssetSales() = map(LedgerMetalSaleEntity::asAssetSale)
