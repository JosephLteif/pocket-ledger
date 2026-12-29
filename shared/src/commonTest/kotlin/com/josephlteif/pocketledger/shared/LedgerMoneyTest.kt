package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerMoneyTest {
    @Test
    fun recastsCurrenciesWithPlainRounding() {
        assertEquals(125L, LedgerMoney.recast(125L, "USD", "EUR"))
        assertEquals(12500L, LedgerMoney.recast(125L, "LBP", "USD"))
        assertEquals(-12500L, LedgerMoney.recast(-125L, "LBP", "EUR"))
        assertEquals(1L, LedgerMoney.recast(50L, "USD", "LBP"))
        assertEquals(-1L, LedgerMoney.recast(-50L, "EUR", "LBP"))
        assertEquals(0L, LedgerMoney.recast(49L, "USD", "LBP"))
        assertEquals(0L, LedgerMoney.recast(-49L, "USD", "LBP"))
        assertEquals(2L, LedgerMoney.recast(150L, "USD", "LBP"))
        assertEquals(-2L, LedgerMoney.recast(-150L, "EUR", "LBP"))
        assertEquals(92_233_720_368_547_758L, LedgerMoney.recast(Long.MAX_VALUE, "USD", "LBP"))
        assertEquals(-92_233_720_368_547_758L, LedgerMoney.recast(Long.MIN_VALUE, "EUR", "LBP"))
    }

    @Test
    fun recastPreservesBoundsAndRejectsOverflowOrUnknownCurrencies() {
        assertEquals(Long.MAX_VALUE, LedgerMoney.recast(Long.MAX_VALUE, "USD", "EUR"))
        assertEquals(Long.MIN_VALUE, LedgerMoney.recast(Long.MIN_VALUE, "EUR", "USD"))
        assertEquals(9_223_372_036_854_775_800L, LedgerMoney.recast(92_233_720_368_547_758L, "LBP", "USD"))
        assertNull(LedgerMoney.recast(92_233_720_368_547_759L, "LBP", "USD"))
        assertEquals(-9_223_372_036_854_775_800L, LedgerMoney.recast(-92_233_720_368_547_758L, "LBP", "EUR"))
        assertNull(LedgerMoney.recast(-92_233_720_368_547_759L, "LBP", "EUR"))
        assertNull(LedgerMoney.recast(1L, "CAD", "USD"))
        assertNull(LedgerMoney.recast(1L, "USD", "CAD"))
    }

    @Test
    fun parsesSignedInvariantDecimalInputExactly() {
        assertEquals(1234L, LedgerMoney.parseMinorUnits("12.34", "USD"))
        assertEquals(-1230L, LedgerMoney.parseMinorUnits(" -12.3 ", "EUR"))
        assertEquals(125L, LedgerMoney.parseMinorUnits("+125", "LBP"))
        assertEquals(9_223_372_036_854_775_807L, LedgerMoney.parseMinorUnits("92233720368547758.07", "USD"))
        assertEquals(Long.MIN_VALUE, LedgerMoney.parseMinorUnits("-92233720368547758.08", "EUR"))
        assertEquals(Long.MAX_VALUE, LedgerMoney.parseMinorUnits("9223372036854775807", "LBP"))
        assertEquals(Long.MIN_VALUE, LedgerMoney.parseMinorUnits("-9223372036854775808", "LBP"))
    }

    @Test
    fun rejectsInvalidExcessPrecisionAndOverflow() {
        assertNull(LedgerMoney.parseMinorUnits("", "USD"))
        assertNull(LedgerMoney.parseMinorUnits(".25", "USD"))
        assertNull(LedgerMoney.parseMinorUnits("1.", "USD"))
        assertNull(LedgerMoney.parseMinorUnits("1.234", "USD"))
        assertNull(LedgerMoney.parseMinorUnits("1.0", "LBP"))
        assertNull(LedgerMoney.parseMinorUnits("1,234.00", "USD"))
        assertNull(LedgerMoney.parseMinorUnits("--1", "USD"))
        assertNull(LedgerMoney.parseMinorUnits("92233720368547758.08", "USD"))
        assertNull(LedgerMoney.parseMinorUnits("-92233720368547758.09", "USD"))
        assertNull(LedgerMoney.parseMinorUnits("9223372036854775808", "LBP"))
        assertNull(LedgerMoney.parseMinorUnits("1", "CAD"))
    }
}
