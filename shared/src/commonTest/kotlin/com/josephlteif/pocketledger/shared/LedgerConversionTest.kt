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
}
