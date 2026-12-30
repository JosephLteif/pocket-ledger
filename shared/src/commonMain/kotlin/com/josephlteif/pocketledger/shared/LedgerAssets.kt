package com.josephlteif.pocketledger.shared

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

const val GRAMS_PER_TROY_OUNCE = 31.1034768
const val INVESTMENT_GAIN_LOSS_CATEGORY_ID = "D813760A-098C-4534-BEC3-5A723A3B9901"

data class PurityPreset(val label: String, val finenessText: String)

data class LedgerAssetAccount(
    val id: String,
    val type: String,
    val currency: String,
    val physicalAssetSubtype: String? = null,
    val metalType: String? = null,
    val metalQuantity: String? = null,
    val metalSpotMinor: Long? = null,
)

data class LedgerMetalLot(
    val id: String,
    val accountId: String,
    val metal: String,
    val quantity: String,
    val weightPerItem: String,
    val unit: String,
    val purity: String,
    val totalCostMinor: Long,
    val currency: String,
)

data class LedgerMetalSale(
    val purchaseId: String,
    val weightGrams: String,
    val proceedsMinor: Long,
    val costMinor: Long,
)

data class LedgerMetalPrice(
    val accountId: String,
    val metal: String,
    val mode: String,
    val manualPricePerGram: String?,
    val automaticEnabled: Boolean,
)

data class LedgerMetalQuote(val metal: String, val usdPricePerTroyOunce: String)

data class LedgerInvestmentEntry(
    val accountId: String,
    val kind: String,
    val amountMinor: Long,
    val previousUnrealizedMinor: Long,
    val unrealizedReductionMinor: Long? = null,
)

data class LedgerAssetSnapshot(
    val metalPurchases: List<LedgerMetalLot>,
    val metalSales: List<LedgerMetalSale>,
    val metalPrices: List<LedgerMetalPrice>,
    val metalQuotes: List<LedgerMetalQuote>,
    val exchangeRates: List<ExchangeRateSpec>,
    val investmentEntries: List<LedgerInvestmentEntry>,
)

object LedgerAssets {
    val goldPurityPresets = listOf(
        PurityPreset("24K · 999", "999"),
        PurityPreset("22K · 916.7", "916.7"),
        PurityPreset("21K · 875", "875"),
        PurityPreset("18K · 750", "750"),
        PurityPreset("14K · 585", "585"),
        PurityPreset("9K · 375", "375"),
    )

    val silverPurityPresets = listOf(
        PurityPreset("999 Fine", "999"),
        PurityPreset("925 Sterling", "925"),
        PurityPreset("900 Coin", "900"),
        PurityPreset("800", "800"),
    )

    fun unitGramsPerUnit(unit: String): Double =
        if (unit == "troyOunces" || unit == "ounce") GRAMS_PER_TROY_OUNCE else 1.0

    fun totalWeightGrams(purchase: LedgerMetalLot): Double =
        (decimalValue(purchase.quantity) ?: 0.0) *
            (decimalValue(purchase.weightPerItem) ?: 0.0) * unitGramsPerUnit(purchase.unit)

    fun remainingWeightGrams(purchase: LedgerMetalLot, snapshot: LedgerAssetSnapshot): Double {
        val sold = snapshot.metalSales.filter { it.purchaseId == purchase.id }
            .sumOf { decimalValue(it.weightGrams) ?: 0.0 }
        return (totalWeightGrams(purchase) - sold).coerceAtLeast(0.0)
    }

    fun remainingQuantity(purchase: LedgerMetalLot, snapshot: LedgerAssetSnapshot): Double {
        val perItem = (decimalValue(purchase.weightPerItem) ?: 0.0) * unitGramsPerUnit(purchase.unit)
        if (perItem <= 0.0) return 0.0
        return roundToPlaces(remainingWeightGrams(purchase, snapshot) / perItem, 6)
    }

    fun pureWeightGrams(purchase: LedgerMetalLot, snapshot: LedgerAssetSnapshot): Double {
        val purity = decimalValue(purchase.purity) ?: 1.0
        return remainingWeightGrams(purchase, snapshot) * purity
    }

    fun remainingCostMinor(purchase: LedgerMetalLot, snapshot: LedgerAssetSnapshot): Long {
        val sold = snapshot.metalSales.filter { it.purchaseId == purchase.id }
            .fold(0L) { total, sale -> safeAdd(total, sale.costMinor) ?: Long.MAX_VALUE }
        return safeSubtract(purchase.totalCostMinor, sold)?.coerceAtLeast(0L) ?: 0L
    }

    fun computeMetalSaleCostMinor(
        purchase: LedgerMetalLot,
        snapshot: LedgerAssetSnapshot,
        soldWeightGrams: String,
    ): Long {
        val heldWeight = remainingWeightGrams(purchase, snapshot)
        val heldCost = remainingCostMinor(purchase, snapshot)
        val soldWeight = decimalValue(soldWeightGrams) ?: return 0L
        if (heldWeight <= 0.0 || soldWeight >= heldWeight) return heldCost
        if (soldWeight <= 0.0) return 0L
        return roundMinor(heldCost.toDouble() * soldWeight / heldWeight)?.coerceIn(0L, heldCost) ?: 0L
    }

