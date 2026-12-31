package com.josephlteif.pocketledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class LedgerMetalQuotesRoomBridgeTest {
    @Test
    fun automaticQuotesConvertThroughUsdFxForEurAndLbpValuations() {
        val eur = LedgerAccount(UUID.randomUUID().toString(), "EUR Gold", "EUR", 0, "physicalAsset", physicalAssetSubtype = "gold")
        val lbp = LedgerAccount(UUID.randomUUID().toString(), "LBP Gold", "LBP", 0, "physicalAsset", physicalAssetSubtype = "gold")
        val purchases = listOf(eur, lbp).map { account ->
            LedgerMetalPurchaseEntity(UUID.randomUUID().toString(), account.id, "gold", "Bar", 1L, 1L,
                "1", "10", "grams", "1", 500L, account.currency)
        }
        val snapshot = LedgerSnapshot(
            accounts = listOf(eur, lbp), entries = emptyList(), metalPurchases = purchases,
            metalPrices = listOf(eur, lbp).map { LedgerMetalPriceEntity(it.id, "gold", "automatic", autoConsent = true) },
            metalQuotes = listOf(LedgerMetalQuoteEntity("gold", "31.1034768", 1L)),
            exchangeRates = listOf(LedgerExchangeRateEntity("USD-EUR", "USD", "EUR", "0.9"),
                LedgerExchangeRateEntity("USD-LBP", "USD", "LBP", "90000")),
        )

        assertEquals(900L, accountEstimatedValueMinor(eur, 0L, snapshot))
        assertEquals(900_000L, accountEstimatedValueMinor(lbp, 0L, snapshot))
        assertEquals(900L, accountTotalGainLossMinor(eur, 0L, snapshot))
        assertEquals(900_000L, accountTotalGainLossMinor(lbp, 0L, snapshot))
    }

    @Test
    fun manualPriceWinsInManualModeAndAutomaticModeUsesQuote() {
        val account = LedgerAccount(UUID.randomUUID().toString(), "Gold", "USD", 0, "physicalAsset", physicalAssetSubtype = "gold")
        val purchase = LedgerMetalPurchaseEntity(UUID.randomUUID().toString(), account.id, "gold", "Bar", 1L, 1L,
            "1", "10", "grams", "1", 500L, "USD")
        val price = LedgerMetalPriceEntity(account.id, "gold", "manual", "2", autoConsent = true)
        val snapshot = LedgerSnapshot(accounts = listOf(account), entries = emptyList(), metalPurchases = listOf(purchase),
            metalPrices = listOf(price), metalQuotes = listOf(LedgerMetalQuoteEntity("gold", "31.1034768", 1L)))

        assertEquals(2_000L, accountEstimatedValueMinor(account, 0L, snapshot))
        assertEquals(1_000L, accountEstimatedValueMinor(account, 0L, snapshot.copy(metalPrices = listOf(price.copy(mode = "automatic")))))
    }

    @Test
    fun quoteBackupRoundTripsAndLegacyBackupMayOmitQuotes() {
        val quote = LedgerMetalQuoteEntity("gold", "2450.125", 1_798_632_000_000L, "gold-api.com")
        val json = exportSnapshotAsV1Json(LedgerSnapshot(emptyList(), emptyList(), metalQuotes = listOf(quote)))
        val restored = requireNotNull(parseV1BackupJson(json))
        assertEquals(quote, restored.metalQuotes.single())
        val quoteJson = org.json.JSONObject(json).getJSONObject("data").getJSONArray("metalQuotes").getJSONObject(0)
        assertEquals(quote.metal, quoteJson.getString("metal"))
        assertEquals(quote.usdPricePerTroyOunce.toDouble(), quoteJson.getDouble("usdPricePerTroyOunce"), 0.0)
        assertEquals("gold-api.com", quoteJson.getString("sourceName"))

        val legacyData = org.json.JSONObject(json).getJSONObject("data").apply {
            put("payloadVersion", 1)
            remove("metalQuotes")
        }
        val legacy = parseV1BackupJson(legacyData.toString())
        assertNotNull(legacy)
        assertTrue(legacy!!.metalQuotes.isEmpty())
    }
}
