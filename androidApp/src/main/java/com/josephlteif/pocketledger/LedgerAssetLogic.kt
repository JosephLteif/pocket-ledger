package com.josephlteif.pocketledger

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

val GRAMS_PER_TROY_OUNCE: BigDecimal = BigDecimal("31.1034768")
const val INVESTMENT_GAIN_LOSS_CATEGORY_ID = "D813760A-098C-4534-BEC3-5A723A3B9901"

data class PurityPreset(val label: String, val finenessText: String)

val GoldPurityPresets: List<PurityPreset> = listOf(
    PurityPreset("24K · 999", "999"),
    PurityPreset("22K · 916.7", "916.7"),
    PurityPreset("21K · 875", "875"),
    PurityPreset("18K · 750", "750"),
    PurityPreset("14K · 585", "585"),
    PurityPreset("9K · 375", "375"),
)

val SilverPurityPresets: List<PurityPreset> = listOf(
    PurityPreset("999 Fine", "999"),
    PurityPreset("925 Sterling", "925"),
    PurityPreset("900 Coin", "900"),
    PurityPreset("800", "800"),
)

fun currencyMinorScale(currency: String): BigDecimal =
    if (currency == "LBP") BigDecimal.ONE else BigDecimal(100)

fun roundMajorToMinorUnits(major: BigDecimal, currency: String): Long =
    major.multiply(currencyMinorScale(currency)).setScale(0, RoundingMode.HALF_UP).longValueExact()

fun unitGramsPerUnit(unit: String): BigDecimal =
    if (unit == "troyOunces" || unit == "ounce") GRAMS_PER_TROY_OUNCE else BigDecimal.ONE

fun LedgerMetalPurchaseEntity.totalWeightGrams(): BigDecimal {
    val qty = quantity.toBigDecimalOrNull() ?: BigDecimal.ZERO
    val weight = weightPerItem.toBigDecimalOrNull() ?: BigDecimal.ZERO
    return qty.multiply(weight).multiply(unitGramsPerUnit(unit))
}

fun LedgerMetalPurchaseEntity.remainingWeightGrams(sales: List<LedgerMetalSaleEntity>): BigDecimal {
    val sold = sales.filter { it.purchaseId == id }
        .fold(BigDecimal.ZERO) { acc, s -> acc + (s.weightGrams.toBigDecimalOrNull() ?: BigDecimal.ZERO) }
    val rem = totalWeightGrams() - sold
    return if (rem.signum() > 0) rem else BigDecimal.ZERO
}

fun LedgerMetalPurchaseEntity.remainingQuantity(sales: List<LedgerMetalSaleEntity>): BigDecimal {
    val perItemGrams = (weightPerItem.toBigDecimalOrNull() ?: BigDecimal.ZERO).multiply(unitGramsPerUnit(unit))
    if (perItemGrams.signum() <= 0) return BigDecimal.ZERO
    return remainingWeightGrams(sales).divide(perItemGrams, 6, RoundingMode.HALF_UP).stripTrailingZeros()
}

fun LedgerMetalPurchaseEntity.pureWeightGrams(sales: List<LedgerMetalSaleEntity>): BigDecimal {
    val p = purity.toBigDecimalOrNull() ?: BigDecimal.ONE
    return remainingWeightGrams(sales).multiply(p)
}

fun LedgerMetalPurchaseEntity.remainingCostMinor(sales: List<LedgerMetalSaleEntity>): Long {
    val soldCost = sales.filter { it.purchaseId == id }.sumOf { it.costMinor }
    return (totalCostMinor - soldCost).coerceAtLeast(0L)
}

fun pricePerGramFor(accountId: String, metal: String, prices: List<LedgerMetalPriceEntity>): BigDecimal? {
    val setting = prices.firstOrNull { it.accountId == accountId && it.metal.equals(metal, ignoreCase = true) }
        ?: return null
    return setting.manualPricePerGram?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
}

fun lotEstimatedValueMinor(
    purchase: LedgerMetalPurchaseEntity,
    sales: List<LedgerMetalSaleEntity>,
    prices: List<LedgerMetalPriceEntity>,
): Long? {
    val remWeight = purchase.remainingWeightGrams(sales)
    if (remWeight.signum() <= 0) return 0L
    val ppg = pricePerGramFor(purchase.accountId, purchase.metal, prices) ?: return null
    val pureGrams = purchase.pureWeightGrams(sales)
    return roundMajorToMinorUnits(pureGrams.multiply(ppg), purchase.currency)
}

