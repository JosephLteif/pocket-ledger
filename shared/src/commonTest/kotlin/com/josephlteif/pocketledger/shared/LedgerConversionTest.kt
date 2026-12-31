package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerConversionTest {
    @Test
    fun convertsUsdAndLbpInBothDirectionsWithPlainRounding() {
        val rate = ExchangeRateSpec("USD", "LBP", "89500")
        assertEquals(895_000L, LedgerConversion.convertMinorUnits(1_000L, "USD", "LBP", rate))
        assertEquals(1_000L, LedgerConversion.convertMinorUnits(895_000L, "LBP", "USD", rate))
        assertEquals(1_676L, LedgerConversion.convertMinorUnits(1_500_000L, "LBP", "USD", rate))
        assertEquals(-1_676L, LedgerConversion.convertMinorUnits(-1_500_000L, "LBP", "USD", rate))
    }

    @Test
    fun convertsEurAndUsdWithDecimalExchangeRate() {
        val rate = ExchangeRateSpec("EUR", "USD", "1.085")
        assertEquals(1_085L, LedgerConversion.convertMinorUnits(1_000L, "EUR", "USD", rate))
        assertEquals(109L, LedgerConversion.convertMinorUnits(100L, "EUR", "USD", rate))
        assertEquals(-109L, LedgerConversion.convertMinorUnits(-100L, "EUR", "USD", rate))
        assertEquals(922L, LedgerConversion.convertMinorUnits(1_000L, "USD", "EUR", rate))
    }

    @Test
    fun handlesSameCurrencyMissingRateInvalidRateAndMismatch() {
        assertEquals(1_250L, LedgerConversion.convertMinorUnits(1_250L, "USD", "USD", null))
        assertNull(LedgerConversion.convertMinorUnits(1_250L, "USD", "EUR", null))
        assertNull(LedgerConversion.convertMinorUnits(1_250L, "USD", "EUR", ExchangeRateSpec("USD", "LBP", "89500")))
        assertNull(LedgerConversion.convertMinorUnits(1_250L, "USD", "EUR", ExchangeRateSpec("USD", "EUR", "0")))
        assertNull(LedgerConversion.convertMinorUnits(1_250L, "USD", "EUR", ExchangeRateSpec("USD", "EUR", "-1.1")))
        assertNull(LedgerConversion.convertMinorUnits(1_250L, "CAD", "USD", ExchangeRateSpec("CAD", "USD", "0.75")))
    }

    @Test
    fun handlesHighPrecisionDecimalsScientificNotationAndLargeLbpAmounts() {
        val highPrecision = ExchangeRateSpec("LBP", "USD", "0.00001117318435754189944134078212290503")
        assertEquals(1_000L, LedgerConversion.convertMinorUnits(895_000L, "LBP", "USD", highPrecision))
        assertEquals(895_000L, LedgerConversion.convertMinorUnits(1_000L, "USD", "LBP", highPrecision))

        val scientific = ExchangeRateSpec("LBP", "USD", "1.11731843575419e-05")
        assertEquals(1_000L, LedgerConversion.convertMinorUnits(895_000L, "LBP", "USD", scientific))

        val largeLbp = 1_500_000_000L
        assertEquals(1_675_978L, LedgerConversion.convertMinorUnits(largeLbp, "LBP", "USD", highPrecision))
    }

    @Test
    fun findRateResolvesDirectReverseAndMissingPairs() {
        val rates = listOf(ExchangeRateSpec("USD", "LBP", "89500"), ExchangeRateSpec("EUR", "USD", "1.25"))
        assertNull(LedgerConversion.findRate("USD", "USD", rates))
        assertNull(LedgerConversion.findRate("EUR", "LBP", rates))
        assertEquals(
            ResolvedExchangeRate("USD", "LBP", "89500", isInverted = false),
            LedgerConversion.findRate("USD", "LBP", rates),
        )
        val inverted = LedgerConversion.findRate("USD", "EUR", rates)
        assertEquals(ResolvedExchangeRate("USD", "EUR", "0.8", isInverted = true), inverted)
        assertNull(LedgerConversion.findRate("USD", "EUR", listOf(ExchangeRateSpec("EUR", "USD", "0"))))
    }
}