    fun pricePerGram(
        accountId: String,
        accountCurrency: String,
        metal: String,
        snapshot: LedgerAssetSnapshot,
    ): Double? {
        val setting = snapshot.metalPrices.firstOrNull {
            it.accountId == accountId && it.metal.equals(metal, ignoreCase = true)
        } ?: return null
        if (setting.mode == "manual") {
            return setting.manualPricePerGram?.let(::decimalValue)?.takeIf { it > 0.0 }
        }
        if (setting.mode != "automatic" || !setting.automaticEnabled) return null
        val quote = snapshot.metalQuotes.firstOrNull { it.metal.equals(metal, ignoreCase = true) }
            ?.usdPricePerTroyOunce?.let(::decimalValue)?.takeIf { it > 0.0 } ?: return null
        val usdPrice = quote / GRAMS_PER_TROY_OUNCE
        val converted = convertUsdPrice(usdPrice, accountCurrency, snapshot.exchangeRates) ?: return null
        return converted.takeIf { it.isFinite() && it > 0.0 }
    }

    fun lotEstimatedValueMinor(purchase: LedgerMetalLot, snapshot: LedgerAssetSnapshot): Long? {
        if (remainingWeightGrams(purchase, snapshot) <= 0.0) return 0L
        val price = pricePerGram(purchase.accountId, purchase.currency, purchase.metal, snapshot) ?: return null
        return roundMajorToMinorUnits(pureWeightGrams(purchase, snapshot) * price, purchase.currency)
    }

    fun currentUnrealizedMinor(accountId: String, entries: List<LedgerInvestmentEntry>): Long {
        val last = entries.lastOrNull { it.accountId == accountId } ?: return 0L
        return when (last.kind) {
            "valuation" -> last.amountMinor
            "realization" -> safeSubtract(last.previousUnrealizedMinor, last.amountMinor) ?: 0L
            "sale" -> safeSubtract(last.previousUnrealizedMinor, last.unrealizedReductionMinor ?: 0L) ?: 0L
            else -> 0L
        }
    }

    fun accountEstimatedValueMinor(
        account: LedgerAssetAccount,
        recordedMinor: Long,
        snapshot: LedgerAssetSnapshot,
    ): Long {
        if (account.type == "investment" ||
            (account.type == "physicalAsset" && effectivePhysicalSubtype(account, snapshot) == "other")
        ) {
            return safeAdd(recordedMinor, currentUnrealizedMinor(account.id, snapshot.investmentEntries)) ?: recordedMinor
        }
        if (account.type != "physicalAsset") return recordedMinor
        val purchases = snapshot.metalPurchases.filter { it.accountId == account.id }
        if (purchases.isEmpty()) return legacyPhysicalValue(account, recordedMinor)
        val scale = minorUnitScale(account.currency) ?: return recordedMinor
        val totalMajor = purchases.sumOf { purchase ->
            val remainingWeight = remainingWeightGrams(purchase, snapshot)
            if (remainingWeight <= 0.0) 0.0 else {
                val price = pricePerGram(account.id, account.currency, purchase.metal, snapshot)
                if (price == null) remainingCostMinor(purchase, snapshot).toDouble() / scale
                else pureWeightGrams(purchase, snapshot) * price
            }
        }
        return roundMajorToMinorUnits(totalMajor, account.currency) ?: recordedMinor
    }

    fun accountGainLossMinor(
        account: LedgerAssetAccount,
        recordedMinor: Long,
        snapshot: LedgerAssetSnapshot,
    ): Long? {
        if (account.type == "investment") {
            val entries = snapshot.investmentEntries.filter { it.accountId == account.id }
            if (entries.isEmpty()) return null
            return combineGain(accountEstimatedValueMinor(account, recordedMinor, snapshot), recordedMinor,
                entries.filter { it.kind == "realization" }.map { it.amountMinor })
        }
        if (account.type != "physicalAsset") return null
        if (effectivePhysicalSubtype(account, snapshot) == "other") {
            val entries = snapshot.investmentEntries.filter { it.accountId == account.id }
            if (entries.isEmpty()) return null
            return combineGain(accountEstimatedValueMinor(account, recordedMinor, snapshot), recordedMinor,
                entries.filter { it.kind == "sale" }.map { it.amountMinor })
        }
        val purchases = snapshot.metalPurchases.filter { it.accountId == account.id }
        if (purchases.isEmpty()) {
            val value = accountEstimatedValueMinor(account, recordedMinor, snapshot)
            return if (value == recordedMinor) null else safeSubtract(value, recordedMinor)
        }
        if (purchases.any { remainingWeightGrams(it, snapshot) > 0.0 &&
                pricePerGram(account.id, account.currency, it.metal, snapshot) == null }) return null
        val ids = purchases.map { it.id }.toSet()
        val realized = snapshot.metalSales.filter { it.purchaseId in ids }
            .mapNotNull { safeSubtract(it.proceedsMinor, it.costMinor) }
        return combineGain(accountEstimatedValueMinor(account, recordedMinor, snapshot), recordedMinor, realized)
    }