fun computeMetalSaleCostMinor(
    purchase: LedgerMetalPurchaseEntity,
    sales: List<LedgerMetalSaleEntity>,
    soldWeightGrams: BigDecimal,
): Long {
    val remWeight = purchase.remainingWeightGrams(sales)
    val remCost = purchase.remainingCostMinor(sales)
    if (remWeight.signum() <= 0 || soldWeightGrams >= remWeight) return remCost
    val ratio = soldWeightGrams.divide(remWeight, MathContext.DECIMAL128)
    val costMajor = BigDecimal(remCost).divide(currencyMinorScale(purchase.currency), MathContext.DECIMAL128).multiply(ratio)
    return roundMajorToMinorUnits(costMajor, purchase.currency).coerceIn(0L, remCost)
}

fun currentUnrealizedMinor(accountId: String, investmentEntries: List<LedgerInvestmentEntryEntity>): Long {
    val last = investmentEntries.lastOrNull { it.accountId == accountId } ?: return 0L
    return when (last.kind) {
        "valuation" -> last.amountMinor
        "realization" -> last.previousUnrealizedMinor - last.amountMinor
        "sale" -> last.previousUnrealizedMinor - (last.unrealizedReductionMinor ?: 0L)
        else -> 0L
    }
}

fun accountEstimatedValueMinor(
    account: LedgerAccount,
    recordedMinor: Long,
    snapshot: LedgerSnapshot,
): Long {
    if (account.type == "investment") {
        return recordedMinor + currentUnrealizedMinor(account.id, snapshot.investmentEntries)
    }
    if (account.type == "physicalAsset") {
        val subtype = account.effectivePhysicalSubtype(snapshot)
        if (subtype == "other") {
            return recordedMinor + currentUnrealizedMinor(account.id, snapshot.investmentEntries)
        }
        val purchases = snapshot.metalPurchases.filter { it.accountId == account.id }
        if (purchases.isNotEmpty()) {
            val scale = currencyMinorScale(account.currency)
            val totalMajor = purchases.fold(BigDecimal.ZERO) { acc, p ->
                val remWeight = p.remainingWeightGrams(snapshot.metalSales)
                if (remWeight.signum() <= 0) acc
                else {
                    val ppg = pricePerGramFor(account.id, p.metal, snapshot.metalPrices)
                    val lotMajor = if (ppg != null) {
                        p.pureWeightGrams(snapshot.metalSales).multiply(ppg)
                    } else {
                        BigDecimal(p.remainingCostMinor(snapshot.metalSales)).divide(scale, MathContext.DECIMAL128)
                    }
                    acc + lotMajor
                }
            }
            return roundMajorToMinorUnits(totalMajor, account.currency)
        }
        return physicalAssetValuationMinor(account, recordedMinor)
    }
    return recordedMinor
}

fun accountTotalGainLossMinor(
    account: LedgerAccount,
    recordedMinor: Long,
    snapshot: LedgerSnapshot,
): Long? {
    if (account.type == "investment") {
        val entries = snapshot.investmentEntries.filter { it.accountId == account.id }
        if (entries.isEmpty()) return null
        val valuation = accountEstimatedValueMinor(account, recordedMinor, snapshot)
        val realized = entries.filter { it.kind == "realization" }.sumOf { it.amountMinor }
        return (valuation - recordedMinor) + realized
    }
    if (account.type == "physicalAsset") {
        val subtype = account.effectivePhysicalSubtype(snapshot)
        if (subtype == "other") {
            val entries = snapshot.investmentEntries.filter { it.accountId == account.id }
            if (entries.isEmpty()) return null
            val valuation = accountEstimatedValueMinor(account, recordedMinor, snapshot)
            val realized = entries.filter { it.kind == "sale" }.sumOf { it.amountMinor }
            return (valuation - recordedMinor) + realized
        }
        val purchases = snapshot.metalPurchases.filter { it.accountId == account.id }
        if (purchases.isNotEmpty()) {
            val allPriced = purchases.all { p ->
                p.remainingWeightGrams(snapshot.metalSales).signum() <= 0 ||
                    pricePerGramFor(account.id, p.metal, snapshot.metalPrices) != null
            }
            if (!allPriced) return null
            val valuation = accountEstimatedValueMinor(account, recordedMinor, snapshot)
            val purchaseIds = purchases.map { it.id }.toSet()
            val realized = snapshot.metalSales.filter { it.purchaseId in purchaseIds }
                .sumOf { it.proceedsMinor - it.costMinor }
            return (valuation - recordedMinor) + realized
        }
        val valued = physicalAssetValuationMinor(account, recordedMinor)
        return if (valued != recordedMinor) valued - recordedMinor else null
    }
    return null
}

fun LedgerAccount.effectivePhysicalSubtype(snapshot: LedgerSnapshot): String {
    if (!physicalAssetSubtype.isNullOrBlank()) return physicalAssetSubtype
    val metals = snapshot.metalPurchases.filter { it.accountId == id }.map { it.metal }.distinct()
    return when {
        metals.size > 1 -> "mixed"
        metals.size == 1 -> metals.single()
        !metalType.isNullOrBlank() -> metalType
        else -> "gold"
    }
}

fun formatWeightGrams(grams: BigDecimal): String =
    grams.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
