package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerAssetsTest {
    @Test
    fun goldAndSilverLotWeightsRespectUnitAndPurity() {
        val gold = lot(id = "gold", quantity = "2", weight = "8", unit = "grams", purity = "0.875")
        val silver = lot(id = "silver", metal = "silver", quantity = "1.5", weight = "1", unit = "troyOunces", purity = "0.925")

        assertEquals(16.0, LedgerAssets.totalWeightGrams(gold), 0.000001)
        assertEquals(14.0, LedgerAssets.pureWeightGrams(gold, snapshot()), 0.000001)
        assertEquals(46.6552152, LedgerAssets.totalWeightGrams(silver), 0.000001)
        assertEquals(43.15607406, LedgerAssets.pureWeightGrams(silver, snapshot()), 0.000001)
    }

    @Test
    fun partialSalesReduceWeightQuantityAndCostProRata() {
        val purchase = lot(id = "lot", quantity = "3", weight = "5", cost = 10_001L)
        val beforeSale = snapshot()
        val cost = LedgerAssets.computeMetalSaleCostMinor(purchase, beforeSale, "3.75")
        val afterSale = snapshot(sales = listOf(sale("lot", "3.75", cost)))

        assertEquals(2_500L, cost)
        assertEquals(11.25, LedgerAssets.remainingWeightGrams(purchase, afterSale), 0.000001)
        assertEquals(2.25, LedgerAssets.remainingQuantity(purchase, afterSale), 0.000001)
        assertEquals(7_501L, LedgerAssets.remainingCostMinor(purchase, afterSale))
        assertEquals(7_501L, LedgerAssets.computeMetalSaleCostMinor(purchase, afterSale, "11.25"))
    }

    @Test
    fun manualPricingWinsAndAutomaticUsdQuoteConvertsToAccountCurrency() {
        val manual = price(mode = "manual", manual = "80", automatic = true)
        val manualSnapshot = snapshot(prices = listOf(manual))
        val automatic = price(mode = "automatic", automatic = true)
        val quote = LedgerMetalQuote("gold", "3110.34768")
        val lbpSnapshot = snapshot(
            prices = listOf(automatic),
            quotes = listOf(quote),
            rates = listOf(ExchangeRateSpec("USD", "LBP", "89500")),
        )

        assertEquals(80.0, LedgerAssets.pricePerGram("account", "USD", "gold", manualSnapshot))
        assertEquals(8_950_000.0, LedgerAssets.pricePerGram("account", "LBP", "gold", lbpSnapshot)!!, 0.000001)
        assertEquals(89_500_000L, LedgerAssets.lotEstimatedValueMinor(
            lot(id = "lot", quantity = "1", weight = "10", purity = "1", currency = "LBP"),
            lbpSnapshot.copy(metalPurchases = listOf(lot(id = "lot", quantity = "1", weight = "10", purity = "1", currency = "LBP"))),
        ))
        assertNull(LedgerAssets.pricePerGram("account", "LBP", "silver", lbpSnapshot))
    }

    @Test
    fun automaticPricingSupportsReverseExchangeRateAndRequiresConsent() {
        val quote = LedgerMetalQuote("silver", "311.034768")
        val enabled = price(metal = "silver", mode = "automatic", automatic = true)
        val reverseSnapshot = snapshot(
            prices = listOf(enabled),
            quotes = listOf(quote),
            rates = listOf(ExchangeRateSpec("EUR", "USD", "0.92")),
        )
        val disabledSnapshot = reverseSnapshot.copy(metalPrices = listOf(enabled.copy(automaticEnabled = false)))

        assertEquals(10.0 / 0.92, LedgerAssets.pricePerGram("account", "EUR", "silver", reverseSnapshot)!!, 0.000001)
        assertNull(LedgerAssets.pricePerGram("account", "EUR", "silver", disabledSnapshot))
    }

    @Test
    fun investmentGainLossCombinesUnrealizedAndRealizedAmounts() {
        val account = assetAccount(type = "investment")
        val entries = listOf(
            investment("valuation", amount = 25_000L),
            investment("realization", amount = 10_000L, previous = 25_000L),
        )
        val data = snapshot(investments = entries)

        assertEquals(15_000L, LedgerAssets.currentUnrealizedMinor("account", entries))
        assertEquals(125_000L, LedgerAssets.accountEstimatedValueMinor(account, 110_000L, data))
        assertEquals(25_000L, LedgerAssets.accountGainLossMinor(account, 110_000L, data))
    }

    @Test
    fun otherPhysicalAssetUsesUnrealizedValueAndRealizedSales() {
        val account = assetAccount(type = "physicalAsset", subtype = "other")
        val entries = listOf(
            investment("valuation", amount = 20_000L),
            investment("sale", amount = 5_000L, previous = 20_000L, reduction = 4_000L),
        )
        val data = snapshot(investments = entries)

        assertEquals("other", LedgerAssets.effectivePhysicalSubtype(account, data))
        assertEquals(66_000L, LedgerAssets.accountEstimatedValueMinor(account, 50_000L, data))
        assertEquals(21_000L, LedgerAssets.accountGainLossMinor(account, 50_000L, data))
    }

    @Test
    fun metalGainLossIncludesRealizedSalesAndRemainingCostBasis() {
        val account = assetAccount(type = "physicalAsset", subtype = "gold")
        val purchase = lot(id = "lot", quantity = "2", weight = "10", purity = "1", cost = 100_000L)
        val sale = sale("lot", "10", costMinor = 50_000L, proceedsMinor = 75_000L)
        val data = snapshot(
            purchases = listOf(purchase),
            sales = listOf(sale),
            prices = listOf(price(manual = "120")),
        )

        assertEquals(95_000L, LedgerAssets.metalGainLossMinor(account, "gold", data))
        assertEquals(95_000L, LedgerAssets.accountGainLossMinor(account, 50_000L, data))
    }

    @Test
    fun physicalSubtypeFallsBackToTrackedMetals() {
        val account = assetAccount(type = "physicalAsset")
        val data = snapshot(purchases = listOf(
            lot(id = "gold", metal = "gold", quantity = "1", weight = "1"),
            lot(id = "silver", metal = "silver", quantity = "1", weight = "1"),
        ))

        assertEquals("mixed", LedgerAssets.effectivePhysicalSubtype(account, data))
    }

    private fun lot(
        id: String,
        metal: String = "gold",
        quantity: String,
        weight: String,
        unit: String = "grams",
        purity: String = "0.875",
        cost: Long = 100_000L,
        currency: String = "USD",
    ) = LedgerMetalLot(id, "account", metal, quantity, weight, unit, purity, cost, currency)

    private fun sale(id: String, weight: String, costMinor: Long, proceedsMinor: Long = 0L) =
        LedgerMetalSale(id, weight, proceedsMinor, costMinor)

    private fun price(
        metal: String = "gold",
        mode: String = "manual",
        manual: String? = null,
        automatic: Boolean = false,
    ) = LedgerMetalPrice("account", metal, mode, manual, automatic)

    private fun investment(
        kind: String,
        amount: Long,
        previous: Long = 0L,
        reduction: Long? = null,
    ) = LedgerInvestmentEntry("account", kind, amount, previous, reduction)

    private fun assetAccount(type: String, subtype: String? = null) =
        LedgerAssetAccount("account", type, "USD", subtype)

    private fun snapshot(
        purchases: List<LedgerMetalLot> = emptyList(),
        sales: List<LedgerMetalSale> = emptyList(),
        prices: List<LedgerMetalPrice> = emptyList(),
        quotes: List<LedgerMetalQuote> = emptyList(),
        rates: List<ExchangeRateSpec> = emptyList(),
        investments: List<LedgerInvestmentEntry> = emptyList(),
    ) = LedgerAssetSnapshot(purchases, sales, prices, quotes, rates, investments)
}