    fun metalGainLossMinor(
        account: LedgerAssetAccount,
        metal: String,
        snapshot: LedgerAssetSnapshot,
    ): Long? {
        if (account.type != "physicalAsset") return null
        val purchases = snapshot.metalPurchases.filter {
            it.accountId == account.id && it.metal.equals(metal, ignoreCase = true)
        }
        if (purchases.isEmpty()) return null
        val price = pricePerGram(account.id, account.currency, metal, snapshot)
        if (purchases.any { remainingWeightGrams(it, snapshot) > 0.0 && price == null }) return null
        val marketMajor = if (price == null) 0.0 else purchases.sumOf { pureWeightGrams(it, snapshot) * price }
        val marketMinor = roundMajorToMinorUnits(marketMajor, account.currency) ?: return null
        val ids = purchases.map { it.id }.toSet()
        val realized = snapshot.metalSales.filter { it.purchaseId in ids }
            .mapNotNull { safeSubtract(it.proceedsMinor, it.costMinor) }
        val remainingCost = purchases.map { remainingCostMinor(it, snapshot) }
        return safeAdd(safeSubtract(marketMinor, remainingCost.sumSafely() ?: return null) ?: return null,
            realized.sumSafely() ?: return null)
    }

    fun effectivePhysicalSubtype(account: LedgerAssetAccount, snapshot: LedgerAssetSnapshot): String {
        account.physicalAssetSubtype?.takeIf { it.isNotBlank() }?.let { return it }
        val metals = snapshot.metalPurchases.filter { it.accountId == account.id }
            .map { it.metal.lowercase() }.distinct()
        return when {
            metals.size > 1 -> "mixed"
            metals.size == 1 -> metals.single()
            !account.metalType.isNullOrBlank() -> account.metalType
            else -> "gold"
        }
    }

    fun currencyMinorScale(currency: String): Double? = minorUnitScale(currency)

    fun roundMajorToMinorUnits(major: String, currency: String): Long? =
        decimalValue(major)?.let { roundMajorToMinorUnits(it, currency) }

    private fun roundMajorToMinorUnits(major: Double, currency: String): Long? =
        minorUnitScale(currency)?.let { roundMinor(major * it) }

    private fun minorUnitScale(currency: String): Double? = when (currency) {
        "LBP" -> 1.0
        "USD", "EUR" -> 100.0
        else -> null
    }

    private fun convertUsdPrice(price: Double, currency: String, rates: List<ExchangeRateSpec>): Double? {
        if (currency == "USD") return price
        val rate = rates.firstOrNull { it.baseCurrency == "USD" && it.quoteCurrency == currency }
        if (rate != null) return decimalValue(rate.quoteUnitsPerBaseUnit)?.takeIf { it > 0.0 }?.let { price * it }
        val reverse = rates.firstOrNull { it.baseCurrency == currency && it.quoteCurrency == "USD" }
        return reverse?.quoteUnitsPerBaseUnit?.let(::decimalValue)?.takeIf { it > 0.0 }?.let { price / it }
    }

    private fun legacyPhysicalValue(account: LedgerAssetAccount, recordedMinor: Long): Long {
        val quantity = account.metalQuantity?.let(::decimalValue) ?: return recordedMinor
        val spot = account.metalSpotMinor?.takeIf { it > 0L } ?: return recordedMinor
        return roundMinor(quantity * spot)?.takeIf { it > 0L } ?: recordedMinor
    }

    private fun combineGain(valuation: Long, recorded: Long, realized: List<Long>): Long? {
        val unrealized = safeSubtract(valuation, recorded) ?: return null
        return safeAdd(unrealized, realized.sumSafely() ?: return null)
    }

    private fun List<Long>.sumSafely(): Long? = fold(0L) { total, value -> safeAdd(total, value) ?: return null }

    private fun roundToPlaces(value: Double, places: Int): Double {
        val factor = 10.0.pow(places)
        return roundMinor(value * factor)?.toDouble()?.div(factor) ?: value
    }

    private fun roundMinor(value: Double): Long? {
        if (!value.isFinite()) return null
        val rounded = if (value >= 0.0) floor(value + 0.5) else ceil(value - 0.5)
        if (rounded < Long.MIN_VALUE.toDouble() || rounded >= Long.MAX_VALUE.toDouble()) return null
        return rounded.toLong()
    }

    private fun decimalValue(raw: String): Double? = raw.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun safeAdd(a: Long, b: Long): Long? {
        val result = a + b
        return result.takeUnless { (b > 0L && it < a) || (b < 0L && it > a) }
    }

    private fun safeSubtract(a: Long, b: Long): Long? {
        if (b == Long.MIN_VALUE) return if (a >= 0L) null else safeAdd(a, Long.MAX_VALUE)?.plus(1L)
        return safeAdd(a, -b)
    }
}
