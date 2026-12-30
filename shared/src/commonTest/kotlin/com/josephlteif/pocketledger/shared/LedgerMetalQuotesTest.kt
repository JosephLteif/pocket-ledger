package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerMetalQuotesTest {
    @Test
    fun mapsSupportedMetalsToEndpointSymbolsAndUrls() {
        assertEquals("XAU", LedgerMetalQuotes.symbolForMetal("gold"))
        assertEquals("XAG", LedgerMetalQuotes.symbolForMetal("SILVER"))
        assertEquals("https://api.gold-api.com/price/XAU/USD", LedgerMetalQuotes.endpointUrl("Gold"))
        assertEquals("https://api.gold-api.com/price/XAG/USD", LedgerMetalQuotes.endpointUrl("silver"))
        assertNull(LedgerMetalQuotes.symbolForMetal("platinum"))
        assertNull(LedgerMetalQuotes.endpointUrl("platinum"))
    }

    @Test
    fun parsesGoldAndSilverResponsesWithMetadata() {
        val gold = LedgerMetalQuotes.parseResponse(
            """{"symbol":"XAU","currency":"USD","price":2345.67,"updatedAt":"2026-12-30T12:00:00Z"}""",
            "XAU",
        )
        val silver = LedgerMetalQuotes.parseResponse(
            """{"symbol":"XAG","currency":"USD","usdPricePerTroyOunce":29.12,"timestamp":1798632000}""",
            "XAG",
        )
        assertEquals("2345.67", gold?.usdPricePerTroyOunceText)
        assertEquals("2026-12-30T12:00:00Z", gold?.updatedAt)
        assertEquals("29.12", silver?.usdPricePerTroyOunceText)
        assertEquals("1798632000", silver?.timestamp)
    }

    @Test
    fun rejectsMissingOrInvalidQuoteFields() {
        assertNull(LedgerMetalQuotes.parseResponse("{}", null))
        assertNull(LedgerMetalQuotes.parseResponse("{\"symbol\":\"XAU\"}", "XAU"))
        assertNull(LedgerMetalQuotes.parseResponse("{\"price\":2300,\"symbol\":\"XAG\"}", "XAU"))
        assertNull(LedgerMetalQuotes.parseResponse("{\"price\":2300,\"currency\":\"EUR\"}", null))
        assertNull(LedgerMetalQuotes.parseResponse("{\"price\":2300,\"updatedAt\":[]}", null))
        assertEquals("2300", LedgerMetalQuotes.parseResponse("{\"price\":2300}", null)?.usdPricePerTroyOunceText)
    }

    @Test
    fun rejectsNonPositiveAndNonFinitePrices() {
        listOf("0", "-1", "NaN", "Infinity", "1e999", "1000000").forEach { price ->
            assertNull(LedgerMetalQuotes.parseResponse("{\"price\":$price}", null))
        }
    }

    @Test
    fun rejectsMalformedJsonAndAcceptsValidNestedMetadata() {
        assertNull(LedgerMetalQuotes.parseResponse("{\"price\":2300", null))
        assertNull(LedgerMetalQuotes.parseResponse("{\"price\":01}", null))
        assertNull(LedgerMetalQuotes.parseResponse("{\"price\":2300} trailing", null))
        val parsed = LedgerMetalQuotes.parseResponse(
            """{"price":"2300.25","extra":{"ok":true},"updatedAt":"2026-12-30T12:00:00Z"}""",
            null,
        )
        assertEquals("2300.25", parsed?.usdPricePerTroyOunceText)
    }

    @Test
    fun convertsUsdPerTroyOunceToUsdPerGram() {
        assertEquals(100.0 / GRAMS_PER_TROY_OUNCE, LedgerMetalQuotes.usdPerTroyOunceToUsdPerGram(100.0))
        assertNull(LedgerMetalQuotes.usdPerTroyOunceToUsdPerGram(0.0))
        assertNull(LedgerMetalQuotes.usdPerTroyOunceToUsdPerGram(-1.0))
        assertNull(LedgerMetalQuotes.usdPerTroyOunceToUsdPerGram(Double.POSITIVE_INFINITY))
    }
}
